# R2 — Plataforma Android (pesquisa oficial) para um IME nativo

**Alvo:** Moto G47 (Android 15 / Motorola), `minSdk 26`, `compileSdk 35`, JDK 17, AGP 8.7.3, Kotlin 2.0.21.
**Escopo:** `InputMethodService` nativo, sem `AccessibilityService`, offline-first, privacy-first.
**Data:** 2026. Todos os níveis de API abaixo foram conferidos na documentação oficial (`developer.android.com/reference`) e no código-fonte AOSP (`android.googlesource.com`, branch `main` e tags de release). Onde a premissa do briefing estava errada, há uma **correção explícita** (ver §0).

---

## 0. Correções de premissa (leia antes de codar)

| Premissa do briefing | Realidade verificada | Fonte |
|---|---|---|
| `InputConnection.checkInputConnectionProxy` | **Não existe em `InputConnection`.** O hook de proxy é `View.checkInputConnectionProxy(View)` (`frameworks/base/core/java/android/view/View.java`), `@hide`/`@UnsupportedAppUsage`, sobrescrito por `WebView`. Um IME nunca chama isso — o framework chama ao decidir se uma View pode ser o editor servido (`InputMethodManager.hasServedByInputMethodLocked`). | AOSP `View.java:17532`, `InputMethodManager.java:990,1057` |
| `EditorInfo.IME_FLAG_NO_SUGGESTIONS` | **Não existe.** O framework só tem: `IME_FLAG_NO_PERSONALIZED_LEARNING` (26), `IME_FLAG_NO_FULLSCREEN` (11), `IME_FLAG_NAVIGATE_PREVIOUS/NEXT` (11), `IME_FLAG_NO_EXTRACT_UI` (3, desencorajado), `IME_FLAG_NO_ACCESSORY_ACTION` (11), `IME_FLAG_NO_ENTER_ACTION` (3), `IME_FLAG_FORCE_ASCII` (16). Para "sem sugestões" usa-se `TYPE_TEXT_FLAG_NO_SUGGESTIONS` (**em `inputType`**, API 5, `0x00080000`). `IME_FLAG_NO_SUGGESTIONS` só existe em bibliotecas de terceiros/AndroidX-like, não na plataforma. | AOSP `EditorInfo.java` (main), `InputType` reference |
| `InputMethodService.switchInputMethod(InputMethodInfo)` | **Não existe.** As assinaturas públicas são `switchInputMethod(String id)` (API 3) e `switchInputMethod(String, InputMethodSubtype)` (**API 28**). | reference `InputMethodService` |
| `InputMethodInfo.getSubtypeAt(0).mode == SUBTYPE_MODE_VOICE` | `SUBTYPE_MODE_VOICE` **não é público** — é `private static final String SUBTYPE_MODE_VOICE = "voice"` em `InputMethodManager`. `SUBTYPE_MODE_KEYBOARD` também é privado em `InputMethodSubtype`. A forma documentada de achar o IME de voz é `InputMethodManager.getShortcutInputMethodsAndSubtypes()` (API 11). | AOSP `InputMethodManager.java:306,4495`, `InputMethodSubtype.java:83` |
| `SpellCheckerSession.isSentenceSpellCheckSupported()` | **Não existe** em nenhuma versão (checado `main`, `android-13.0.0_r1`, `android-8.0.0_r1` e a reference atual). O que existe é `getSentenceSuggestions(TextInfo[], int)` (API 16). | AOSP histórico + reference |
| `SuggestionsInfo.SUGGESTIONS_AT_CUROSR` / `SUGGESTIONS_AT_LEXICAL` | **Não existem.** `SuggestionsInfo` só tem `RESULT_ATTR_IN_THE_DICTIONARY`, `RESULT_ATTR_LOOKS_LIKE_TYPO`, `RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS`, `RESULT_ATTR_LOOKS_LIKE_GRAMMAR_ERROR`, `RESULT_ATTR_DONT_SHOW_UI_FOR_SUGGESTIONS`. Não há distinção pública "no cursor" vs "lexical". | AOSP `SuggestionsInfo.java`, reference |
| `SpellCheckerSessionParams` é API 33 | É **API 31** (Android 12), junto com `newSpellCheckerSession(SpellCheckerSessionParams, Executor, Listener)` (31). O overload antigo é API 14. | reference `TextServicesManager` |
| `InputMethodManager.setInputMethod` é o caminho para trocar de IME | Está **deprecated na API 28**; a recomendação oficial é `InputMethodService.switchInputMethod(...)`. `showSoftInput(View,int,ResultReceiver)` foi **deprecated na API 36**. | reference `InputMethodManager` |
| Ler `Configuracoes.Secure.ENABLED_INPUT_METHODS` para saber o que está habilitado | **Não é legível para apps com `targetSdk 34+`** (texto oficial: *"This setting is not readable to the app targeting API level 34 or higher. use `InputMethodManager.getEnabledInputMethodList()` instead."*). `DEFAULT_INPUT_METHOD` continua legível. | reference `Configuracoes.Secure` |
| `InputMethodService.onEvaluateFullscreenMode` é deprecated | **Não está marcado como deprecated** na reference nem no AOSP `main`. Mas `updateFullscreenMode()`, citado no próprio javadoc, **não é público** (`void`, package-private) — o javadoc aponta para um método que o app não pode chamar (bug de doc conhecido). | AOSP `InputMethodService.java:2275-2295`, reference |

---

## 1. Ciclo de vida do `InputMethodService` e práticas corretas

### 1.1 Ordem real dos callbacks (extraída do AOSP, não de blog)

`InputMethodService.doStartInput()` (`InputMethodService.java` ~3487) executa, nesta ordem:

1. se `!restarting && mInputStarted` → **`doFinishInput()`** (ou seja: `onFinishInput` do editor anterior vem **antes** do `onStartInput` do novo);
2. `mStartedInputConnection = ic`, `mInputEditorInfo = editorInfo`, `initialize()`;
3. **`onStartInput(editorInfo, restarting)`**;
4. se a janela do IME está visível:
   - se o soft input foi pedido → **`onStartInputView(editorInfo, restarting)`** e depois `startExtractingText(true)`;
   - senão, se o candidates view está visível → `onStartCandidatesView(...)`.

Regras práticas:

- **`onStartInput`** = "novo cliente/editor" (o `InputConnection` já existe, mas a view pode nem estar criada). Use para validar `EditorInfo` e preparar estado (política de campo, dicionário, expansões).
- **`onStartInputView`** = "a view está sendo mostrada". É o lugar certo para aplicar layout/tema e resetar composição visual. É chamado **a cada vez que o teclado aparece**, mesmo no mesmo campo (ex.: usuário fecha e reabre).
- **`restarting == true`** significa "mesmo editor, texto mudou" (o app chamou `restartInput`). Não recrie views nem zere histórico de digitação nesse caso.
- **`onFinishInput()`** — o default do framework faz `getCurrentInputConnection()?.finishComposingText()`. Se você sobrescrever **sem chamar `super`**, deixa composing text órfão no app (bug clássico: sublinhado permanente em campos do Chrome/WhatsApp).
- **`onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)`** — chamado "whether or not the input method has requested extracted text updates". `candidatesStart/End` = `-1` quando não há composing. É o sinal para cancelar sugestões pendentes e reagir a movimento de cursor (inclusive toque do usuário no meio do texto).
- **`onUpdateCursorAnchorInfo(CursorAnchorInfo)`** (API 21) — posição do cursor em coordenadas de tela, para popups flutuantes. Não é garantido em todo app (WebView costuma não enviar). Precisa de `ic.requestCursorUpdates(...)` quando quiser atualizações contínuas.
- **`onConfigureWindow(Window win, boolean isFullscreen, boolean isCandidatesOnly)`** (API 3) — chamado antes de exibir; útil para forçar `win.setLayout(MATCH_PARENT, WRAP_CONTENT)`.
- **`onEvaluateInputViewShown()`** — controla se a view aparece (default: só se não há teclado físico exposto). Para um teclado sempre-visível, mantenha o default.

### 1.2 inputView vs candidatesView

- `onCreateInputView()` — chamado **uma vez**; devolva a hierarquia do teclado. Guarde a referência e **reuse** (não infle de novo a cada `onStartInputView`).
- `onCreateCandidatesView()` / `setCandidatesViewShown(boolean)` / `setCandidatesView(View)` — faixa de sugestões. `onCreateCandidatesView()` retorna `null` por default. **Não** use para o teclado: o candidates view fica acima do input view e não recebe o mesmo tratamento de insets.
- **Recomendação para o Expansor:** um único `onCreateInputView()` com o teclado + a faixa de sugestões/palavras dentro da mesma view (evita o custo e as peculiaridades do candidates frame). Só use candidates view se precisar de altura dinâmica gerenciada pelo sistema.

### 1.3 Fullscreen / extract mode (paisagem, telas pequenas)

Fatos verificados:

- `onEvaluateFullscreenMode()` default: **fullscreen apenas em `ORIENTATION_LANDSCAPE`**, e **nunca** se `EditorInfo.imeOptions & IME_FLAG_NO_FULLSCREEN != 0` ou se a janela do app está em retrato (`EditorInfo.internalImeOptions & IME_INTERNAL_FLAG_APP_WINDOW_PORTRAIT`, interno).
- `setExtractViewShown(boolean)` só tem efeito quando `isFullscreenMode() == true` (`isExtractViewShown() = mIsFullscreen && !mExtractViewHidden`).
- Em fullscreen, `onComputeInsets()` **não é chamado** ("since in that case the application is left as-is behind the input method").
- O extract view, se você sobrescrever `onCreateExtractTextView()`, **precisa** conter um `ExtractEditText` com id `android.R.id.inputExtractEditText`; senão não funciona.
- `IME_FLAG_NO_EXTRACT_UI` (API 3) está **desencorajado na própria doc**: *"use `IME_FLAG_NO_FULLSCREEN` instead for a better experience. Using this flag is discouraged and it may become deprecated in the future."*
- `onEvaluateFullscreenMode` **não** é deprecated, mas `updateFullscreenMode()` (mencionado no javadoc) **não é público**.

**Decisão recomendada para o Expansor:** sobrescrever `onEvaluateFullscreenMode() = false` (nunca fullscreen, nunca extract), compensando com **layout compacto em paisagem** (teclado de ~45% da altura, sem sugestões). Isso dá comportamento determinístico no Moto G47 e elimina três problemas de uma vez: extract view que o usuário não pediu, insets imprevisíveis em paisagem e divergência de seleção entre `ExtractEditText` e o campo real. Trade-off: em paisagem com um campo de texto de uma linha no topo, o teclado pode cobrir o campo — mitigação é altura reduzida e não fullscreen (que é o que Gboard/SwiftKey modernos fazem).

### 1.4 Código: esqueleto correto

