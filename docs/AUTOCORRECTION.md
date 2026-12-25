# Autocorreção e sugestões

Como o Expansor decide o que mostrar na faixa de sugestões, quando pode trocar uma palavra
sozinho e onde o corretor ortográfico do sistema entra — e onde ele nunca entra.

Código: `core/suggest/` (decisão), `core/lang/` (dados e índice), `core/typing/MotorDeDigitacao.kt`
(quem aplica a decisão no texto). Pesquisa que fundamenta: `docs/research/R3-autocorrect.md` e
`docs/research/D-CORRECT-notes.md`.

---

## 1. Três princípios que valem acima das regras

1. **Palavra conhecida nunca é corrigida.** O pior defeito de um teclado com autocorreção não é
   deixar um erro passar; é trocar uma palavra válida por outra. O motor verifica o léxico dos
   *dois* idiomas, o dicionário pessoal e a forma da palavra **antes** de considerar qualquer
   correção. Se houver dúvida, a palavra fica.
2. **Falhar fechado.** Campo sensível, léxico ainda carregando, token de comando, URL, e-mail,
   tudo em maiúsculas, CamelCase, palavra com dígito: em qualquer um desses casos o teclado não
   corrige e não sugere.
3. **Nada de rede, nada de histórico de frases.** O motor roda inteiro no aparelho, sobre assets
   locais. O app não tem permissão `INTERNET`; não existe telemetria nem registro do texto digitado.
   O único dado que o teclado aprende sozinho são **pares de palavras vizinhas** (`oi` → `bom`), com a
   contagem de cada par — ver §6.1. Não há frase, ordem além do par, data nem campo de origem.
4. **O corretor tem de estar sempre presente.** Uma faixa vazia é indistinguível de um teclado sem
   corretor. É por isso que a completude do prefixo (§4), a previsão de frases (§6.1) e o teste de
   saúde de `TesteDeSaudeDoCorretor` (§12) existem.

---

## 2. Níveis de autocorreção

`Configuracoes.nivelDeAutocorrecao` tem três valores (`core/model/Configuracoes.kt`), expostos em
**Configurações → Autocorreção**:

| Nível | O que faz |
|---|---|
| `DESLIGADA` (Desligada) | nunca substitui; a faixa continua sugerindo |
| `MODERADA` (Moderada) — padrão | corrige acento e erro de uma edição em palavra desconhecida |
| `AGRESSIVA` (Agressiva) | também corrige erro de duas edições e abreviações frequentes (`vc` → `você`) |

Além do nível, a correção exige `Configuracoes.autocorrecaoAtiva = true`; desligar essa opção é o
interruptor geral (o nível continua guardado).

---

## 3. Tabela de decisão (`MotorDeAutocorrecaoPorPolitica`)

O motor é consultado **uma vez por palavra**, no momento em que a palavra é confirmada (espaço,
pontuação, enter ou toque em outra tecla) — nunca a cada tecla. Portões, na ordem, todos
eliminatórios:

| # | Portão | Efeito |
|---|---|---|
| 1 | nível `DESLIGADA` | nada |
| 2 | forma protegida: TUDO MAIÚSCULO, `iPhone`, dígitos, `/ . @ :` | nada |
| 3 | o texto antes do cursor está dentro de URL ou e-mail | nada |
| 4 | token de comando (prefixo configurado) | nada |
| 5 | CamelCase | nada |
| 6 | dicionário pessoal | nada |
| 7 | léxico do idioma ainda não carregado | nada |
| 8 | **regra de contexto** (§3.1) — a única que pode mexer numa palavra que o léxico conhece | troca, se a evidência for decisiva |
| 9 | palavra com menos de 2 caracteres | nada (`a`, `é`, `e` ficam) |
| 10 | **palavra conhecida por qualquer dos dois idiomas** | nada |

Depois disso, o motor trata a palavra como desconhecida:

| Situação | `MODERADA` | `AGRESSIVA` |
|---|---|---|
| Só o acento difere de palavra conhecida (`nao` → `não`) | corrige | corrige |
| Candidato a 1 edição, frequência ≥ 100 (`qasa` → `casa`) | corrige | corrige |
| Candidato a 2 edições, frequência ≥ 20 (`cxa` → `casa`) | não | corrige se a margem passar |
| Abreviação: a palavra é subsequência do candidato (`hj` → `hoje`) | corrige se a margem ≥ 20× | idem |

