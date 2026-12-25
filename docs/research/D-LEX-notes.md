# D-LEX — Motor de palavras (pt-BR + inglês) do Expansor

Documento de pesquisa/implementação do subsistema `core/lang/**`: o que ele é, de onde vêm os
dados, como estão guardados, como pontua, e os números medidos nesta máquina.

Data: 2026 (build verificado com `:app:assembleDebug` e `:app:testDebugUnitTest`).

---

## 1. Resumo

* Dois assets por idioma em `app/src/main/assets/lexicon/`, gerados fora do APK por
  `tools/build-lexicon.ps1` (PowerShell 5.1 puro, sem ferramentas externas, determinístico).
* 46 000 palavras por idioma + 20 992 / 29 265 bigramas, **1,90 MB** no APK, **zero rede em
  runtime**, **zero código nativo**.
* Estrutura em memória: **trie compacta em arrays paralelos** + pool de caracteres + modelo de
  bigramas em dois `IntArray`. ~5,6 MB para os dois idiomas (medido: 6,6 MB de heap após GC).
* Sugestões dentro de arredondamento ortográfico **ponderado** (teclado QWERTY + acentos +
  transposição) combinado com frequência: `pontuação = custo − 0,30 × ln(1+frequência)`.
* Correções verificadas nos assets reais: `voce→você`, `nao→não`, `qasa→casa`,
  `informacao→informação`, `hause→house`, `teh→the`.

---

## 2. Fontes de dados e licenças

Nada é baixado em tempo de execução. Os arquivos brutos ficam em `tools/data-src/` (fora do
controle de versão/APK) e são consumidos apenas pelo script de build.

| Fonte | URL exata | Licença | Uso |
|---|---|---|---|
| FrequencyWords — OpenSubtitles 2018 (pt-BR) | `https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/pt_br/pt_br_50k.txt` | **MIT License** (repositório, © 2016 Hermit Dave) sobre dados **CC BY-SA 4.0** (OpenSubtitles 2018) | vocabulário e frequências |
| FrequencyWords — OpenSubtitles 2018 (inglês) | `https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/en/en_50k.txt` | idem | vocabulário e frequências |
| AOSP LatinIME dictionaries | `https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/main/dictionaries/` (`en`, `pt_BR`) | **Apache License, Version 2.0** | enriquecimento (contrações, flexões, nomes próprios) |
| Tatoeba — sentenças por idioma | `https://downloads.tatoeba.org/exports/per_language/por/por_sentences.tsv.bz2` e `.../eng/eng_sentences.tsv.bz2` | **Creative Commons Attribution 2.0 France (CC BY 2.0 FR)** | bigramas |

Os quatro URLs foram verificados por `HEAD` e o tamanho em bytes confere exatamente com os
arquivos locais (650 066 / 622 749 / 6 417 856 / 24 989 973 bytes).

### Texto de atribuição para `THIRD_PARTY_LICENSES.md`

```
FrequencyWords (OpenSubtitles 2018 word frequency lists)
  Copyright (c) 2016 Hermit Dave — MIT License
  Frequency data derived from the OpenSubtitles 2018 corpus — Creative Commons
  Attribution-ShareAlike 4.0 International (CC BY-SA 4.0)
  https://github.com/hermitdave/FrequencyWords

Android Open Source Project — LatinIME dictionaries
  Apache License, Version 2.0
  https://android.googlesource.com/platform/packages/inputmethods/LatinIME/

Tatoeba sentence corpus
  Creative Commons Attribution 2.0 France (CC BY 2.0 FR)
  https://tatoeba.org/
```

> Observação de licenciamento: os dados derivados de OpenSubtitles são **CC BY-SA 4.0**
> (*share-alike*). O Expansor distribui apenas uma lista derivada de palavras/frequências, sem
> o corpus original; a atribuição acima deve acompanhar o APK. Se o produto algum dia precisar
> ser livre de share-alike, basta rodar o script com `-SkipEnrichment` e trocar a fonte de
> unigramas por uma lista com licença permissiva (a estrutura de dados não muda).

---

## 3. Pipeline de build (`tools/build-lexicon.ps1`)

```
powershell -NoProfile -ExecutionPolicy Bypass -File tools\build-lexicon.ps1
```

