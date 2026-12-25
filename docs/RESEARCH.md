# Pesquisa — Expansor

Este documento resume a pesquisa que decidiu a arquitetura do Expansor. Cada frente tem um
relatório completo em `docs/research/`, com as URLs verificadas, os trechos de código-fonte
citados e as medições feitas nesta máquina.

| Frente | Agente | Relatório | Pergunta que respondeu |
|---|---|---|---|
| Código aberto | R1 | [`research/R1-oss-survey.md`](research/R1-oss-survey.md) | Reutilizar HeliBoard / FlorisBoard / AnySoftKeyboard é melhor do que escrever do zero **neste ambiente**? |
| Plataforma Android | R2 | [`research/R2-android-platform.md`](research/R2-android-platform.md) | Quais APIs existem de fato, com que semântica, e quais premissas do briefing estavam erradas? |
| Autocorreção e Google | R3 | [`research/R3-autocorrect.md`](research/R3-autocorrect.md) | Existe API do Google para autocorreção/previsão? Como construir um motor local? Quais dados usar? |
| Design do teclado | R4 | [`research/R4-keyboard-design.md`](research/R4-keyboard-design.md) | Grade, métricas, cores, ícones e interação de um teclado de 1080 px de largura. |

---

## 1. Base de código: do zero, com conhecimento portado

**Veredito (R1):** reutilizar uma base aberta não é tecnicamente superior neste ambiente — é
inviável, e no candidato mais promissor a inviabilidade está justamente no componente que
importa.

| Projeto | O que impede o build aqui | Estado da autocorreção |
|---|---|---|
| HeliBoard | Exige NDK 28+ e `compileSdk 37` | **Toda** a qualidade mora em ~33 mil linhas de C++ compiladas por `ndkBuild` |
| FlorisBoard | Exige NDK e versão de AGP/SDK acima da disponível | **Não tem** autocorreção implementada |
| AnySoftKeyboard | Exige NDK 29 | Correção baseada em dicionários próprios e JNI |

A assimetria que orientou a decisão: **o algoritmo e o formato dos dados são livres e
portáveis; só o binário não é.** Portanto: IME escrito do zero em Kotlin, portando o
*conhecimento* do pipeline do AOSP LatinIME — sem copiar árvore de código, sem NDK, sem
dependência de C++.

Consequência prática: o APK final tem entre 3 e 6 MiB e compila em qualquer máquina com JDK 17
e o SDK do Android, sem toolchain nativa.

---

## 2. Plataforma: o que existe de verdade

Antes de escrever uma linha de código foram conferidas, na documentação oficial e no código do
AOSP, as APIs que o briefing assumia existir. As correções que mudaram o código:

| Premissa | Realidade |
|---|---|
| `EditorInfo.IME_FLAG_NO_SUGGESTIONS` | **Não existe** na plataforma. "Sem sugestões" é `TYPE_TEXT_FLAG_NO_SUGGESTIONS` no `inputType`. |
| `InputConnection.checkInputConnectionProxy` | Não existe; o hook é `View.checkInputConnectionProxy(View)`, `@hide`, chamado pelo framework. |
| `InputMethodService.switchInputMethod(InputMethodInfo)` | Não existe. Existem `switchInputMethod(String)` (API 3) e `switchInputMethod(String, InputMethodSubtype)` (**API 28**). |
| `InputMethodManager.SUBTYPE_MODE_VOICE` | **Não é público**. A forma documentada de achar o IME de voz é `getShortcutInputMethodsAndSubtypes()`. |
| `SpellCheckerSession.isSentenceSpellCheckSupported()` | Não existe em nenhuma versão. O que existe é `getSentenceSuggestions(TextInfo[], int)` (API 16). |
| `SuggestionsInfo.SUGGESTIONS_AT_CUROSR` | Não existe. `SuggestionsInfo` só tem as constantes `RESULT_ATTR_*`. |
| Ler `Configuracoes.Secure.ENABLED_INPUT_METHODS` | **Não é legível para apps com `targetSdk` 34+**. Usa-se `InputMethodManager.getEnabledInputMethodList()`. |
| `SpellCheckerSessionParams` é API 33 | É **API 31**. |

Da mesma frente vieram três regras de projeto que estão implementadas no código:

1. **`onStartInput` pode chegar antes de `onCreateInputView`.** Todo acesso à view do teclado a
   partir de `onStartInput` é guardado (`::keyboardView.isInitialized`); sem isso o teclado
   morre com `UninitializedPropertyAccessException` e o sistema volta para o teclado anterior.