Margens: `margemDistante = 20` (o candidato distante precisa ser 20× mais frequente que o segundo
colocado da mesma classe), `margemDeToque = 4` (quando a diferença é uma tecla vizinha no QWERTY,
4× basta). A dominância de 20× é reservada aos casos distantes de propósito: aplicá-la a erros de
uma edição impediria correções triviais (`csa` → `casa` tem `caso` como concorrente).

**Desfazer:** toda correção automática guarda a palavra original (`RegistroDeCorrecao`). A ação
explícita **Desfazer** (a pastilha da faixa e a tecla `UNDO_CORRECTION`) restaura o que foi digitado,
inclusive o espaço final e a pontuação que veio depois (`não, ` → `nao, `). O `⌫` **não** desfaz
correção: ele apaga como sempre (BUG-063 — corrigir não é provisório). A faixa mostra a ação de
desfazer enquanto ela existe.

---

## 3.1. A regra de contexto (`CorretorDeAmbiguidade`)

Existe uma classe de erro que nenhum dicionário resolve: `e`/`é`, `esta`/`está`, `tem`/`têm`,
`pais`/`país`, `mas`/`más` são **todas palavras corretas**. Perguntar ao léxico "isto é uma
palavra?" não responde nada. A única evidência que sobra é a palavra anterior:

```
ele e muito bom     -> "ele" é seguido de "é" ~11× mais vezes que de "e" -> faixa oferece "é"
ele esta cansado    -> "ele" é seguido de "está" 107× mais vezes        -> corrige
eu e ela            -> o corpus prefere "e" depois de "eu"              -> nada
com esta casa       -> o corpus prefere "esta" depois de "com"          -> nada
o pais              -> "o país" é 48× mais comum que "o pais"           -> corrige
meus pais           -> "meus pais" é 790× mais comum                   -> nada
```

São duas evidências, nesta ordem:

1. **a palavra anterior** (`contagensDepoisDe`): a contagem `palavra anterior -> variante` medida em
   corpus pt-BR. Decide `ele esta` → `ele está`, `eles tem` → `eles têm`, `o pais` → `o país`;
2. **a frequência da própria grafia**, só para as formas que a curadoria **não** declarou palavras
   legítimas: `familia`, `policia`, `voçê` não são português, estão no dicionário apenas porque
   metade do corpus foi digitada sem acento. Aí a razão de 15× contra `família`, `polícia`,
   `você` basta, mesmo sem contexto.

O rigor cresce com o quanto a grafia digitada parece legítima — e é isso que separa os casos
perigosos dos triviais:

| Situação | Razão exigida (`MODERADA`) |
|---|---|
| A curadoria declarou a grafia legítima (`esta`, `e`, `pais`, `séria`) | 10 × 2 = **20×** |
| A curadoria não declarou, ou seja, é provável erro (`têm`, `nâo`, `familia`) | **10×** |
| Sem contexto nenhum, pela frequência (só forma não declarada legítima) | **15×** |

Quatro freios, todos aprendidos com a auditoria do asset publicado:

* **nunca se tira acento de palavra legítima.** O corpus escreve `está a` muito mais que `está à`
  e `por que` muito mais que `por quê` porque as pessoas digitam sem acento; esses números
  descrevem o hábito, não a língua. Sem esse freio, `vou à praia` viraria `vou a praia` — o pior
  defeito possível;
* **o contexto precisa dizer algo que a frequência já não diga.** `lã` é 300× mais rara que `lá`
  no corpus inteiro e em todo contexto, então a palavra anterior não prova nada; só um contexto
  3× mais desigual que a média vale como evidência (`fatorInformativo`, e os casos que sobravam —
  `lã`, `hã`, `vira`, `vos` — estão fora do modelo pela curadoria);
* **um plural não decide sozinho** (`melhorContagem × 2 > total`), para famílias de três ou quatro
  membros;