Duração medida: **77 s** com bigramas (40 s com `-SkipBigrams`). O script falha com mensagem
clara se um arquivo-fonte obrigatório faltar; fontes opcionais (AOSP, Tatoeba) são puladas com
aviso. Nada é apagado em `tools/data-src/`.

### 3.1 Limpeza dos unigramas

1. Lê a lista `<palavra> <frequência>` (já ordenada por frequência DESC; o script **verifica**
   a monotonicidade e aborta se a fonte mudar de formato).
2. Descarta tudo abaixo de `-MinFrequency 100`.
3. Minúsculas com `ToLowerInvariant()`, **mantendo diacríticos** (`você`, `não`, `café`).
4. Valida com `^[\p{L}\p{M}]+(?:['\-][\p{L}\p{M}]+)*$`: sem dígitos, sem URLs, sem pontuação;
   `-` e `'` só internos (`guarda-roupa`, `d'água`); comprimento 1..32.
5. Letras isoladas: só `a e o y` + as vogais acentuadas que são palavras reais
   (`à á â ã é ê í ó ô õ ú`) e, no inglês, `i`. Sem isso, um `à` ou um `I` sozinhos seriam
   "palavra desconhecida" e o corretor poderia reescrevê-los.
6. Deduplica mantendo a maior frequência e corta em `-MaxWords 40000`.

### 3.2 Enriquecimento com AOSP

Somente palavras que o corpus não tem, ordenadas pelo peso AOSP, até `-MaxAospExtras 6000`, com
frequência sintética de **1..60** (escala do AOSP remapeada). Ficam sempre **abaixo** de qualquer
palavra de corpus, então nunca ganham de uma palavra realmente usada. É o que traz contrações
(`don't`, `it's`), plurais e nomes próprios que o corpus de legendas não cobre — 6 000 por
idioma. Junk inevitável do AOSP (`hab`, `ngc`) fica no fim da lista e não aparece nas sugestões
por causa da pontuação.

### 3.3 Bigramas (Tatoeba)

Contagem de pares adjacentes nas sentenças, com o script em PowerShell puro:

* só tokens que **existem no léxico gerado** (o próprio dicionário é o filtro de limpeza, então
  pontuação, dígitos e ruído caem sem custo);
* só palavras entre as `-BigramPrevWords 6000` mais frequentes podem iniciar um par (limita
  memória e é o que o teclado consegue usar);
* contagem mínima 3, no máximo `-MaxBigramFollowers 6` seguidores por palavra, teto de
  `-MaxBigramLines 50000` linhas, ordenado por frequência DESC.

Resultado: 446 462 sentenças pt → 383 071 pares distintos → **20 992 bigramas**;
2 043 615 sentenças en → 876 474 pares distintos → **29 265 bigramas**.

### 3.4 Arquivos gerados (commitados)

| Arquivo | Linhas | Bytes |
|---|---|---|
| `app/src/main/assets/lexicon/pt_br.txt` | 46 000 | 600 255 |
| `app/src/main/assets/lexicon/en.txt` | 46 000 | 577 116 |
| `app/src/main/assets/lexicon/pt_br_bigrams.txt` | 20 992 | 301 957 |
| `app/src/main/assets/lexicon/en_bigrams.txt` | 29 265 | 420 514 |
| **total** | | **1,90 MB** (APK cresce isso, comprimido menos) |

Saída UTF-8 **sem BOM**, fim de linha `\n`, ordenada por frequência DESC — o mesmo comando, na
mesma fonte, produz bytes idênticos (revisável em `git diff`).

---

## 4. Formato dos assets

```
pt_br.txt              palavra<TAB>frequência        (frequência DESC)
que	15044152
não	12169729
...
pt_br_bigrams.txt      palavra1 palavra2<TAB>contagem
que você	10541
o que	9663
...
```

O parser (`LexiconLoader`) é tolerante de propósito, porque roda contra o que estiver dentro do
APK: ignora linhas vazias e `#`, aceita TAB ou o último espaço como separador, descarta entradas
inválidas uma a uma, limita a frequência a 1 000 000 000 e o número de palavras a 200 000. Só
falha quando **nenhuma** palavra é aproveitável — que é exatamente a assinatura de um asset
corrompido ou ausente. Nesse caso o provider publica `LexiconStatus.Failed` e o teclado continua
funcionando sem sugestões.

---

## 5. Estruturas em memória

### 5.1 Trie compacta (`WordTrie`)