```kotlin
class TecladoExpansor : InputMethodService() {

    private var inputView: KeyboardRootView? = null
    private var policy: FieldPolicy = FieldPolicy.Default

    /** Chamado uma única vez: crie e guarde. */
    override fun onCreateInputView(): View =
        inputView ?: KeyboardRootView(this).also { inputView = it }

    override fun onCreate() {
        super.onCreate()
        // carregar expansões do disco (DataStore/shared prefs) de forma preguiçosa e barata
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        // NÃO mexa no InputConnection aqui: a view pode não existir ainda.
        policy = FieldPolicy.of(attribute)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        policy = FieldPolicy.of(info)
        inputView?.applyPolicy(policy)   // layout, sugestões on/off, tecla de ação
    }

    override fun onFinishInput() {
        // super chama ic.finishComposingText(): essencial
        super.onFinishInput()
        inputView?.clearComposingState()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int,
        newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,
                                candidatesStart, candidatesEnd)
        // cursor mudou: descarte sugestões pendentes e revalide o estado do expansor
        inputView?.onSelectionChanged(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
    }

    /** Nunca fullscreen / nunca extract view. */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onConfigureWindow(win: Window, isFullscreen: Boolean, isCandidatesOnly: Boolean) {
        super.onConfigureWindow(win, isFullscreen, isCandidatesOnly)
        win.setLayout(MATCH_PARENT, WRAP_CONTENT)
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        // Sem área transparente: content == visible, para o app redimensionar exatamente.
        if (!isFullscreenMode) outInsets.contentTopInsets = outInsets.visibleTopInsets
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_VISIBLE
    }
}
```

Notas de `onComputeInsets` (`InputMethodService.Insets`, **não deprecated** na reference atual):
- `visibleTopInsets` = onde a UI visível começa (usado para "abaixo disso é teclado");
- `contentTopInsets` = onde o app deve ser redimensionado/panado (mude com parcimônia: cada mudança causa resize/pan do app);
- `touchableInsets` + `touchableRegion` = para teclados com cantos transparentes. `TOUCHABLE_INSETS_VISIBLE` é o default e serve bem a um teclado retangular.
- `getInputMethodWindowRecommendedHeight()` está **deprecated na API 29** e o AOSP loga *"is deprecated and now always returns 0"* — não use.

---

## 2. Correção de `InputConnection`

### 2.1 Regra de validade (por que "sempre revalidar")

O contrato do framework é explícito: **todo** método mutante devolve `false` quando a conexão morreu — o javadoc repete "`false` if the input connection is no longer valid" em `commitText`, `setComposingText`, `setComposingRegion`, `deleteSurroundingText`, `sendKeyEvent`, `performEditorAction`, `beginBatchEdit`, etc.

Detalhe **code-accurate** que muita gente erra: em `InputMethodService`, depois de `onFinishInput()` o campo `mStartedInputConnection` é anulado, **mas** `getCurrentInputConnection()` ainda pode devolver o `mInputConnection` antigo até `unbindInput()`:

```java
// InputMethodService.java:2130
public InputConnection getCurrentInputConnection() {
    InputConnection ic = mStartedInputConnection;
    if (ic != null) return ic;
    return mInputConnection;     // <- pode ser uma conexão morta, entre onFinishInput e unbindInput
}
```

Portanto: `getCurrentInputConnection() != null` **não** é prova de validade. Padrão seguro:

```kotlin
/** Executa `block` só se houver uma sessão de edição viva e o campo for o mesmo. */
private inline fun withLiveConnection(expectFieldId: Int? = null, block: (InputConnection) -> Unit) {
    val ic = currentInputConnection ?: return
    val info = currentInputEditorInfo ?: return          // null após onFinishInput
    if (expectFieldId != null && info.fieldId != expectFieldId) return
    block(ic)
}
```

Complementos:
- Nunca guarde `InputConnection` em campo de longa duração; pegue sempre via `currentInputConnection` no momento do uso.
- `fieldId` (`EditorInfo.fieldId`, API 3) é o identificador do campo dentro da janela — mude de `fieldId` ou `packageName` ⇒ trate como outro campo.
- `InputConnection.closeConnection()` (API 24) existe, mas **não** chame: quem fecha é o framework.

### 2.2 Leitura de texto

```kotlin
val before = ic.getTextBeforeCursor(50, 0)      // null se inválida; pode vir truncado
val after  = ic.getTextAfterCursor(50, 0)
val sel    = ic.getSelectedText(0)              // null se não há seleção
```
- `getTextBeforeCursor/AfterCursor(int n, int flags)` (API 3): `flags` = 0 ou `GET_TEXT_WITH_STYLES`. Devolvem `CharSequence?` — **`null` quando a conexão morreu**; nunca assuma não-nulo (Kotlin: são plataforma, trate como nulável).
- Não há garantia de que devolvem exatamente `n` caracteres; trate como "até n".
- Em **WebView/Chrome** e em **Compose/Flutter** a leitura pode ser lenta (IPC/ponte) — peça o mínimo necessário e nunca dentro de `onDraw`.

### 2.3 Semântica de escrita — tabela

| Chamada | API | O que faz | Quando usar |
|---|---|---|---|
| `commitText(text, newCursorPos)` | 3 | substitui o **composing** atual (se houver) e move o cursor; se não há composing, insere na seleção/cursor | texto final (expansão, palavra escolhida) |
| `setComposingText(text, newCursorPos)` | 3 | marca/atualiza composing (sublinhado); o app pode consultar | prévia de palavra/expansão em andamento |
| `setComposingRegion(start, end)` | 9 | marca um trecho existente como composing. **"This has no impact on the cursor/selection position"** | destacar texto do app (ex.: palavra sob o cursor) |
| `finishComposingText()` | 3 | encerra o composing; o texto vira texto normal | ao sair do campo, ao trocar de candidato |
| `commitCorrection(CorrectionInfo)` | 11 | corrige o que foi commitado antes (autocorreção "esperta") | opcional; poucos apps honram |
| `deleteSurroundingText(before, after)` | 3 | apaga N **unidades UTF-16** antes/depois | apagar gatilho ASCII |
| `deleteSurroundingTextInCodePoints(before, after)` | **24** | idem, contando **code points** | apagar gatilho com emoji/não-BMP |
| `sendKeyEvent(KeyEvent)` | 3 | simula tecla | enter/backspace; **pouco confiável** (§2.5) |
| `performEditorAction(actionId)` | 3 | dispara ação do editor (`IME_ACTION_*`) | botão "buscar/enviar/próximo" |
| `beginBatchEdit()` / `endBatchEdit()` | 3 | agrupa mudanças, evita flicker | **sempre** em try/finally |
| `requestCursorUpdates(mode)` | 21 | pede `CursorAnchorInfo` | popups flutuantes |

Duas advertências **textuais** que importam para o expansor:

- `commitText`: *"this means you can't position the cursor within the text, because the editor can make modifications to the text you are providing so it is not possible to correctly specify locations there."* → para deixar o cursor **no meio** do texto inserido, use a técnica de dois commits (§5.3).
- `beginBatchEdit`: *"Be sure to call `endBatchEdit()` for each call to this, or you may block updates in the editor."* Composing/edição travada em apps como WebView é sintoma típico de batch edit não balanceado.

### 2.4 `deleteSurroundingText` vs `deleteSurroundingTextInCodePoints` (API 24+ = sempre no nosso `minSdk 26`)

- `deleteSurroundingText(n, 0)` conta **unidades UTF-16**. Se você mesmo calculou `n` a partir do texto que leu com `getTextBeforeCursor`, o valor é **exato**, mesmo com emoji antes do cursor. O risco real é outro: apps com `InputConnection` próprio (Compose, Flutter, WebView, editores de código) com implementações que erram surrogates.
- `deleteSurroundingTextInCodePoints(n, 0)` conta **code points**: é a variante segura quando o trecho apagado pode conter pares substitutos (emoji). Implementação padrão (`BaseInputConnection`) faz fallback correto; algumas implementações de terceiros **não** implementam e caem no default, que pode ser um no-op em apps antigos.
- **Estratégia robusta:** leia `getTextBeforeCursor(k, 0)`, calcule o comprimento UTF-16 do gatilho **a partir do texto lido**, apague com `deleteSurroundingText(len, 0)`, **verifique** relendo (`getTextBeforeCursor(1,0)`/comparando), e só se a verificação falhar tente `deleteSurroundingTextInCodePoints`. Sempre dentro de `beginBatchEdit/endBatchEdit`.

### 2.5 `sendKeyEvent` — confiabilidade

`sendKeyEvent` entrega um `KeyEvent` ao app (`View.onKeyDown/onKeyUp` via `InputConnection`). Problemas conhecidos e documentados por comportamento:
- Não passa pelo pipeline de composição: não gera `onUpdateSelection` de forma consistente, pode ser engolido por `TextWatcher`s que tratam `KeyEvent` de forma especial, e em campos com filtros (`InputFilter`) pode ser descartado.
- Para **apagar**, `deleteSurroundingText` é mais confiável; para **inserir**, `commitText`.
- Para **ENTER**, prefira action key (§2.6). `sendKeyEvent(KEYCODE_ENTER)` em campo `TYPE_TEXT_FLAG_MULTI_LINE` normalmente funciona, mas em apps com `imeOptions` de ação pode executar a ação em vez de nova linha.
- `sendKeyEvent` ainda é útil para BACK (fechar teclado em apps legacy) — mas `requestHideSelf(0)` (API 28) é o caminho do IME.

### 2.6 ENTER: newline vs action

- **Campo multilinha** (`TYPE_TEXT_FLAG_MULTI_LINE`) ou `imeOptions & IME_FLAG_NO_ENTER_ACTION != 0` → `commitText("\n", 1)`.
- **Campo de ação** → `sendDefaultEditorAction(fromEnterKey = true)` (API 3, em `InputMethodService`), que respeita `IME_ACTION_*`/`IME_FLAG_NO_ACCESSORY_ACTION` e devolve `false` se não havia ação. Alternativa explícita: `ic.performEditorAction(actionId)`.
- Não invente: se `imeOptions & IME_MASK_ACTION == IME_ACTION_NONE` (ou `IME_NULL`), `sendDefaultEditorAction` não faz nada além de fechar o teclado — trate como "sem ação" na sua UI.

```kotlin
private fun handleEnter(ic: InputConnection, info: EditorInfo) {
    val multiline = (info.inputType and EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE) != 0
    val noEnterAction = (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
    val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
    when {
        multiline || noEnterAction || action == EditorInfo.IME_ACTION_NONE ->
            ic.commitText("\n", 1)
        else -> if (!sendDefaultEditorAction(true)) ic.performEditorAction(action)
    }
}
```

### 2.7 Conexões "proxy" (WebView, Chrome, editores embutidos)