* **contagem mínima de 8** ocorrências da palavra anterior no corpus (`evidenciaMinima`).

A faixa de sugestões usa a mesma regra com um limiar 2,5× mais folgado (`razaoDaSugestao = 0,4`):
ali errar custa um olhar, não uma edição silenciosa. É por isso que digitar `ele e` mostra o chip
`é` mesmo quando a correção automática não acontece — 11× é suficiente para sugerir e insuficiente
para reescrever, porque 1 em cada 9 `ele e` do corpus é a conjunção ("ele e ela").

**Dados:** `app/src/main/assets/lexicon/pt_br_context.txt` (647 KB, 370 famílias, 42 214 linhas,
26 321 contextos), gerado por `tools/build-context.ps1` a partir de:

* `app/src/main/assets/lexicon/pt_br.txt` — as famílias são as classes de palavras que ficam
  idênticas quando o acento é removido;
* `tools/context-families.txt` — a curadoria: `KEEP` marca a grafia legítima (só pode ser trocada
  com contexto) e `DROP` descarta entrada sem valor (símbolo solto, grafia de Portugal);
* corpus OPUS OpenSubtitles v2018 pt (CC BY-SA, ver `THIRD_PARTY_LICENSES.md` §1.3.1), baixado para
  `tools/data-src` (git-ignored). Regerar: `.\tools\build-context.ps1`.

**Desligar:** Configurações → Autocorreção → *Correção pelo contexto*. Desligada, o teclado
continua corrigindo erro de digitação; só não questiona mais uma palavra escrita corretamente.

---

## 4. Faixa de sugestões (`ProvedorDeSugestoesDoMotor`)

Ordem das pastilhas, do mais para o menos provável, com a palavra sob o cursor:

1. a própria palavra, quando o léxico/dicionário pessoal a conhece;
2. a palavra digitada como chip de recusa, quando há algo a corrigir (nunca quando as letras são o
   começo de uma palavra maior: ali não há correção pendente, há uma palavra inacabada);
3. a outra grafia de uma palavra ambígua (`ele e` → `é`);
4. **completudes** — a palavra que começa com o que está sendo digitado (`descul` → `desculpa`,
   `ningu` → `ninguém`, `realme` → `realmente`);
5. **continuação de frase** — a próxima palavra provável (`oi b` → `bom`), do modelo pessoal do
   usuário primeiro e do corpus depois;
6. correções ortográficas por distância de edição;
7. candidatas do segundo idioma, sempre por último.

* Com a palavra sob o cursor: até `pedido.limite` chips (teto de 6), ordenados por distância
  ortográfica — com acentos dobrados, `nao` e `não` empatam em zero — e depois por frequência.
* Se o melhor candidato difere do que foi digitado, **o texto digitado vira o primeiro chip**.
  Recusar a correção custa um toque; nunca é preciso reescrever a palavra.
* Palavra já conhecida aparece primeiro e não se repete entre os candidatos.
* **Completude de prefixo** (`Lexico.completar`): a busca por distância de edição não a resolve — as
  letras que faltam de uma palavra inacabada custam 1,0 cada como inserção, ficam fora do orçamento e
  a faixa ficava **vazia no meio de `desculpa`, `ninguém`, `realmente`**. A completude desce a trie
  pelo prefixo e lista os terminais dali para baixo, por frequência. Mede 1,4 µs por consulta
  (pior caso 18 µs) contra 170 µs da busca por edição.
* **Capitalização espelhada**: `Qasa` → `Casa`; `cas` → `cas`/`caso`/`casa` conforme a caixa
  digitada. Tudo em maiúsculas é protegido da *correção*, mas ainda recebe *completação* — quem
  digita em caixa alta continua querendo sugestões.
* Sem palavra sob o cursor e com previsão de próxima palavra ligada: o que o **usuário** escreve
  depois daquela palavra (§6.1), completado pelos bigramas do corpus (`que` → `você`, `o`, `a`…). Sem
  nada conhecido, a faixa fica vazia — nunca há sugestão aleatória. Depois de fim de frase, a
  previsão vem capitalizada.