```
pool: CharArray          todas as palavras, uma vez cada, em ordem de frequência
offsets/lengths: IntArray    índice da palavra → fatia no pool
frequencies: IntArray        índice da palavra → frequência de corpus
nodeChar: CharArray          rótulo da aresta do nó
firstChild/nextSibling: IntArray   filhos como lista encadeada (nó 0 = raiz)
nodeWord: IntArray           nó terminal → índice no pool (-1 se interno)
```

`contains` e `frequency` são uma caminhada de `length` nós (≤ 10 comparações por caractere, sem
hash de `String`, sem alocação): **~0,6 µs por consulta** (medido).

### 5.2 Por que trie e não hash map + índice de deletes (SymSpell)

O índice de deletes do SymSpell para 46 k palavras custa ~320 mil entradas para distância 1 e
~1,4 milhão para distância 2 — dezenas de MB de `HashMap` em um celular. A trie custa **14 bytes
por nó** e tem **104 985 nós (pt) / 110 561 (en)**, porque prefixos são compartilhados. Além
disso a busca na trie devolve a **distância exata** para o modelo ponderado; o índice de deletes
devolve um superconjunto de candidatos que ainda precisaria ser verificado com Levenshtein.

### 5.3 Busca difusa

DFS na trie calculando a linha de DP de Damerau-Levenshtein **ponderada** (OSA com transposição)
para cada nó. Uma subárvore inteira é podada quando o mínimo da linha supera o orçamento. As
linhas são um único `FloatArray` alocado por consulta (≤ 7 KB), indexado por profundidade — sem
alocação por nó. Teto de `MAX_SEARCH_NODES = 120 000` nós visitados garante latência limitada
mesmo com consulta patológica.

### 5.4 Bigramas (`BigramModel`)

Pares ordenados por (palavra anterior, frequência DESC) em `followers: IntArray` +
`counts: IntArray`, com `starts: IntArray` de tamanho `palavras+1`. É **8 bytes por bigrama**
contra ~150 bytes de um `HashMap<String, IntArray>`. `predictNext` é: uma busca na trie (achar o
índice da palavra anterior) + copiar a fatia. **0,7–1,3 µs por chamada**.

---

## 6. Modelo de ranking

### 6.1 Custos de edição (`KeyboardModel`)

| Edição | Custo |
|---|---|
| caractere idêntico | 0,00 |
| mesma letra, só o acento difere (`voce`→`você`) | **0,30** |
| vizinho horizontal na mesma linha (`a`↔`s`) | **0,40** |
| linha de cima/baixo na mesma coluna (`q`↔`a`) | 0,50 |
| vizinho diagonal (`q`↔`s`) | 0,60 |
| transposição de duas letras adjacentes (`teh`→`the`) | 0,55 |
| duas linhas de distância (`q`↔`z`) | 0,85 |
| qualquer outra substituição | 1,00 |
| inserção / remoção | 1,00 |

A tabela é pré-computada em um `FloatArray` 256×256 na inicialização: a busca chama
`substitutionCost` uma vez por (caractere da consulta × nó), então não pode alocar nem fazer
lookup em mapa.

### 6.2 Orçamentos e duas passadas

* 1ª passada (`tightBudgetFor`): comprimento ≤ 2 → 1,0; senão **1,15** (aceita qualquer erro
  único: substituição distante = 1,0, acento = 0,3, transposição = 0,55).
* 2ª passada (`budgetFor`, só quando a 1ª não achou **nada**): ≤ 2 → 1,0; ≤ 6 → 1,15; ≥ 7 →
  **2,0** (dois erros inteiros — `informacao`→`informação` já passa na 1ª, mas
  `univercidadi`→`universidade` precisa da 2ª).

O caso comum (um erro) paga só a passada barata; a passada cara custa uma ordem de grandeza mais
nós visitados e só acontece quando não há nada melhor a mostrar.

### 6.3 Pontuação

```
pontuação = custo − 0,30 × ln(1 + frequência)      (menor é melhor)
```

Assim `qasa` → `casa` (custo 1,0, frequência 600 k) ganha de `asa`/`nasa`; `voce` → `você`
(custo 0,3) ganha de `doce` (custo ~1,0); empate de custo é decidido pela frequência, que é o que
o usuário espera. O resultado nunca contém a própria palavra digitada (comparação
*caso-insensível* direto no pool, sem alocar `String`) e é devolvido na caixa que o usuário usou
(`Qasa` → `Casa`).