- O proxy é resolvido no **`View`** (`View.checkInputConnectionProxy(View)`, sobrescrito por `WebView`): o editor real é uma View-filha, mas o `InputConnection` vem do `WebView`. `InputMethodManager.hasServedByInputMethodLocked` usa esse hook (`servedView.checkInputConnectionProxy(view)`).
- **Consequência prática para o IME:** você recebe `EditorInfo` com `packageName` do app hospedeiro (ex.: `com.android.chrome`), mas o texto pode estar em um `<textarea>` remoto. `getTextBeforeCursor` funciona, porém: (a) pode ser **null** mesmo com conexão viva; (b) pode vir truncado em campos grandes; (c) `onUpdateCursorAnchorInfo` costuma não chegar. Sempre trate null e caia para um modo conservador (só commit).
- Não há API pública para "detectar proxy". Heurística aceitável: `info.packageName` + comportamento (null em leitura ⇒ modo conservador).

### 2.8 Snippet: substituição segura em torno do cursor

```kotlin
/**
 * Substitui exatamente `beforeLen` unidades UTF-16 imediatamente antes do cursor.
 * Retorna false se a conexão morreu ou se a substituição não pôde ser confirmada.
 */
fun replaceBeforeCursor(ic: InputConnection, beforeLen: Int, replacement: CharSequence): Boolean {
    if (beforeLen <= 0) return false
    ic.beginBatchEdit()
    return try {
        if (!ic.deleteSurroundingText(beforeLen, 0)) return false
        if (!ic.commitText(replacement, 1)) return false
        true
    } finally {
        ic.endBatchEdit()   // NUNCA omitir: sem isso o app congela updates
    }
}
```

---

## 3. `EditorInfo`: máscaras, flags e tabela definitiva de mapeamento

### 3.1 Definição exata de "campo seguro" (secure field)

Base: `InputTypeUtils.java` do **AOSP LatinIME** (a referência canônica que o próprio AOSP usa; equivalente ao que `TextView.isPasswordInputType` faz internamente):

```java
// AOSP: packages/inputmethods/LatinIME/.../InputTypeUtils.java
public static boolean isPasswordInputType(final int inputType) {
    final int maskedInputType = inputType & (TYPE_MASK_CLASS | TYPE_MASK_VARIATION);
    return isTextPasswordInputType(maskedInputType)      // TEXT | TEXT_VARIATION_PASSWORD
        || isWebPasswordInputType(maskedInputType)       // TEXT | TEXT_VARIATION_WEB_PASSWORD
        || isNumberPasswordInputType(maskedInputType);   // NUMBER | NUMBER_VARIATION_PASSWORD
}
public static boolean isVisiblePasswordInputType(final int inputType) {
    return (inputType & (TYPE_MASK_CLASS | TYPE_MASK_VARIATION))
            == (TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
}
```

Em Kotlin, com os nomes que vamos usar no projeto:

```kotlin
object SecureField {
    private const val MASK = EditorInfo.TYPE_MASK_CLASS or EditorInfo.TYPE_MASK_VARIATION

    /** Predicado canônico do AOSP: senha "de verdade" (texto, web, PIN numérico). */
    fun isPasswordInputType(inputType: Int): Boolean {
        val v = inputType and MASK
        return v == (EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD) ||
               v == (EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD) ||
               v == (EditorInfo.TYPE_CLASS_NUMBER or EditorInfo.TYPE_NUMBER_VARIATION_PASSWORD)
    }

    /** Senha visível: o AOSP NÃO a trata como senha; nós tratamos como sensível. */
    fun isVisiblePasswordInputType(inputType: Int): Boolean =
        (inputType and MASK) ==
            (EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)

    /**
     * Predicado "estrito" do Expansor: nunca aprender, nunca sugerir,
     * nunca gravar histórico, nunca ler clipboard, nunca expandir.
     */
    fun isSecure(inputType: Int, imeOptions: Int): Boolean =
        isPasswordInputType(inputType) ||
        isVisiblePasswordInputType(inputType) ||
        (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
}
```

**Sobre `IME_FLAG_NO_PERSONALIZED_LEARNING` (API 26, `0x01000000`)** — texto oficial: *"used to request that the IME should not update any personalized data such as typing history and personalized language model based on what the user typed on this text editing object."* Casos de uso citados na doc: modo anônimo de navegadores/chat, jogos de digitação, apps que já conhecem o conteúdo. **Atenção:** ele proíbe **aprendizado/personalização**, não proíbe sugestões de dicionário. No Expansor vamos tratá-lo como "campo sensível" de qualquer forma, porque o nosso único diferencial é justamente memória de digitação — mais restritivo que a letra da doc, e é a escolha privacy-first correta.

**Trade-off de incluir `VISIBLE_PASSWORD`:** o AOSP não o considera senha (o texto está na tela, por definição). Apps legados frequentemente esquecem de marcar `IME_FLAG_NO_PERSONALIZED_LEARNING`, então incluir `VISIBLE_PASSWORD` no predicado estrito é a única forma de não gravar histórico de campos "senha visível" antigos. Custo: usuário não recebe sugestões num campo que é visível — aceitável.

### 3.2 Flags que realmente existem (valores verificados no AOSP)

**Em `inputType`** (classe/variação em `TYPE_MASK_CLASS = 0x0000000f`, `TYPE_MASK_VARIATION = 0x00000ff0`):

| Constante | Valor | API | Uso no IME |
|---|---|---|---|
| `TYPE_NULL` | `0x0` | 3 | sem edição de texto: mostre UI mínima ou esconda o teclado |
| `TYPE_CLASS_TEXT` | `0x1` | 3 | teclado alfabético |
| `TYPE_CLASS_NUMBER` | `0x2` | 3 | teclado numérico |
| `TYPE_CLASS_PHONE` | `0x3` | 3 | teclado telefônico |
| `TYPE_CLASS_DATETIME` | `0x4` | 3 | data/hora |
| `TYPE_TEXT_FLAG_CAP_CHARACTERS/WORDS/SENTENCES` | `0x1000/0x2000/0x4000` | 3 | auto-capitalização |
| `TYPE_TEXT_FLAG_AUTO_CORRECT` | `0x8000` | 3 | o app **autoriza** autocorreção |
| `TYPE_TEXT_FLAG_AUTO_COMPLETE` | `0x10000` | 3 | o app fornece completions (`onDisplayCompletions`) |
| `TYPE_TEXT_FLAG_MULTI_LINE` | `0x20000` | 3 | ENTER = newline |
| `TYPE_TEXT_FLAG_IME_MULTI_LINE` | `0x40000` | 3 | só em fullscreen/extract |
| `TYPE_TEXT_FLAG_NO_SUGGESTIONS` | `0x80000` | **5** | **o "sem sugestões" que existe** |
| `TYPE_NUMBER_FLAG_DECIMAL/SIGNED` | `0x2000/0x1000` | 3 | vírgula decimal / sinal |
| `TYPE_TEXT_VARIATION_NORMAL` | `0x00` | 3 | texto livre (default) |
| `TYPE_TEXT_VARIATION_URI` | `0x10` | 3 | URL |
| `TYPE_TEXT_VARIATION_EMAIL_ADDRESS` | `0x20` | 3 | e-mail |
| `TYPE_TEXT_VARIATION_EMAIL_SUBJECT` | `0x30` | 3 | assunto |
| `TYPE_TEXT_VARIATION_SHORT_MESSAGE` | `0x40` | 3 | chat/SMS |
| `TYPE_TEXT_VARIATION_LONG_MESSAGE` | `0x50` | 3 | texto longo |
| `TYPE_TEXT_VARIATION_PERSON_NAME` | `0x60` | 3 | nomes |
| `TYPE_TEXT_VARIATION_POSTAL_ADDRESS` | `0x70` | 3 | endereço |
| `TYPE_TEXT_VARIATION_PASSWORD` | `0x80` | 3 | **seguro** |
| `TYPE_TEXT_VARIATION_VISIBLE_PASSWORD` | `0x90` | 3 | **seguro** (por nossa política) |
| `TYPE_TEXT_VARIATION_WEB_EDIT_TEXT` | `0xa0` | 3 | texto genérico de web |
| `TYPE_TEXT_VARIATION_FILTER` | `0xb0` | 3 | filtro (busca incremental) |
| `TYPE_TEXT_VARIATION_PHONETIC` | `0xc0` | 3 | fonético |
| `TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS` | `0xd0` | 11 | e-mail web |
| `TYPE_TEXT_VARIATION_WEB_PASSWORD` | `0xe0` | **11** | **seguro** |
| `TYPE_NUMBER_VARIATION_PASSWORD` | `0x10` | 11 | PIN numérico (seguro) |
| `TYPE_DATETIME_VARIATION_DATE/TIME` | `0x10/0x20` | 3 | data / hora |
| `TYPE_TEXT_FLAG_ENABLE_TEXT_CONVERSION_SUGGESTIONS` | `0x100000` | 33 | sugestões de conversão (JP/CN) — irrelevante |

**Em `imeOptions`:**

| Constante | Valor | API | Efeito |
|---|---|---|---|
| `IME_MASK_ACTION` | `0x000000ff` | 3 | máscara da ação |
| `IME_ACTION_UNSPECIFIED` | `0x0` | 3 | sem ação definida |
| `IME_ACTION_NONE` | `0x1` | 3 | explicitamente sem ação |
| `IME_ACTION_GO/SEARCH/SEND/NEXT/DONE` | `0x2/0x3/0x4/0x5/0x6` | 3 | rótulos/ícones do enter |
| `IME_ACTION_PREVIOUS` | `0x7` | 11 | campo anterior |
| `IME_FLAG_NO_PERSONALIZED_LEARNING` | `0x01000000` | **26** | não aprender/personalizar |
| `IME_FLAG_NO_FULLSCREEN` | `0x02000000` | **11** | nunca fullscreen |
| `IME_FLAG_NAVIGATE_PREVIOUS` | `0x04000000` | 11 | há campo anterior |
| `IME_FLAG_NAVIGATE_NEXT` | `0x08000000` | 11 | há próximo campo |
| `IME_FLAG_NO_EXTRACT_UI` | `0x10000000` | 3 | desencorajado (use NO_FULLSCREEN) |
| `IME_FLAG_NO_ACCESSORY_ACTION` | `0x20000000` | 11 | não mostrar ação como botão acessório |
| `IME_FLAG_NO_ENTER_ACTION` | `0x40000000` | 3 | não substituir ENTER pela ação (multilinha) |
| `IME_FLAG_FORCE_ASCII` | `0x80000000` | 16 | somente ASCII |
| `IME_NULL` | `0x0` | 3 | "nenhuma opção" |

> `IME_MASK_ACTION` já inclui `IME_FLAG_NO_ENTER_ACTION`? **Não.** São bits independentes: teste `(imeOptions and IME_MASK_ACTION)` para a ação e `(imeOptions and IME_FLAG_NO_ENTER_ACTION) != 0` separadamente. Ler `imeOptions` cru como ação é o bug mais comum aqui.

