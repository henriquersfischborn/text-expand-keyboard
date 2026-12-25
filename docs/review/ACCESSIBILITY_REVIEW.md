# Revisão de acessibilidade — independência de serviço e usabilidade com TalkBack

> **Nota de leitura (coordenação, posterior a este relatório).** O que foi corrigido desta revisão e o que ficou aberto está no adendo ao fim de [`../AUDIT_REPORT.md`](../AUDIT_REPORT.md) e em [`../TEST_REPORT.md`](../TEST_REPORT.md) §7. O texto abaixo foi preservado como foi escrito pelo revisor.

Revisão de código (somente leitura). **Nada foi executado**: sem `adb`, sem emulador, sem Gradle.
Todas as afirmações abaixo são rastreáveis a `arquivo:linha`. Onde a afirmação da documentação
não pôde ser confirmada por código, está marcado **NÃO VERIFICÁVEL** — e onde o código a
contradiz, está marcado **CONTRADITO**.

Superfície revisada: manifest (main e debug), `VistaDoTeclado.kt`, `DefinicaoDeTecla.kt`,
`LayoutsDoTeclado.kt`, `panels/**`, `TecladoExpansor.kt`, `VistaDaBarraDeFerramentas.kt`, `VistaDaFaixaDeSugestoes.kt`,
`values*/strings_keys.xml`, `docs/ACCESSIBILITY_VALIDATION.md`, `app/build.gradle.kts`,
`androidTest/e2e/TesteDeAcessibilidade.kt` e `TesteDePontaAPontaDoTeclado.kt`.

---

## 0. Veredito curto

A **exigência dura está cumprida**: não existe serviço de acessibilidade, dependência de serviço
de acessibilidade nem permissão de acessibilidade em lugar nenhum do app. A independência é
estrutural, não acidental (nenhum código consulta `AccessibilityManager`), e a vinculação de nós
virtuais é feita por `ExploreByTouchHelper`, que é um *delegate* de `View` — funciona com zero
serviços ligados e não muda comportamento quando um é ligado.

A **segunda exigência (usável com TalkBack) está cumprida pela metade**. Tudo o que é `View` de
verdade está exposto; o que é desenhado em `Canvas` tem nós virtuais; mas existem **três buracos
funcionais** no caminho do leitor de tela (idioma, acentos além do primeiro, e nenhum anúncio de
sugestão/comando) e **um defeito bloqueante** nos campos de busca dos painéis, que hoje não
recebem tecla nenhuma.

| Severidade | Qtd |
|---|---|
| BLOCKER | 1 |
| HIGH | 3 |
| MEDIUM | 5 |
| LOW | 5 |

---

## 1. Serviço / dependência de acessibilidade no repositório

### 1.1 Busca textual (todo o repositório, excluindo `app/build/`)

Padrões procurados: `AccessibilityService`, `accessibilityservice`, `BIND_ACCESSIBILITY`,
`ENABLED_ACCESSIBILITY_SERVICES`, `AccessibilityManager`, `isTouchExplorationEnabled`,
`accessibilityservice.AccessibilityService`.

Resultado — **apenas documentação**, nenhuma linha de código:

| Arquivo:linha | O que é |
|---|---|
| `docs/ACCESSIBILITY_VALIDATION.md:7` | texto: "Nada no produto usa `AccessibilityService`" |
| `docs/ACCESSIBILITY_VALIDATION.md:25-27` | texto: "Nenhum `<service>` com …" |
| `docs/PRIVACY.md:12` | tabela: "Usa acessibilidade? Não." |
| `docs/research/R2-android-platform.md:4` | escopo da pesquisa |
| `docs/research/R4-keyboard-design.md:900` | nota: TalkBack é serviço do sistema, não do app |

**Não existe** nenhuma ocorrência em `app/src/main`, `app/src/debug`, `app/src/androidTest`,
`app/src/test`, `*.gradle.kts`, `gradle/`, `tools/`.

### 1.2 Manifest

`app/src/main/AndroidManifest.xml`