2. **Nunca segurar o `InputConnection`.** Cada leitura relê `currentInputConnection` (o campo é
   volátil do framework e pode ter mudado); por isso existe `SessaoDeEntradaAndroid`.
3. **`am force-stop` no pacote do teclado derruba a seleção do IME.** É comportamento do
   sistema, não bug do app: depois de cada recarga é preciso `ime set` de novo.

---

## 3. Google: o que não existe, e por que o motor é nosso

**Veredito (R3), em uma frase:** nenhuma API pública do Google fornece correção ortográfica,
autocorreção ou previsão de próxima palavra para uso **dentro** de um IME.

| API | Pública? | Serve a um IME? | Veredito |
|---|---|---|---|
| `SpellCheckerSession` / `TextServicesManager` | Sim | Granularidade de **sentença**, provedor externo, IPC por consulta, sem frequências | Só como "segunda opinião" opcional (é o que o Expansor faz, desligável) |
| `android.view.textclassifier.TextClassifier` | Sim (API 26) | Não devolve palavras corrigidas nem previsões | Não |
| ML Kit | Sim | Nenhum produto de corretor/teclado; vários exigem Google Play Services | Excluído |
| Cloud Natural Language | Sim | Online, com chave e faturamento | Fora de escopo (e violaria o offline-first) |
| Android System Intelligence / modelos do Gboard | **Não há API** | — | Inexistente |

Consequências que estão no código:

* o motor de sugestão/autocorreção é **nosso**, em Kotlin puro: trie compacta + modelo de
  bigramas + busca de candidatos por custo de edição;
* `SystemSpellCheckerProvider` existe, mas é **suplemento opcional**, assíncrono, com timeout,
  descartado quando a resposta chega tarde (a palavra já mudou) e nunca usado em campo sensível;
* **nenhum endpoint do Google é chamado**, nenhuma chave de API, nenhuma dependência de Play
  Services, nenhum tráfego de rede. O app não declara a permissão `INTERNET`.

> Esta é a limitação honesta do produto: a "integração com o Google" que o briefing descreve não
> existe como API pública. O que existe está documentado acima e foi aproveitado no único ponto
> em que faz sentido — como revisor ortográfico opcional do sistema, nunca como modelo de
> linguagem.

---

## 4. Dados linguísticos

| Fonte | Licença | Uso no Expansor |
|---|---|---|
| [FrequencyWords](https://github.com/hermitdave/FrequencyWords) — OpenSubtitles 2018 (pt-BR e en, listas de 50 mil) | MIT (repositório) sobre dados **CC BY-SA 4.0** | vocabulário + frequência |
| Dicionários do AOSP LatinIME (`en`, `pt_BR`) | Apache 2.0 | enriquecimento (flexões, contrações, nomes próprios) |
| [Tatoeba](https://tatoeba.org/) — sentenças por idioma | CC BY 2.0 FR | bigramas de próxima palavra |

Detalhes de geração, tratamento de contrações inglesas (o FrequencyWords tokeniza `don't` como
`don` + `'t`) e os números medidos estão em `research/R3-autocorrect.md` §3 e
`research/D-LEX-notes.md`. O resultado no APK: **46 000 palavras por idioma** e
**20 992 / 29 265 bigramas**, em 1,9 MB de assets, com carga lida a partir de texto (não de blob
binário) em dezenas de milissegundos, fora da thread principal.

Atribuição obrigatória em [`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md).

---

## 5. Design visual

A especificação de grade, métricas, cores e ícones está em `research/R4-keyboard-design.md`
(original, feita antes das capturas de referência) e foi **recalibrada** com as três capturas do
teclado anterior do usuário — ver [`KEYBOARD_DESIGN.md`](KEYBOARD_DESIGN.md) para os valores
finais, medidos em pixel nas imagens.

---

## 6. O que a pesquisa mudou no produto

1. Base própria em Kotlin, sem NDK, sem código nativo, sem Android Studio.
2. Motor de correção e bigramas local, com dados licenciados e atribuídos.
3. Nenhuma dependência de Google Play Services, nenhuma permissão de rede.
4. `SpellCheckerSession` rebaixado de "motor" para "suplemento opcional".
5. Guardo de ciclo de vida do `InputMethodService` e do `InputConnection` virou requisito de
   código, não recomendação.