### 3.3 `initialSelStart` / `initialSelEnd` / `fieldId` / `packageName`

- `initialSelStart/End` (API 3): seleção **no momento em que o input começou**. `-1` = desconhecido/não setado (muito comum em WebView). `initialSelStart != initialSelEnd` ⇒ há seleção inicial (o app quer substituir).
- `fieldId` (API 3): id do campo dentro da janela; use para detectar troca de campo sem `onFinishInput`.
- `packageName` (API 3): app hospedeiro — **não** confiável para decidir política de segurança (WebView herda o do app), mas útil para telemetria local/debug.
- `hintText` (3), `label` (3), `actionLabel` (3), `hintLocales` (**24**), `contentMimeTypes` (**25**), `privateImeOptions` (3), `extras` (3).

### 3.4 Tabela definitiva: layout e features por tipo de campo

Legenda: **Exp.** = expansor de atalhos ativo; **Sug.** = faixa de sugestões/dicionário; **Apr.** = aprendizado/histórico local; **Spell** = spell checker (§4); **AutoCaps** = capitalização automática; **Espaço-auto** = inserir espaço após pontuação.

| `inputType` (classe \| variação) | Layout do teclado | Enter | Sug. | Apr. | Spell | AutoCaps | Espaço-auto | Exp. | Observações |
|---|---|---|---|---|---|---|---|---|---|
| `TYPE_NULL` (0) | nenhum / mínimo | nenhum | ✗ | ✗ | ✗ | ✗ | ✗ | ✗ | "sem edição": evite qualquer acesso ao `InputConnection` |
| `TEXT \| NORMAL` | QWERTY completo | ação do `imeOptions` | ✓ | ✓ | ✓ | por flags | ✓ | ✓ | caso padrão |
| `TEXT \| SHORT_MESSAGE` | QWERTY + emoji | ação | ✓ | ✓ | ✓ | por flags (geralmente SENTENCES) | ✗ | ✓ | **caso principal do Expansor** (chat) |
| `TEXT \| LONG_MESSAGE` / `MULTI_LINE` | QWERTY completo | **newline** | ✓ | ✓ | ✓ | por flags | ✓ | ✓ | não use ação; `NO_ENTER_ACTION` costuma vir setado |
| `TEXT \| WEB_EDIT_TEXT` | QWERTY completo | conforme `imeOptions` | ✓ | ✓ | ✓ | por flags | ✓ | ✓ | WebView: leitura pode ser null/lenta |
| `TEXT \| EMAIL_ADDRESS`, `WEB_EMAIL_ADDRESS` | QWERTY com `@` e `.` na linha 1 | ação (NEXT/GO) | ✗ | ✗ | ✗ | ✗ | ✗ | ✗ (ou só gatilhos sem `/`) | `/` conflita com digitação; desative por padrão |
| `TEXT \| URI` | QWERTY com `/`, `.com`, `:` | ação (GO) | ✗ | ✗ | ✗ | ✗ | ✗ | ✗ | idem |
| `TEXT \| PASSWORD`, `WEB_PASSWORD` | QWERTY (sem dicionário) | ação | **✗** | **✗** | **✗** | ✗ | ✗ | **✗** | **campo seguro** |
| `TEXT \| VISIBLE_PASSWORD` | QWERTY | ação | ✗ | **✗** | ✗ | ✗ | ✗ | ✗ | tratado como seguro (§3.1) |
| `TEXT \| FILTER` | QWERTY compacto | ação (SEARCH) | só `CompletionInfo` do app | ✗ | ✗ | ✗ | ✗ | ✗ | buscas incrementais |
| `TEXT \| PERSON_NAME` | QWERTY + maiúsculas | ação (NEXT) | ✓ (nomes) | ✓ | ✗ | WORDS forçado | ✗ | ✓ | |
| `TEXT \| POSTAL_ADDRESS` | QWERTY + números | ação | ✓ | ✓ | ✗ | WORDS | ✗ | ✓ (endereços frequentes) | |
| `TEXT \| EMAIL_SUBJECT` | QWERTY | ação | ✓ | ✓ | ✓ | SENTENCES | ✓ | ✓ | |
| `TEXT \| PHONETIC` | QWERTY sem dicionário | ação | ✗ | ✗ | ✗ | ✗ | ✗ | ✗ | |
| `NUMBER` (opcional `DECIMAL`, `SIGNED`) | numérico (± e vírgula) | ação | ✗ | ✗ | ✗ | ✗ | ✗ | ✗ | sem espaço |
| `NUMBER \| NUMBER_VARIATION_PASSWORD` | numérico | ação | ✗ | **✗** | ✗ | ✗ | ✗ | **✗** | **PIN: campo seguro** |
| `PHONE` | telefone (`+ * # ,`) | ação | ✗ | ✗ | ✗ | ✗ | ✗ | ✗ | |
| `DATETIME` / `DATETIME \| DATE` / `\| TIME` | data/hora (`/`, `:`) | ação | ✗ | ✗ | ✗ | ✗ | ✗ | ✗ | |
| desconhecido | QWERTY (`NORMAL`) | ação | ✓ | ✓ | ✓ | por flags | ✓ | ✓ | **fallback padrão** |

Implementação da política (uma função, sem espalhar `if` pelo teclado):

```kotlin
data class FieldPolicy(
    val layout: Layout,
    val showSuggestions: Boolean,
    val allowLearning: Boolean,
    val spellCheck: Boolean,
    val expanderEnabled: Boolean,
    val enterIsNewline: Boolean,
    val actionId: Int,
    val secure: Boolean,
) {
    enum class Layout { TEXT, EMAIL, URI, NUMBER, PHONE, DATETIME, NONE }

    companion object {
        /** Fallback explícito para quando não há EditorInfo (onCreate/onStartInput sem info). */
        val Default = FieldPolicy(
            layout = Layout.TEXT,
            showSuggestions = false,
            allowLearning = false,
            spellCheck = false,
            expanderEnabled = false,
            enterIsNewline = false,
            actionId = EditorInfo.IME_ACTION_NONE,
            secure = true,          // conservador até sabermos o campo
        )

        fun of(info: EditorInfo?): FieldPolicy {
            if (info == null) return Default
            val t = info.inputType
            val cls = t and EditorInfo.TYPE_MASK_CLASS
            val variation = t and EditorInfo.TYPE_MASK_VARIATION
            val secure = SecureField.isSecure(t, info.imeOptions)

            val layout = when (cls) {
                EditorInfo.TYPE_CLASS_NUMBER -> Layout.NUMBER
                EditorInfo.TYPE_CLASS_PHONE -> Layout.PHONE
                EditorInfo.TYPE_CLASS_DATETIME -> Layout.DATETIME
                EditorInfo.TYPE_CLASS_TEXT -> when (variation) {
                    EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                    EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> Layout.EMAIL
                    EditorInfo.TYPE_TEXT_VARIATION_URI -> Layout.URI
                    else -> Layout.TEXT
                }
                EditorInfo.TYPE_NULL -> Layout.NONE
                else -> Layout.TEXT
            }

            val textField = cls == EditorInfo.TYPE_CLASS_TEXT && !secure
            val noSuggestions = (t and EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
            val dictionaryHostile = variation == EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
                variation == EditorInfo.TYPE_TEXT_VARIATION_URI ||
                variation == EditorInfo.TYPE_TEXT_VARIATION_FILTER ||
                variation == EditorInfo.TYPE_TEXT_VARIATION_PHONETIC

            val showSuggestions = textField && !noSuggestions && !dictionaryHostile
            val multiline = (t and EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE) != 0
            val action = info.imeOptions and EditorInfo.IME_MASK_ACTION

            return FieldPolicy(
                layout = layout,
                showSuggestions = showSuggestions,
                allowLearning = showSuggestions &&
                    (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0,
                spellCheck = showSuggestions,
                expanderEnabled = textField && !dictionaryHostile,
                enterIsNewline = multiline ||
                    (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0 ||
                    action == EditorInfo.IME_ACTION_NONE,
                actionId = action,
                secure = secure,
            )
        }
    }
}
```

---

## 4. Spell checking (correção ortográfica / sugestões de palavras)

### 4.1 Superfície pública real

| Símbolo | API | Observação |
|---|---|---|
| `TextServicesManager.newSpellCheckerSession(Bundle, Locale, SpellCheckerSessionListener, boolean referToSettings)` | **14** | usa `HandlerExecutor(new Handler())` interno ⇒ callback no looper de quem chamou |
| `TextServicesManager.newSpellCheckerSession(SpellCheckerSessionParams, Executor, Listener)` | **31** | executor explícito (não precisa ser main) |
| `TextServicesManager.getEnabledSpellCheckerInfos()` / `getCurrentSpellCheckerInfo()` | 31 | listar/consultar o corretor ativo |
| `SpellCheckerSession.getSentenceSuggestions(TextInfo[], int)` | **16** | **a única forma atual** |
| `SpellCheckerSession.getSuggestions(TextInfo, int)` / `(TextInfo[], int, boolean)` | 14 | **deprecated na 16** |
| `SpellCheckerSession.cancel()` | 15 | cancela tarefas pendentes/em curso |
| `SpellCheckerSession.close()` | 14 | encerra a sessão e libera o binding |
| `SpellCheckerSession.getSpellChecker()` | 14 | devolve `SpellCheckerInfo` |
| `SentenceSuggestionsInfo.getSuggestionsInfoAt(i)` / `getOffsetAt(i)` / `getLengthAt(i)` / `getSuggestionsCount()` | 16 | resultado por palavra |
| `SuggestionsInfo.getSuggestionsAttributes()` / `getSuggestionAt(i)` / `getSuggestionsCount()` / `getSequence()` / `getCookie()` | 14 | atributos: `RESULT_ATTR_*` |
| `TextInfo(CharSequence, int cookie, int sequenceNumber)` | 14 | metadados da consulta |
| `SpellCheckerInfo.getSubtypeAt/Count()`, `SpellCheckerSubtype.getLanguageTag()` (24) / `getLocale()` (11, deprecated 24) | — | introspecção |

**Não existem** (ver §0): `isSentenceSpellCheckSupported()`, `SUGGESTIONS_AT_CURSOR`, `SUGGESTIONS_AT_LEXICAL`.

### 4.2 Threading, cancelamento, custo

- **Entrega de resultados:** sempre no `Executor` que você passar. No overload de API 14, o AOSP cria `new HandlerExecutor(new Handler())` ⇒ **looper da thread chamadora** (main, se você chamar da main). Resultado na main pode causar jank no teclado: use o overload de **API 31 com `Executor` de background** e, abaixo de 31, crie a sessão a partir de um `HandlerThread` próprio (o `Handler()` implícito herda esse looper).
- **Sem timeout na API.** `cancel()` (15) cancela pendentes/em curso; `close()` libera. Padrão: *debounce* 150–250 ms + `cancel()` antes de cada nova consulta + descarte de resultados obsoletos por `cookie`/`sequenceNumber`/`getText()`.
- **Custo:** cada sessão é um **serviço vinculado de outra app** (IPC por consulta). Em GMS o provedor padrão é o corretor do Google. Consultar por palavra a cada tecla é caro; consultar a **frase** após pausa é o desenho certo.
- **Nunca** faça chamadas de spell check no `onDraw` nem com a conexão já inválida (releia o texto que você vai usar para montar o `TextInfo` a partir do seu buffer, não do `InputConnection` no momento do callback).

