# R1 — Reconhecimento de código aberto: teclados Android e expansores de texto

**Pergunta de decisão:** reutilizar uma base de teclado aberta (HeliBoard, FlorisBoard, AnySoftKeyboard, outra) é tecnicamente superior a escrever o IME do zero, **dado este ambiente** (JDK 17, SDK platform 35 apenas, build-tools 34/35, Gradle 8.11.1, **sem NDK e sem permissão de instalá-lo**, sem Android Studio)?

**Critério decisivo:** qualidade da autocorreção.

**Data:** 2026. **Método:** leitura direta do código-fonte dos três candidatos principais (clones rasos em `C:\Users\Micro\AppData\Local\Temp\r1oss\{heliboard,florisboard,ask}`), verificação do ambiente local, e documentação/fontes públicas citadas.

---

## 0. Veredito antecipado

**Reutilizar as bases existentes NÃO é tecnicamente superior neste ambiente — é inviável, e no caso mais promissor (HeliBoard) a inviabilidade é exatamente no componente que importa.**

Evidência central, em uma frase: **100% da qualidade de autocorreção do HeliBoard mora em 32.973 linhas de C++ compiladas por `ndkBuild`, e o ambiente não tem NDK nem pode ter.**

Mas há uma assimetria decisiva que orienta a recomendação: **o *algoritmo* e o *formato de dados* são livres e portáveis; apenas o *binário* não é.** Portanto a recomendação é **escrever o IME do zero, portando o algoritmo do AOSP LatinIME para Kotlin e reaproveitando os dados de dicionário** — não copiando a árvore de código do HeliBoard.

---

## 1. Ambiente verificado (fatos, não suposições)

Inspeção direta da máquina:

| Item | Valor verificado | Fonte |
|---|---|---|
| `ANDROID_HOME` | `C:\Users\Micro\Android\sdk` | inspeção local |
| Plataformas instaladas | **apenas `android-35`** | `ls $ANDROID_HOME/platforms` |
| Build-tools | `34.0.0`, `35.0.0` | `ls $ANDROID_HOME/build-tools` |
| Diretório `ndk/` | **não existe** | `ls $ANDROID_HOME/ndk` |
| Diretório `cmake/` | **não existe** | `ls $ANDROID_HOME/cmake` |
| Gradle já baixado | **apenas `gradle-8.11.1-bin`** | `ls ~/.gradle/wrapper/dists` |
| JDK | OpenJDK 17.0.21.1 (Temurin) | `java -version` |

Consequências duras:

1. **`compileSdk 35` é o teto.** Qualquer projeto que exija `platforms;android-36/37` precisaria baixar uma plataforma nova do SDK — e, mais grave, qualquer projeto com `externalNativeBuild` precisaria de **NDK (~3 GB)**, o que está proibido.
2. **O Gradle instalado** (`8.11.1`) é irrelevante por si só: o Gradle Wrapper baixa a versão que o projeto pedir. O problema não é a versão do Gradle — é o **NDK**, que não é baixável por wrapper e não existe na máquina.
3. `AGP 8.x` + `compileSdk 35` + `Gradle 8.11.1` é uma combinação **suportada e estável** — ou seja, **um projeto novo do zero compila neste ambiente sem nenhum obstáculo.** É o caminho livre.

---

## 2. HeliBoard

Repositório: <https://github.com/HeliBorg/HeliBoard> — fork do OpenBoard, que é fork do AOSP LatinIME.

### 2.1 Bloqueador fatal: NDK obrigatório