* Comandos: enquanto você digita um token (`/bom…`) a faixa **não** lista comandos por prefixo —
  ela fica vazia e só o comando completo ganha o chip de expansão. (Uma versão anterior deste
  documento prometia a lista por prefixo; ela nunca existiu no código. Ver `AUDIT_REPORT.md`.)
  Se você tocar num chip de comando favorito com um token em digitação, o chip **substitui** o
  token; antes ele era concatenado e o campo recebia `/boBom dia!`.
* A expansão funciona com o gatilho em qualquer caixa: `/BomDia` expande igual a `/bomdia`
  (`MotorDeDigitacao.expandirComandoNoCursor`). A escolha "Automática" em Configurações prevalece sobre o
  "confirmar antes de expandir" do comando, porque naquele modo não há segundo toque para
  confirmar — e o token, uma vez commitado com o terminador, não pode mais ser expandido.

### 4.1 Corrigir uma palavra que já está escrita

O corretor não é só do que está sendo digitado. Quando o cursor **fecha** uma palavra confirmada —
`qasa|`, com ou sem palavra em composição — a faixa oferece correções para *ela*
(`TipoDeSugestao.PALAVRA_ANTERIOR`) e um toque troca o texto no lugar. É o que faz voltar a uma
palavra digitada minutos antes e consertá-la sem apagar e reescrever.

Regras dessa via, todas verificadas no código:

| Situação | O que acontece |
|---|---|
| cursor no fim de palavra confirmada, palavra **desconhecida** | chips de correção daquela palavra |
| palavra **conhecida** (léxico, dicionário pessoal, acento certo) | nada a corrigir: a faixa volta para a previsão |
| cursor depois de separador (`casa \|`) | previsão da próxima palavra, como sempre |
| cursor **no meio** da palavra (`ca\|sa`) | nada: o "antes do cursor" é um fragmento, e trocá-lo produziria `cacasa` |
| palavra protegida (CAIXA ALTA, `iPhone`, dígitos, URL, `/comando`) | nada |
| campo de senha, numérico, e-mail ou URI | nada |

Detalhes que não são óbvios:

* **Nunca sozinho.** Essa via só troca texto por toque — a autocorreção continua acontecendo
  apenas no momento de confirmar a palavra que está sendo digitada.
* **A releitura manda.** A palavra é recalculada do editor no instante do toque, e a troca só
  acontece se ela ainda for aquela para a qual as chips foram calculadas
  (`MotorDeDigitacao.substituirPalavraFechadaPeloCursor`). Uma pastilha que ficou um quadro na tela
  depois que o cursor andou não troca a palavra errada.
* **Desfazível**: a troca entra no mesmo `RegistroDeCorrecao` da autocorreção, então a ação
  **Desfazer** devolve a palavra original (o `⌫` apaga um caractere, não desfaz — BUG-063).
* **Sem o segundo idioma**: em texto já escrito, candidatas do outro léxico ficam de fora (trocar
  `pai` por `pay` é a correção que ninguém pediu), e a própria palavra nunca aparece como chip.
* **Sem cache compartilhado** com a digitação: a mesma string é outra pergunta, e uma resposta em
  cache com as chips de "palavra sendo digitada" pintaria a faixa errada.

---

## 5. Sugestões bilíngues

`Configuracoes.sugestoesBilingues` (padrão ligado) só mistura idiomas quando **todas** as condições
valem: o idioma principal não preencheu a faixa; a palavra não é conhecida pelo principal nem
pelo dicionário pessoal; e o portão de idioma (`PortaoDeIdioma`) aprova a palavra para o outro
idioma.

O portão padrão é conservador: aprova se a palavra existe literalmente no outro léxico ou se há
**evidência positiva** de marcadores daquele idioma (pt: `ã õ ç`, `nh`, `lh`, `ão`, `ções`; en:
`th`, `wh`, `gh`, `ck`, `sh`, `tion`, `ing`, `kn`, `wr`, `w`, `k`, `y`) em quantidade maior que a
do principal. Sem evidência, não mistura. Candidato estrangeiro nunca aparece se o principal
conhece a palavra (`casa` ↛ `cash`), e chips estrangeiros vêm sempre depois dos nacionais.

---