### 4.3 É o corretor **escolhido pelo sistema**?

Sim — documentado e verificável no AOSP: `TextServicesManager.newSpellCheckerSession(...)` chama `mService.getCurrentSpellChecker(mUserId, null)` (o corretor selecionado em *Configuracoes → System → Languages & input → Spell checker*), e o parâmetro `referToSpellCheckerLanguageSettings` / `setShouldReferToSpellCheckerLanguageSettings(true)` faz a sessão usar o **idioma configurado no sistema** (não o que você pedir), como está escrito no javadoc:

> *"if `referToSpellCheckerLanguageSettings` is true, the session for one of enabled languages in settings will be returned."* — `TextServicesManager.newSpellCheckerSession`

Em aparelho com GMS, o corretor selecionado por padrão é o do Google ⇒ você obtém correções do **dicionário do Google**, com a ressalva de que o texto da frase **sai do processo do seu app** via IPC para o provedor do corretor (que pode, por contrato do `SpellCheckerService`, processar isso localmente ou não — a doc de segurança do framework alerta: *"There are a lot of security issues associated with spell checkers, since they could monitor all the text being sent to them"*).

**Implicação privacy-first:** só chame o spell checker se (a) o campo não for seguro, (b) o usuário habilitou explicitamente nas configurações do Expansor, e (c) você limitar o trecho enviado (a palavra + vizinhas imediatas, não o parágrafo).

### 4.4 Existe API pública do autocorretor / modelo de próxima palavra do Gboard?

**NÃO.** Evidências:

1. Não existe nenhum tipo público em `android.view.textservice`, `android.inputmethodservice` ou `android.text` que exponha modelo de linguagem, predição de próxima palavra ou autocorreção do Gboard. A superfície pública de "text services" é apenas `SpellCheckerService`/`SpellCheckerSession` (correção ortográfica + `RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS`) — `SuggestionsInfo` devolve **strings**, não pontuações nem distribuições.
2. O modelo do Gboard roda **dentro do processo do Gboard** (`com.google.android.inputmethod.latin`), sem `Binder`/`ContentProvider`/service público. IMEs só podem conversar via `InputConnection` do app focado — não há canal IME→IME (o único canal é `switchInputMethod`, que transfere o controle, não os dados).
3. `SpellCheckerSubtype`/`SpellCheckerInfo` só expõem idioma/região/settings — nenhuma capacidade de "predição".
4. `SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS` é o máximo de "confiança" que a plataforma expõe, e é binário.

Consequência para o projeto: qualquer sugestão/predição própria precisa ser **nossa** (léxico local + histórico do usuário, ambos opt-in), ou vir do spell checker do sistema (§4.2). Para o Expansor isso é irrelevante: expansão de atalhos não precisa de modelo de linguagem.

### 4.5 Snippet: cliente de spell check fora da main thread

```kotlin
class SpellCheckerClient(private val context: Context) {

    private var session: SpellCheckerSession? = null   // escrito na HandlerThread: use @Volatile
    private var thread: HandlerThread? = null

    fun start() {
        synchronized(this) { if (session != null || thread != null) return }
        val tsm = context.getSystemService(TextServicesManager::class.java) ?: return
        val listener = object : SpellCheckerSession.SpellCheckerSessionListener {
            override fun onGetSuggestions(results: Array<out SuggestionsInfo>?) { /* legado: ignorar */ }
            override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo>?) {
                // callback na thread do executor/Handler informado — nunca na main (por escolha)
                results?.forEach { ssi ->
                    for (i in 0 until ssi.suggestionsCount) {
                        val info = ssi.getSuggestionsInfoAt(i) ?: continue
                        val offset = ssi.getOffsetAt(i)
                        val length = ssi.getLengthAt(i)
                        val attrs = info.suggestionsAttributes
                        val typo = (attrs and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0
                        val known = (attrs and SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY) != 0
                        val hasRec = (attrs and
                            SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS) != 0
                        // usar offset/length/typo/known/hasRec + info.getSuggestionAt(0..n)
                    }
                }
            }
        }

        // A sessão é criada a partir de uma HandlerThread em ambos os caminhos:
        // no overload de API 14 os callbacks herdam o Looper de quem chamou.
        val bg = HandlerThread("spellcheck").apply { start() }
        thread = bg
        val handler = Handler(bg.looper)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {   // 31+
            val params = SpellCheckerSession.SpellCheckerSessionParams.Builder()
                .setShouldReferToSpellCheckerLanguageSettings(true) // idioma do sistema
                .setSupportedAttributes(
                    SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY or
                    SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO or
                    SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS)
                .build()
            session = tsm.newSpellCheckerSession(params, handler.asExecutor(), listener)
        } else {                                                // 26..30
            handler.post {
                val s = tsm.newSpellCheckerSession(
                    null, null, listener, /* referToSettings = */ true)
                synchronized(this) { session = s }
            }
        }
    }

    /** Debounce: cancele a consulta anterior antes de pedir a próxima. */
    fun request(text: CharSequence, cookie: Int, limit: Int = 5) {
        val s = session ?: return
        s.cancel()
        s.getSentenceSuggestions(arrayOf(TextInfo(text, cookie, 0)), limit)
    }

    fun stop() {
        session?.close(); session = null
        thread?.quitSafely(); thread = null
    }
}
```

> Nota de compatibilidade: `setShouldReferToSpellCheckerLanguageSettings(true)` + `setLocale(null)` é obrigatório — se `shouldReferToSpellCheckerLanguageSettings == false` e `locale == null`, o AOSP lança `IllegalArgumentException` (verificado em `TextServicesManager.java`).

---

## 5. Expansão de texto: padrões seguros

### 5.1 O ciclo correto (e por que "apagar e recommitar" é a única via)

Não existe API de "substituir trecho X por Y" no `InputConnection`. O padrão correto é sempre:

1. **Ler** o trecho candidato com `getTextBeforeCursor(k, 0)` (k = tamanho máximo do gatilho).
2. **Verificar** localmente (regex/match do gatilho ancorado **no fim** do texto lido).
3. **Calcular** o comprimento exato em **unidades UTF-16** do texto a apagar, a partir do que foi lido (nunca do literal do gatilho).
4. `beginBatchEdit()` → `deleteSurroundingText(len, 0)` → `commitText(expansão, 1)` → `endBatchEdit()` em `finally`.
5. **Verificar** o resultado (relendo) apenas se você depende dele; se a conexão morreu, aborte silenciosamente.

### 5.2 Multi-codepoint / emoji

- `deleteSurroundingText` conta **unidades UTF-16**. `"😀"` tem `length == 2`. Se você calcular por `codePointCount`, apaga metade do par substituto ⇒ caractere inválido no campo (o `Editable` aceita, e o app mostra ``).
- Regra: **sempre** derive o comprimento de `text.length` (Kotlin `CharSequence.length`) do texto realmente lido, e não de `codePointCount`.
- Se o gatilho configurado pelo usuário contiver emoji (ex.: `/🔥`), `text.length` continua correto. Use `deleteSurroundingTextInCodePoints` (API 24+) apenas como **fallback** para apps cujo `InputConnection` próprio quebra com surrogates — e nesse caso passe `codePointCount`, não `length`.
- Gatilho que começa/termina com espaço (`" /bomdia "`): cuidado com `TYPE_TEXT_FLAG_NO_SUGGESTIONS`/autocorreção inserindo espaço — mantenha o expansor fora do caminho de `setComposingText`.

### 5.3 Restaurar o cursor dentro do texto expandido

`commitText` **não** permite posicionar o cursor no meio (limitação documentada, §2.3). Técnica oficialmente compatível: **commitar em duas partes**, de trás para frente.

```kotlin
/**
 * Insere `text` e deixa o cursor em `caretOffset` (unidades UTF-16 a partir do início do texto).
 * Truque: commita a cauda primeiro (cursor vai para o fim), depois o prefixo com
 * newCursorPosition = 0, que posiciona o cursor imediatamente ANTES do texto commitado.
 */
fun commitWithCaret(ic: InputConnection, text: CharSequence, caretOffset: Int): Boolean {
    val off = caretOffset.coerceIn(0, text.length)
    if (off == text.length) return ic.commitText(text, 1)
    if (off == 0) return ic.commitText(text, 0)
    val head = text.subSequence(0, off)
    val tail = text.subSequence(off, text.length)
    ic.beginBatchEdit()
    return try {
        ic.commitText(tail, 1)       // cursor depois da cauda
        ic.commitText(head, 0)       // cursor antes do prefixo => entre os dois
    } finally {
        ic.endBatchEdit()
    }
}
```

Alternativa (quando o app não coopera): `setComposingText(expansão, 1)` + `setComposingRegion(start, end)` **não** reposiciona o cursor (a doc é explícita: *"This has no impact on the cursor/selection position"*), então **não** conte com ela para restaurar cursor.

### 5.4 Armadilhas reais

| Armadilha | Efeito | Mitigação |
|---|---|---|
| `InputConnection` obsoleta entre `onFinishInput` e `unbindInput` | `getCurrentInputConnection()` devolve objeto morto; operações retornam `false`/no-op | revalide com `currentInputEditorInfo != null` + `fieldId` (§2.1) |
| App mudou o texto entre leitura e deleção | você apaga o trecho errado | revalide relendo imediatamente antes de apagar; compare o sufixo lido |
| `endBatchEdit` não chamado (exceção) | editor bloqueia updates; teclado "trava" | `try/finally`, sem exceções saindo do bloco |
| Batch edit aninhado com o app (o app também faz batch) | contagem de `endBatchEdit` desbalanceada | mantenha um único nível de batch por operação |
| Expansão em `TYPE_TEXT_VARIATION_URI`/`EMAIL` | o gatilho `/` é digitado como texto normal, mas conflita com o layout e o app pode reescrever | desabilite o expansor nessas variações (tabela §3.4) |
| Undo do app (Ctrl+Z / "desfazer" do Gboard) | não existe API de undo no `InputConnection` | não tente "desfazer" via delete+commit; ofereça histórico próprio |
| Campo com `InputFilter` (ex.: limite de 120 chars em SMS) | texto commitado é truncado silenciosamente | releia e mostre aviso quando a expansão não couber |

---

## 6. Troca de teclado e entrada de voz

### 6.1 Trocar de IME — caminho oficial