`app/build.gradle.kts` (<https://github.com/HeliBorg/HeliBoard/blob/main/app/build.gradle.kts>), trecho literal:

```kotlin
    externalNativeBuild {
        ndkBuild {
            path = File("src/main/jni/Android.mk")
        }
    }
    ndkVersion = "28.0.13004108"
```

E também:

```kotlin
    compileSdk = 37
    minSdk = 21
    targetSdk = 37
```

E no `build.gradle.kts` raiz: `classpath("com.android.tools.build:gradle:9.1.1")`; wrapper em `gradle-9.7.1-bin.zip`.

**Portanto, para compilar o HeliBoard como ele é hoje seriam necessários: NDK 28 (~3 GB, proibido), SDK platform 37 (não instalado), AGP 9.1.1 e Gradle 9.7.1.** Três downloads grandes + um proibido.

### 2.2 O que exatamente depende do NDK

Todo o motor de sugestão. Arquivos que fazem `System.loadLibrary`/declaram `native`:

| Arquivo (caminho absoluto no clone) | Papel |
|---|---|
| `app/src/main/java/helium314/keyboard/latin/utils/JniUtils.java` | carrega `libjni_latinime` |
| `app/src/main/java/com/android/inputmethod/latin/BinaryDictionary.java` (673 linhas) | dicionário binário via JNI |
| `app/src/main/java/com/android/inputmethod/latin/DicTraverseSession.java` | sessão de travessia do trie via JNI |
| `app/src/main/java/com/android/inputmethod/keyboard/ProximityInfo.java` (399 linhas) | geometria/proximidade via JNI |
| `app/src/main/java/com/android/inputmethod/latin/utils/BinaryDictionaryUtils.java` | empacotamento/validação de `.dict` |
| `app/src/main/java/com/android/inputmethod/latin/utils/WordInputEventForPersonalization.java` | eventos de toque p/ personalização |

Volume de código nativo — medido no clone:

```
app/src/main/jni : 252 arquivos .c/.cpp/.h  =  32.973 linhas
app/src/main/java: 342 arquivos .kt/.java   =  67.657 linhas
```

O `Android.mk` (<https://github.com/HeliBorg/HeliBoard/blob/main/app/src/main/jni/Android.mk>) monta `libjni_latinime_common_static` → `libjni_latinime.so`, com `APP_STL := c++_static` e `APP_ABI := all` (4 ABIs).

### 2.3 O HeliBoard degrada com elegância sem o `.so`?

**Não de forma útil.** `JniUtils.loadNativeLibrary()` captura `UnsatisfiedLinkError` apenas para o **motor de glide typing** (que vem de biblioteca de terceiros). Já os métodos `native` de `BinaryDictionary`/`DicTraverseSession`/`ProximityInfo` não têm fallback: quando chamados sem a biblioteca, lançam `UnsatisfiedLinkError`.

Consequência prática: **um HeliBoard compilado sem NDK (removendo `externalNativeBuild`) gera um APK que abre, mas não tem dicionário, não tem sugestões e não tem autocorreção.** O próprio `Suggest.shouldBeAutoCorrected` retorna `false` incondicionalmente quando `!mDictionaryFacilitator.hasAtLeastOneInitializedMainDictionary()`. Ou seja: o build passaria, o produto não existiria.

Isso é o ponto mais importante de todo este relatório: **o NDK não bloqueia a *compilação* do HeliBoard; bloqueia a *única coisa que nos faria escolhê-lo*.**

### 2.4 Arquitetura (o que se aproveita como conhecimento)

Estrutura relevante sob `app/src/main/java/helium314/keyboard/latin/`:

```
suggestions/    2.627 linhas  — Suggest.kt, SuggestedWords, SuggestedWordInfo, SuggestionResults
makedict/       3.659 linhas  — codec do dicionário binário (Java PURO)
dictionary/     2.507 linhas  — DictionaryCollection, ReadOnly/User/Apps dictionaries, histórico, contatos
inputlogic/     3.017 linhas  — máquina de estados de entrada, composing word, seleção
spellcheck/     1.001 linhas  — implementação de SpellCheckerService do sistema
WordComposer.java   520 linhas
NgramContext.java   275 linhas
ProximityInfo.java  399 linhas
DictionaryFacilitatorImpl.kt 880 linhas
```

O `makedict/` é o achado mais valioso: **é código Java puro** (o `BinaryDictDecoderUtils.java` importa apenas `java.io.*` e `java.util.*`), capaz de decodificar os arquivos `.dict` sem nenhum código nativo. Detalhado na seção 8.

### 2.5 Pipeline de sugestão/autocorreção (resumo fiel ao código)

1. **`WordComposer`** acumula o estado da palavra em composição: lista de code points, coordenadas de toque de cada tecla (`x`, `y` por caractere), flags de maiúsculas, dígitos, pontuação.
2. **`NgramContext`** carrega as até **3 palavras anteriores** (`MAX_PREV_WORD_COUNT_FOR_N_GRAM = 3`, logo suporta até 4-grama) + flag de início de frase.
3. **`DictionaryFacilitator`** agrega dicionários: principal (`.dict` binário), de usuário (aprendidas), de contatos, de apps, histórico.
4. **`DicTraverseSession`** (nativo) faz **busca em feixe (beam search) sobre o trie binário**, guiada pelo estado de proximidade, acumulando custo por nó.
5. **`Suggest.getSuggestedWords`** consolida resultados, aplica capitalização, emoji, pontuação, e monta a lista final.
6. **`Suggest.shouldBeAutoCorrected`** decide se troca a palavra digitada pela primeira sugestão.
7. **No commit da palavra** (espaço/pontuação), a decisão de autocorreção é aplicada; se recusada, o `LastComposedWord` permite desfazer.

### 2.6 `shouldBeAutoCorrected` — as heurísticas, em detalhe (arquivo `suggestions/Suggest.kt`, linhas 183-290)

Este é o "cérebro" da política e é **Kotlin, legível, sem nada nativo**. Vale reproduzir a lógica porque ela é diretamente reimplementável:

**Portões que desligam a autocorreção incondicionalmente:**
- `!isCorrectionEnabled` (configuração do usuário);
- `!wordComposer.isComposingWord` (é predição, não digitação);
- `suggestionResults.isEmpty()`;
- `wordComposer.hasDigits()` — se tem dígito, o usuário digitou com cuidado;
- `wordComposer.isMostlyCaps && !isAllUpperCase` — maiúsculas mistas são intencionais;
- `wordComposer.isResumed` — retomar sugestões é inesperado;
- **`!mDictionaryFacilitator.hasAtLeastOneInitializedMainDictionary()`** — sem dicionário principal, nunca autocorrige (evita corrigir nomes de contato).

**Portão de "a palavra digitada tem direito a ser corrigida"** (`allowsToBeAutoCorrected`):
- a primeira sugestão é *whitelist*, **ou**
- a palavra tem > 1 caractere **e** não está no dicionário (`typedWordInfo?.sourceDict == null`) **e** se contém `@` a sugestão também contém `@` **e** se contém `.` a sugestão também contém `.` (isto é: **não corrigir e-mails, URLs, nomes de arquivo**);
- caso contrário, permite se `firstSuggestion.score > scoreLimit` (limiar configurável), ou se a palavra digitada não existe no contexto de n-grama atual, ou se a sugestão bate a digitada por **> 20 pontos**.

**Portão de confiança** — `AutoCorrectionUtils.suggestionExceedsThreshold(firstSuggestion, consideredWord, mAutoCorrectionThreshold)`.

**Desempate contra a palavra digitada**, quando a digitada **é** válida:
```
bonus = (é whitelist ? 20 : 0)
      + (é ASCII minúsculo ? 5 : 0)
      + (score da sugestão > score da digitada ? 5 : 0)
autocorrige se  scoreVazio(sugestão) + bonus >= scoreVazio(digitada) + 20
```
Ou seja: **a palavra digitada válida tem vantagem de 20 pontos.** É a heurística "keep-typed-word" — só se corrige o que o usuário quis escrever quando a evidência contrária é forte.

Detalhe de projeto alemão: o limiar `mScoreLimitForAutocorrect` é configurável (agressivo / moderado / conservador), o que é exatamente o tipo de botão que precisaremos no Expansor.

### 2.7 Números de scoring (constantes nativas, `suggest/policyimpl/typing/scoring_params.cpp`)

Estas constantes são o coração da "distância ponderada". São públicas e legíveis:

| Constante | Valor | Significado |
|---|---|---|
| `DISTANCE_WEIGHT_LENGTH` | `0.1524` | peso da distância espacial normalizada |
| `DISTANCE_WEIGHT_LANGUAGE` | `1.1214` | peso da improbabilidade do modelo de língua (frequência + bigrama) |
| `PROXIMITY_COST` | `0.0694` | custo de acertar uma tecla vizinha |
| `FIRST_CHAR_PROXIMITY_COST` | `0.072` | idem, na 1ª letra |
| `FIRST_PROXIMITY_COST` | `0.07788` | 1ª correção de proximidade da palavra |
| `SUBSTITUTION_COST` | `0.3806` | substituir caractere não-vizinho |
| `OMISSION_COST` | `0.467` | omitir caractere |
| `OMISSION_COST_SAME_CHAR` | `0.345` | omitir caractere repetido (ex.: "caasa") |
| `OMISSION_COST_FIRST_CHAR` | `0.5256` | |
| `INSERTION_COST` | `0.7248` | inserir caractere |
| `TERMINAL_INSERTION_COST` | `0.8128` | inserir no fim da palavra |
| `INSERTION_COST_SAME_CHAR` | `0.5508` | |
| `INSERTION_COST_PROXIMITY_CHAR` | `0.674` | |
| `TRANSPOSITION_COST` | `0.5608` | trocar duas letras adjacentes ("qeu"→"que") |
| `SPACE_SUBSTITUTION_COST` | `0.33` | juntar duas palavras com espaço |
| `SPACE_OMISSION_COST` | `0.1` | separar palavra colada |
| `INTENTIONAL_OMISSION_COST` | `0.1` | |
| `COST_FIRST_COMPLETION` | `0.4836` / `COST_COMPLETION` `0.00624` | custo de completar (autocompletar) |
| `EXACT_MATCH_PROMOTION` | `1.1` | bônus por match exato |
| `PERFECT_MATCH_PROMOTION` | `1.1` | |
| `CASE_ERROR_PENALTY_FOR_EXACT_MATCH` | `0.01` | |
| `ACCENT_ERROR_PENALTY_FOR_EXACT_MATCH` | `0.02` | **relevante para pt-BR (ã, ç, é)** |
| `TYPING_BASE_OUTPUT_SCORE` | `1.0` | base do score final |
| `TYPING_MAX_OUTPUT_SCORE_PER_INPUT` | `0.1` | |
| `MAX_PROXIMITY_CHARS_SIZE` | `16` | vizinhos por tecla |
| `MAX_RESULTS` | `18` | resultados por travessia |
| `DICTIONARY_MAX_WORD_LENGTH` | `48` | |

**Fórmula do score final** (`typing_scoring.h`):

```
maxDistance = 1.1214 + inputSize * 0.1
score = 1.0 - compoundDistance / maxDistance
```

**Acumulação do `compoundDistance`** (`typing_weighting.h`), por nó da travessia:

```
match:        compoundDistance += 0.1524 * dist_normalizada(ponto→tecla)
                              + (é_vizinho ? (1ª letra ? 0.072 : 0.0694) : 0)
omissão:      += 0.467 (ou 0.345 se repetido, 0.5256 na 1ª)
inserção:     += 0.7248 (ou 0.5508 repetido / 0.674 vizinho) + 0.1524*dist
transposição: += 0.5608 + 0.1524*(d1+d2)
completar:    += 0.4836 (primeira) / 0.00624 (demais)
língua:       += 1.1214 * (255 - probabilidadeCombinada)
```

Onde `probabilidadeCombinada` vem de `probability_utils.h`:

```cpp
// frequência bruta f (unigram) codificada em 1 byte 0..255:
encodeRawProbability(f) = clamp(255 + log2(f) * 8.589237, 0, 255)

// bigrama codificado em 4 bits (0..15), combinado com o unigram:
stepSize = (255 - unigramP) / (1.5 + 15)
combinedP = unigramP + (bigramP + 1) * stepSize
```

**Isto é reprodutível em Kotlin em ~40 linhas.** É a peça que dá a sensação de "autocorreção boa".

### 2.8 Proximidade (o modelo de teclado)

`ProximityInfo.java` recebe da camada Java: `gridWidth`, `gridHeight`, `cellWidth`, `cellHeight`, `keyboardMinWidth`, `keyboardHeight`, `mostCommonKeyWidth/Height`, lista de `Key` e uma grade de vizinhança `mGridNeighbors`. O nativo então:

- constrói o mapa de centros de tecla (coordenadas reais → normalizadas);
- para cada tecla, guarda até `MAX_PROXIMITY_CHARS_SIZE = 16` vizinhos, com a **distância normalizada** entre centros;
- expõe `getPointToKeyLength(ponto, codePoint)` → distância normalizada quadrática ponto→centro da tecla.

Constantes de calibração em `proximity_info_params.cpp`, incluindo `NEAR_KEY_THRESHOLD_FOR_DISTANCE = 2.0`, `SEARCH_KEY_RADIUS_RATIO = 0.95`, `STANDARD_DEVIATION_X_WEIGHT = 1.1`, `STANDARD_DEVIATION_Y_WEIGHT = 0.95` (as assimétricas X/Y já codificam que errar na horizontal é mais provável que na vertical), e `VERTICAL_SWEET_SPOT_SCALE`/`_G` para "correção de posição de toque" (calibração por usuário).

**Ponto crítico de escopo:** os parâmetros de *gesto/glide* (`ProximityInfoStateUtils`, velocidade, ângulo, percentis) compõem a maior parte do `proximity_info_params.cpp` e **não são necessários** para autocorreção de digitação. O subconjunto necessário para toque-tecla é pequeno: centros de tecla, distância normalizada, lista de vizinhos.

### 2.9 Dicionário e pt-BR

Formato: **binário "dicttool" do AOSP**, versão `202` (`0x00CA`). Verificado nos headers: todos os 18 `.dict` embarcados são `fmtver=0x00CA`, magic `0x9BC13AFE`.

Exemplo real do header de `main_pt-BR.dict` (dump local):

```
9bc13afe 00ca ... date=1783363163  dictionary=main:pt_br
description=Português (Brasil)  locale=pt_BR  version=55
```

Tamanhos embarcados (`app/src/main/assets/dicts/`): total **33.401.004 bytes** (~33 MB); `main_pt-BR.dict` = **1.064.251 bytes**.

**Dados do índice oficial de dicionários do projeto** (<https://codeberg.org/Helium314/aosp-dictionaries>), colunas `Language | Type | Kind | Next-Word Data | Words | Updated | Source`:

| Idioma | Next-Word (bigramas) | Palavras | Fonte/licença |
|---|---|---|---|
| **Portuguese (Brazil)** | **no** | **165.069** | `main_pt_BR.source` — **sem licença indicada na linha** |
| Portuguese (Portugal) legacy | no | 218.457 | `main_pt_PT.source` |
| Portuguese (Portugal) experimental | **yes** | 1.182.718 | `main_pt_PT__experimental.source`, **CC BY 4.0** |
| English (US) legacy | **yes** | 160.715 | `main_en_US.source` |
| English (US) experimental | **yes** | 279.960 | CC BY 4.0 |
| Romanian experimental | yes | 2.439.176 | CC BY 4.0 |

**Achado material:** o dicionário pt-BR embarcado **não tem bigramas**. Isso significa que, no HeliBoard, o pt-BR tem *predição de próxima palavra ausente* e autocorreção sem contexto — enquanto o en-US tem. Ou seja: **mesmo que o HeliBoard compilasse, a qualidade de autocorreção em pt-BR seria estruturalmente inferior à do inglês**, e precisaríamos construir nosso próprio dicionário pt-BR com bigramas de qualquer forma.

Alternativa de dados pt-BR de qualidade com licença clara: **VERO** (dicionário Hunspell do LibreOffice), `pt_BR.dic` + `pt_BR.aff`, **dupla licença LGPLv3 + Mozilla Public License**, © 2006-2013 Raimundo Santos Moura (<https://github.com/LibreOffice/dictionaries/tree/master/pt_BR>, cabeçalho em `README_pt_BR.txt`). MPL é copyleft *por arquivo*: permite embarcar em app fechado desde que modificações nos arquivos do dicionário sejam publicadas. É a opção de dados mais limpa juridicamente.

Para frequências: `hermitdave/FrequencyWords` — listas `palavra contagem` derivadas de OpenSubtitles, **MIT (código) / CC-BY-SA-4.0 (conteúdo)** (<https://github.com/hermitdave/FrequencyWords>).

### 2.10 Licença do HeliBoard

`LICENSE` = **GPLv3**. Mas a granularidade importa (contagem de headers SPDX em `app/src/main`, feita localmente):

| Header SPDX | Arquivos |
|---|---|
| `Apache-2.0 AND GPL-3.0-only` | **196** |
| `GPL-3.0-only` | **116** |
| `Apache-2.0` | 5 |
| `MIT` | 1 |

**Nuance jurídica importante:** 196 arquivos são declarados `Apache-2.0 AND GPL-3.0-only` — `AND` em SPDX é **conjunção**, não escolha. O README sugere intenção de dupla licença ("Since the app is based on Apache 2.0 licensed AOSP Keyboard, an Apache 2.0 license file is provided"), e de fato há `LICENSE-Apache-2.0`. Mas a leitura literal de `AND` significa cumprir **ambas** — e como GPLv3 é mais restritiva, ela governaria o conjunto.

**Recomendação prática e juridicamente defensável:** não copiar arquivos do HeliBoard. Os mesmos arquivos existem no **AOSP LatinIME**, onde o header é Apache-2.0 puro e inequívoco — confirmado em <https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/main/java/src/com/android/inputmethod/latin/makedict/FormatSpec.java>:

> Copyright (C) 2012 The Android Open Source Project
> Licensed under the Apache License, Version 2.0 (the "License")

**Obrigação concreta se fôssemos fork do HeliBoard:** distribuir o app sob GPLv3 (código-fonte completo disponível a quem receber o APK), sem possibilidade de componentes fechados. Para um app pessoal isso pode ser aceitável; para o Expansor, é uma âncora desnecessária se o mesmo resultado vem do AOSP sob Apache-2.0.

### 2.11 Buildabilidade e tamanho

- CLI sem Android Studio: **sim** — os workflows do repo usam `./gradlew assembleDebug` com JDK 17 em `ubuntu-latest` (<https://github.com/HeliBorg/HeliBoard/blob/main/.github/workflows/build-debug-apk.yml>). O runner do GitHub já traz NDK, `android-37` e build-tools recentes.
- **No nosso ambiente: não.** Falta NDK (proibido), falta `android-37`, falta build-tools 36/37.
- APK F-Droid versão 4.2: **21 MiB** (<https://f-droid.org/en/packages/helium314.keyboard/>), dos quais ~33 MB de dicionários não comprimidos. Para nós, só o pt-BR seriam ~1 MB — **ganho de ~20 MB de APK** ao não embarcar 18 idiomas.

---

## 3. FlorisBoard

Repositório: <https://github.com/florisboard/florisboard> — versão atual `0.6.0-alpha02` (`gradle.properties`); estável no F-Droid: **0.5.2**.

### 3.1 Não tem autocorreção — e isso é decisivo

`ROADMAP.md` (<https://github.com/florisboard/florisboard/blob/main/ROADMAP.md>), seção 0.6:

```
## 0.6
- [ ] Implement predictive text support / spell checking
- [ ] Add new extension type: Language Pack
```

**Caixa desmarcada.** Confirmação estrutural: **não existe nenhum diretório** `suggest`, `spell` ou `predict` em todo o repositório (busca por nome de diretório retorna vazio). A listagem do F-Droid 0.5.2 também não menciona predição, sugestão, autocorreção ou corretor ortográfico (<https://f-droid.org/en/packages/dev.patrickgold.florisboard/>).

**Conclusão: o FlorisBoard não autocorrige pt-BR hoje, nem nada mais.** Escolhê-lo significa escrever 100% do motor de autocorreção — a mesma quantidade de trabalho do zero — **e ainda** aprender 60.760 linhas de Kotlin de um teclado com arquitetura própria (Snygg/Compose, `ExtensionManager`, `SmartState`).

### 3.2 NDK/Rust — bloqueador, mas contornável

`gradle/tools.versions.toml` (<https://github.com/florisboard/florisboard/blob/main/gradle/tools.versions.toml>):

```toml
buildTools = "36.0.0"
cmake = "4.1.2"
jdk = "17"
ndk = "29.0.14206865"
rustup = "1.28.2"
rustToolchain = "1.93.0"
```

`lib/native/build.gradle.kts` usa `externalNativeBuild { cmake { path("src/main/rust/CMakeLists.txt") } }`.

**Porém:** `lib/native/src/main/rust/src/lib.rs` tem **15 linhas** e expõe apenas uma função `dummyAdd`. O único consumidor é `app/src/main/kotlin/dev/patrickgold/florisboard/FlorisApplication.kt:56` (`import org.florisboard.libnative.dummyAdd`).

Ou seja, o NDK aqui é um **stub**. Removendo o módulo `:lib:native`, a dependência em `app/build.gradle.kts` e o import, o projeto deixa de exigir NDK/Rust/CMake. Ainda restariam `compileSdk 37`, `buildTools 36` e AGP 9.x — contornáveis baixando versões, mas com risco de atrito real em Compose BOM / Compose Multiplatform.

Isto é relevante como **nota de arquitetura**: prova que um teclado Android moderno em Compose **não precisa de código nativo**. Valida a viabilidade do "do zero em Kotlin puro".

### 3.3 Licença

**Apache-2.0** (<https://github.com/florisboard/florisboard/blob/main/LICENSE>), arquivo de licença literal. **Zero obrigação de copyleft.** É a licença mais conveniente entre as três bases.

Mas conveniência de licença não compensa ausência de autocorreção quando o critério decisivo é a autocorreção.

---

## 4. AnySoftKeyboard (ASK)

Repositório: <https://github.com/AnySoftKeyboard/AnySoftKeyboard> — versão F-Droid **1.13.8175** (mar/2026), **23 MiB**, Apache-2.0 (<https://f-droid.org/en/packages/com.menny.android.anysoftkeyboard/>).

### 4.1 Tem autocorreção, mas o motor é JNI

Módulos com código nativo, **todos dependência de `ime:app`** (verificado em `ime/app/build.gradle`):

```
implementation project(':ime:nextword')
implementation project(':ime:dictionaries:jnidictionaryv1')
implementation project(':ime:dictionaries:jnidictionaryv2')
```

`ime/dictionaries/jnidictionaryv1/build.gradle` e `jnidictionaryv2/build.gradle` declaram `ndkVersion sideBySideNdkVersion` + `externalNativeBuild { cmake { ... } }`. O módulo `ime:nextword` (predição de próxima palavra) também tem JNI (`com_anysoftkeyboard_nextword_NextWordDictionary.cpp`).

Volume: **116.496 linhas** de Java/Kotlin (730 arquivos) + **7.718 linhas** de C/C++.

### 4.2 Build moderno demais para o ambiente

`gradle/libs.versions.toml`:
```toml
ndk = "29.0.14206865"
agp = "9.4.1"
kotlin = "2.4.10"
```
Wrapper: `gradle-9.7.1-bin.zip`. `ime:app` tem 40+ módulos `include`, incluindo **63 pacotes de idioma** e **8 temas**.

**Bloqueadores:** NDK 29 (proibido), AGP 9.4.1 + Kotlin 2.4.10 (exigem Gradle 9.x e build-tools 36+), e a matriz de módulos é da ordem de dezenas. Mesmo removendo os módulos JNI, sobraria um projeto de 116 KLOC em Java legado (sem migração para Kotlin), com `buildSrc`, Bazel (`BUILD.bazel`, `MODULE.bazel`), ErrorProne, `junit-sharding` — uma superfície de build muito maior que o valor entregue.

### 4.3 pt-BR

Existe: `addons/languages/brazilian/pack` e `addons/languages/portuguese/pack`. O dicionário é declarado em `brazilian_dictionaries.xml` como `type="binary_resource"` lendo `@array/brazilian_words_dict_array` — **formato binário próprio do ASK**, lido por `jnidictionaryv1/v2` (**portanto inútil para nós sem NDK**).

O `brazilian_autotext.xml` é uma tabela de erros comuns **literal e minúscula** (`<word src="rght">right</word>` — 2 entradas, copiadas do inglês). Não é um corretor real; é um remendo.

### 4.4 O que o ASK ensina: `quick_text`

`ime/addons/quick_text` implementa expansão de texto por add-on (pacote `.apk` separado com arquivos de texto). É a **referência de UX mais próxima** do Expansor entre os teclados abertos — e, notavelmente, é um add-on separado com um único `PackBroadcastReceiver.java`. Isso confirma que **nenhum dos três teclados-base resolve expansão de texto de forma nativa**; o trabalho é nosso em qualquer cenário.

---

## 5. Outros projetos

| Projeto | Licença | Escopo | Autocorreção | Nativo | Utilidade para nós |
|---|---|---|---|---|---|
| **Simple Keyboard** (<https://github.com/rkkr/simple-keyboard>) | Apache-2.0 | Teclado mínimo, APK < 1 MB, fork do LatinIME | **Não** — "spell checker it doesn't have and probably will never have" | — | Referência de **como fazer um IME pequeno**; não serve de motor |
| **Unexpected Keyboard** (<https://github.com/Julow/Unexpected-Keyboard>) | GPL-3.0 | Teclado para programadores, símbolos por canto de tecla; 3,4k estrelas | Não (corretor ortográfico é item financiado, **não entregue**) | Sem Rust; JVM/Android | Referência de **layout e ergonomia de teclas**; não serve de motor |
| **OpenBoard** (ancestral do HeliBoard) | GPL-3.0 | Fork do AOSP LatinIME, manutenção estagnada | Sim (mesmo motor LatinIME) | **Sim** (mesmo JNI) | Nada além do HeliBoard, com código mais velho |
| **Keyboard69** | — | Layout alternativo, nicho | Não | — | Sem relevância técnica |

**Padrão claro:** fora do eixo LatinIME (AOSP → OpenBoard → HeliBoard, e o fork ASK), **nenhum teclado aberto Android tem autocorreção de qualidade**. E todo o eixo LatinIME carrega o mesmo `libjni_latinime`.

---

## 6. Expansores de texto — padrões de UX (sem reuso de código)

Não há expansor de texto aberto *nativo para Android* maduro. As referências são desktop, úteis **apenas** para desenhar a UX e a semântica de variáveis.

### espanso (<https://espanso.org/>, GPL-3.0)

Padrões que valem copiar conceitualmente:

- **Sintaxe `{{variavel}}`** no texto de substituição, com variáveis declaradas à parte (`name`, `type`, `params`) — exatamente o modelo do Expansor.
- **Tipos de variável:** `date` (com `format` estilo `strftime`, ex. `%H:%M`, e `offset` em segundos: `86400` = amanhã, `-86400` = ontem), `echo` (constante), `match` (saída de outro snippet), além de `clipboard`, `random`, `shell` (documentados em páginas separadas).
- **Variáveis globais** disponíveis em todos os matches de um arquivo e seus filhos.
- **Cursor hint `$|$`** — marca onde o cursor fica após a expansão. **Altíssimo valor para o Expansor** e trivial de implementar num IME (basta posicionar a seleção).
- **`word: true`** — expande só quando o gatilho está isolado por separadores de palavra (evita `ther` estragar `other`). Variantes `left_word` / `right_word`. **Isto é diretamente análogo ao problema de `/comando` num IME** e a solução é a mesma: verificar a fronteira antes de expandir.
- **`propagate_case: true`** — o gatilho `alh` → "embora", `Alh` → "Embora", `ALH` → "EMBORA". Detalhe de polimento que separa um expansor amador de um bom.
- **`uppercase_style: capitalize_words`**, `label` + `search_terms` para busca de snippets, **gatilhos duplicados → diálogo de seleção**, expansão **não recursiva** (a saída não é reescaneada — evita loop infinito).
- `force_mode: clipboard | keys` — duas estratégias de injeção de texto, porque nenhuma funciona em todo app.

**Lição para o Expansor:** como somos o IME, **não precisamos de injeção de texto** — escrevemos direto via `InputConnection`. Isso elimina a maior fonte de bugs do espanso. Mas precisamos do equivalente à detecção de fronteira de palavra (`word: true`), que num IME vem da análise do `composing text`.

### Outros

- **Text Blaze / aText** — comerciais, com painel lateral, atalhos por aplicativo, imagens e formulários. Referência de UX de "biblioteca de snippets com busca", não de código.
- **ASKK `quick_text`** (§4.4) — a única implementação Android aberta, e é mínima.

Nenhum destes é reutilizável como código: são GPL, ou proprietários, ou de outra plataforma.

---

## 7. Bibliotecas de correção ortográfica em Kotlin/Java puro

Requisitos: **sem código nativo, sem serviço pago.**

| Biblioteca | Licença | Linguagem | Funciona sem NDK? | Serve para autocorreção? | Veredito |
|---|---|---|---|---|---|
| **SymSpell** (<https://github.com/wolfgarbe/SymSpell>) | **MIT** (desde v6.1; antes LGPL-3.0) | C#/Rust oficiais | — | Algoritmo excelente | Referência do **algoritmo** |
| **SymSpellKt** (<https://github.com/Darkrock-Studios/SymSpellKt>) | **MIT** | Kotlin Multiplatform; targets JVM, **Android**, iOS, JS, wasm, native | **Sim** | Sim, com bigramas | **Melhor opção pronta** |
| **Lucene Hunspell** (`org.apache.lucene.analysis.hunspell`, <https://lucene.apache.org/core/9_9_1/analysis/common/org/apache/lucene/analysis/hunspell/package-summary.html>) | **Apache-2.0** | Java puro — "A Java implementation of Hunspell stemming and spell-checking algorithms" | **Sim** | Sim (`Suggester`, `TimeoutPolicy`, `NGramFragmentChecker`) | **Forte candidato** |
| **Hunspell via JNA/JNI** | varia | — | **Não** (traz `.so`) | — | Descartado |
| **Jazzy** (<https://sourceforge.net/projects/jazzy/>) | LGPLv2 | Java puro | Sim | Fraco | **Morto** (última atualização 2013, status Beta, dicionários só de inglês) |
| **LanguageTool** | (LGPL no core) | Java | Sim, mas… | **Não** | **Descartado por tamanho** — ver abaixo |
| **`android.text.SpellChecker` / `SpellCheckerSession`** | framework Android | — | Sim | **Não** | **Descartado** — ver abaixo |

### 7.1 SymSpell / SymSpellKt

Algoritmo "symmetric delete": em vez de gerar todas as edições da palavra digitada, indexa as *deleções* do dicionário. Para distância 2, uma palavra de 5 letras precisa de ~25 deletes em vez de milhões de variações. Ganhos reportados: **1.870× mais rápido que BK-tree** e **10⁶× mais rápido que Norvig**, a 0,033 ms/palavra com distância 2 (medições do autor, 2012). Distância métrica: Damerau-Levenshtein (DamerauOSA). Redução de memória > 90% com *prefix indexing* (v5.0).

**SymSpellKt** (`com.darkrockstudios:symspellkt:3.4.0`) é Kotlin Multiplatform com **MIT**, suporta **dicionários de bigrama para contexto de sentença** e um formato binário `.fdic` com conversor CLI e loader (o autor afirma "70% mais rápido de carregar" e ">40% menor em disco" que texto/gzip).

**Contra:** SymSpell **não** conhece posição de toque. Ele corrige `"casa"`→`"casa"`/`"casa"` sem saber que o usuário tocou entre `a` e `s`. Para autocorreção de teclado a qualidade vem justamente de **proximidade** — e essa parte teríamos de adicionar de qualquer forma. SymSpell resolve "erro de digitação por distância de string", não "erro de digitação por imprecisão de dedo".

Além disso, o índice de deletes custa memória: para ~165 mil palavras pt-BR em distância 2, espere dezenas de MB de heap — significativo para um IME, que deve viver com pouco.

**Papel recomendado:** usar como *fallback* para palavras fora do vocabulário / "você quis dizer" em contexto de expansão, **não** como núcleo de autocorreção.

### 7.2 Lucene Hunspell

Implementação **Java pura** (reimplementação, não wrapper JNI) do Hunspell: `Hunspell`, `Dictionary`, `DictEntry`, `Suggester`, `WordFormGenerator`, `SortingStrategy`, `TimeoutPolicy`, `FragmentChecker`/`NGramFragmentChecker`. **Apache-2.0.** Sem menção a Android na doc oficial, mas é Java puro — funciona em Android com R8 (é preciso verificar dependências transitivas de `lucene-core`).

**Atrativo específico para pt-BR:** casa perfeitamente com o dicionário **VERO** (`.aff` + `.dic`, LGPLv3/MPL). Ganhamos de graça: tratamento de afixos (conjugações: "casa/casas/casinha"), regras de `ç`/acentos, e o flag `nosuggest` (que já marca palavras obscenas — algo que o HeliBoard chama de `possibly_offensive`).

**Contra:** Hunspell **não tem modelo de frequência**. Um `Suggester` do Hunspell ordena por heurística de similaridade, não por "o que o brasileiro realmente digita". Precisaríamos sobrepor nossas próprias frequências (de `FrequencyWords`, CC-BY-SA) ao ranking.

**Papel recomendado:** fonte de **validação léxica e morfologia** (é `palavra válida?` e `quais formas ela gera?`), com nosso ranking por cima. Melhor combinação: **Hunspell (validade) + frequências (ranking) + proximidade (desempate)**.

### 7.3 LanguageTool — descartado por tamanho

Os pacotes de n-grama oficiais são, por idioma (<https://languagetool.org/download/ngram-data/>):

| Idioma | Tamanho |
|---|---|
| Alemão | 1,70 GB |
| Inglês | **8,96 GB** |
| Espanhol | 1,72 GB |
| Francês | 1,82 GB |
| Holandês | 1,17 GB |

**Não há pacote de n-grama para português** na listagem oficial. E o LanguageTool é um verificador **gramatical** de desktop/servidor ("only supposed to be used by advanced users who are familiar with using the command line", <https://dev.languagetool.org/http-server>) — não um autocorretor de IME.

**Veredito: inviável.** 1–9 GB de dados por idioma, sem pt, para uma tarefa (gramática) que não é a nossa (autocorreção em tempo real).

### 7.4 `android.text.SpellChecker` / `SpellCheckerSession` — descartado

API: <https://developer.android.com/reference/android/view/textservice/SpellCheckerSession>. É um **cliente de um serviço externo** (`SpellCheckerService`), não um corretor embutido. Problemas para uso como motor de IME:

1. **Assíncrono e via `TextInfo`** — `getSentenceSuggestions(TextInfo[], int)` retorna por callback. Não serve para atualizar a faixa de sugestões a cada tecla com latência de milissegundos.
2. **Depende de um corretor instalado e habilitado pelo usuário.** A doc é explícita: "The user must explicitly enable a new spell checker in settings before they can be enabled". Em um Moto G47 o corretor disponível é tipicamente o do Google (Gboard) — que pode não estar presente ou não estar ativo.
3. **Não expõe frequência, score, bigramas nem posição de toque.** Recebemos uma lista de strings, sem ranking próprio — logo não há como aplicar as heurísticas da §2.6.
4. **Privacidade:** a própria doc alerta que "there are a lot of security issues associated with spell checkers, since they could monitor all the text being sent to them". Mandar todo o texto digitado para um serviço de terceiros é exatamente o oposto da proposta do Expansor.
5. **Deprecated parcialmente:** `getSuggestions(...)` está deprecado desde API 16.

**Veredito: inutilizável como núcleo.** Poderia, no máximo, ser um complemento opcional.

**Nota curiosa e útil:** o HeliBoard faz o **inverso** — ele *implementa* `SpellCheckerService` (`spellcheck/AndroidSpellCheckerService.java`, 1.001 linhas) para fornecer corretor ao sistema. É a prova de conceito de que dá para expor nosso motor ao restante do Android; mas isso é feature futura, não base arquitetural.

---

## 8. O formato de dicionário binário — o ativo mais reaproveitável

Este é o achado que muda a natureza da decisão. **O codec do dicionário é código Java puro, não nativo.**

`app/src/main/java/helium314/keyboard/latin/makedict/` — 20 arquivos, **3.659 linhas**, dos quais:

- `BinaryDictDecoderUtils.java` — **importa apenas `java.io.IOException`, `java.io.OutputStream`, `java.util.HashMap`.** Zero dependência Android. Quase certamente decodifica `.dict` sem nenhum nativo.
- `FormatSpec.java` — **a especificação completa do formato está nos comentários do próprio arquivo** (layout de byte por byte).
- `BinaryDictEncoderUtils.java` (41 KB) — o encoder, também Java puro.
- `FusionDictionary.java` (31 KB) — a árvore de prefixos (trie) em memória.

O formato está documentado in-source de forma exemplar. Resumo do que importa (`FormatSpec.java`, linhas 60-150):

```
Magic: 0x9BC13AFE, seguido de versão de 2 bytes (0x00CA = 202 nos nossos .dict)

Layout do nó (PtNode):
  flags (1 byte):
    bits 7-6: tipo de endereço dos filhos (00 nenhum, 01 1 byte, 10 2 bytes, 11 3 bytes)
    bit 5:    FLAG_HAS_MULTIPLE_CHARS   (0x20) — nó guarda uma string, não 1 char
    bit 4:    FLAG_IS_TERMINAL          (0x10) — fim de palavra
    bit 3:    FLAG_HAS_SHORTCUT_TARGETS (0x08)
    bit 2:    FLAG_HAS_BIGRAMS          (0x04)
    bit 1:    FLAG_IS_NOT_A_WORD        (0x02)
    bit 0:    FLAG_IS_POSSIBLY_OFFENSIVE(0x01)
  [chars]  — 1 byte se 0x20 <= c <= ... (ISO-8859-1), senão 3 bytes; terminador 0x1F
  [frequência] — SE terminal: 1 byte (0..255)
  [endereço dos filhos] — relativo à posição do campo, 1/2/3 bytes
  [shortcuts]  — SE terminal e tem shortcuts
  [bigramas]   — SE terminal e tem bigramas

Codificação de bigrama (4 bits de frequência!):
  stepSize = (255 - unigramP) / (1.5 + 15)
  combinedP = unigramP + (bigramP + 1) * stepSize
```

Três consequências decisivas:

1. **Podemos ler `main_pt-BR.dict` em Kotlin puro.** O decoder existe e é Java sem dependências nativas. Podemos portá-lo (≈800-1.200 linhas Kotlin) ou, melhor, levar a versão **AOSP** (Apache-2.0, sem ambiguidade de licença).
2. **Podemos gerar nosso próprio `.dict` em Java puro** — é exatamente o que `dicttool_aosp.jar` faz (<https://github.com/remi0s/aosp-dictionary-tools>, Apache-2.0, workflow: wordlist → `parser.pl` → `dicttool_aosp.jar makedict`). Ou seja, o pipeline de dados é 100% livre de NDK.
3. **O custo do formato é ótimo:** 1,06 MB para 165 mil palavras pt-BR, com trie comprimido e frequência por palavra, *memory-mappable* sem deserialização. Nenhuma biblioteca genérica (SymSpell, Hunspell) chega perto desse tamanho com essa funcionalidade.

**Este é o ponto de virada:** o HeliBoard não é reaproveitável como *aplicativo*, mas **o formato e o algoritmos são portáveis, e esta é a parte que decide a qualidade da autocorreção.**

---

## 9. Anatomia de um pipeline de autocorreção de qualidade — para reimplementação em Kotlin

Síntese executável do que o AOSP LatinIME / HeliBoard faz. Um engenheiro competente implementa uma versão simplificada com isto.

### 9.1 Modelo de dados

**Dicionário principal** — trie (árvore de prefixos) serializada em `byte[]`, carregada por `mmap` (ou `ByteBuffer` direto). Cada nó:
- flag `terminal` + `frequência` (1 byte, 0..255, `p = clamp(255 + log2(f) * 8.589237, 0, 255)`)
- flag `has_bigrams` + lista de pares (palavra-alvo, probabilidade 4 bits)
- endereço dos filhos (relativo, 1-3 bytes)

**Não carregar o dicionário em estruturas Java.** A travessia deve ler direto do `ByteBuffer` — é isso que faz 165 mil palavras custarem ~1 MB de RSS.

**Dicionário do usuário** — palavras aprendidas + frequência + timestamp. Persistir em arquivo próprio (trie separada ou mapa ordenado); o AOSP usa `ExpandableBinaryDictionary` com decaimento por curva de esquecimento.

**Dicionário de contatos** — nomes, frequência alta, mas *nunca* alvo de autocorreção (só de sugestão). O HeliBoard nem sugere se não há dicionário principal, justamente para não corrigir nomes.

### 9.2 Modelo de teclado (proximidade)

```
para cada tecla k:
    centro(k) = (x + largura/2, y + altura/2)   // em coordenadas do layout
para cada tecla k:
    vizinhos(k) = [ (k', dist_normalizada(k, k')) para k' nas N teclas mais próximas ]
    N = 16   // MAX_PROXIMITY_CHARS_SIZE
dist_normalizada(a,b) = min(1, dist_euclidiana(a,b) / DIAGONAL)
```

Na digitação, para cada caractere `i` da palavra em composição guardamos o **ponto de toque real** `(x_i, y_i)`.
`dist_ponto_tecla(i, c) = dist_normalizada(ponto_i, centro(tecla(c)))²` (o AOSP usa o quadrado da distância normalizada).

**Pesos assimétricos que importam:** errar na horizontal é mais provável que na vertical — `STANDARD_DEVIATION_X_WEIGHT = 1.1` vs `Y_WEIGHT = 0.95`. Vale calibrar por usuário (o AOSP chama de "touch position correction").

### 9.3 Busca (beam search sobre o trie)

```
fronteira = [ nó-raiz ]
para i em 0..len(digitado):
    próxima = []
    para cada (nó, custo) em fronteira:
        para cada transição possível:
            MATCH exato            → custo += 0.1524 * dist_ponto_tecla(i, char)
            MATCH vizinho          → custo += 0.1524 * dist + 0.0694  (0.072 se i==0)
            SUBSTITUIÇÃO           → custo += 0.3806
            OMISSÃO (pular input)  → custo += 0.467   (0.345 se repetido; 0.5256 se i==0)
            INSERÇÃO (letra extra) → custo += 0.7248  (0.5508 repetido; 0.674 vizinho)
            TRANSPOSIÇÃO           → custo += 0.5608 + 0.1524*(d1+d2)
    ordenar próxima por custo
    fronteira = próximas K melhores      // K ~ 170-310 (MAX_CACHE_DIC_NODE_SIZE)
```

Ao atingir `i == len(digitado)`, todo nó `terminal` é um candidato. Continuar descendo (com `COST_COMPLETION = 0.00624` por letra, `COST_FIRST_COMPLETION = 0.4836` na primeira) gera o **autocompletar**.

Coletar os **18 melhores** (`MAX_RESULTS`).

### 9.4 Score final

```
probabilidade = unigram_freq                      // 0..255
se houver bigrama (palavra_anterior → candidato):
    stepSize  = (255 - unigram_freq) / 16.5
    probabilidade = unigram_freq + (bigram_4bits + 1) * stepSize

custoLingua = 1.1214 * (255 - probabilidade)
custoTotal  = custoEspacial + custoLingua

maxDistance = 1.1214 + len(digitado) * 0.1
score = 1.0 - custoTotal / maxDistance
se matchExato: score += 1.1
  (menos 0.01 por erro de caixa, 0.02 por erro de acento — relevante em pt-BR)
```

Multiplicar por 1.000.000 (`SUGGEST_INTERFACE_OUTPUT_SCALE`) para inteiros, se quiser evitar float.

**Ponto de engenharia:** `custoEspacial` e `custoLingua` competem. Aumentar o peso da língua (1.1214) deixa a autocorreção mais "conservadora" (prefere palavras comuns); aumentar o espacial (0.1524) a deixa mais "literal". Esses dois números são o principal botão de calibração de personalidade do teclado.

### 9.5 As heurísticas de decisão (o que separa bom de irritante)

Ordem de avaliação, do mais barato ao mais caro:

1. **Nunca corrigir** se: tem dígito; maiúsculas mistas não-todas-maiúsculas; não é palavra em composição (é predição); dicionário principal ausente; correção desabilitada.
2. **Nunca corrigir** e-mail/URL: se a digitada contém `@`, a sugestão precisa conter `@`; idem para `.`.
3. **Palavra digitada válida ganha 20 pontos de vantagem.** Só é corrigida se a sugestão bater por margem maior.
4. **Bônus para a sugestão:** +20 se whitelist, +5 se a digitada é ASCII minúsculo, +5 se o score é maior.
5. **Limiar de confiança** configurável pelo usuário (`scoreLimitForAutocorrect`).
6. **Corrigir só no commit** (espaço/pontuação/enter) — nunca durante a digitação. Durante a digitação apenas **sugere**.
7. **`LastComposedWord`** — guardar a palavra original; o backspace imediatamente após a autocorreção **desfaz** a troca e restaura o que foi digitado. Isto é obrigatório: é o que torna a autocorreção tolerável.
8. **Aprender com a rejeição:** se o usuário desfez a correção, reduzir a frequência daquela palavra e/ou aumentar a da digitada (o AOSP faz isso via `WordInputEventForPersonalization` e análise de eventos).

### 9.6 O que se pode simplificar sem perder qualidade

| Componente AOSP | Simplificação segura |
|---|---|
| Gesture/glide typing inteiro | **Eliminar** — não é nosso escopo; é a maior parte do C++ |
| `ProximityInfoStateUtils` (velocidade, ângulo, percentis, beeline) | **Eliminar** — só serve para traço de deslize |
| Bigramas de ordem 2-4 (`NgramContext` com 3 palavras) | **Reduzir para 1 palavra anterior** (bigrama). 80% do ganho, 20% da complexidade |
| Dicionário de contatos e de apps | **Adiar** (fase 2) |
| `ExpandableBinaryDictionary` (dicionário pessoal em formato trie) | **Substituir** por mapa serializado simples (palavra → freq) |
| Codec de escrita `.dict` (41 KB de encoder) | **Não implementar** — gerar o dicionário uma vez, offline, com `dicttool_aosp.jar` |
| Dicionário multilíngue, troca de idioma, `DictionaryCollection` | **Eliminar** — um idioma (pt-BR) |
| Correção de posição de toque (calibração) | **Fase 3** — nice to have |

**Estimativa de reimplementação:** o subsistema relevante do HeliBoard soma ~10.900 linhas (suggestions 2.627 + makedict 3.659 + dictionary 2.507 + WordComposer 520 + NgramContext 275 + DictionaryFacilitator 880 + ProximityInfo 399). Uma versão **simplificada mas de qualidade**, só pt-BR, sem glide e sem contatos, fica em **~2.500 a 4.000 linhas de Kotlin**, das quais ~800-1.200 são o decoder do dicionário (portável do AOSP).

---

## 10. Matriz comparativa

| Critério | HeliBoard | FlorisBoard | AnySoftKeyboard | **Do zero (recomendado)** |
|---|---|---|---|---|
| **Licença** | GPL-3.0-only (mas 196 arquivos `Apache-2.0 AND GPL-3.0-only`; AOSP de origem é Apache-2.0) | **Apache-2.0** | Apache-2.0 | **nossa** (livre) |
| **Obrigações** | Publicar todo o fonte do app sob GPLv3 | Aviso de copyright + NOTICE | Idem | Nenhuma além das libs (`Apache-2.0`, `MIT`, `MPL`) |
| **LOC** | 67.657 Kotlin/Java + **32.973 C/C++** | 60.760 Kotlin (371 arquivos) | 116.496 Java/Kotlin + 7.718 C/C++ | ~8-12 mil Kotlin |
| **Código nativo obrigatório** | **SIM** — `ndkBuild`, NDK 28.0.13004108, `libjni_latinime.so` | Tecnicamente sim (NDK 29 + Rust + CMake 4.1.2), **mas é um stub de 15 linhas — removível** | **SIM** — `jnidictionaryv1/v2`, `nextword` (NDK 29) | **NENHUM** |
| **Compila no nosso ambiente?** | **NÃO** (NDK + `android-37`) | **NÃO sem editar** (NDK removível, mas exigem `compileSdk 37`, buildTools 36, AGP 9) | **NÃO** (NDK 29, AGP 9.4.1, 40+ módulos) | **SIM** (AGP 8.x + `compileSdk 35` + Gradle 8.11.1) |
| **Autocorreção pt-BR hoje** | **Sim, de alta qualidade** — pipeline completo | **NÃO EXISTE** (roadmap 0.6, item desmarcado) | Sim, motor LatinIME via JNI | Escrever (algoritmo documentado) |
| **Dicionário pt-BR** | `main_pt-BR.dict` 1,06 MB, **165.069 palavras, sem bigramas** | nenhum | formato binário ASK próprio (JNI) | Gerar próprio: VERO (LGPL/MPL) + FrequencyWords (CC-BY-SA) + bigramas |
| **Pipeline de dicionário** | `.dict` binário v202, `dicttool_aosp.jar` (Java puro) | — | `.dict` ASK (JNI) | **Reusar formato AOSP** — decoder é Java puro |
| **Qualidade do algoritmo** | Excelente (superou o AOSP original) | — | Razoável (LatinIME antigo) | Boa se portar §9 |
| **Manutenibilidade** | Ativa, mas AGP 9 / SDK 37 — atrito constante | Ativa, moderno (Compose) | Java legado, pouca atividade | Nossa |
| **APK** | **21 MiB** (33 MB de dicionários de 18 idiomas) | **13 MiB** | **23 MiB** | **~3-6 MiB** (só pt-BR) |
| **Expansão de texto `{{var}}`** | **Não tem** | **Não tem** | `quick_text` (add-on separado, mínimo) | Nosso escopo de qualquer forma |
| **Veredito** | Melhor produto, **inviável** | **Sem autocorreção** | Inviável + legado | **ESCOLHIDO** |

---

## 11. Recomendação

### 11.1 Resposta à pergunta de decisão

**Não. Reutilizar uma base aberta não é tecnicamente superior neste ambiente — é inviável, e de forma que atinge precisamente o componente decisivo.**

Três fatos, cada um suficiente por si:

1. **Nenhuma das três bases compila aqui.** HeliBoard exige NDK 28 + `android-37`; ASK exige NDK 29 + AGP 9.4.1; FlorisBoard exige NDK 29 + Rust + CMake 4.1.2. **NDK é proibido por restrição do projeto.** Não há caminho alternativo: NDK não é baixável por Gradle Wrapper e não existe `$ANDROID_HOME/ndk`.
2. **No HeliBoard, o NDK *é* a autocorreção.** 32.973 linhas de C++ (`libjni_latinime`) contêm 100% do dicionário, proximidade, travessia de trie, scoring e bigramas. Remover o `externalNativeBuild` produz um APK que abre e **não sugere nada** — `shouldBeAutoCorrected` retorna `false` quando não há dicionário principal inicializado.
3. **A segunda melhor opção não tem o que reutilizar.** O FlorisBoard (Apache-2.0, a licença mais conveniente) **não tem uma linha de autocorreção** — `Implement predictive text support / spell checking` está desmarcado no roadmap 0.6. Escolhê-lo significa escrever o motor inteiro **e** aprender 60 mil linhas de arquitetura alheia.

### 11.2 O que muda o cálculo

A conclusão não é "o conhecimento do HeliBoard é inútil" — é o contrário. O que é **portável e de altíssimo valor**:

- **O algoritmo** (§9 deste relatório, extraído do código real): distância de edição ponderada por proximidade, frequências em 1 byte, bigramas em 4 bits, fórmula de score com constantes explícitas, e as 8 heurísticas de decisão. **Portável como conhecimento — ideias não são protegidas por copyright.**
- **O formato do dicionário** (§8): especificação byte a byte documentada in-source em `FormatSpec.java`. Decoder existe em **Java puro** — e na versão **AOSP** é **Apache-2.0 inequívoco**.
- **Os dados pt-BR**: `main_pt-BR.dict` (165.069 palavras) ou, preferencialmente por licença, **VERO** (LGPLv3/MPL) + **FrequencyWords** (CC-BY-SA-4.0).
- **O pipeline de geração de `.dict`**: `dicttool_aosp.jar`, Java puro, sem NDK.

### 11.3 Recomendação concreta

**Escrever o Expansor do zero, em Kotlin, com AGP 8.x + `compileSdk 35` + Gradle 8.11.1 — e portar o algoritmo LatinIME, não a base de código.**

Arquitetura sugerida:

| Camada | Decisão | Rationale |
|---|---|---|
| App/Gradle | Projeto novo, AGP 8.7.x, `compileSdk 35`, `minSdk 26` | Compila hoje, sem downloads de NDK/SDK |
| `InputMethodService` | Do zero | ~1.500 linhas; necessário de qualquer forma para `/comando` |
| **Motor de sugestão** | **Do zero em Kotlin, seguindo §9** | ~2.500-4.000 linhas; é o que decide a qualidade |
| **Dicionário** | **Portar o decoder AOSP `makedict`** (Apache-2.0) para Kotlin, ler `.dict` v202 | ~800-1.200 linhas; formato ótimo (1 MB/165k palavras) |
| **Geração do `.dict` pt-BR** | Offline: VERO `.dic/.aff` + FrequencyWords → wordlist `.combined` → `dicttool_aosp.jar makedict` | Java puro; permite **incluir bigramas** que o HeliBoard não tem para pt-BR |
| Validação léxica / morfologia | Considerar **Lucene Hunspell** (Apache-2.0, Java puro) sobre o VERO | Acentos e `ç` de pt-BR de graça; sobrepor ranking por frequência |
| "Você quis dizer" / fuzzy | Considerar **SymSpellKt** (MIT, Kotlin puro) como complemento | Bom para busca de snippet, **não** para autocorreção por toque |
| Expansão `/comando` | Do zero, inspirado na semântica do espanso (§6) | `{{var}}`, `$|$`, `word: true`, `propagate_case` |

**Ganho colateral significativo:** APK de ~3-6 MiB contra 21-23 MiB das bases — porque só embarcamos pt-BR, e não 18 idiomas.

### 11.4 Quando essa recomendação mudaria

Ser honesto sobre o gatilho de reversão:

- **Se o NDK deixar de ser proibido:** o HeliBoard passa a ser a escolha óbvia — é produto maduro, testado, com autocorreção excelente e pt-BR funcionando. Nesse cenário, fork do HeliBoard + GPLv3 seria o caminho.
- **Se pt-BR não fosse requisito:** o cálculo mudaria pouco — o NDK ainda bloquearia tudo.
- **Se o critério decisivo não fosse autocorreção** (por exemplo, se fosse "teclado bonito e customizável"): o FlorisBoard (Apache-2.0, Compose, 13 MiB) seria o melhor ponto de partida.

### 11.5 Riscos e mitigações

| Risco | Mitigação |
|---|---|
| Qualidade da autocorreção ficar abaixo do HeliBoard | O algoritmo é o mesmo; o risco real é **dados**. Investir no dicionário pt-BR com bigramas desde o início — é onde o HeliBoard falha no pt-BR |
| Licença dos dados pt-BR | Usar **VERO** (LGPLv3/MPL — MPL permite app fechado) em vez de `main_pt_BR.source` (licença não declarada no índice do HeliBorg) |
| Custo de reimplementar o decoder `.dict` | É o item mais delicado. Alternativa de escape: gerar um dicionário em **formato próprio, trivial** (ex.: lista ordenada `palavra\tfreq` + mapa de prefixos), abdicando dos 1 MB e aceitando ~4-6 MB — decisão de engenharia válida se o prazo apertar |
| Interpretação de licença `AND` nos arquivos do HeliBoard | Não copiar do HeliBoard; copiar do **AOSP** (Apache-2.0 explícito) |

---

## 12. Fontes

**Código inspecionado localmente** (clones rasos em `C:\Users\Micro\AppData\Local\Temp\r1oss\`):
- `heliboard/` — <https://github.com/HeliBorg/HeliBoard>
- `florisboard/` — <https://github.com/florisboard/florisboard>
- `ask/` — <https://github.com/AnySoftKeyboard/AnySoftKeyboard>

**Fontes citadas:**

- HeliBoard — build com NDK/`compileSdk 37`: <https://github.com/HeliBorg/HeliBoard/blob/main/app/build.gradle.kts>
- HeliBoard — código nativo: <https://github.com/HeliBorg/HeliBoard/tree/main/app/src/main/jni>
- HeliBoard — CI com `./gradlew assembleDebug`: <https://github.com/HeliBorg/HeliBoard/blob/main/.github/workflows/build-debug-apk.yml>
- HeliBoard no F-Droid (4.2, 21 MiB, GPL-3.0-only): <https://f-droid.org/en/packages/helium314.keyboard/>
- FlorisBoard — `ROADMAP.md` (predição desmarcada em 0.6): <https://github.com/florisboard/florisboard/blob/main/ROADMAP.md>
- FlorisBoard — versões (NDK 29, Rust 1.93, CMake 4.1.2, buildTools 36): <https://github.com/florisboard/florisboard/blob/main/gradle/tools.versions.toml>
- FlorisBoard — stub Rust de 15 linhas: <https://github.com/florisboard/florisboard/blob/main/lib/native/src/main/rust/src/lib.rs>
- FlorisBoard — Apache-2.0: <https://github.com/florisboard/florisboard/blob/main/LICENSE>
- FlorisBoard no F-Droid (0.5.2, 13 MiB, sem predição): <https://f-droid.org/en/packages/dev.patrickgold.florisboard/>
- AnySoftKeyboard — versões (NDK 29, AGP 9.4.1, Kotlin 2.4.10): <https://github.com/AnySoftKeyboard/AnySoftKeyboard/blob/main/gradle/libs.versions.toml>
- AnySoftKeyboard — módulos JNI: <https://github.com/AnySoftKeyboard/AnySoftKeyboard/tree/main/ime/dictionaries>
- AnySoftKeyboard no F-Droid (1.13.8175, 23 MiB, Apache-2.0): <https://f-droid.org/en/packages/com.menny.android.anysoftkeyboard/>
- Índice de dicionários AOSP (pt-BR: 165.069 palavras, **sem** bigramas): <https://codeberg.org/Helium314/aosp-dictionaries>
- `dicttool_aosp.jar` / ferramentas de dicionário (Apache-2.0): <https://github.com/remi0s/aosp-dictionary-tools>
- AOSP LatinIME — `makedict` sob Apache-2.0: <https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/main/java/src/com/android/inputmethod/latin/makedict/FormatSpec.java>
- AOSP LatinIME (árvore): <https://android.googlesource.com/platform/packages/inputmethods/LatinIME/>
- Dicionário VERO pt-BR (LGPLv3 + MPL): <https://github.com/LibreOffice/dictionaries/tree/master/pt_BR> (`README_pt_BR.txt`)
- SymSpell (MIT, benchmarks): <https://github.com/wolfgarbe/SymSpell>
- SymSpellKt (MIT, Kotlin Multiplatform, Android): <https://github.com/Darkrock-Studios/SymSpellKt>
- Lucene Hunspell (Java puro, Apache-2.0): <https://lucene.apache.org/core/9_9_1/analysis/common/org/apache/lucene/analysis/hunspell/package-summary.html>
- Jazzy (LGPLv2, morto em 2013): <https://sourceforge.net/projects/jazzy/>
- LanguageTool — n-gramas de 1,17 GB a 8,96 GB por idioma, sem pt: <https://languagetool.org/download/ngram-data/>
- LanguageTool — orientação a desktop/servidor: <https://dev.languagetool.org/http-server>
- `SpellCheckerSession` — serviço externo, assíncrono, requer corretor habilitado: <https://developer.android.com/reference/android/view/textservice/SpellCheckerSession>
- Simple Keyboard (Apache-2.0, sem corretor): <https://github.com/rkkr/simple-keyboard>
- Unexpected Keyboard (GPL-3.0, sem corretor): <https://github.com/Julow/Unexpected-Keyboard>
- espanso — sintaxe `{{variavel}}`, `word: true`, `propagate_case`, `$|$`: <https://espanso.org/docs/matches/basics/>
- espanso — visão geral (GPL-3.0): <https://espanso.org/>
- FrequencyWords (MIT código / CC-BY-SA-4.0 conteúdo): <https://github.com/hermitdave/FrequencyWords>