## 6. Aprendizado: o que o teclado lembra do dono

* O Expansor **não** guarda histórico de digitação. O único dado que sobrevive à sessão é o
  conjunto de palavras do dicionário pessoal (`filesDir/personal_dictionary.json`), que o usuário
  pode ver, editar e apagar em **Configurações → Dicionário pessoal**.
* **Como uma palavra é aprendida:** recusando uma correção — o usuário toca no chip com o que ele
  mesmo digitou. É o sinal mais claro de que a palavra é dele. Aprendem-se apenas palavras com
  pelo menos 3 caracteres, formadas por letras/apóstrofo/hífen, e nunca em campo sensível.
* **Quando não se aprende:** `Configuracoes.aprendizadoDePalavras = false`, campo de senha/`semSugestoes`,
  campo com `IME_FLAG_NO_PERSONALIZED_LEARNING` (incógnito do app), campo numérico.
* Palavras do dicionário pessoal nunca são corrigidas e sempre contam como conhecidas nos dois
  idiomas.

---

### 6.1 Frases pessoais — prever a próxima palavra de uma frase sua

É a diferença entre o corretor de um dicionário e o de um teclado que acompanha o dono — o que o
Gboard chama de histórico pessoal. O corpus sabe que depois de `oi` costuma vir `para`; só o
aprendizado pessoal sabe que **esta** pessoa escreve `bom`.

**Como aprende.** Toda palavra confirmada (espaço, pontuação, enter ou toque numa previsão) entra no
modelo com a palavra que veio antes dela: `oi` → `bom` soma 1. Aceitar uma previsão ensina o par como
qualquer outra confirmação — é o sinal mais forte que existe.

**O que é guardado, exatamente.** Pares de palavras vizinhas e a contagem de cada par, em
`filesDir/frases_pessoais.tsv` (`oi<TAB>bom<TAB>7`). Nada mais: não há frase, ordem além do par, data,
hora nem de que campo o texto veio. Um par é a menor unidade capaz de prever, e é o que permite
apagá-lo por inteiro.

**Onde não aprende.** Campo de senha ou marcado como "sem sugestões", campo com
`IME_FLAG_NO_PERSONALIZED_LEARNING` (incógnito do app), campo numérico, e com
`Configuracoes.aprenderFrasesPessoais = false` — a mesma opção que desliga o aprendizado desliga o
uso do que já foi aprendido. A política mora no perfil do campo, não na UI.

**Tetos.** 4000 pares no total, 8 seguidores por palavra anterior, contagem máxima 60. Cheio, o modelo
**decai**: todas as contagens caem pela metade e o que chega a zero sai (aprendizado recente vale mais
que o antigo) e, se ainda não couber, os pares menos frequentes são descartados. A previsão lê apenas
o balde da palavra anterior, então continua custando o mesmo por mais que o usuário escreva.

**Como aparece.** Duas formas: como continuação de frase (`oi b` → `bom`) e como previsão da próxima
palavra (`oi ` → `bom`), em ambos os casos antes do corpus.

**Como apagar.** Configurações → Dicionário pessoal → *Frases aprendidas* → **Esquecer**. Gravação
atrasada (no máximo uma vez a cada 4 s, e ao sair do campo): escrever no disco a cada palavra seria
E/S no caminho da digitação.


---

## 7. Corretor ortográfico do sistema (opcional)

`ProvedorDeCorretorDoSistema` consulta `TextServicesManager.newSpellCheckerSession` — a única
superfície pública do Android que devolve palavras, e a única "integração com o Google" que
existe de fato (ver `docs/RESEARCH.md` §3).

O que ele **é**: o corretor que o aparelho tem selecionado, consultado de forma assíncrona para
acrescentar candidatos quando o léxico local não tem nada bom.

O que ele **não é**: não é o motor do Gboard, não conhece o histórico do usuário, não prevê a
próxima palavra, não tem latência de digitação. Por isso:

* nunca bloqueia: a faixa aparece sem ele e ele só acrescenta se chegar a tempo;
* **timeout rígido de 250 ms**; estourou, a consulta é cancelada e devolve lista vazia;
* **cancelamento por geração**: consulta nova invalida a anterior e resposta atrasada é
  descartada (a faixa nunca pisca com resultado velho);
