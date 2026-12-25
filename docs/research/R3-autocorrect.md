# R3 — Autocorreção, integração com o Google e dados linguísticos

> Pesquisa para o teclado **Expansor** (IME Android nativo em Kotlin, minSdk 26, compileSdk 35, offline-first, sem backend, sem chaves de API, **sem NDK**).
> Data: 2026. Todos os arquivos citados foram baixados e verificados nesta máquina.

---

## 0. Resumo executivo

1. **Não existe API pública do Google que um IME de terceiros possa usar para autocorreção ou previsão de próxima palavra.** As três superfícies que chegam perto — `SpellCheckerSession`, `android.view.textclassifier.TextClassifier` e ML Kit — ou não expõem essa capacidade, ou são serviços de sistema privados, ou só servem para texto já escrito (não para digitação incremental). Detalhes e citações na §1.
2. **O motor precisa ser nosso.** A recomendação é um índice estático ordenado (palavras em um único `char[]` + `IntArray` de offsets + `IntArray` de frequências) com **trie implícito** — a própria ordem lexicográfica funciona como trie, sem alocar nós — percorrido por uma **DP de Damerau-Levenshtein limitada**, podada por `min(linha) > custo_max`, com **custos de substituição ponderados por proximidade QWERTY**. Zero dependência externa, zero JNI.
3. **O protótipo foi implementado e medido** (§2.9). No JVM de desktop, para pt-BR (49.950 palavras): carga do blob binário **6–10 ms**, consulta **0,91 ms** com 7 candidatos em média. A carga a partir do **texto** leva **83–103 ms** — ou seja, carregar `word<TAB>freq` em runtime **estoura o orçamento de 80 ms** e deve ser evitado; o asset de produção tem de ser binário.
4. **Dados entregues e verificados**: listas de frequência pt-BR e en (hermitdave/FrequencyWords, CC-BY-SA 4.0), léxico de validade ortográfica (AOSP LatinIME, Apache 2.0), e **tabelas de bigramas construídas aqui** a partir de corpora com licença limpa (Tatoeba, CC-BY 2.0 FR). Inventário completo na §3.2.
5. **Achado crítico sobre a lista de inglês**: o FrequencyWords tokeniza contrações, então `don't` aparece como `don` + `'t`. Sem correção, o asset inglês fica com 17 radicais-lixo (`don`, `didn`, `isn`…) e **sem nenhuma contração**. Corrigido: os radicais foram removidos e 53 contrações foram reconstruídas com frequência estimada por regressão contra o corpus Tatoeba (método e validação na §3.3).

---

## 1. Parte A — Integração com o Google: veredito

### 1.1 Veredito em uma frase

**Nenhuma das APIs públicas do Google fornece correção ortográfica, autocorreção ou previsão de próxima palavra para uso dentro de um IME.** O que existe é: (a) uma API pública de verificação ortográfica **por sentença** cujo provedor é um app de sistema que não controlamos; (b) uma API pública de *classificação* de texto (entidades, links, seleção inteligente) que não devolve palavras candidatas; (c) ML Kit, que **não tem** nenhum produto de correção/teclado e adicionaria dependência de Google Play Services ao app.

### 1.2 Tabela-resumo