| API | Onde | API level | Status |
|---|---|---|---|
| `InputMethodService.switchInputMethod(String id)` | IME | **3** | **recomendado** |
| `InputMethodService.switchInputMethod(String id, InputMethodSubtype subtype)` | IME | **28** | recomendado p/ subtipo específico |
| `InputMethodService.switchToNextInputMethod(boolean onlyCurrentIme)` | IME | **28** | recomendado |
| `InputMethodService.switchToPreviousInputMethod()` | IME | **28** | recomendado |
| `InputMethodService.shouldOfferSwitchingToNextInputMethod()` | IME | **28** | para decidir se mostra a tecla 🌐 |
| `InputMethodManager.setInputMethod(IBinder, String)` | app | 3 | **deprecated 28** ("use `InputMethodService.switchInputMethod`") |
| `InputMethodManager.setInputMethodAndSubtype(IBinder, String, InputMethodSubtype)` | app | 11 | **deprecated 28** |
| `InputMethodManager.switchToNextInputMethod(IBinder, boolean)` | app | 16 | **deprecated 28** |
| `InputMethodManager.showInputMethodPicker()` | app (ou IME) | 3 | funciona; requer `FEATURE_INPUT_METHODS` |

```kotlin
// Tecla 🌐 do nosso teclado
private fun onGlobeKey() {
    // Só oferece se houver para onde ir
    if (shouldOfferSwitchingToNextInputMethod()) {
        switchToNextInputMethod(false)   // false = considera todos os IMEs habilitados
    } else {
        getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
    }
}

// Ir direto para um IME específico (ex.: app de configuração quer abrir nosso teclado)
private fun goToIme(imi: InputMethodInfo) {
    switchInputMethod(imi.id)                       // API 3
    // ou, com subtipo: switchInputMethod(imi.id, subtype)  // API 28
}
```

### 6.2 Detectar um IME de voz

- **Forma documentada:** `InputMethodManager.getShortcutInputMethodsAndSubtypes()` (API 11) — devolve um `Map<InputMethodInfo, List<InputMethodSubtype>>`; no AOSP, o método devolve exatamente o IME que tem subtipo com `mode == "voice"` (`InputMethodManager.java:4495-4510`). É o mesmo caminho que o sistema usa para a tecla de voz.
- `SUBTYPE_MODE_VOICE` **é privado** (`private static final String SUBTYPE_MODE_VOICE = "voice"`). Para checar manualmente, compare `subtype.getMode() == "voice"` com literal próprio (documente o motivo).

```kotlin
fun findVoiceIme(imm: InputMethodManager): Pair<InputMethodInfo, InputMethodSubtype>? {
    val map = imm.shortcutInputMethodsAndSubtypes ?: return null
    for ((imi, subtypes) in map) {
        val s = subtypes.firstOrNull { it.mode == "voice" } ?: continue
        return imi to s
    }
    return null
}

// Trocar para ele (volta sozinho ao terminar, se o IME for "auxiliary")
fun openVoiceIme() {
    val imm = getSystemService(InputMethodManager::class.java) ?: return
    val (imi, subtype) = findVoiceIme(imm) ?: run { openVoiceFallback(); return }
    if (Build.VERSION.SDK_INT >= 28) switchInputMethod(imi.id, subtype)
}
```

Sobre "auxiliary IMEs": um IME declarado como auxiliar (`android:isAuxiliary="true"` no elemento `<subtype>` da metadata — o framework lê esse atributo em `InputMethodInfo` e o expõe em `InputMethodSubtype.isAuxiliary()`) é feito para uso pontual (voz) e o sistema **volta ao IME anterior** quando a sessão termina. É por isso que `shouldOfferSwitchingToNextInputMethod()` não deve listá-lo como "próximo"; o atributo `<input-method android:supportsSwitchingToNextInputMethod="...">` controla se o nosso IME participa do ciclo 🌐.

### 6.3 `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` a partir do IME — é sensato?

Fatos:

- **Tecnicamente possível**, mas requer `Manifest.permission.RECORD_AUDIO` (runtime) — e um IME **não tem Activity** para pedir a permissão no fluxo normal. Você precisaria de uma Activity de configuração para conceder antes; sem isso, todo request falha.
- Lançar a UI do reconhecedor a partir do IME exige `FLAG_ACTIVITY_NEW_TASK` (o IME não tem task), e a Activity de voz aparece por cima do app do usuário — UX ruim e frágil (o usuário pode voltar, o app pode perder foco, o campo pode mudar).
- **Privacidade:** a doc oficial do `SpeechRecognizer` diz textualmente: *"The implementation of this API is likely to stream audio to remote servers to perform speech recognition. As such this API is not intended to be used for continuous recognition"*. `RecognizerIntent.EXTRA_PREFER_OFFLINE` é apenas **preferência**, não garantia.
- Threading: *"This class's methods must be invoked only from the main application thread"* e *"the caller MUST invoke `destroy()`"*.
- `SpeechRecognizer.createOnDeviceSpeechRecognizer(Context)` (API 31) está **deprecated** na API atual, com nota "Use `SpeechRecognizer.createSpeechRecognizer(Context)` with `RecognizerIntent.EXTRA_PREFER_OFFLINE` instead".

**Recomendação oficial/defensável para o Expansor:** *não* implemente voz dentro do IME. O caminho recomendado é a **troca para o IME de voz** via `getShortcutInputMethodsAndSubtypes()` + `switchInputMethod(imi.id, subtype)` — o usuário usa o mecanismo de voz do próprio sistema (Gboard/Google), com as permissões e o consentimento que ele já deu, e o sistema volta ao nosso teclado ao final. Se algum dia for indispensável voz embutida, use `SpeechRecognizer` (não `RecognizerIntent`) com `EXTRA_PREFER_OFFLINE`, deixando explícito na UI que pode haver áudio enviado a servidores — o que conflita com o requisito offline-first, portanto fora do escopo.

---

## 7. Habilitar/selecionar o IME a partir de uma Activity normal

### 7.1 Intents e telas do sistema

| Item | API | Observação |
|---|---|---|
| `Configuracoes.ACTION_INPUT_METHOD_SETTINGS` | **3** | tela "Teclados e entrada" — é onde o usuário **habilita** o IME |
| `Configuracoes.ACTION_INPUT_METHOD_SUBTYPE_SETTINGS` | **11** | subtipos; pode receber `EXTRA_INPUT_METHOD_ID` (**11**, valor `"input_method_id"`) |
| `InputMethodManager.showInputMethodPicker()` | 3 | mostra o seletor (troca); só *escolhe* entre habilitados |
| `PackageManager.FEATURE_INPUT_METHODS` | 3 | checar com `hasSystemFeature` antes |

Fluxo de onboarding correto (dois passos distintos, e **não** há como pular o passo 1 por API pública):
1. **Habilitar** — só pela tela do sistema (`ACTION_INPUT_METHOD_SETTINGS`) ou por ADB/root. Não existe API pública para habilitar um IME silenciosamente.
2. **Selecionar** — `showInputMethodPicker()` (o usuário toca) ou, quando já habilitado, `InputMethodService.switchInputMethod` a partir do próprio IME.

```kotlin
fun openImeEnableScreen(activity: Activity) {
    val i = Intent(Configuracoes.ACTION_INPUT_METHOD_SETTINGS)
    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    activity.startActivity(i)
}

fun openSubtypeSettings(activity: Activity, imeId: String) {
    val i = Intent(Configuracoes.ACTION_INPUT_METHOD_SUBTYPE_SETTINGS)
        .putExtra(Configuracoes.EXTRA_INPUT_METHOD_ID, imeId)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    activity.startActivity(i)
}

fun showPicker(context: Context) {
    val imm = context.getSystemService(InputMethodManager::class.java) ?: return
    if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_INPUT_METHODS)) {
        imm.showInputMethodPicker()
    }
}
```

### 7.2 Como verificar "habilitado" e "ativo"

```kotlin
data class ImeState(val installed: List<InputMethodInfo>, val enabled: List<InputMethodInfo>, val activeId: String?)

fun readImeState(context: Context): ImeState {
    val imm = context.getSystemService(InputMethodManager::class.java) ?: return ImeState(emptyList(), emptyList(), null)
    val installed = imm.inputMethodList            // getInputMethodList()  — API 3
    val enabled = imm.enabledInputMethodList       // getEnabledInputMethodList() — API 3
    val activeId: String? = if (Build.VERSION.SDK_INT >= 34) {
        imm.currentInputMethodInfo?.id             // getCurrentInputMethodInfo() — API 34
    } else {
        // leitura legível mesmo com targetSdk 34+ (só ENABLED_INPUT_METHODS é bloqueado)
        Configuracoes.Secure.getString(context.contentResolver, Configuracoes.Secure.DEFAULT_INPUT_METHOD)
    }
    return ImeState(installed, enabled, activeId)
}

val isOurImeEnabled: Boolean
    get() = readImeState(ctx).enabled.any { it.id == "${ctx.packageName}/${TecladoExpansor::class.java.name}" }
```

- `getInputMethodList()` (API 3): **instalados**; `getEnabledInputMethodList()` (API 3): **habilitados**; `getEnabledInputMethodSubtypeList(imi, allowsImplicitlyEnabledSubtypes)` (API 11): subtipos.
- `getCurrentInputMethodInfo()` **existe e é API 34** (verificado). Para 26–33, use `Configuracoes.Secure.DEFAULT_INPUT_METHOD`, que continua legível.
- **`Configuracoes.Secure.ENABLED_INPUT_METHODS` NÃO é legível com `targetSdk 34+`** — texto oficial na reference. Não use; use `getEnabledInputMethodList()`.

### 7.3 Package visibility (Android 11+)

- `getInputMethodList()`, `getEnabledInputMethodList()` e `showInputMethodPicker()` funcionam **sem** `QUERY_ALL_PACKAGES`: os dados vêm do `InputMethodManagerService` (processo do sistema), não de uma query do seu app ao `PackageManager`.
- Regra de visibilidade automática relevante e documentada: *"Any app that receives input from your app. This case applies only when your app provides input as an input method editor."* Ou seja, **o app hospedeiro (o editor) é visível para o nosso IME** — o que permite, por exemplo, `getApplicationInfo`/label do app focado, se necessário.
- Se em algum momento você precisar resolver **outro IME** por pacote (ex.: checar se o Google Voice Typing está instalado), declare a query:

```xml
<queries>
    <intent>
        <action android:name="android.view.InputMethod" />
    </intent>
</queries>
```
- **Nunca** declare `QUERY_ALL_PACKAGES` — desnecessário e restrito por política do Play.

---

## 8. Especificidades Motorola / Android 15 que podem quebrar um IME

### 8.1 Manifest (obrigatório; a doc oficial do IME mostra exatamente isto)