* exatamente um callback por consulta, mesmo em erro, serviço ausente ou exceção;
* nunca em campo sensível e nunca com `Configuracoes.corretorDoSistema = false`;
* se o aparelho não tiver nenhum corretor instalado, degrada em silêncio.

Só entra em palavras com 4 caracteres ou mais (`MINIMO_DE_LETRAS_PARA_O_CORRETOR_DO_SISTEMA`).

---

## 8. Campos em que nada acontece

| Situação | Sugestões | Autocorreção | Aprendizado | Suplemento do sistema |
|---|---|---|---|---|
| Campo de senha (`TYPE_TEXT_VARIATION_PASSWORD`, `WEB_PASSWORD`, `VISIBLE_PASSWORD`, `NUMERIC_PASSWORD`) | não | não | não | não |
| `IME_FLAG_NO_PERSONALIZED_LEARNING` (incógnito do app) | sim | sim | **não** | não |
| `TYPE_TEXT_FLAG_NO_SUGGESTIONS` | não | não | não | não |
| Campo numérico / telefone | não | não | não | não |
| Campo de e-mail / URI | não | não | não | não |
| Campo de busca, multiline, texto livre | sim | sim | sim | sim |

O mapeamento está em `core/input/PerfilDoEditor.kt` → `core/input/PerfilDoCampo.kt`, e é recalculado
em `onStartInput` **e** em `onCreateInputView` (a ordem dos dois callbacks não é garantida pelo
framework).

---

## 9. Orçamento de tempo

Alvo: **menos de 5 ms por consulta** na thread do IME. Como isso é perseguido:

* `CacheDeSugestoes` evita refazer a mesma consulta (comparação campo a campo, sem alocar chave); a
  chave inclui a palavra anterior, porque a continuação de frase depende dela;
* o léxico é consultado uma vez por idioma por consulta, pedindo no máximo 12 candidatos;
* distância de edição limitada a 2, com saída antecipada por linha;
* `Lexico.completar` desce a trie pelo prefixo (nenhuma edição) e para em 6 000 nós visitados;
  medido em **1,4 µs por consulta** (pior caso 18 µs), contra 170 µs da busca por edição;
* o merge bilíngue só roda quando o idioma principal ficou abaixo do pedido;
* `TabelaDeAcentos` (≈45 entradas) só é consultado depois de a palavra falhar no léxico, e sempre
  confirmado por `contains`;
* nada de IO: o léxico e o modelo de frases são carregados fora da thread principal e o motor só lê
  memória (o modelo de frases grava em disco com atraso, nunca por palavra).

**Faixa vazia é medida, não suposta:** `TesteDeSaudeDoCorretor` percorre 1500 palavras reais e exige
uma chip em **todo** prefixo a partir da terceira letra (§12).

Números medidos nesta máquina e no emulador estão em [`PERFORMANCE.md`](PERFORMANCE.md).

---

## 10. Onde ajustar

| Quero | Onde |
|---|---|
| mudar o nível | Configurações → Autocorreção (ou `Configuracoes.nivelDeAutocorrecao`) |
| desligar tudo | Configurações → Autocorreção (interruptor geral) |
| desligar só a previsão de próxima palavra | Configurações → Previsão de próxima palavra |
| desligar só o corretor do sistema | Configurações → Corretor ortográfico do sistema |
| desligar só o aprendizado de palavras | Configurações → Aprender palavras novas |
| desligar só o aprendizado de frases | Configurações → *Frases que eu uso* |
| apagar o que o teclado aprendeu de frases | Configurações → Dicionário pessoal → *Frases aprendidas* → Esquecer |
| ensinar uma palavra à mão | Configurações → Dicionário pessoal |
| mudar margens/frequências | `MotorDeAutocorrecaoPorPolitica` (constantes no companion) |
| mudar quantidade de chips | `ProvedorDeSugestoesDoMotor` / `Configuracoes` (`limite` no pedido) |
| mudar quantas completudes/continuações cabem | `LIMITE_DE_COMPLETACOES`, `MAXIMO_DE_CONTINUACOES` |
| mudar os tetos do modelo de frases | `ModeloDeFrasesPessoais` (companion) |
| desligar só a correção pelo contexto | Configurações → Autocorreção → *Correção pelo contexto* |
| ensinar/desensinar uma forma ambígua (`esta` vale como palavra?) | `tools/context-families.txt` (`KEEP`/`DROP`) + regerar o asset |
| mudar o rigor da regra de contexto | `CorretorDeAmbiguidade` (razões, `fatorInformativo`, `evidenciaMinima`) |
| medir o que a regra reescreveria | `TesteDeContextoComAssetsReais` (roda sobre o asset publicado) |
| **saber se o corretor ainda funciona** | `TesteDeSaudeDoCorretor` (§12) |