| Linha | Declaração |
|---|---|
| `:11` | `<uses-permission android:name="android.permission.VIBRATE" />` — **única permissão própria** |
| `:44-55` | único `<service>`: `.ime.TecladoExpansor`, `android:permission="android.permission.BIND_INPUT_METHOD"`, filtro `android.view.InputMethod`, meta-data `@xml/method` |
| `:31-42` | `.ui.AtividadePrincipal` (launcher) |
| `app/src/debug/AndroidManifest.xml:7-12` | só a activity de teste `AtividadeDeTesteDeDigitacao`, sem permissão |

Manifest **mesclado do release** (`app/build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml`):

| Linha | Permissão |
|---|---|
| `:18` | `android.permission.VIBRATE` |
| `:24` | `com.expansor.keyboard.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (gerada pelo `androidx.core`, assinatura própria, não é de acessibilidade) |

→ **Achado L1**: o APK final tem **duas** permissões, não uma. A documentação (§1) afirma "uma
única permissão". É inofensivo (permissão de assinatura criada pelo AndroidX), mas a frase está
incorreta.

Sem `queries`, sem `<uses-feature>` de acessibilidade, sem `accessibility-service` em
`res/xml/` (o único XML de serviço é `res/xml/method.xml`, um `<input-method>` com dois subtypes
de teclado).

### 1.3 Dependências

`app/build.gradle.kts:115-146`. A única dependência relacionada a acessibilidade é
`androidx.customview:customview:1.1.0` (`:119`), que fornece `ExploreByTouchHelper` — um
`AccessibilityDelegateCompat` de `View`, **não** um serviço. Não há `talkback`, `accessibility`
SDK, A11y Suite nem nada equivalente.

### 1.4 Independência estrutural (o que garante a exigência do dono)

* Nenhum código pergunta se um serviço está ligado (`AccessibilityManager` e
  `isTouchExplorationEnabled` não aparecem em `app/src`). Logo o comportamento com acessibilidade
  desligada é **idêntico** ao comportamento com ela ligada — não há ramo condicionado.
* `VistaDoTeclado.onTouchEvent` (`VistaDoTeclado.kt:393-422`) não depende de acessibilidade; o
  `dispatchHoverEvent` (`:810-811`) só repassa ao helper e cai no `super` quando ninguém está
  consumindo hover.
* `keyTouchHelper.invalidateRoot()` é guardado por `ViewCompat.isAttachedToWindow` (`:201`);
  publicar nós sem serviço é trabalho desprezível, não bloqueante.
* O IME é `InputMethodService` com `BIND_INPUT_METHOD` (`AndroidManifest.xml:48`), o mesmo modelo
  do Gboard.

**Conclusão da seção 1: nenhum serviço, nenhuma dependência de serviço, nenhuma permissão de
acessibilidade. A restrição dura do projeto está satisfeita.**

---

## 2. Cobertura de `descreverTecla` e das ações por tecla

`descreverTecla` (`VistaDoTeclado.kt:829-852`) cobre **todos os 18 valores** de `SpecialKey`
(`DefinicaoDeTecla.kt:13-32`). Todas as strings `key_desc_*` referenciadas existem nos dois idiomas
(`values/strings_keys.xml:9-29` e `values-en/strings_keys.xml:6-23`) — conferi uma a uma, sem
faltantes.

### 2.1 Por valor de `SpecialKey`

| `SpecialKey` | Aparece em layout? | Descrição falada | Clique | Long-click |
|---|---|---|---|---|
| `SHIFT` | sim, `LayoutsDoTeclado.kt:88` | `key_desc_shift` / `key_desc_caps` (`VistaDoTeclado.kt:832-833`) | `ACTION_CLICK` (`:747`) | — (não se aplica) |
| `BACKSPACE` | sim, `:90`, `:142`, `:152`, `:185` | `key_desc_backspace` (`:834`) | ok | **não exposto**: a repetição por toque contínuo existe (`:443-456`) mas não há `ACTION_LONG_CLICK` |
| `ENTER` | sim, `enterKey()` `:212-219` | `key_desc_enter` (`:835`) | ok | — |
| `SPACE` | sim, `:128`, `:167`, `:190` | `key_desc_space` (`:836`) | ok | **não exposto**: o toque longo troca de idioma (`:457-462`, `:609-618`) sem `ACTION_LONG_CLICK` nem menção na descrição |
| `ALPHA` | sim, `:160`, `:187` | `key_desc_letters` (`:837`) | ok | — |
| `SYMBOLS_PAGE_1` | sim, `:117`, `:150`, `:183` | `key_desc_symbols` (`:838`) | ok | — |
| `SYMBOLS_PAGE_2` | sim, `:140` | `key_desc_more_symbols` (`:839`) | ok | — |
| `NUMERIC_PAD` | sim, `:166` | `key_desc_numbers` (`:840`) | ok | — |
| `EMOJI` | sim, `:126` | `key_desc_emoji` (`:843`) | ok | — |
| `LANGUAGE` | **não** — só pelo toque longo no espaço (`TecladoExpansor.kt:436`) | `key_desc_language` (`:844`) | **inalcançável** | ver HIGH-1 |
| `COMMANDS` | **não** — toolbar tem descrição própria (`VistaDaBarraDeFerramentas.kt:88`) | branch morta (`:845`) | via toolbar | — |
| `CLIPBOARD` | **não** — toolbar (`VistaDaBarraDeFerramentas.kt:91`) | branch morta (`:846`) | via toolbar | — |
| `TOOLS` | **não** — nenhuma tecla emite, nenhum botão da toolbar | branch morta (`:847`) | **o painel de ferramentas não é alcançável por caminho nenhum** (`TecladoExpansor.kt:682-689` só é chamado em `:439`, que nenhuma tecla dispara) | ver M4 |
| `VOICE` | **não** — toolbar (`VistaDaBarraDeFerramentas.kt:92`) | branch morta (`:848`) | via toolbar | — |
| `UNDO_CORRECTION` | **não** — o "Desfazer" é o chip da faixa (`VistaDaFaixaDeSugestoes.kt:94-100`) | branch morta (`:849`) | via chip | — |
| `CURSOR_LEFT` | sim, `:162`, `:169`, `:188` | `key_desc_cursor_left` (`:841`) | ok | — |
| `CURSOR_RIGHT` | sim, `:169`, `:191` | `key_desc_cursor_right` (`:842`) | ok | — |
| `NONE` | sim, só como `SPACER` (`LayoutsDoTeclado.kt:108-113`) | **string vazia** (`VistaDoTeclado.kt:850`) | excluída dos nós (`:727`) | — |

### 2.2 Por estilo de tecla

| `KeyStyle` | Descrição | Ação |
|---|---|---|
| `CHARACTER` | `key_desc_char` com o rótulo (`:830`) — inclui o número, a letra maiúscula deslocada e todo símbolo (`=`, `√`, `©`, `•`…) | `ACTION_CLICK` ok |
| `FUNCTION` | vem do `SpecialKey` — `?123`, `=\<`, `1234`, `ABC`, `<`, `>` têm descrição correta | ok |
| `SPACE` | `key_desc_space` | ok, long-press perdido (acima) |
| `ACTION` | `key_desc_enter` — **mas o rótulo visível é outra coisa**: "Buscar", "Enviar", "OK", "Próximo", "Ir" (`LayoutsDoTeclado.kt:205-210`) | ok |
| `SPACER` | vazio (`:850`), corretamente fora da árvore (`:727`) | — |

### 2.3 Chaves que caem em ramo genérico ou sem recurso

* **`SpecialKey.NONE` → `""`** (`VistaDoTeclado.kt:850`) — único ramo vazio de `descreverTecla`. Hoje
  inofensivo (só `SPACER`, que é excluída em `:727`), mas é uma descrição vazia latente se algum
  dia uma tecla `NONE` virar visível. **LOW (L2)**.
* Nenhuma outra chave cai em ramo genérico. Nenhuma tecla visível fica com descrição vazia.
* Rótulos **sem recurso de string** (não afetam descrição, afetam idioma na tela):
  `LayoutsDoTeclado.kt:205-210` ("Buscar"/"Enviar"/"OK"/"Próximo"/"Ir") e `ListPanels.kt:310`
  ("Limpar"). **MEDIUM (M1)**.

---

## 3. Elementos interativos inalcançáveis ao leitor de tela

### 3.1 Teclado (`VistaDoTeclado.kt`)

Bem coberto: `ExploreByTouchHelper` em `:710-808`, delegate em `:814-816`, `onFocusChanged`
repassado em `:818-821`, `dispatchHoverEvent` em `:810-811`, um nó por tecla com descrição,
limites, `clickable`, `focusable`, `enabled` e `ACTION_CLICK` (`:742-754`).

O que **não** é alcançável:

* **HIGH-1 — trocar de idioma.** `SpecialKey.LANGUAGE` não existe em layout nenhum
  (`LayoutsDoTeclado.kt` inteiro); o único gatilho é o toque longo na barra de espaço
  (`TecladoExpansor.kt:436` ← `VistaDoTeclado.kt:609-618`). O nó do espaço não oferece
  `ACTION_LONG_CLICK` (só teclas com `alternates`, `:748-750`) e a descrição "Espaço" não
  menciona o gesto. Com TalkBack, o gesto de toque longo é consumido pelo serviço e nunca chega a
  `onTouchEvent`. **Não há como trocar de idioma pelo teclado com leitor de tela.**
* **HIGH-2 — acentos além do primeiro.** O popup só abre por ponteiro físico (`:439-442` →
  `fireLongPress` `:605-629`); com exploração por toque o evento nunca chega. O caminho de leitor
  de tela é `ACTION_LONG_CLICK` → `alternates.first()` (`:796-804`). Consequência: de
  `á à â ã ä å` só `á` é alcançável; `ã` — o acento que o produto existe para corrigir — **não
  é**. Idem `ç` vs `ć`, `õ`, `ø`, `ü`, `ñ` vs nada.
* **MEDIUM-5 — estado do shift.** `descreverTecla` devolve `key_desc_shift` sempre que
  `capsLock == false` (`:832-833`); shift momentâneo ligado e desligado falam igual. Nenhum nó
  define `isSelected`/`isChecked`/`stateDescription`.
* **MEDIUM-5 — backspace contínuo** (`:443-456`) e **arrastar o cursor na barra de espaço**
  (`:485-504`): gestos sem ação de acessibilidade equivalente (o cursor tem as teclas `<`/`>`,
  então o impacto é baixo).

### 3.2 Barra de ferramentas (`VistaDaBarraDeFerramentas.kt`)

São `View` reais com `contentDescription` (`:84-94`: `key_desc_commands`, `key_desc_open_app`,
`key_desc_settings`, `key_desc_clipboard`, `key_desc_voice`), `clickable` e `focusable`.
**Totalmente alcançável.** Nada pendente além de `setDescription` (`:96-98`), que é código morto
(**LOW, L5**).

### 3.3 Faixa de sugestões (`VistaDaFaixaDeSugestoes.kt`)

Chips são `TextView` com `contentDescription` igual ao texto (`:149-157`, listener em `:51`).
Alcançáveis e ativáveis. **Mas não há anúncio nenhum** — ver HIGH-3.
Detalhe menor: `isFocusable = false` (`:138`) não remove o chip da árvore (foco de acessibilidade
é independente de foco de teclado), então isso não é um problema.

### 3.4 Grade de emojis (`VistaDoPainelDeEmoji.kt`)

`ExploreByTouchHelper` próprio (`:533-585`), um nó por célula **visível** (`:539-551`), descrição
"Inserir <nome>" (`:394-398`, `strings_emoji.xml:20`), `ACTION_CLICK` (`:567`). Rolagem por ação
de acessibilidade funciona porque a grade sobrescreve `computeVerticalScrollRange/Extent/Offset`
(`:647-651`) e invalida a raiz em `onScrollChanged` (`:672-675`) — o `View.performAccessibilityAction`
padrão deriva de `canScrollVertically()`, que por sua vez usa esses três métodos.
Pendências: as abas de categoria (`:256-279`) são `TextView` alcançáveis mas **não expõem qual
está selecionada** (**LOW/MEDIUM, M4**).

### 3.5 Painéis: campos de busca — **BLOCKER**

O ponto mais grave da revisão, e ele é dos dois lados (funcional e acessibilidade):

* `TecladoExpansor.togglePanel` faz `keyboardView.visibility = View.GONE` (`TecladoExpansor.kt:718`) e só
  a restaura em `closePanel` (`:730`). Nenhum outro ponto do código mostra as teclas com um painel
  aberto.
* Os campos de busca dependem inteiramente das teclas: `VistaDoPainelDeEmoji.acceptsText` (`:410`) e
  `CommandPanelView.acceptsText` (`ListPanels.kt:268`) só devolvem `true` quando o campo foi
  ativado, e a digitação chega por `DestinoDeTextoDoPainel` (`TecladoExpansor.kt:372-392`, `:398-445`).
* Ou seja: tocar em "Pesquisar emoji" (`VistaDoPainelDeEmoji.kt:200`) ou no campo de busca de comandos
  (`ListPanels.kt:192`) liga o modo de busca, mas **as teclas estão `GONE`** — nenhum caractere
  chega. O campo fica com o cursor desenhado (`VistaDoPainelDeEmoji.kt:308-312`) e nada acontece; a
  única saída é a aba, o ✕ ou fechar o painel.
* Como nó de acessibilidade o campo **é** anunciado (`contentDescription` em
  `VistaDoPainelDeEmoji.kt:320`, `hint` em `ListPanels.kt:189`) e é clicável — o que torna a armadilha
  pior: o TalkBack anuncia um campo que, ao ser ativado, não aceita entrada e não anuncia nada.

Isso contradiz `docs/ACCESSIBILITY_VALIDATION.md:120-124` (ver §4, item 16/17).

### 3.6 Formulário de variáveis (`VistaDoFormularioDeVariaveis.kt`)

Diferente dos painéis: ele é adicionado acima do `contentFrame` (`TecladoExpansor.kt:275-282`) e o
teclado **continua visível**, então digitar funciona (`acceptsText = isShowing`, `:190`).
Rótulos, chips e o botão de confirmação são `View` reais (`:119-127`, `:139-153`, `:69-73`).
**Mas o estado é só visual**: a variável em foco é indicada por cor + um `|` no texto
(`:135-140`), sem `stateDescription` nem anúncio; e o valor digitado só muda o texto do chip e a
pré-visualização (`:158-160`), sem `liveRegion`. Um usuário de TalkBack digita às cegas — ouve
"Tecla a, Tecla n, Tecla a" e não ouve "ana" (HIGH-3).

### 3.7 Hosts sem descrição (`ExploreByTouchHelper` sem `onPopulateNodeForHost`)

Nenhum dos dois helpers sobrescreve `onPopulateNodeForHost` (`grep` sem ocorrências), e as duas
views host são `isClickable`/`isFocusable` (`VistaDoTeclado.kt:155-157`;
`VistaDoPainelDeEmoji.kt:604-608`). Resultado: dois nós focáveis sem rótulo na árvore — o próprio
`docs/ACCESSIBILITY_VALIDATION.md:62` registra `android.view.View desc='' … children=44`.
**MEDIUM (M3)**: o TalkBack pode parar num elemento "em branco".

---

## 4. Auditoria afirmação-por-afirmação de `docs/ACCESSIBILITY_VALIDATION.md`

| # | Afirmação (linha) | Veredito | Evidência |
|---|---|---|---|
| 1 | "Uma única permissão: `VIBRATE`" (`:20-24`) | **PARCIAL** | `AndroidManifest.xml:11` é a única declarada; o APK mesclado tem duas (`merged_manifest/.../release/AndroidManifest.xml:18,24`). A segunda é gerada pelo AndroidX, não é de acessibilidade. **LOW (L1)** |
| 2 | "Nenhum `<service>` `AccessibilityService`, nenhuma referência textual em `app/src/main`/`app/src/debug`" (`:25-28`) | **CONFIRMADA** | único `<service>` é `AndroidManifest.xml:44-55`; grep não acha `AccessibilityService` em código, só em docs |
| 3 | "Verificado em execução … com todos os serviços de acessibilidade desligados" (`:39-41`) | **NÃO VERIFICÁVEL** nesta revisão (proibido executar) — mas **estruturalmente plausível**: nenhum código condiciona comportamento a acessibilidade |
| 4 | "No Moto G47 … funciona exatamente igual" (`:43-44`) | **NÃO VERIFICÁVEL** | `TEST_REPORT.md` §1 diz "não executada (sem acesso ao aparelho)" |
| 5 | "Um nó virtual por tecla, com descrição, **limites, estado** e ações" (`:50-52`) | **PARCIAL** | descrição/limites/ações: `VistaDoTeclado.kt:742-754`. **"Estado" não existe**: nenhum nó define `isSelected`, `isChecked` ou `stateDescription`; shift ligado fala igual a desligado (`:832-833`) |
| 6 | "44 nós para as teclas visíveis" (`:61-75`) | **CONSISTENTE** | 10 números + 10 + 9 + (shift + 7 + backspace = 9) + 6 = 44, com as 2 `SPACER` da linha ASDF excluídas (`VistaDoTeclado.kt:727`). Não reexecutei o probe |
| 7 | "Cada nó é clickable, focusable, enabled, com `ACTION_CLICK`" (`:76-77`) | **CONFIRMADA** | `VistaDoTeclado.kt:743-747` (`enabled = interactive`) |
| 8 | "teclas com acentos carregam também `ACTION_LONG_CLICK`" (`:77`) | **CONFIRMADA** | `:748-750`, apenas `alternates.isNotEmpty()` → 9 letras (`LayoutsDoTeclado.kt:18-28`) |
| 9 | "A barra de ícones publica um nó por botão com descrição em linguagem natural" (`:78-80`) | **CONFIRMADA** | `VistaDaBarraDeFerramentas.kt:84-94`; botão de voz só existe com IME de voz instalado (`:62`) |
| 10 | "descrição vem de recursos de string … teclado fala o idioma do aparelho" (`:81-84`) | **PARCIAL** | verdade para as teclas (`values/strings_keys.xml`, `values-en/strings_keys.xml`); mas "Buscar/Enviar/OK/Próximo/Ir" (`LayoutsDoTeclado.kt:205-210`) e "Limpar" (`ListPanels.kt:310`) são literais em pt; e `resourceConfigurations += pt-rBR, en` (`build.gradle.kts:36`) faz qualquer outro locale cair no português. **LOW (L3)** |
| 11 | Tabela de descrições especiais (`:86-101`) | **CONFIRMADA com ressalvas** | os 18 `SpecialKey` têm branch (`:829-852`) e as strings existem nos dois idiomas. Ressalva: a linha "idioma → Trocar idioma" sugere uma tecla que **não existe** em layout nenhum; e "enter → Enter" esconde a divergência com o rótulo visível ("Buscar" etc.). **M1** |
| 12 | "Enquanto o popup está aberto, `getVisibleVirtualViews` devolve os itens em vez das teclas" (`:105-107`) | **CONFIRMADA** | `VistaDoTeclado.kt:721-729` |
| 13 | "cada item com descrição = caractere, limites individuais e `ACTION_CLICK`" (`:107-108`) | **CONFIRMADA** | `:756-774`, `:776-787` |
| 14 | "o teste `longPressExposesTheAccentChoices` … é assim que se prova que o popup é alcançável por leitor de tela" (`:108-109`) | **CONTRADITO** | o teste injeta `input swipe` (`TesteDePontaAPontaDoTeclado.kt:129`) — gesto bruto de shell, que o TalkBack nunca emite. Com exploração por toque, o gesto é consumido pelo serviço e o popup não abre (`VistaDoTeclado.kt:439-442`). O teste prova que **os nós existem durante um toque real**, não que um leitor de tela os alcança. Ver **HIGH-2** |
| 15 | "`ACTION_LONG_CLICK` insere o primeiro acento" (`:111-113`) | **CONFIRMADA** | `:796-804`; porém sem `TYPE_VIEW_TEXT_CHANGED`/anúncio e sem `sendEventForVirtualView` no ramo |
| 16 | "Faixa de sugestões: chips são `TextView` com `contentDescription` = rótulo; alcançáveis e ativáveis" (`:116-118`) | **CONFIRMADA** | `VistaDaFaixaDeSugestoes.kt:149-157`, listener em `:51` |
| 17 | "Painéis … são views normais, portanto expostas pelo framework" (`:119-120`) | **VERDADEIRO mas enganoso** | a exposição existe; **a função não**: as teclas estão `GONE` com painel aberto, então os campos de busca não recebem entrada (**BLOCKER**) |
| 18 | "Painel de emojis: grade em `Canvas` publica nós virtuais próprios, um por emoji visível" (`:121-122`) | **CONFIRMADA** | `VistaDoPainelDeEmoji.kt:533-585` |
| 19 | "Formulário de variáveis: rótulos e chips são views normais; o campo é `TextView` editável por teclado" (`:123-124`) | **CONFIRMADA** | `VistaDoFormularioDeVariaveis.kt` + teclado visível (`TecladoExpansor.kt:275-302`); falta só a exposição de estado/anúncio |
| 20 | "Painéis (comandos, área de transferência, **ferramentas**, variáveis)" (`:119`) | **CONTRADITO** | o painel de ferramentas não é alcançável: nenhuma tecla emite `SpecialKey.TOOLS` e a toolbar não tem botão para ele (`TecladoExpansor.kt:682-689`, `:439`) |
| 21 | §3 — comandos de reprodução (`:130-143`) | **NÃO VERIFICÁVEL** (execução proibida) | — |
| 22 | §3 — "`uiautomator dump` não serve, o IME nunca é a janela ativa" (`:145-149`) | **PLAUSÍVEL / não verificável** | condiz com `TesteDeAcessibilidade.kt:46-58`, que percorre `uiAutomation.windows` |
| 23 | §4 — "TalkBack não foi executado" (`:155-157`) | **HONESTA** | — |
| 24 | §4 — "a busca de emoji (campo de texto) não foi exercitada com leitor de tela" (`:162-164`) | **SUBESTIMA o problema** | não é só "não exercitada": é **impossível** hoje (**BLOCKER**) |
| 25 | §4 — limites de foco do popup e ordem de foco (`:158-161`) | **HONESTA**, e o limite maior não está listado | falta citar: idioma inalcançável (HIGH-1), acentos além do primeiro inalcançáveis (HIGH-2), nenhum anúncio de sugestão/comando (HIGH-3) |

---

## 5. Achados por severidade

### BLOCKER

**B1 — Campos de busca dos painéis não recebem entrada nenhuma (e são armadilha de leitor de tela).**
`TecladoExpansor.kt:718` (`keyboardView.visibility = View.GONE` ao abrir qualquer painel) +
`VistaDoPainelDeEmoji.kt:195-206, 283-288, 410` + `ListPanels.kt:185-193, 268`. Ativar "Pesquisar emoji"
ou o campo de busca de comandos liga `acceptsText` sem que exista tecla para alimentá-lo. O nó é
anunciado e clicável, mas a ativação não produz nada — e `VistaDoPainelDeEmoji.kt:320` também não é
`liveRegion`, então nem o eco do que (não) foi digitado chega.

### HIGH

**H1 — Trocar de idioma é inalcançável com leitor de tela.**
`SpecialKey.LANGUAGE` não existe em nenhum layout (`LayoutsDoTeclado.kt`), o único gatilho é o
toque longo no espaço (`TecladoExpansor.kt:436` ← `VistaDoTeclado.kt:457-462, 609-618`), e o nó do
espaço não oferece `ACTION_LONG_CLICK` (`:748-750`) nem o descreve (`:836`). A tabela de
`docs/ACCESSIBILITY_VALIDATION.md:100` ("idioma → Trocar idioma") descreve uma tecla que não
existe.

**H2 — Acentos além do primeiro são inalcançáveis com leitor de tela.**
`VistaDoTeclado.kt:439-442, 605-629` (popup só por ponteiro) e `:796-804` (`ACTION_LONG_CLICK`
devolve `alternates.first()`). `ã`, `â`, `à`, `ä`, `å`, `õ`, `ç→ć`, `ü` ficam sem caminho. O
teste citado como prova usa injeção bruta (`TesteDePontaAPontaDoTeclado.kt:129`), não um leitor de tela.

**H3 — Nada é anunciado: não existe região viva em nenhum lugar do app.**
`grep` de `accessibilityLiveRegion`, `announceForAccessibility`, `stateDescription` e
`TYPE_ANNOUNCEMENT` em `app/src` retorna **zero** ocorrências. Consequências: o chip de comando
pendente ("Expandir /bomdia") e o chip "Desfazer" aparecem mudos (`TecladoExpansor.kt:558-587`,
`VistaDaFaixaDeSugestoes.kt:79-110`) — é uma decisão que o usuário cego não fica sabendo que precisa
tomar; e no formulário de variáveis o valor digitado não é falado
(`VistaDoFormularioDeVariaveis.kt:130-170, 192-198`). Não há `contentDescription` que compense: os nós
mudam, mas ninguém os anuncia.

### MEDIUM

* **M1** — Tecla Enter: descrição falada fixa em `key_desc_enter` (`VistaDoTeclado.kt:835`) contra
  rótulo visível localizado só em português e fora de recursos (`LayoutsDoTeclado.kt:205-210`).
  Um usuário de TalkBack em inglês ouve "Enter" e vê "Buscar"; quem enxerga em inglês lê
  português.
* **M2** — Estado do shift não exposto (`VistaDoTeclado.kt:832-833`; sem
  `isChecked`/`stateDescription`).
* **M3** — Hosts focáveis sem rótulo: `VistaDoTeclado` (`:155-157`) e `EmojiGridView`
  (`VistaDoPainelDeEmoji.kt:604-608`), sem `onPopulateNodeForHost`.
* **M4** — Abas de emoji sem estado de seleção (`VistaDoPainelDeEmoji.kt:256-279`) e "Limpar" da área
  de transferência como literal pt sem `contentDescription` (`ListPanels.kt:309-319`).
* **M5** — Ações de gesto sem equivalente de acessibilidade: repetição do backspace
  (`VistaDoTeclado.kt:443-456`) e cursor por arrasto no espaço (`:485-504`).

### LOW

* **L1** — "Uma única permissão" (`docs/ACCESSIBILITY_VALIDATION.md:23`): o APK mesclado tem
  duas (`merged_manifest/.../release/AndroidManifest.xml:24`, gerada pelo AndroidX).
* **L2** — `descreverTecla(NONE)` devolve `""` (`VistaDoTeclado.kt:850`): descrição vazia latente.
* **L3** — "o teclado fala o idioma do aparelho" (`docs/ACCESSIBILITY_VALIDATION.md:82-84`):
  `resourceConfigurations` limitado a `pt-rBR`/`en` (`app/build.gradle.kts:36`).
* **L4** — Célula de emoji sem nome no catálogo cai na descrição = glifo puro
  (`VistaDoPainelDeEmoji.kt:395-398`).
* **L5** — `VistaDaBarraDeFerramentas.setDescription` (`VistaDaBarraDeFerramentas.kt:96-98`) é código morto.

---

## 6. Correções mínimas sugeridas (ordem de custo/benefício)

1. **B1**: manter o `VistaDoTeclado` visível com painel aberto (ou dar ao painel um meio próprio de
   entrada) e decidir explicitamente qual dos dois — hoje o `DestinoDeTextoDoPainel` é código morto na
   prática. Enquanto não for corrigido, remover/desabilitar os campos de busca para a armadilha
   não ser anunciada.
2. **H1**: adicionar `ACTION_LONG_CLICK` ao nó do espaço (e ao menos uma tecla `LANGUAGE` em
   algum layout), com `stateDescription` dizendo o idioma atual.
3. **H2**: expor as opções de acento como ação de acessibilidade própria (por exemplo
   `addAction` com um id customizado que abre o popup e o mantém aberto), ou dar uma tecla
   "acentos" que cicla em `alternates`.
4. **H3**: `accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE` nos chips da faixa e na
   pré-visualização do formulário; `announceForAccessibility` no valor digitado.
5. **M1/M2/M3**: descrição do Enter derivada do recurso da ação do editor; `stateDescription`
   no shift; `onPopulateNodeForHost` nos dois hosts.
6. **Doc**: corrigir `ACCESSIBILITY_VALIDATION.md` §1 (duas permissões), §2.1 ("estado" não
   existe), §2.2 (o teste prova publicação de nós, não alcançabilidade por leitor de tela),
   §2.3 (painel de ferramentas inalcançável) e §4 (a busca de emoji não é "não exercitada", é
   impossível).