```xml
<service
    android:name=".ime.TecladoExpansor"
    android:label="@string/ime_name"
    android:permission="android.permission.BIND_INPUT_METHOD"
    android:exported="true">
    <intent-filter>
        <action android:name="android.view.InputMethod" />
    </intent-filter>
    <meta-data
        android:name="android.view.im"
        android:resource="@xml/method" />
</service>
```

- `android:permission="android.permission.BIND_INPUT_METHOD"` — sem ele o sistema não vincula; o serviço é vinculado **pelo sistema** (permissão de assinatura), não por apps.
- `<meta-data android:name="android.view.im">` aponta para um XML com `<input-method>` + `<subtype>` (locale/mode/`isAuxiliary`).
- `android:exported="true"` é **obrigatório desde `targetSdk 31`** para serviços com intent-filter — declarar explicitamente evita `Installation failed` (Android 14 é ainda mais rígido com componentes exportados sem permissão explícita).
- Não há requisito novo de API 34/35 para IMEs além dos acima. O que a API 34 exige é `foregroundServiceType` **se** você usar FGS (§8.3) e receivers com flag de export.

### 8.2 Processo morto / `force-stop` / gestão agressiva

- **Comportamento do sistema (não bug da Motorola):** `am force-stop <pacote do IME>` remove o app do estado "habilitado" e o sistema volta ao IME default anterior (no G47, o Gboard). Isso está consolidado na memória do projeto e é reproduzível em emulador.
- Para testar morte de processo **sem** perder a seleção do teclado: `adb shell am crash <pacote>` (derruba o processo; o framework rebinda e chama `onCreate`/`onStartInput` de novo).
- Como sobreviver a morte de processo: todo estado precisa ser **reconstruível a partir do disco** e revalidado em `onStartInput`. Nunca dependa de campos estáticos (`object`/`companion`) para o estado da sessão: após o kill eles voltam ao default enquanto o app do usuário ainda está com o campo focado.
- **O IME pode ser morto a qualquer momento** — inclusive entre `onStartInputView` e a primeira tecla. Mantenha o caminho de reconstrução barato (< ~16 ms) e sem I/O de rede.
- `onTrimMemory(level)` (via `ComponentCallbacks`) e `onLowMemory`: libere caches de sugestões e bitmaps; mantenha as expansões em memória (são pequenas) para não reabrir disco a cada tecla.

### 8.3 SharedPreferences vs DataStore no processo do IME

- O IME é um **serviço de longa duração, iniciado pelo sistema**, sem UI própria. Ambos funcionam, mas:
  - `SharedPreferences` com `apply()`: seguro e barato; `commit()` bloqueia a main thread (evite no caminho de tecla).
  - **DataStore (Preferences/Proto) é `Flow`-based, com I/O em `Dispatchers.IO`** — melhor para leitura/escrita consistentes e para não bloquear a main. Custo: primeira leitura é assíncrona, então o teclado precisa de um **cache em memória** carregado no `onCreate` (ou preguiçosamente no primeiro `onStartInputView`) para não bloquear a exibição.
- Recomendação: **DataStore + cache imutável em memória** (um `Map<String, String>` ou índice por prefixo), recarregado por `Flow` quando o usuário edita as expansões. Sem `CoroutineScope` preso ao serviço sem cancelamento — use um escopo cancelado em `onDestroy`.
- Não há restrição especial do Android 15 para IME + DataStore (não é FGS, não é broadcast receiver).

### 8.4 Foreground service: IME é isento?

**Sim, para o *start* em background.** A lista oficial de isenções da restrição de iniciar FGS a partir do background inclui, textualmente: *"Your app is the device's current input method."*

Mas:
- O IME **não precisa** de FGS: ele já é um serviço vinculado pelo sistema, com prioridade de processo alta enquanto está em uso.
- Se você iniciar uma FGS (ex.: sync de expansões), a partir do Android 14 ela **precisa** de `android:foregroundServiceType` declarado e da permissão correspondente, e aparece para o usuário (Task Manager) — inclusive com o requisito de notificação.
- **Recomendação:** zero FGS no Expansor. Para trabalho assíncrono, use corrotinas no processo do serviço; para o que precisar sobreviver ao processo, `WorkManager` (que agenda de forma compatível com as restrições).
- Android 15 adiciona limites de 6 h/24 h para `dataSync` e `mediaProcessing` (com `Service.onTimeout`) — irrelevante se não usarmos FGS.

### 8.5 Predictive back

- O **framework cuida do back do IME**: `InputMethodService` registra internamente um `OnBackInvokedCallback` (`registerDefaultOnBackInvokedCallback()`, condicionado a `isOnBackInvokedCallbackEnabled()` e à flag `predictiveBackIme()`), e o back fecha o teclado.
- `setBackDisposition(int)` (API 11) é **consultivo**: `BACK_DISPOSITION_WILL_DISMISS` (2) e `BACK_DISPOSITION_WILL_NOT_DISMISS` (1) estão **deprecated desde a API 28** (*"on P and later devices, this flag is handled as a synonym of `BACK_DISPOSITION_DEFAULT`"*). Use `BACK_DISPOSITION_DEFAULT` (0, API 11) ou `BACK_DISPOSITION_ADJUST_NOTHING` (3, **API 28**, para UI flutuante tipo candidatos CJK).
- Não implemente `onBackPressed` no IME. Se precisar fechar programaticamente: `requestHideSelf(0)` (**API 3**) ou `requestShowSelf(0)` (**API 28**).
- Para a Activity de configuração do app: `android:enableOnBackInvokedCallback="true"` no `<application>` e `OnBackPressedDispatcher` — o Android 15 já liga predictive back por padrão para `targetSdk 35`.

### 8.6 Edge-to-edge e insets `ime()`

- A exigência de edge-to-edge do Android 15 vale para **apps que targetam 35** e afeta janelas de Activity (system bars transparentes, conteúdo atrás da navigation bar). **Não muda o contrato do IME**: a janela do IME é criada pelo framework com `FLAG_LAYOUT_IN_SCREEN | FLAG_NOT_FOCUSABLE | FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS` e posicionada pelo sistema acima da barra de navegação.
- O que muda para **nós como app** (Activity de configuração): tratar `WindowInsets.Type.ime()` explicitamente:
  ```kotlin
  WindowCompat.setDecorFitsSystemWindows(window, false)
  ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
      val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
      val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
      v.setPadding(0, 0, 0, maxOf(ime.bottom, nav.bottom))
      insets
  }
  ```
- `FLAG_NOT_FOCUSABLE` na janela do IME é a razão técnica pela qual o IME **não tem "input focus"** no sentido do `ClipboardManager` — e por isso a regra de clipboard fala em "default IME **ou** focused" (§8.7).

### 8.7 Clipboard a partir do IME (Android 10+)

Regra oficial, textual:
- `ClipboardManager.getPrimaryClip()`: *"Returns the current primary clip on the clipboard. **If the application is not the default IME or does not have input focus this return null.**"*
- Behavior change do Android 10: *"Unless your app is the default input method editor (IME) or is the app that currently has focus, your app cannot access clipboard data on Android 10 or higher."*

Consequências para o Expansor:
- Como **IME default**, `getPrimaryClip()` funciona — mesmo sem a janela ter foco — e é a base natural de uma feature "colar/expandir da área de transferência".
- Se o nosso IME **não** for o default (ex.: usuário voltou pro Gboard), `getPrimaryClip()` devolve **`null`** e nada é logado; trate `null` como "sem permissão agora", nunca como "clipboard vazio".
- `getPrimaryClipDescription()` também devolve `null` no mesmo caso; `hasPrimaryClip()` pode ser usado como sonda barata.
- Não há permissão declarada que resolva isso (`READ_CLIPBOARD` não existe para apps normais) — a única via é ser o IME default ou ter foco.
- Android 12+ mostra um *toast/overlay* do sistema quando um app lê o clipboard; como IME default isso é esperado e não deve ser "escondido". Não leia o clipboard em loop nem no `onStartInputView` sem ação do usuário (custo de privacidade e UX).

### 8.8 Especificidades da Motorola (o que checar no aparelho)

Não há documentação oficial da Motorola sobre tratamento diferenciado de IMEs (nem no CDD, que só exige o contrato do `InputMethodService`). Riscos reais a validar no G47:

1. **My UX / otimização de bateria**: pode restringir apps em segundo plano; o IME não é afetado enquanto é o teclado ativo, mas o *rebind* após kill pode demorar. Verificar `Configurações → Bateria → Uso da bateria → [app] → Sem restrições`.
2. **Rebind após kill** — teste: `adb shell am crash <pkg>` com o campo focado; o teclado deve voltar e o campo continuar funcional.
3. **Troca de teclado após force-stop** — comportamento do sistema (volta ao Gboard); documente no app (onboarding precisa reensinar).
4. **`dumpsys input_method`** no aparelho é a fonte de verdade: mostra `mCurMethodId`, `mCurId`, `mCurClient`, `mBoundToMethod`, `mCurToken`. Se `mBoundToMethod=false` ou `mCurClient=null` com o campo focado, o problema é de bind, não do nosso código.
5. **Teclado físico/Bluetooth conectado** — `onEvaluateInputViewShown()` default esconde o teclado; se o usuário reclamar, `adb shell settings put secure show_ime_with_hard_keyboard 1` é o teste.

---

## 9. Performance e verificação no emulador

### 9.1 Latência (o que realmente importa num IME)

- **`onDraw` é o caminho crítico**: nada de alocar (`Paint`, `Rect`, `String`, `StringBuilder`, listas) dentro de `onDraw`. Pré-aloque `Paint`/`Rect`/`Path` como campos; reutilize `Canvas.drawText` com `Paint` configurado; evite `TextView` por tecla (inflate + measure + layout a cada frame).
- **Um único `OnTouchListener`** na view do teclado com hit-testing por `Rect` pré-calculados é bem mais barato que N `View`s com listeners. Habilite `setWillNotDraw(false)` só na view raiz e desenhe tudo no `onDraw`.
- **`onStartInputView` não pode inflar layout**: crie a view uma vez em `onCreateInputView()` e apenas reconfigue estado (visibilidade de teclas, rótulo do enter).
- **Evite trabalho por tecla**: nenhuma leitura de disco, nenhum IPC (`getTextBeforeCursor` é IPC!) e nenhuma consulta de spell checker no caminho do toque. Meça com `Trace.beginSection("key_dispatch")` e valide no Perfetto.
- **Redesenho parcial**: `invalidate(left, top, right, bottom)` da área da tecla pressionada, em vez de `invalidate()` na view inteira. Use `postInvalidateOnAnimation()` quando precisar de animação de press.
- **`android:windowSoftInputMode`** — não é nosso: o IME não controla o modo do app hospedeiro. Quem controla resize/pan é o `contentTopInsets` que reportamos em `onComputeInsets` + a política do app. Para a nossa Activity de configuração, use `adjustResize`/edge-to-edge (§8.6).
- **`getInputMethodWindowRecommendedHeight()`**: deprecated (29), retorna 0 — ignore.
- Sem `SurfaceView`/`TextureView`: um `View` comum é mais rápido para um teclado.