---

## 11. Limites conhecidos (honestos)

* O léxico é de 46 mil palavras por idioma: nomes próprios incomuns, gírias e vocabulário
  técnico não estão lá — nesses casos o teclado sugere, mas não corrige.
* Não há modelo de linguagem neural: a previsão de próxima palavra vem de bigramas contados em
  corpus público, mais os pares que o usuário escreveu. É boa para frases comuns e para as frases
  **dele**, e limitada fora delas (não há trigrama: `bom` é previsto depois de `oi`, não depois de
  `oi muito`).
* **A regra de contexto olha só a palavra anterior**, nunca a seguinte: no momento em que a
  palavra é confirmada, a próxima ainda não existe. É por isso que `ele e` oferece `é` mas não
  troca sozinho — 1 em cada 9 `ele e` do corpus é a conjunção ("ele e ela"), e sugerir custa um
  olhar enquanto trocar custa uma frase errada.
* O corpus que alimenta o contexto é de legendas: mistura pt-BR e pt-PT e traz muito texto
  digitado sem acento. As duas coisas estão tratadas (grafias de Portugal fora das famílias, e a
  regra de nunca tirar acento), mas explicam por que a estatística sozinha não basta.
* O corretor do sistema varia por aparelho e pode simplesmente não existir; o produto funciona
  sem ele.
* A política foi calibrada para pt-BR + inglês. Um terceiro idioma exigiria assets e ajuste de
  portão — a arquitetura suporta, o produto hoje não traz os dados.

---

## 12. Como saber que o corretor ainda funciona (obrigatório)

O corretor é a parte do teclado que quebra em silêncio: nada falha, ele apenas deixa de sugerir — e
isso é indistinguível de "não tem corretor". Por isso existe um teste que não descreve regra nenhuma
e só responde à pergunta do dono: **o corretor está funcionando?**

```bash
./gradlew.bat testDebugUnitTest --tests "*TesteDeSaudeDoCorretor*"   # Windows
./gradlew testDebugUnitTest --tests "*TesteDeSaudeDoCorretor*"       # Linux/macOS
```

`app/src/test/java/com/expansor/keyboard/suggest/TesteDeSaudeDoCorretor.kt` roda contra os assets
que vão dentro do APK (não contra fixtures) e cobra:

| Promessa | Teste |
|---|---|
| nenhuma palavra do léxico é autocorrigida (0 de 4000, nos dois idiomas) | `nenhuma palavra do lexico e autocorrigida` |
| digitar uma palavra real nunca deixa a faixa vazia (a partir da 3ª letra) | `digitar uma palavra do lexico sempre mostra alguma chip` |
| erro de uma letra é corrigido ou oferecido em ≥ 90 % dos casos | `um erro de uma letra numa palavra comum e corrigido ou oferecido` |
| a previsão acerta o seguidor mais provável de cada palavra do corpus | `a previsao acerta o seguidor mais provavel de cada palavra do corpus` |

O complemento do lado da digitação fica em `TesteDoMotorDeDigitacao`: a palavra em composição tem de
**continuar chegando à faixa** depois de um informe de seleção atrasado do editor (BUG-008) — o outro
jeito de o corretor "desligar sozinho".

A regra vale para toda tarefa que toque `core/suggest`, `core/lang`, `MotorDeDigitacao` ou
`SessaoDeEntradaAndroid`: está em `AGENTS.md` §7 e §11.