`MAX_RESULTS = 16` (teto por chamada, independente do `max` pedido).

---

## 7. API para o IME

```kotlin
class ProvedorDeLexico(
    context: Context,
    scope: CoroutineScope,                 // ContainerDoApp.appScope
    personal: RepositorioDeDicionarioPessoal,
    dispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    val status: StateFlow<LexiconStatus>   // Idle | Loading(lang) | Ready(totalDePalavras) | Failed(motivo)
    fun ensureLoaded(language: Language)   // idempotente; nunca carrega na thread chamadora
    fun lexicon(): Lexico?                // null até o último idioma pedido ficar pronto
    fun lexiconFor(language: Language): DictionaryLexicon?
    fun isReady(language: Language): Boolean
    fun wordCount(): Int
    fun reset()
}
```

Uso esperado (no `TecladoExpansor`, uma vez por `onStartInput`):

```kotlin
provider.ensureLoaded(settings.primaryLanguage)
if (settings.bilingualSuggestions) provider.ensureLoaded(otherLanguage)
val lex = provider.lexicon() ?: return        // ainda carregando: sem faixa de sugestões
val chips = lex.suggest(typing.word, language, max = 3)
val next  = lex.predictNext(previousWord, language, max = 3)
```

Regras que o IME precisa respeitar:

* `ensureLoaded` **nunca** bloqueia: chame à vontade; `status`/`lexicon()` dizem se já dá para
  usar. O custo medido é ~0,5–1,0 s para os dois idiomas, em background.
* `Lexico.suggest` **não** devolve a palavra digitada e devolve lista vazia para palavra
  pessoal do usuário (o motor nunca "corrige" um nome que o usuário ensinou).
* `MultiLexicon.contains` já considera o dicionário pessoal (`frequency` devolve
  `PERSONAL_FREQUENCY = 1` para palavra só-pessoal).
* `predictNext` devolve `emptyList()` quando não há bigramas para a palavra (ou quando o
  asset foi gerado com `-SkipBigrams`).
* Tudo é seguro para chamar da thread do IME; `DictionaryLexicon`/`MultiLexicon` são imutáveis
  após o carregamento. `LanguageDetector` é **stateful** e pertence a uma sessão de digitação
  (`observer`/`current`), não é thread-safe por escolha.
* `ProvedorDeLexico` não está ligado no `ContainerDoApp` (arquivo fora da minha propriedade):
  basta instanciá-lo lá com `ProvedorDeLexico(context, appScope, personalDictionary)`.

---

## 8. Números medidos (nesta máquina, JVM, não estimativas)

Medido em `LexiconBenchmarkTest` com `System.nanoTime()`, assets reais (46 000 + 46 000
palavras, 2 000 consultas com exatamente um erro cada). A máquina variou muito entre execuções
(outros builds Gradle rodando em paralelo durante boa parte das medições), então cada linha
mostra **melhor / típico / pior** entre 9 execuções — o típico é a mediana.

| Medida | Melhor | Típico | Pior |
|---|---|---|---|
| Carga a frio pt-BR + inglês | **181 ms** | ~700 ms | 1 031 ms |
| `suggest(max = 3)` — média por consulta | **122 µs** | ~200 µs | 473 µs |
| `suggest(max = 8)` — média por consulta | **134 µs** | ~210 µs | 406 µs |
| Pior consulta individual | 1,47 ms | ~2 ms | 19,3 ms (máquina carregada) |
| `contains` | **2,94 M consultas/s** (0,34 µs) | ~1,6 M/s | 0,74 M/s |
| `predictNext` | **0,49 µs** | ~0,8 µs | 1,5 µs |
| Heap após GC, os dois idiomas | **6,65 MB** (estimativa estrutural: 5,61 MB) | | |
| Nós da trie | pt **104 985**, en **110 561** (46 000 palavras cada) | | |
| Build completo do léxico | 77 s (40 s com `-SkipBigrams`) | | |

Uma consulta típica gasta ~0,1–0,2 ms na JVM do desktop com o JIT aquecido; num celular
intermediário espere algo entre 2× e 5× isso, ainda bem abaixo do orçamento de um frame.
O único assert de latência é generoso (`média < 20 ms`), como pedido, e imprime o valor real —
nenhum teste depende de número de timing para passar.