### 9.2 Som e vibração (respeitar as configurações do usuário)

| Recurso | API recomendada | Observações |
|---|---|---|
| Som de tecla | `AudioManager.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD)` (API 3, valor 5) | doc: *"NOTE: This version uses the UI settings to determine whether sounds are heard or not."* — respeita a config do sistema automaticamente. Variantes: `FX_KEYPRESS_SPACEBAR`, `FX_KEYPRESS_DELETE`, `FX_KEYPRESS_RETURN`, `FX_KEYPRESS_INVALID` |
| Vibração de tecla | `view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)` (**API 8**, valor 3) | respeita a config global de toque; **não** passe flags |
| `FLAG_IGNORE_GLOBAL_SETTING` | `HapticFeedbackConstants` | **deprecated na API 33**: *"only privileged apps can ignore user settings for touch feedback"* — não use |
| `Vibrator` direto (`VibrationEffect.createPredefined(EFFECT_TICK)`) | 29 | ignora as configurações do usuário ⇒ **evite**; use só se precisar de um efeito fora do vocabulário de `HapticFeedbackConstants` |
| `HapticFeedbackConstants.NO_HAPTICS` | 34 | útil para "desligado" explícito |

```kotlin
private fun feedback(view: View, am: AudioManager, sound: Boolean, haptics: Boolean) {
    if (sound) am.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD)
    if (haptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
}
```
Chame o feedback **no `ACTION_DOWN`** (não no `UP`) para percepção de latência menor; nunca no `onDraw`.

### 9.3 Como verificar no emulador (Android 15, sem instalar nada na máquina)

```bash
# 1. Instalar e habilitar (forma CURTA do componente é obrigatória na primeira vez)
adb install -r app-debug.apk
adb shell ime list -a -s                      # lista IMEs + subtipos (id, mode, locale)
adb shell ime enable com.expansor/.ime.TecladoExpansor
adb shell ime set    com.expansor/.ime.TecladoExpansor
adb shell settings get secure default_input_method

# 2. Estado vivo do framework
adb shell dumpsys input_method | head -60      # mCurMethodId, mCurClient, mBoundToMethod, mCurToken
adb shell dumpsys window | grep -i -A3 "InputMethod"

# 3. Ciclo de vida / mortes
adb logcat -s TecladoExpansor:I InputMethodManager:I InputMethodService:I
adb shell am crash com.expansor               # mata o processo MAS mantém a seleção do teclado
# (am force-stop faz o sistema voltar ao Gboard — é comportamento esperado)

# 4. Latência e jank
adb shell atrace -c -t 8 wm view gfx input -o /data/local/tmp/ime.perfetto-trace
adb shell dumpsys meminfo com.expansor        # memória do processo do teclado
adb shell dumpsys gfxinfo com.expansor        # só faz sentido para janelas com frames próprios

# 5. Testar teclado físico escondendo/mostrando o soft input
adb shell settings put secure show_ime_with_hard_keyboard 1
```

Notas:
- `ime enable` exige a forma **curta** (`pacote/.ime.TecladoExpansor`); a forma longa responde `Unknown input method` quando o teclado ainda não está habilitado (validado no projeto).
- `connectedDebugAndroidTest` desinstala o app e derruba a seleção do teclado — os E2E do projeto rodam com `adb shell am instrument`.
- O emulador Android 15 é um proxy razoável para o Android 15 da Motorola, mas **não** cobre o gerenciador de bateria da Motorola; a validação no aparelho físico é obrigatória antes de considerar o IME "pronto" (ver `docs/ACCESSIBILITY_VALIDATION.md`, com a ressalva de que acessibilidade está fora de escopo).

---

## 10. Resumo das decisões que este relatório sustenta

1. **Sem accessibility, sem atalhos mágicos:** a única via pública para substituir texto em qualquer app é ser o IME default e usar `InputConnection.deleteSurroundingText` + `commitText` (§2, §5).
2. **Nunca fullscreen/extract** (`onEvaluateFullscreenMode = false`), compensando em paisagem com layout compacto — evita insets erráticos, `ExtractEditText` e divergência de seleção (§1.3).
3. **Campo seguro = `isPasswordInputType || isVisiblePasswordInputType || IME_FLAG_NO_PERSONALIZED_LEARNING`** — predicado do AOSP + uma camada extra de privacidade; nesses campos: sem sugestões, sem aprendizado, sem spell check, sem clipboard, sem expansor (§3.1).
4. **`IME_FLAG_NO_SUGGESTIONS` não existe** — use `TYPE_TEXT_FLAG_NO_SUGGESTIONS` e a tabela §3.4.
5. **Spell checker é público e usa o corretor do sistema** (o do Google em GMS), via `getSentenceSuggestions` (API 16) com `Executor` fora da main (API 31+) — mas o texto sai do processo: opt-in explícito e trecho mínimo (§4).
6. **Não existe API pública do autocorretor/Gboard** — nenhuma predição de próxima palavra. Sugestão própria = léxico local, nosso (§4.4).
7. **Voz:** não embutir; trocar para o IME de voz via `getShortcutInputMethodsAndSubtypes()` + `switchInputMethod(id, subtype)` (§6.2–6.3). `SUBTYPE_MODE_VOICE` não é público.
8. **Habilitar** só pela tela do sistema (`ACTION_INPUT_METHOD_SETTINGS`); **estado** por `getEnabledInputMethodList()` (não `Secure.ENABLED_INPUT_METHODS`, bloqueado em `targetSdk 34+`) e `getCurrentInputMethodInfo()` (API 34) / `Secure.DEFAULT_INPUT_METHOD` abaixo disso (§7).
9. **Clipboard:** como IME default, `getPrimaryClip()` funciona; fora disso, `null`. Trate `null` como "sem permissão" e leia só sob ação do usuário (§8.7).
10. **FGS desnecessária** (IME é isento da restrição de start em background, mas não precisa); processo pode morrer a qualquer momento ⇒ estado reconstruível do disco (DataStore + cache em memória) (§8.2–8.4).

---

## 11. Fontes (todas verificadas em 2026)

**Referência de API**
- `InputMethodService` — https://developer.android.com/reference/android/inputmethodservice/InputMethodService
- `InputMethodService.Insets` — https://developer.android.com/reference/android/inputmethodservice/InputMethodService.Insets
- `InputConnection` — https://developer.android.com/reference/android/view/inputmethod/InputConnection
- `EditorInfo` — https://developer.android.com/reference/android/view/inputmethod/EditorInfo
- `InputType` — https://developer.android.com/reference/android/text/InputType
- `InputMethodManager` — https://developer.android.com/reference/android/view/inputmethod/InputMethodManager
- `InputMethodInfo` — https://developer.android.com/reference/android/view/inputmethod/InputMethodInfo
- `InputMethodSubtype` — https://developer.android.com/reference/android/view/inputmethod/InputMethodSubtype
- `TextServicesManager` — https://developer.android.com/reference/android/view/textservice/TextServicesManager
- `SpellCheckerSession` — https://developer.android.com/reference/android/view/textservice/SpellCheckerSession
- `SpellCheckerSession.SpellCheckerSessionParams` — https://developer.android.com/reference/android/view/textservice/SpellCheckerSession.SpellCheckerSessionParams
- `SuggestionsInfo` — https://developer.android.com/reference/android/view/textservice/SuggestionsInfo
- `SentenceSuggestionsInfo` — https://developer.android.com/reference/android/view/textservice/SentenceSuggestionsInfo
- `TextInfo` — https://developer.android.com/reference/android/view/textservice/TextInfo
- `ClipboardManager` — https://developer.android.com/reference/android/content/ClipboardManager
- `Configuracoes` / `Configuracoes.Secure` — https://developer.android.com/reference/android/provider/Configuracoes.Secure
- `HapticFeedbackConstants` — https://developer.android.com/reference/android/view/HapticFeedbackConstants
- `AudioManager` — https://developer.android.com/reference/android/media/AudioManager
- `SpeechRecognizer` — https://developer.android.com/reference/android/speech/SpeechRecognizer

**Guias e behavior changes**
- Criar um IME (manifest, `BIND_INPUT_METHOD`, `android.view.im`, regra de ≤50% da tela fora de fullscreen) — https://developer.android.com/develop/ui/views/touch-and-input/creating-input-method
- Spell checker framework (inclui o precedente oficial: *"The LatinIME input method editor in the Android Open Source Project contains an example of spell checking."*) — https://developer.android.com/develop/ui/views/touch-and-input/spell-checker-framework
- Exceções às restrições de FGS em background (*"Your app is the device's current input method."*) — https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- Tipos de FGS (Android 14) — https://developer.android.com/develop/background-work/services/fgs/service-types
- Package visibility: apps visíveis automaticamente (*"Any app that receives input from your app… as an input method editor."*) — https://developer.android.com/training/package-visibility/automatic
- Android 15 behavior changes (edge-to-edge obrigatório p/ `targetSdk 35`, timeouts de FGS) — https://developer.android.com/about/versions/15/behavior-changes-15
- Android 14 behavior changes (`foregroundServiceType`, receivers) — https://developer.android.com/about/versions/14/behavior-changes-14
- Android 13 behavior changes — https://developer.android.com/about/versions/13/behavior-changes-13
- Android 10 privacidade (*"Unless your app is the default input method editor (IME)… cannot access clipboard data"*) — https://developer.android.com/about/versions/10/privacy/changes

**AOSP (código-fonte, branch `main` salvo indicação)**
- `core/java/android/inputmethodservice/InputMethodService.java` (doStartInput/doFinishInput/onStartInput ~3435-3520, `getCurrentInputConnection` 2130, `onEvaluateFullscreenMode` 2283, back dispositions 452-506, back callback 3224)
- `core/java/android/view/inputmethod/InputConnection.java` (contrato de validade, `commitText` 700-738, `setComposingRegion` 655, `beginBatchEdit` 883)
- `core/java/android/view/inputmethod/EditorInfo.java` (constantes e valores 138-320)
- `core/java/android/view/inputmethod/InputMethodManager.java` (306 `SUBTYPE_MODE_VOICE`, 4490-4510 `getShortcutInputMethodsAndSubtypes`)
- `core/java/android/view/inputmethod/InputMethodSubtype.java` (83 `SUBTYPE_MODE_KEYBOARD` privado)
- `core/java/android/view/textservice/SpellCheckerSession.java`, `TextServicesManager.java`, `SuggestionsInfo.java`, `SentenceSuggestionsInfo.java`
- `core/java/android/view/View.java` (17532 `checkInputConnectionProxy`)
- `packages/inputmethods/LatinIME/java/src/com/android/inputmethod/latin/utils/InputTypeUtils.java` (predicados `isPasswordInputType` / `isVisiblePasswordInputType`)