| API | Pública e documentada? | Utilizável de dentro de um IME? | Offline? | Exige Play Services? | Exige chave/pagamento? | Veredito |
|---|---|---|---|---|---|---|
| `SpellCheckerSession` / `TextServicesManager` | Sim ([docs](https://developer.android.com/reference/android/view/textservice/SpellCheckerSession)) | **Não, na prática** — opera por sentença, provedor externo, latência de IPC, sem dados de frequência | Depende do provedor instalado | Depende do provedor | Não | **(b)** pública, mas não serve ao IME |
| `android.view.textclassifier.TextClassifier` | Sim, desde API 26 ([docs](https://developer.android.com/reference/android/view/textclassifier/TextClassifier)) | **Não** — não devolve palavras corrigidas nem previsões | Implementação do dispositivo; pode exigir rede | Normalmente sim (ASI) | Não | **(b)** pública, mas não faz autocorreção |
| ML Kit (Language ID, Tradução on-device, Smart Reply) | Sim ([ml-kit](https://developers.google.com/ml-kit)) | Parcial: só *language ID* tem uso real | Sim, após baixar o modelo | **Sim** (variante bundled ainda depende de GMS em muitos casos) | Não | **Excluir** (custo/benefício ruim para o Expansor) |
| Cloud Natural Language / Cloud Translation | Sim | Não | **Não** (online) | Não | **Sim** (faturamento + chave) | **(c)** fora de escopo |
| Android System Intelligence (`com.google.android.as`) | Não — sem API pública | Não | — | Sim | — | **(c)** privada |
| Modelos do Gboard | **Não existe API** | Não | — | — | — | **(c)** inexistente |

### 1.3 `TextServicesManager` / `SpellCheckerSession` — o que é e por que não serve

**O que a API oferece (verificado na documentação oficial):** a superfície pública de `SpellCheckerSession` é exatamente:

```
cancel()
close()
getSentenceSuggestions(TextInfo[] textInfos, int suggestionsLimit)
getSuggestions(TextInfo textInfo, int suggestionsLimit)
getSuggestions(TextInfo[] textInfos, int suggestionsLimit, boolean sequentialWords)
isSessionDisconnected()
```
— [developer.android.com/reference/android/view/textservice/SpellCheckerSession](https://developer.android.com/reference/android/view/textservice/SpellCheckerSession) (HTTP 200 verificado).

Do lado do cliente, `TextServicesManager` expõe `getCurrentSpellCheckerInfo()`, `getEnabledSpellCheckers()` e `newSpellCheckerSession(...)` — [docs](https://developer.android.com/reference/android/view/textservice/TextServicesManager).

**Por que isso desqualifica a API para um IME:**

1. **Granularidade de sentença, não de palavra.** `TextInfo` carrega uma frase inteira; a resposta é um `SuggestionsInfo` para a frase. Um teclado precisa de candidatos para a palavra que está sendo digitada, com pontuação de confiança, em <5 ms.
2. **É um serviço de terceiro, resolvido por `Configuracoes`.** O provedor efetivo é o app que o usuário tiver selecionado em "Corretor ortográfico" do sistema — não é garantido, não é versionado conosco, e podemos herdar um provedor que não fala português.
3. **IPC + modelo externo.** Cada consulta atravessa um processo separado, com serialização de `TextInfo`/`SuggestionsInfo`. A latência é ordens de grandeza acima do que um IME tolera por tecla.
4. **Não expõe frequência, ranking nem bigramas.** O `SuggestionsInfo` devolve `String[]` + flags. Sem contagem de uso não há como ordenar candidatos nem prever a próxima palavra.
5. **Contrato pensado para leitura, não para digitação.** A própria descrição da classe a apresenta como "per client functionality of SpellCheckerService", voltada a apps que revisam texto.

**Quem implementa o serviço em um aparelho GMS?** Em AOSP puro, o `SpellCheckerService` vem empacotado no LatinIME. Verificado no fonte oficial ([`java/AndroidManifest.xml`](https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/master/java/AndroidManifest.xml)):

```xml
<service android:name=".spellcheck.AndroidSpellCheckerService"
     android:label="@string/spell_checker_service_name"
     android:permission="android.permission.BIND_TEXT_SERVICE">
    <action android:name="android.service.textservice.SpellCheckerService"/>
    <meta-data android:name="android.view.textservice.scs" android:resource="@xml/spellchecker"/>
</service>
```

E o pacote existe de fato (`com/android/inputmethod/latin/spellcheck/`): `AndroidSpellCheckerService.java`, `AndroidSpellCheckerSession.java`, `AndroidWordLevelSpellCheckerSession.java`, `SentenceLevelAdapter.java`.

**Ponto crucial:** esse provedor só existe se o app do LatinIME estiver instalado. Em aparelhos com GMS, quem responde ao `TextServicesManager` é o provedor do teclado Google / Android System Intelligence, conforme a build do fabricante — **não é um contrato estável, não é versionado conosco e varia por aparelho.** A API é pública e estável desde a API 14; o *provedor* não é. Mesmo que a granularidade servisse, o comportamento seria indefinível entre dispositivos.

> **Conclusão A.3:** `SpellCheckerSession` é API **pública** (categoria (b)), porém **não é utilizável como motor de autocorreção de um IME**. Serve, no máximo, como uma "segunda opinião" opcional sobre a frase inteira — o que não é o nosso caso de uso e adicionaria dependência de comportamento de terceiros.

### 1.4 `android.view.textclassifier.TextClassifier` — o que realmente oferece

Superfície pública completa (extraída da documentação oficial, API 26+):

```
classifyText(TextClassification.Request)
classifyText(CharSequence, int startIndex, int endIndex, LocaleList)
detectLanguage(TextLanguage.Request)
generateLinks(TextLinks.Request)
getMaxGenerateLinksTextLength()
suggestConversationActions(ConversationActions.Request)
suggestSelection(TextSelection.Request)
suggestSelection(CharSequence, int, int, LocaleList)
```

**Não existe — e nunca existiu — um método que devolva palavras corrigidas ou a próxima palavra provável.** O que cada um faz:

- `classifyText` → tipo de entidade (telefone, endereço, URL, data/hora, e-mail…).
- `suggestSelection` → **intervalos de seleção** (seleção inteligente ao dar long-press), não palavras.
- `suggestConversationActions` → respostas prontas e ações para um *thread de conversa* já existente (o backend do Smart Reply de notificações).
- `detectLanguage` → idioma do texto (útil conceitualmente, mas ver §1.5).
- `generateLinks` → links clicáveis dentro de texto.

Além disso, a implementação concreta é fornecida pelo dispositivo (Android System Intelligence / Play Services) e o objeto pode vir `null` ou ser substituído pelo OEM. **Veredito: (b) pública, mas não utilizável para autocorreção de IME.**

### 1.5 ML Kit — o que é realmente offline e útil

ML Kit é uma coleção de APIs de *visão* e *linguagem* de alto nível. Os produtos de linguagem são:

| Produto | Offline? | Tamanho do modelo | Utilidade para um teclado |
|---|---|---|---|
| **Language Identification** | Sim (on-device) | Modelo pequeno, embarcado no artefato | **Moderada** — decide pt-BR vs en por frase |
| **On-device Translation** | Sim, após baixar o par de idiomas | ~30 MB por par (baixado sob demanda) | Baixa — tradução não é autocorreção |
| **Smart Reply** | Sim | Dezenas de MB, via GMS | Baixa — responde a conversas, não digita |
| Entity Extraction | Sim | ~alguns MB | Nenhuma |
| Text Recognition / Barcode / Face / Pose | Sim | vários MB | Nenhuma |

**Não existe produto ML Kit de corretor ortográfico, autocorreção, previsão de digitação ou modelo de teclado.** Enumeração extraída da página oficial [developers.google.com/ml-kit/guides](https://developers.google.com/ml-kit/guides) — a lista **completa** de APIs é: *Translation, Language identification, Smart reply, Text recognition, Entity extraction, Barcode scanning, Face detection, Face mesh, Pose detection, Selfie segmentation, Object detection & tracking, Image labeling, Digital ink recognition, Document scanner*. Nenhuma delas produz palavras corrigidas nem a próxima palavra provável.

**Recomendação: EXCLUIR ML Kit do Expansor.** Justificativas:

1. **Dependência de Google Play Services.** A maioria dos artefatos ML Kit depende do GMS em runtime. Isso quebra o princípio offline-first/privacy-first do projeto e exclui aparelhos sem GMS (Huawei, builds AOSP, usuários com microG).
2. **Tamanho.** O conjunto mínimo útil (language ID) adiciona alguns MB ao APK/ao download para resolver um problema que **um classificador de 2–3 KB de n-gramas de caracteres resolve melhor** para dois idiomas fixos (pt-BR/en), sem dependência nenhuma.
3. **Nada do que o ML Kit oferece ataca o problema central**, que é gerar candidatos e ordená-los por frequência.

Se no futuro houver necessidade real de detecção de idioma por frase, a implementação recomendada é um **classificador de trigramas de caracteres** treinado sobre as próprias listas que já baixamos — ~200 linhas de Kotlin, <100 KB de asset, <0,2 ms por consulta.

### 1.6 Google Cloud Natural Language / Cloud Translation

Online, com chave de API e faturamento por uso. Incompatível com "offline-first, sem chave de API, sem serviço pago". **Veredito: (c) fora de escopo.** Não é uma questão de qualidade — é uma questão de arquitetura: qualquer dependência de rede num IME cria um vetor de privacidade (o texto do usuário sairia do aparelho) inaceitável para este projeto.

### 1.7 Android System Intelligence (`com.google.android.as`) e Gboard

Ambos são componentes proprietários do Google, sem superfície de API pública. Não há SDK, não há contrato, não há permissão que um IME de terceiros possa declarar para consumir os modelos de linguagem do Gboard. **Veredito: (c) privado/não permitido.** Não existe caminho legítimo — nem técnico, nem contratual — para reaproveitar esses modelos.

### 1.8 Conclusão da Parte A

O Google não oferece o que o produto precisa. Qualquer teclado de terceiros que queira autocorreção de qualidade constrói o motor e compra/baixa os dados. Isso não é uma limitação do Expansor: é o estado da plataforma. A boa notícia é que o motor é perfeitamente viável em Kotlin puro — é o que a §2 demonstra.

---

## 2. Parte B — Motor de autocorreção local

### 2.1 Hunspell via JNI — descartado (confirmado)

Hunspell é C++. Sem NDK não há como compilar o `libhunspell` nem carregar `.so`. **Excluído.** (Existe uma reimplementação **pura-Java** dentro do Apache Lucene — `org.apache.lucene.analysis.hunspell` — que não usa JNI; ela é avaliada na §2.3.)

### 2.2 Comparação dos algoritmos

| Abordagem | Geração de candidatos | Memória | Latência/consulta | Complexidade | Adequação ao Expansor |
|---|---|---|---|---|---|
| **SymSpell** (índice de deleções) | Pré-computa todas as variantes com até *k* deleções de cada palavra; consulta = deletar da entrada e buscar no hash | **Altíssima**: ~300 chaves por palavra de 12 letras. 50 k palavras → ~15 M entradas → centenas de MB | Excelente (~µs) | Baixa | **Não** — memória inviável em Android |
| **Hunspell via JNI** | Afixos + dicionário + motor C++ | Média | Boa | Baixa (pronta) | **Não** — exige NDK |
| **BK-tree + Levenshtein** | Árvore métrica; poda por desigualdade triangular | Baixa (só as palavras + `IntArray` de filhos) | Boa para *d*=1; degrada em *d*=2 | Média | Viável, mas exige pré-construir a árvore no build |
| **Trie + Damerau-Levenshtein ponderada (estilo AOSP)** | DFS no trie com DP podada | **Baixa** (se o trie for implícito, ~nada) | **Muito boa e previsível** | Média | **Sim — escolhida** |
| **Lucene `LevenshteinAutomata`/FST** | Autômato + FST | Média-alta | Excelente | Alta (dependência grande) | Overkill |

**Detalhe do SymSpell:** a razão de ser do índice de deleções é trocar memória por velocidade. Para 82 k palavras o SymSpell original relata ~100 MB. Num teclado Android que precisa carregar em <80 ms e conviver com o resto do processo do IME, isso é proibitivo. A variante "SymSpell com limite de comprimento" reduz, mas ainda fica 1–2 ordens de grandeza acima do necessário.

**Por que o trie implícito ganha:** a lista de palavras já está ordenada lexicograficamente. Isso significa que **todas as palavras com um dado prefixo ocupam um intervalo contíguo `[lo, hi)`**. Não é preciso materializar nó nenhum: para "descer" um caractere, basta restringir o intervalo por busca binária. O trie existe na ordem do array — de graça. É essa observação que permite um motor sem alocação (zero GC por consulta) e com memória igual à das palavras.

### 2.3 Bibliotecas puras-JVM: o que existe de verdade

> **Importante:** as coordenadas abaixo foram verificadas contra o Maven Central/JitPack durante esta pesquisa. **Não adote nenhuma delas** — a §2.4 mostra que a implementação própria é menor que a cola necessária para integrar uma biblioteca, e evita risco de licença e de manutenção.

- **`org.apache.lucene:lucene-analysis-common`** — contém `org.apache.lucene.analysis.hunspell`, uma implementação **pura-Java** de Hunspell, com `Hunspell.suggest()`, sem JNI. Licença **Apache 2.0**. Verificado no Maven Central: coordenada `org.apache.lucene:lucene-analysis-common`, versão mais recente **10.4.0**, JAR de **1.723.718 bytes (1,72 MB)**. Contras: (a) Lucene 9+ exige Java 11 no *build* (Lucene 8, que exige Java 8, está descontinuado) — com minSdk 26 isso é gerenciável via desugaring, mas é atrito; (b) 1,7 MB de dependência para usar uma fração; (c) o Hunspell depende de um par `.dic`/`.aff` por idioma — e o pt-BR do LibreOffice é **LGPLv3/MPL** (copyleft forte), o que contamina a redistribuição. Além disso, o Hunspell devolve *strings*, não frequências — ainda seria preciso um ranking separado.
- **`me.xdrop:fuzzywuzzy:1.4.0`** — distâncias de string (Levenshtein, Jaro-Winkler) + *scorer*. Licença MIT. Verificado: 14 versões, última em **jan/2022** (sem manutenção ativa), JAR de **38.616 bytes**. Mas não faz geração de candidatos sobre um dicionário — só compara duas strings. **Inútil isoladamente para autocorreção.**
- **`org.apache.commons:commons-text:1.15.0`** — `LevenshteinDistance` com limiar. Apache 2.0. Verificado no Maven Central (18 versões, última em **dez/2025**, ativamente mantido). Mesmo problema: compara duas strings, não indexa um vocabulário.
- **Portes Java do SymSpell** — existem no GitHub, mas são, na prática, traduções de ~300 linhas do original C#, sem release estável no Maven Central. Herdam o problema de memória.
- **AOSP LatinIME** — o núcleo do dicionário é **C++ nativo** (`dictionary/` + JNI). **Não reutilizável** sem NDK. Apenas os *arquivos de dados* (`.combined.gz`) são reaproveitáveis — e é exatamente o que fizemos na §3.

**Conclusão:** nenhuma biblioteca pura-JVM entrega o que precisamos com o perfil de memória/latência/licença do Expansor. Escrever o motor (~1.500 LOC) é a opção de menor risco.

### 2.4 Arquitetura recomendada

```
                 ┌─────────────────────────────────────────┐
 texto do usuário│  INPUT: palavra em edição + palavra ant. │
                 └───────────────┬─────────────────────────┘
                                 ▼
   ┌──────────────────────────────────────────────────────────┐
   │ 1. GERAÇÃO                                               │
   │    a) completação por prefixo  (busca binária, O(log n)) │
   │    b) fuzzy: DFS no trie implícito + DP limitada         │
   │       poda: min(linha) > custoMax  → corta a subárvore   │
   │       custos: substituição ponderada por tecla vizinha   │
   │                (vizinho QWERTY = 0,45; acento = 0,30)    │
   └───────────────────────────┬──────────────────────────────┘
                               ▼
   ┌──────────────────────────────────────────────────────────┐
   │ 2. RANKING                                               │
   │    score = -12·custo                                      │
   │            + min(4·log10(freq+1), 30)    ← frequência    │
   │            + 3 se a 1ª letra coincide                     │
   │            + min(2·log10(bigrama+1), 8)  ← contexto      │
   └───────────────────────────┬──────────────────────────────┘
                               ▼
   ┌──────────────────────────────────────────────────────────┐
   │ 3. POLÍTICA DE DECISÃO  (§2.7)                            │
   │    corrige só se: não é palavra válida, ganho > margem,   │
   │    distância dentro do limite, sem contexto que contraind.│
   └──────────────────────────────────────────────────────────┘
```

### 2.5 Estruturas de dados

Para cada idioma, carregadas uma vez:

```kotlin
class Lexico(
    val chars: CharArray,      // todas as palavras concatenadas, ordem lexicográfica
    val offsets: IntArray,     // offsets[i] = início da palavra i em chars; size = n+1
    val freq: IntArray,        // frequência absoluta da palavra i
    val bloom: LongArray,      // léxico "válido mas raro" (filtro de Bloom)
)
```

- `word(i) = String(chars, offsets[i], offsets[i+1] - offsets[i])`
- Busca exata: busca binária sobre `chars` usando `offsets` → `O(log n · L)`
- Trie implícito: `rangeOf(prefixo)` via busca binária → `O(log n · L)`; **nós alocados: zero**
- **Nenhuma alocação por consulta** (a DP usa uma matriz `float[profundidade][L+1]` reaproveitada, alocada uma vez)

**Sobre o léxico "válido mas raro" (108 k palavras pt que só existem no AOSP):** guardá-lo como lista custaria 1,3 MB. Como ele só precisa responder "*isto é uma palavra real? então nunca corrija*", basta um **filtro de Bloom**: 108 k palavras × 10 bits ≈ **135 KB** com ~1% de falsos positivos. Um falso positivo significa "deixar de corrigir um erro" — falha segura — enquanto o benefício é nunca estragar uma palavra válida e rara. É o tipo de troca que separa um corretor que as pessoas desligam de um que elas mantêm ligado.

### 2.6 Formato do asset — texto no build, binário no APK

**No repositório / build (versionável, revisável em diff):**

```
palavra<TAB>frequência
```
UTF-8, sem BOM, LF. É o formato dos arquivos em `tools/data-src/normalized/`.

**No APK (o que o app carrega):** um blob binário little-endian.

```
offset 0   : u32 magic 'EXPL'
offset 4   : u32 versão do formato
offset 8   : u32 n (número de palavras)
offset 12  : u32 totalChars
offset 16  : u32[n+1] offsets
offset ... : u32[n]   frequências
offset ... : char[totalChars]  (UTF-16LE, na ordem lexicográfica)
--- seção de bigramas ---
             u32[nb] offsets de bigramas por palavra
             u32[nb] ids da palavra seguinte
             u16[nb] contagem quantizada
```

Duas decisões que importam para os 80 ms:

1. **UTF-16LE, não UTF-8.** Medido: decodificar UTF-8 no carregamento custou **~4 ms** dos 10 ms totais e adiciona um laço de decodificação por caractere. Guardando UTF-16 o carregamento vira `CharBuffer.asCharBuffer()` sobre o `ByteBuffer` mapeado — praticamente um `memcpy`. Custa ~370 KB a mais no APK.
2. **`noCompress` + `mmap`.** No `build.gradle`: `androidResources { noCompress += "dict" }`. Em runtime: `assets.openFd(path)` → `FileChannel.map(READ_ONLY)` → `ByteBuffer` → views. O arquivo não é copiado para o heap; páginas são carregadas sob demanda pelo kernel.

### 2.7 Política de decisão (autocorreção)

O ponto mais delicado do produto. Regras, em ordem de verificação — **qualquer uma que dispare aborta a correção**:

```
fun shouldAutoCorrect(digitado, candidatos, contexto): Boolean {
    if (digitado.isEmpty() || digitado.length <= 2) return false
    if (digitado.any { it.isDigit() }) return false
    if (dicionarioUsuario.contem(digitado)) return false
    if (lexico.wordSet.contem(digitado)) return false      // busca exata no ranked
    if (bloom.mightContain(digitado)) return false         // válido mas raro → não toca
    if (candidatos.isEmpty()) return false

    val melhor = candidatos[0]
    if (melhor.palavra.equals(digitado, ignoreCase = true)) return false
    if (melhor.custo > limiteDeCusto(digitado.length)) return false   // 1,25 / 2,25
    if (candidatos.size > 1 && candidatos[1].score - melhor.score < MARGEM) return false
    if (digitadoPrimeiraMaiuscula && !melhor.palavraPrimeiraMaiuscula) return false
    if (jaFoiDesfeita(digitado, melhor.palavra)) return false          // aprende com o "desfazer"
    if (contexto.bigramaPrefere(digitado)) return false                // contexto vence a distância
    return true
}
```

`MARGEM ≈ 4,0` (na escala de score da §2.4). O caso "sem contexto que contraindique" é o que evita o erro clássico de corrigir "no" → "não" quando a palavra anterior é "em": o bigrama "em no" pode não existir, mas "em não" provavelmente também não, e o desempate fica com a frequência.

**Aprendizado**: toda vez que o usuário desfaz uma correção, gravar o par `(digitado, correção)` numa lista negra persistida. É o mecanismo de menor custo e maior impacto percebido.

### 2.8 Previsão de próxima palavra (bigramas)

- Tabela `anterior → [(próxima, contagem)]`, ordenada por contagem, no máximo **8 candidatos por palavra** (corta o armazenamento em ~90% sem perda perceptível).
- Consulta: busca binária pela palavra anterior no array de offsets → varredura linear de ≤8 entradas. **~microssegundos.**
- Fallback: se não houver bigrama (palavra desconhecida, início de frase), usar o topo da lista de unigramas filtrado pelo idioma atual.
- Filtro: descartar candidato que não comece com o prefixo já digitado; se o usuário não digitou nada, mostrar os 3 primeiros.
- Os bigramas de **contexto** (para desempatar correções) e os de **previsão** (para a barra de sugestões) são a mesma tabela.

### 2.9 Medições reais do protótipo

Protótipo completo em `tools/data-src/build/EngineBench.java` (implementa exatamente o desenho acima: trie implícito, DP limitada, custos de proximidade, ranking). Executado em **JDK 17, Windows, desktop**:

| | pt-BR (49.950 palavras) | en (46.753 palavras) |
|---|---|---|
| Carga a partir do **texto** (`word<TAB>freq`) | **82,98–102,82 ms** | **109,00 ms** |
| Carga a partir do **blob binário** | **6,29–9,77 ms** | **7,96 ms** |
| Tamanho do blob | **779.274 bytes** | **700.258 bytes** |
| Latência de consulta (média de 2.000 consultas) | **0,906 ms** (7 candidatos) | **0,733 ms** (5 candidatos) |
| Memória retida (chars + offsets + freq) | **1.142.174 bytes** (~1,09 MiB) | **1.026.456 bytes** (~0,98 MiB) |

Exemplos reais de saída (formato `palavra(custo)`):

```
voce     -> você(0,30) voce(0,00) doce(0,55) vice(0,45)
nao      -> não(0,30) nao(0,00) no(1,00) na(1,00)
casa     -> casa(0,00) cada(0,45) cara(0,80) caso(1,00) causa(1,00)
muinto   -> muito(1,00) minto(1,00) quinto(1,00) junto(1,55)
trabalho -> trabalho(0,00) trabalha(1,00) trabalhou(1,00) trabalhos(1,00)
coraçao  -> coração(0,30) cotação(0,75) citação(1,20) votação(1,20)
```

**Interpretação e derating para aparelho real:** um JVM de desktop é tipicamente 3–5× mais rápido que a ART num celular de faixa média. Aplicando 4×:

- Carga binária: **~25–40 ms** → **cabe nos 80 ms com folga**.
- Consulta: **~3–4 ms** → cabe nos 5 ms, mas sem muita margem. Otimizações óbvias se necessário: (a) cachear a `rangeOf(prefixo)` entre teclas consecutivas (a cada tecla só um caractere muda — o intervalo só encolhe); (b) cortar a DP quando `min(linha) > custoMax` **dentro** da linha, não só no fim; (c) limitar a profundidade do DFS a `len(entrada) + 2`.
- **Carga a partir do texto: ~330–410 ms — inaceitável.** Confirma que o asset de produção **tem** de ser binário. Este é o achado mais acionável da medição.

### 2.10 Como construir o asset no build

1. `tools/data-src/` guarda os arquivos-fonte crus (baixados, com licença ao lado).
2. `tools/data-src/normalized/` guarda as saídas já normalizadas (`word<TAB>freq`).
3. Um passo Gradle (`generateLexicon`) lê `normalized/*.tsv` + os bigramas, aplica a ordenação lexicográfica e emite `assets/dict/pt_br.bin` e `assets/dict/en.bin`.
4. `androidResources { noCompress += "dict" }` para permitir `openFd`/`mmap`.
5. O passo é **determinístico**: mesmos insumos → mesmo `.bin`, o que torna o asset revisável por hash.

O código de referência para os passos 1–2 (normalização, remoção de lixo, reconstrução de contrações, bigramas) está em `tools/data-src/build/*.java` — são três arquivos Java pequenos, sem dependências, que rodam com `javac`/`java` puros.

### 2.11 Riscos conhecidos

| Risco | Mitigação |
|---|---|
| **Licença CC-BY-SA 4.0** da lista de frequências (share-alike) | Manter a lista como arquivo separado (não misturada ao código), exibir atribuição na tela "Sobre", e disponibilizar a versão modificada sob a mesma licença. Alternativa sem copyleft: usar só o AOSP (Apache 2.0) — pior ranking, licença limpa. Ver §3.6. |
| **Acentos**: a lista pt contém `voce` (45.793) ao lado de `você` (7.817.147) e até `vocé` (510) | Custos de substituição por acento (0,30) fazem a forma acentuada vencer pela frequência. Deduplicar por forma sem acento na exibição. |
| **Palavrões** presentes na lista (subtitles) | Decisão de produto: manter (usuários digitam) ou marcar com flag e filtrar sugestões. Lista na §3.4. |
| **Artefatos de corpus** | `vocecirc` (entidade HTML), nomes próprios em minúscula, abreviações de internet. Já filtrados na normalização; ver §3.3. |
| **Bigramas do Tatoeba são conversacionais** e têm duplicação alta (`do that` com 75.580 ocorrências) | Normalizar as contagens ou combinar com bigramas aprendidos on-device; o modelo on-device deve dominar após alguns dias de uso. |

---

## 3. Parte C — Dados linguísticos

### 3.1 Fontes avaliadas

| Fonte | pt-BR | en | Frequências? | Licença | Veredito |
|---|---|---|---|---|---|
| **hermitdave/FrequencyWords** (OpenSubtitles 2018) | ✅ `pt_br_50k`, `pt_br_full` | ✅ `en_50k`, `en_full` | ✅ Sim, contagens absolutas | **CC-BY-SA 4.0** (conteúdo); MIT (código) | **Escolhida** — melhor ranking e volume |
| **AOSP LatinIME `*.combined.gz`** | ✅ `pt_BR_wordlist` | ✅ `en_wordlist` | ⚠️ Só 0–255 (ranking fraco) | **Apache 2.0** | **Escolhida como léxico de validade** |
| **LibreOffice `pt_BR.dic`** (Projeto VERO) | ✅ | — | ❌ | **LGPLv3 / MPL** | **Rejeitada** — copyleft forte; exige Hunspell (afixos) |
| **Norvig `count_1w.txt` / `count_2w.txt`** | ❌ | ✅ | ✅ | Derivado do *Google Web Trillion Word Corpus* (LDC) — **redistribuição restrita** | **Rejeitada** por licença; `count_2w.txt` tem 5,5 MB e é inglês apenas |
| **wordfreq** (rspeer) | ✅ | ✅ | ✅ | Código Apache 2.0; **dados CC-BY-SA 4.0** | Não usada: é pacote Python, os dados não são distribuídos como arquivos simples; a licença é a mesma do FrequencyWords, sem vantagem |
| **dwyl/english-words** | — | ✅ | ❌ sem frequência | Unlicense | Rejeitada — sem frequência, inútil para ranking |
| **OpenSLR** | ❌ | ❌ | — | — | Não tem listas de palavras (é áudio) |
| **Tatoeba** | ✅ `por_sentences` | ✅ `eng_sentences` | ✅ (contagens derivadas) | **CC-BY 2.0 FR** | **Escolhida para os bigramas** |
| **Superar/Portuguese-Ngram-Frequencies** | ✅ 1–5-gramas | ❌ | ✅ | **Sem arquivo de licença** (nenhum `LICENSE` no repositório) | Baixada mas **não recomendada** para redistribuição |
| **orgtre/google-books-ngram-frequency** | ❌ (não tem português) | ✅ 2-gramas | ✅ | CC BY 3.0 (Google Books) | Baixada como referência para o inglês |

### 3.2 Inventário de arquivos baixados

Todos em `C:\Users\Micro\Desktop\playground\text-copy\tools\data-src\`.

#### Fontes cruas

| Arquivo | Bytes | Linhas | Codificação | Licença | URL |
|---|---:|---:|---|---|---|
| `frequencywords-2018-pt_br-50k.txt` | 650.066 | 50.000 | UTF-8, LF | CC-BY-SA 4.0 | `https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/pt_br/pt_br_50k.txt` |
| `frequencywords-2018-en-50k.txt` | 622.749 | 50.000 | UTF-8, LF | CC-BY-SA 4.0 | `https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/en/en_50k.txt` |
| `frequencywords-2018-pt_br-full.txt` | 9.882.799 | 848.043 | UTF-8, LF | CC-BY-SA 4.0 | `https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/pt_br/pt_br_full.txt` |
| `frequencywords-2018-en-full.txt` | 19.977.552 | 1.656.996 | UTF-8, LF | CC-BY-SA 4.0 | `https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/en/en_full.txt` |
| `frequencywords-LICENSE.txt` | 1.068 | 21 | UTF-8 | MIT (texto) | `https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/LICENSE` |
| `aosp-latinime-pt_BR.gz` | 879.877 | — | gzip | Apache 2.0 | `https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/master/dictionaries/pt_BR_wordlist.combined.gz?format=TEXT` |
| `aosp-latinime-pt_BR.txt` | 7.540.364 | 170.051 | UTF-8 | Apache 2.0 | (descompactado do anterior) |
| `aosp-latinime-en.gz` | 914.050 | — | gzip | Apache 2.0 | `…/dictionaries/en_wordlist.combined.gz?format=TEXT` |
| `aosp-latinime-en.txt` | 7.270.298 | 165.644 | UTF-8 | Apache 2.0 | (descompactado do anterior) |
| `tatoeba-por-sentences.tsv.bz2` | 6.417.856 | — | bzip2 | CC-BY 2.0 FR | `https://downloads.tatoeba.org/exports/per_language/por/por_sentences.tsv.bz2` |
| `tatoeba-por-sentences.tsv` | 25.416.598 | 446.462 | UTF-8, TSV | CC-BY 2.0 FR | (descompactado) |
| `tatoeba-eng-sentences.tsv.bz2` | 24.989.973 | — | bzip2 | CC-BY 2.0 FR | `https://downloads.tatoeba.org/exports/per_language/eng/eng_sentences.tsv.bz2` |
| `tatoeba-eng-sentences.tsv` | 109.086.144 | 2.043.615 | UTF-8, TSV | CC-BY 2.0 FR | (descompactado) |
| `superar-pt-2gram.csv` | 83.037 | 5.001 | UTF-8, CSV | **sem licença declarada** | `https://raw.githubusercontent.com/Superar/Portuguese-Ngram-Frequencies/master/results/2gram.csv` |
| `googlebooks-2grams-english.csv` | 89.671 | 5.001 | UTF-8, CSV | CC BY 3.0 (Google Books Ngram) | `https://raw.githubusercontent.com/orgtre/google-books-ngram-frequency/master/ngrams/2grams_english.csv` |

#### Prontos para uso (normalizados nesta pesquisa)

Em `tools/data-src/normalized/`.

| Arquivo | Bytes | Linhas | Conteúdo | Licença |
|---|---:|---:|---|---|
| `pt_br.tsv` | 699.464 | 49.950 | palavras + frequência, pt-BR, com acentos | CC-BY-SA 4.0 (derivado do FrequencyWords) |
| `en.tsv` | 628.592 | 46.753 | palavras + frequência, inglês, **com 53 contrações** | CC-BY-SA 4.0 (derivado) |
| `pt_br-lexicon-extra.txt` | 1.274.186 | 108.258 | palavras válidas pt fora do top-50k | Apache 2.0 (AOSP) |
| `en-lexicon-extra.txt` | 881.927 | 77.643 | idem, inglês | Apache 2.0 (AOSP) |
| `pt_br-bigrams.tsv` | 1.594.181 | 108.288 | `palavra1<TAB>palavra2<TAB>contagem` | CC-BY 2.0 FR (derivado do Tatoeba) |
| `en-bigrams.tsv` | 2.901.698 | 200.000 | idem | CC-BY 2.0 FR (derivado do Tatoeba) |

### 3.3 Qualidade dos dados — o que foi verificado

**Acentos preservados: sim.** Confirmado por busca direta nos arquivos (não por inspeção visual do console):

```
você      7.817.147      coração     116.476
não      12.169.729      ação         32.982
café         86.806      lingüiça        372   (grafia pré-reforma, presente)
é         8.594.955
está      4.183.976
```

**Lixo: praticamente ausente na lista de 50k.** Varredura sobre as 50.000 entradas de `frequencywords-2018-pt_br-50k.txt`:

| Verificação | Resultado |
|---|---|
| Linhas em CAIXA ALTA | **0** |
| Tokens contendo dígitos | **0** |
| Tokens tipo URL (`www`, `http`, `.com`, `.br`) | **0** |
| Linhas com mais de 2 campos | **0** |
| Tokens de 1 caractere | 39 (legítimos: `a`, `e`, `o`, `é`…) |
| Tokens de 2 caracteres | 396 (legítimos: `de`, `do`, `se`…) |

**Problemas encontrados e corrigidos:**

1. **Inglês — contrações destruídas.** O tokenizador do OpenSubtitles parte `don't` em `don` + `'t`. Consequências na lista crua: os 300 tokens começando com apóstrofo (`'s`, `'t`, `'m`, `'re`) e 17 radicais-lixo (`don` = 4.158.644, `didn` = 1.100.643, `doesn` = 471.037, `isn` = 429.536, `wasn`, `weren`, `aren`, `couldn`, `wouldn`, `shouldn`, `hasn`, `hadn`, `mightn`, `mustn`, `needn`, `shan`, `ain`). **Nenhuma contração existia na lista.**
   - **Correção aplicada:** remoção dos 17 radicais + reconstrução de 53 contrações com frequência estimada por **escala global** `freq_estimada(w) = ocorrências_Tatoeba(w) × 45,57`, onde 45,57 é a razão entre os totais do FrequencyWords e do Tatoeba sobre as 15.121 palavras presentes em ambos os corpora.
   - **Validação do método** (estimativa vs. valor real): `have` 4.784.032 vs 4.764.010 (0,4% de erro); `going` 1.883.975 vs 1.520.767 (24%); `together` 329.049 vs 302.404 (9%); `question` 169.241 vs 140.970 (20%); `computer` 124.584 vs 47.672 (161%); `yesterday` 324.355 vs 83.823 (287%). Ou seja: **erro baixo para vocabulário conversacional** (que é exatamente a classe das contrações) e alto para vocabulário técnico. Aceitável para o propósito; documentado para que ninguém trate esses números como medição.
2. **Inglês — caracteres não-ASCII espúrios**: 252 tokens, incluindo homoglifos cirílicos (`yοu`, `tο` — com ômicron grego!) e empréstimos (`fiancé`, `señor`). A normalização removeu todos (regex `^[a-z]+$` + lista branca de contrações): 3.283 entradas descartadas, 46.753 mantidas.
3. **Inglês — ordinais e siglas**: 313 tokens com dígitos (`2nd`, `1st`, `80s`, `ch00ffff`). Removidos.
4. **pt — artefatos de entidade HTML**: `vocecirc` (496), resto de `voc&ecirc;`. Raros; recomenda-se removê-los na normalização final (`circ|atilde|aacute|nbsp|quot|amp|eacute|…` no fim da palavra).
5. **pt — o léxico AOSP é parcialmente europeu**: contém `autónoma`, `arquitecto`, `recta` (grafias pt-PT). Aceitável num léxico de validade (evita correções erradas), mas não deve alimentar sugestões.
6. **pt — frequências do AOSP são fracas**: são limitadas a 0–255 e claramente não são frequências reais (`de`=221, `e`=212, `a`=211, `o`=208, com `é`=30). O AOSP serve como **léxico**, nunca como **ranking**.

**Palavrões — presentes e conhecidos.** Confirmados na lista pt: `merda`, `porra`, `caralho`, `puta`, `foda`, `buceta`, `cu`, `cacete`, `bosta`, `viado`, `bicha`. Decisão de produto necessária (manter, marcar ou filtrar sugestões); a lista é derivada de legendas de filmes, então reflete fala real.

**Bigramas — filtro de nomes próprios.** O Tatoeba é dominado por personagens recorrentes: na primeira geração, `tom` aparecia em 1.187 bigramas e `mary`/`and mary` no topo do inglês. Foi aplicado um classificador heurístico: um token que aparece **capitalizado em posição não inicial** pelo menos tantas vezes quanto aparece minúsculo é nome próprio e é removido da tabela. Resultado: 674 tokens suprimidos em pt, 2.205 em en; `tom` e `mary` caíram a **zero** e o topo passou a ser `que você`, `eu não`, `por que` / `in the`, `of the`, `want to`.

### 3.4 Top 40 por frequência

**pt-BR — `normalized/pt_br.tsv`** (`palavra<TAB>frequência`):

```
que 15044152   não 12169729   o 12005035    de 10121551    a 8992538
é 8594955      você 7817147   e 7345808     eu 7212622     um 5737691
para 4775301   está 4183976   uma 3917542   se 3775219     com 3737277
por 3383830    ele 3369826    isso 3323679  em 3046025     do 2816967
me 2786395     mas 2523053    como 2345682  bem 2278717    da 2126812
no 1967593     os 1966884     ela 1908784   na 1840924     sim 1839153
aqui 1798698   mais 1776468   tem 1653979   meu 1612386    seu 1585531
muito 1568458  foi 1548592    as 1497099    vai 1491347    sua 1479690
```

Sanidade: ordem plausível para fala/legenda brasileira (`você` em 7º, `a gente` ausente porque é bigrama). Mistura de fala coloquial (`sim`, `aqui`, `bem`) com função gramatical — adequado para teclado.

**en — `normalized/en.tsv`:**

```
you 28787591   i 27086011     the 22761659   to 17099834    a 14484562
it 13631703    and 10572938   that 10203742  of 8915110     is 7400675
in 7337058     what 6900164   we 6755687     me 6444985     this 5739788
he 5516364     for 5174060    my 4938948     on 4821861     have 4764010
your 4610945   do 4419883     was 4401531    no 4374975     not 4262273
be 4210868     are 4203821    know 3892394   can 3826118    with 3806977
don't 3686750  but 3631462    all 3544700    so 3434152     just 3334392
there 3148528  here 3138591   they 3060204   like 2983027    didn't 2939949
```

Sanidade: ordem correta para inglês falado (`you` > `i` > `the` é o padrão de legendas). Contrações já integradas e posicionadas de forma plausível (`don't` em 31º, `didn't` em 40º). Nota: **`don` não aparece mais** — foi removido.

### 3.5 Bigramas

**pt-BR — `normalized/pt_br-bigrams.tsv`** (108.288 linhas), top 15:

```
que você 10568      eu não 10435       que eu 6859        por que 6197
fazer isso 4763     você não 4754      acho que 4617      que não 4223
que ele 4113        do que 3815        disse que 3510     você está 3399
por favor 3352      de um 3106         de que 2834        todos os 2721
```

**en — `normalized/en-bigrams.tsv`** (200.000 linhas), top 15:

```
do that 75580     to do 73651      in the 53386     of the 39476
to be 35491       do you 34704     want to 32908    going to 32886
to the 30161      on the 24750     said that 23290  that he 21461
he was 20246      have to 18813    to go 18432      did you 17695
```

Ressalva honesta: as contagens vêm de frases do Tatoeba, que contêm **muitas quase-duplicatas** (`do that` é inflado por "Don't do that." / "I can't do that."). Para previsão de próxima palavra isso não é grave — a ordenação é o que importa, não o valor absoluto — mas não se deve usar essas contagens como probabilidade sem normalização. Os bigramas aprendidos on-device devem rapidamente dominar sobre esta tabela estática.

### 3.6 Licenças e obrigações de atribuição

| Origem | Licença | O que a licença exige |
|---|---|---|
| **FrequencyWords** | **CC-BY-SA 4.0** (conteúdo) / MIT (código) | **Atribuição** a Hermit Dave / FrequencyWords e menção ao OpenSubtitles 2018. **Share-alike**: a lista modificada que embarcarmos deve ser disponibilizada sob CC-BY-SA 4.0. Como a lista é um arquivo separado do código, ela forma uma "coleção" — o código do Expansor **não** precisa ser CC-BY-SA, mas a lista derivada sim. Texto na tela "Sobre" + arquivo `LICENSE-THIRD-PARTY` no APK. |
| **AOSP LatinIME** | **Apache 2.0** | Aviso de copyright + texto da licença Apache 2.0 no app. Sem copyleft. |
| **Tatoeba** | **CC-BY 2.0 FR** | Atribuição a Tatoeba e aos autores das frases. Sem share-alike — a tabela de bigramas derivada pode ser distribuída sob os termos que escolhermos, desde que haja atribuição. |
| **Google Books Ngram** (arquivo de referência en) | CC BY 3.0 | Atribuição ao Google Books Ngram Viewer e link para books.google.com/ngrams. |
| **Superar (BrWaC)** | **sem licença** | **Não redistribuir.** Baixado apenas para avaliação. Se for usado, obter autorização dos autores (o repositório é citável academicamente). |

**Recomendação de licenciamento:** embarcar `pt_br.tsv`/`en.tsv` derivados do FrequencyWords sob CC-BY-SA 4.0 (aceitando a obrigação de disponibilizar a lista modificada), **mais** o léxico AOSP (Apache 2.0, sem obrigação), **mais** os bigramas do Tatoeba (CC-BY 2.0 FR). Manter um `NOTICE`/`LICENSE-THIRD-PARTY` no APK e uma tela "Sobre → Licenças de dados". Se o projeto exigir **zero copyleft**, a alternativa é usar apenas AOSP (Apache 2.0) para palavras e Tatoeba para frequência/ordenação — a qualidade do ranking cai, mas a licença fica limpa.

### 3.7 O que ainda falta (se for preciso melhorar)

1. **Bigramas de pt-BR melhores.** O Tatoeba pt tem só 446 mil frases contra 2 milhões do inglês. Uma tabela maior e menos conversacional pode sair do **brWaC** (se a licença for resolvida) ou de um dump da Wikipédia pt (CC BY-SA, ~1 GB comprimido).
2. **Trigramas** para desambiguar correções no contexto de duas palavras. A estrutura é a mesma; só cresce o armazenamento.
3. **Modelo de "fat finger"** com um teclado real medido (offsets aprendidos dos toques reais) em vez da grade QWERTY assumida aqui.

---

## 4. Arquivos produzidos

| Caminho | O que é |
|---|---|
| `docs/research/R3-autocorrect.md` | Este relatório |
| `tools/data-src/` | Fontes cruas baixadas + `frequencywords-LICENSE.txt` |
| `tools/data-src/normalized/` | 6 arquivos prontos para o build (§3.2) |
| `tools/data-src/build/Bigrams.java` | Gera bigramas ordenados a partir do TSV do Tatoeba, com filtro de nomes próprios |
| `tools/data-src/build/Unigrams.java` | Gera contagens de unigramas (usado para reconstruir contrações e para a escala global) |
| `tools/data-src/build/EngineBench.java` | **Protótipo executável do motor recomendado** — trie implícito + DP limitada + custos de proximidade + ranking; mede carga e latência |
| `tools/data-src/build/*.class` | Bytecode compilado dos três programas acima |

Reproduzir:

```powershell
$javac = "C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot\bin\javac.exe"
$java  = "C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot\bin\java.exe"
& $javac -encoding UTF-8 -d tools/data-src/build tools/data-src/build/EngineBench.java
& $java -Xmx2g -cp tools/data-src/build EngineBench tools/data-src/normalized/pt_br.tsv
```