Reproduzir sem Gradle (útil quando o app inteiro está quebrado por outro agente):

```
powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify-lang.ps1 -Only LexiconBenchmarkTest
```

---

## 9. Decisões e limitações conhecidas

* **`i` e vogais acentuadas isoladas mantidas.** A regra pedida ("letras isoladas só a/e/o/y")
  descartaria `i` (2ª palavra mais frequente do inglês) e `à`/`é` em português. Mantê-las é a
  única forma de o corretor não reescrever um "I" ou um "à" sozinho.
* **Enriquecimento AOSP é opcional** (`-SkipEnrichment`) e sempre ranqueado abaixo do corpus.
* **Cobertura de bigramas**: só palavras entre as 6 000 mais frequentes iniciam bigramas; uma
  palavra rara pode não ter previsão. Foi o compromisso para manter o asset em 0,3–0,4 MB.
* **Palavras pessoais não são candidatas** (não estão na trie): são aceitas e protegidas, mas o
  corretor não as sugere. Fica como evolução futura (índice separado, recarregado quando o
  dicionário pessoal muda).
* **Duas passadas de busca** em vez de uma com orçamento 2,0 sempre: a média caiu de ~1 600 µs
  para ~200–380 µs por consulta.
* **Sem código nativo, sem rede**: nenhuma dependência nova foi adicionada ao
  `app/build.gradle.kts`.

---

## 10. Testes (`app/src/test/java/com/expansor/keyboard/lang/`)

| Arquivo | O que cobre |
|---|---|
| `LexiconFixture.kt` | ~300 palavras + bigramas, construídas pelo mesmo `LexiconLoader` do app |
| `DictionaryLexiconTest.kt` (26) | busca, caixa, `voce→você`, `nao→não`, `qasa→casa`, `csa→casa` no top-3, ranking por frequência, dois erros em palavra longa, rejeição de dois erros em palavra curta, nunca devolver a entrada, limites de `max`, entrada vazia/longuíssima, bigramas |
| `LexiconLoaderTest.kt` (13) | TAB/espaço, comentários, lixo, dedupe, clamp de frequência, asset vazio/lixo binário → `LexiconFormatException`, bigramas inválidos |
| `LexiconProviderTest.kt` (7) | carregamento fora da thread chamadora (`StandardTestDispatcher`), `Ready`/`Failed`, idempotência, asset ausente/corrompido sem crash, dois idiomas, `reset` |
| `LanguageDetectorTest.kt` (7) | pontuação por palavra, janela deslizante, reset, par de idiomas invertido |
| `LexiconBenchmarkTest.kt` (1) | os números da seção 8 |
| `RealAssetSmokeTest.kt` (1) | correções e previsões contra os **assets commitados** |

Total: **55 testes**, todos verdes em `:app:testDebugUnitTest`.

---

## 12. Adendo (integração): correção de grafias sem acento e do BOM

Depois da integração, dois defeitos de dados apareceram na validação de ponta a ponta — os dois
foram corrigidos e estão cobertos por teste:

1. **A lista de frequência traz a grafia errada ao lado da certa** (`nao` e `não`). Como a
   política nunca corrige uma palavra que o léxico conhece, `nao` era aceita para sempre.
   `tools/fix-lexicon-folds.ps1` remove a grafia **sem acento** quando (a) existe uma grafia
   acentuada do mesmo radical pelo menos 10× mais frequente e (b) a palavra sem acento **não**
   está no dicionário AOSP daquele idioma. Resultado: 116 entradas removidas em pt-BR (`voce`,
   `nao`, `tambem`, `dificil`…), 0 em inglês; `e`/`é`, `esta`/`está`, `pode`/`pôde` ficam intactas.
2. **`build-lexicon.ps1` estava em UTF-8 sem BOM**; o Windows PowerShell 5.1 lê esse arquivo como
   ANSI, então as listas de letras válidas acentuadas (`é`, `à`, `ê`…) viravam mojibake e as
   palavras de uma letra eram descartadas. O arquivo foi salvo com BOM e `é` (8 594 955 de
   ocorrências) passou a existir no asset.

Contagens finais: **45 884 palavras em pt-BR** (46 000 antes da limpeza), **46 000 em inglês**,
21 301 bigramas pt-BR, 29 265 bigramas en. Testes que travam isso: `PolicyRealAssetTest` e
`RealAssetSmokeTest`.
