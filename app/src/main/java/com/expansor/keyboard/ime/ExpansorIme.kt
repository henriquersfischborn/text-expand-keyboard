package com.expansor.keyboard.ime

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.expansor.keyboard.ExpansorApp
import com.expansor.keyboard.R
import com.expansor.keyboard.core.expansion.CommandIndex
import com.expansor.keyboard.core.expansion.VariableParser
import com.expansor.keyboard.core.input.EditorProfile
import com.expansor.keyboard.core.input.FieldProfile
import com.expansor.keyboard.core.model.Command
import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.core.suggest.Suggestion
import com.expansor.keyboard.core.suggest.SuggestionKind
import com.expansor.keyboard.core.text.TextRules
import com.expansor.keyboard.core.typing.TypingEngine
import com.expansor.keyboard.ime.keyboard.KeyDef
import com.expansor.keyboard.ime.keyboard.KeyboardColors
import com.expansor.keyboard.ime.keyboard.KeyboardLayouts
import com.expansor.keyboard.ime.keyboard.KeyboardMode
import com.expansor.keyboard.ime.keyboard.KeyboardView
import com.expansor.keyboard.ime.keyboard.SpecialKey
import com.expansor.keyboard.ime.panels.ClipboardPanelView
import com.expansor.keyboard.ime.panels.CommandPanelView
import com.expansor.keyboard.ime.panels.EmojiPanelView
import com.expansor.keyboard.ime.panels.KeyboardPanel
import com.expansor.keyboard.ime.panels.PanelEvent
import com.expansor.keyboard.ime.panels.PanelTextSink
import com.expansor.keyboard.ime.panels.ToolsPanelView
import com.expansor.keyboard.ime.panels.VariableFormView
import com.expansor.keyboard.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * The Expansor input method.
 *
 * Responsibilities are deliberately thin: the service owns the Android integration (connection,
 * window, lifecycle, feedback) and delegates every decision to the pure engines
 * ([TypingEngine], the suggestion/autocorrect providers, the command index).
 *
 * Nothing typed here is stored. The only persisted data are the user's commands, settings and
 * personal dictionary, written exclusively through explicit user actions.
 */
class ExpansorIme : InputMethodService(),
    KeyboardView.Listener,
    SuggestionStripView.Listener,
    ToolbarView.Listener,
    TypingEngine.Listener,
    VariableFormView.Listener {

    private val container get() = (application as ExpansorApp).container

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var inputSession: AndroidInputSession
    private lateinit var engine: TypingEngine

    // Views (created once, reused for the whole life of the service).
    private var rootView: LinearLayout? = null
    private lateinit var strip: SuggestionStripView
    private lateinit var toolbar: ToolbarView
    private lateinit var keyboardView: KeyboardView
    private lateinit var panelHost: FrameLayout
    private lateinit var variableForm: VariableFormView

    private var commandsPanel: CommandPanelView? = null
    private var clipboardPanel: ClipboardPanelView? = null
    private var toolsPanel: ToolsPanelView? = null
    private var activePanel: KeyboardPanel? = null

    private var pendingVariableCommand: Command? = null
    private var pendingVariableReplacesToken: Boolean = false

    /** Last field we were told to type into; the view may not exist yet when it arrives. */
    private var currentProfile: FieldProfile = FieldProfile.DEFAULT

    /** Bumped on every `onStartInput`: invalidates asynchronous answers from an older field. */
    private var fieldSessionId = 0

    /** Field session the spell-checker availability answer belongs to (-1 = unknown yet). */
    private var spellCheckerSession = -1
    private var spellCheckerWasAvailable = false

    private var currentSuggestions: List<Suggestion> = emptyList()
    private var pendingCommand: Command? = null
    private var undoAvailable = false
    private var stripRenderPosted = false
    private var colors: KeyboardColors = KeyboardColors.light(com.expansor.keyboard.core.model.AccentPalette.MINT)

    @Volatile
    private var commandIndex: CommandIndex = CommandIndex(emptyList(), "/")

    private val vibrator: Vibrator? by lazy { getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator }
    private val audioManager: AudioManager? by lazy { getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    private val clickEffects = HashMap<Int, VibrationEffect>()

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private val settings: Settings get() = container.settings.current

    // ------------------------------------------------------------------ lifecycle

    override fun onCreate() {
        super.onCreate()
        instanceForTests = this
        inputSession = AndroidInputSession { currentInputConnection }
        engine = TypingEngine(
            session = inputSession,
            settings = { container.settings.current },
            language = { container.settings.current.primaryLanguage },
            commandIndex = { commandIndex },
            autocorrect = container.autocorrectEngine,
            suggestions = container.suggestionEngine,
            listener = this
        )
        serviceScope.launch {
            container.commands.commands.collectLatest { list ->
                commandIndex = CommandIndex(list, container.settings.current.commandPrefix)
                engine.refresh()
            }
        }
        serviceScope.launch {
            container.settings.settings.collectLatest { s ->
                commandIndex = CommandIndex(container.commands.commands.value, s.commandPrefix)
                applyAppearance()
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        // The spell-checker holder is a process-wide singleton (AppContainer): closing it here
        // permanently disabled the supplement after the first time the service was rebound.
        // Its binder connection goes away with the process; there is nothing per-service to free.
        if (instanceForTests === this) instanceForTests = null
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        if (rootView == null) {
            rootView = buildRootView()
        }
        applyAppearance()
        // onStartInput may arrive before the view exists; apply the field's layout now.
        applyFieldLayout()
        return rootView!!
    }

    override fun onStartInput(info: EditorInfo?, restarting: Boolean) {
        super.onStartInput(info, restarting)
        val s = settings
        val profile = EditorProfile.describe(
            packageName = info?.packageName,
            inputType = info?.inputType ?: 0,
            imeOptions = info?.imeOptions ?: 0,
            userWordLearningAllowed = s.userWordLearning
        )
        currentProfile = profile
        fieldSessionId++
        inputSession.resetSelection()
        engine.onStartInput(profile)
        container.lexicon.ensureLoaded(s.primaryLanguage)
        if (s.bilingualSuggestions) {
            container.lexicon.ensureLoaded(otherLanguage(s.primaryLanguage))
        }
        closeVariableFormSilently()
        closePanel()
        applyFieldLayout()
    }

    /**
     * Applies the layout that matches the field (numeric pad, e-mail/URL helpers).
     *
     * Safe to call before the input view exists: the service may deliver `onStartInput` first.
     */
    private fun applyFieldLayout() {
        if (!::keyboardView.isInitialized) return
        keyboardView.emailField = currentProfile.email
        keyboardView.uriField = currentProfile.uri
        keyboardView.setMode(
            if (currentProfile.numeric) KeyboardMode.NUMERIC else KeyboardMode.ALPHA
        )
        keyboardView.requestLayoutRebuild()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        applyAppearance()
        // The clipboard is *not* read here: it is read when the user opens the clipboard panel
        // (ClipboardPanelView.onOpen), which is what docs/PRIVACY.md promises.
        engine.refresh()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        container.clipboardStore.stopWatching()
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        engine.onFinishInput()
        closeVariableFormSilently()
        closePanel()
        super.onFinishInput()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(
            oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd
        )
        inputSession.onEditorSelection(newSelStart)
        engine.onUpdateSelection(newSelStart, candidatesStart, candidatesEnd)
    }

    /** Modern keyboards stay inline in landscape too; the extract UI would hide our design. */
    override fun onEvaluateFullscreenMode(): Boolean = false

    /** Back closes the open panel first; only then does it hide the keyboard. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && activePanel != null) {
            closePanel()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        if (!isFullscreenMode) {
            outInsets.contentTopInsets = outInsets.visibleTopInsets
        }
    }

    // ------------------------------------------------------------------ view construction

    private fun buildRootView(): LinearLayout {
        val s = settings
        colors = KeyboardColors.forMode(s.themeMode, s.accent, isSystemDark())

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colors.surface)
        }

        // The IME window extends behind the system navigation bar. Without this padding the
        // bottom row of keys sits under the gesture area, and a tap on those keys is taken by
        // the system (the back gesture hides the keyboard) instead of typing. The padding grows
        // the window by exactly the inset, so the keys stay above it, as in the reference
        // keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            val gestures = insets.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures()).bottom
            val bottom = maxOf(nav, gestures)
            if (view.paddingBottom != bottom) {
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, bottom)
            }
            insets
        }

        strip = SuggestionStripView(this).apply { listener = this@ExpansorIme }
        root.addView(strip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(STRIP_HEIGHT_DP)))

        // The five-icon toolbar of the reference keyboard: commands, app, settings,
        // clipboard, voice. It sits directly above the keys, where the owner expects it.
        toolbar = ToolbarView(this).apply { listener = this@ExpansorIme }
        root.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(TOOLBAR_HEIGHT_DP)))

        variableForm = VariableFormView(this) { colors }.apply {
            listener = this@ExpansorIme
            visibility = View.GONE
        }
        root.addView(
            variableForm,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        val contentFrame = FrameLayout(this)
        contentFrameHolder = contentFrame
        keyboardView = KeyboardView(this).apply {
            listener = this@ExpansorIme
            numberRow = s.numberRow
            showKeyPreview = s.keyPreview
            showKeyBorders = s.keyBorders
            spaceCursorEnabled = s.spaceCursorMove
        }
        contentFrame.addView(
            keyboardView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        panelHost = FrameLayout(this).apply { visibility = View.GONE }
        contentFrame.addView(
            panelHost,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        root.addView(contentFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(keysHeightDp(s))))

        applyAppearance()
        return root
    }

    private var contentFrameHolder: FrameLayout? = null

    /** Applies theme, size and behaviour settings to the existing views. */
    private fun applyAppearance() {
        if (rootView == null) return
        val s = settings
        colors = KeyboardColors.forMode(s.themeMode, s.accent, isSystemDark())

        rootView?.setBackgroundColor(colors.surface)
        strip.visibility = if (stripWanted(s)) View.VISIBLE else View.GONE
        strip.layoutParams = strip.layoutParams.apply {
            height = dp(if (stripWanted(s)) STRIP_HEIGHT_DP else 0)
        }
        toolbar.visibility = if (s.showToolbar) View.VISIBLE else View.GONE
        toolbar.layoutParams = toolbar.layoutParams.apply {
            height = dp(if (s.showToolbar) TOOLBAR_HEIGHT_DP else 0)
        }
        toolbar.bind(
            colors = colors,
            showVoice = settings.voiceInputEnabled && voiceImeId() != null,
            showClipboard = s.clipboardEnabled,
            // The command list is the user's own text: the button is not even drawn in a field
            // where the panel would refuse to open.
            showCommands = s.showCommandButton && currentProfile.expansionsAllowed
        )
        contentFrameHolder?.let { applyPanelLayout() }
        keyboardView.colors = colors
        keyboardView.numberRow = s.numberRow
        keyboardView.emojiKeyEnabled = s.emojiEnabled
        keyboardView.showKeyPreview = s.keyPreview
        keyboardView.showKeyBorders = s.keyBorders
        keyboardView.spaceCursorEnabled = s.spaceCursorMove
        keyboardView.spaceLabel = spaceLabelFor(s)
        keyboardView.requestLayoutRebuild()
        // "Quantos emoji recentes" was stored and never applied to the repository.
        container.emojiRepository.recentsLimit = s.emojiRecentsLimit
        // Re-theme the open panel without reopening it: `onOpen` resets the search (the query
        // being typed disappeared on every settings emission).
        (activePanel as? com.expansor.keyboard.ime.panels.SimplePanelView)?.let {
            it.setColorsProvider { colors }
            it.refreshColors()
        }
        (activePanel as? EmojiPanelView)?.refreshColors()
        renderStrip()
    }

    /** The space bar carries the language pair, like the reference keyboard's "PT · EN". */
    private fun spaceLabelFor(s: Settings): String =
        if (s.primaryLanguage == Language.PT_BR) {
            getString(R.string.space_hint_pair_pt)
        } else {
            getString(R.string.space_hint_pair_en)
        }

    private fun keysHeightDp(s: Settings): Int {
        // The strip can be forced on screen by a pending decision, and then it occupies its 30 dp
        // for real: the key area has to give that room back (it used to grow the window instead).
        val stripDp = if (stripWanted(s)) STRIP_HEIGHT_DP else 0
        val toolbarDp = if (s.showToolbar) TOOLBAR_HEIGHT_DP else 0
        return (s.keyboardHeight.dp - stripDp - toolbarDp).coerceAtLeast(170)
    }

    /** Whether the strip is (or must be) on screen right now. */
    private fun stripWanted(s: Settings): Boolean =
        s.showSuggestionStrip || pendingCommand != null || undoAvailable

    /**
     * Height of the search panel that shares the screen with the keys.
     *
     * The constant is the *preferred* height. On a short screen (landscape) asking for it would
     * push the IME past the screen and clip the bottom key row, so it is capped by what is left
     * after the keys and a minimum strip of editor area. The cap can still be reached on very
     * small screens; there the IME keeps the keys visible and gives up panel rows instead.
     */
    private fun typingPanelHeightDp(s: Settings, keysHeightPx: Int): Int {
        val stripDp = if (stripWanted(s)) STRIP_HEIGHT_DP else 0
        val toolbarDp = if (s.showToolbar) TOOLBAR_HEIGHT_DP else 0
        val screenDp = resources.configuration.screenHeightDp
        val keysDp = keysHeightPx / resources.displayMetrics.density
        val roomForPanel = screenDp - MIN_EDITOR_AREA_DP - stripDp - toolbarDp - keysDp
        return kotlin.math.min(PANEL_TYPING_HEIGHT_DP.toFloat(), roomForPanel)
            .coerceAtLeast(MIN_PANEL_HEIGHT_DP.toFloat())
            .toInt()
    }

    private fun isSystemDark(): Boolean {
        val nightMode = resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK
        return nightMode == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    // ------------------------------------------------------------------ keys

    override fun onText(text: String) {
        if (text.isEmpty()) return
        // A panel (or the variable form) owns the keys while it is open. The sink decides; if it
        // refuses, the character is dropped — never sent to the application behind the panel.
        val sink = panelTextSink()
        if (sink != null) {
            val accepts = sink.acceptsText || sink.beginInput()
            if (accepts && sink.onText(text)) {
                syncUndo()
                return
            }
            if (activePanel != null) {
                syncUndo()
                return
            }
        }
        if (text.length == 1) {
            val c = text[0]
            when {
                c.isLetter() -> engine.typeCharacter(c)
                isPunctuation(c) -> engine.onPunctuation(c)
                else -> engine.typeSymbol(text)
            }
        } else {
            engine.typeSymbol(text)
        }
        syncUndo()
    }

    private fun isPunctuation(c: Char): Boolean =
        c == ',' || c == '.' || c == ';' || c == ':' || c == '!' || c == '?' ||
            c == ')' || c == ']' || c == '}' || c == '%' || c == '…'

    override fun onSpecial(code: SpecialKey) {
        val sink = panelTextSink()
        when (code) {
            SpecialKey.BACKSPACE -> {
                if (sink != null && sink.acceptsText && sink.onBackspace()) {
                    syncUndo()
                    return
                }
                if (activePanel != null) return
                engine.onBackspace()
            }

            SpecialKey.ENTER -> {
                if (sink != null && sink.acceptsText && sink.onEnter()) {
                    syncUndo()
                    return
                }
                if (activePanel != null) return
                engine.onEnter()
            }

            SpecialKey.SPACE -> {
                if (sink != null && sink.acceptsText && sink.onText(" ")) {
                    syncUndo()
                    return
                }
                if (activePanel != null) return
                engine.onSpace()
            }
            SpecialKey.SHIFT -> engine.onShiftTapped()
            SpecialKey.ALPHA -> {
                closePanel()
                // Leaving the letters cleared the drawn shift state; the engine has to forget it
                // too, or the next letter came out uppercase while the keys looked lowercase.
                engine.resetShift()
                keyboardView.setMode(KeyboardMode.ALPHA)
            }

            SpecialKey.SYMBOLS_PAGE_1 -> {
                engine.resetShift()
                keyboardView.setMode(KeyboardMode.SYMBOLS_1)
            }

            SpecialKey.SYMBOLS_PAGE_2 -> {
                engine.resetShift()
                keyboardView.setMode(KeyboardMode.SYMBOLS_2)
            }

            SpecialKey.NUMERIC_PAD -> {
                engine.resetShift()
                keyboardView.setMode(KeyboardMode.NUMERIC)
            }
            SpecialKey.CURSOR_LEFT -> engine.moveCursor(-1)
            SpecialKey.CURSOR_RIGHT -> engine.moveCursor(1)
            SpecialKey.EMOJI -> toggleEmojiPanel()
            SpecialKey.LANGUAGE -> toggleLanguage()
            SpecialKey.COMMANDS -> togglePanel(commandsPanelInstance())
            SpecialKey.CLIPBOARD -> togglePanel(clipboardPanelInstance())
            SpecialKey.TOOLS -> togglePanel(toolsPanelInstance())
            SpecialKey.VOICE -> switchToVoiceInput()
            SpecialKey.UNDO_CORRECTION -> engine.undoLastCorrection()
            SpecialKey.NONE -> Unit
        }
        syncUndo()
    }

    override fun onCursorMove(delta: Int) {
        if (delta == 0) return
        val sink = panelTextSink()
        if (sink != null && sink.acceptsText) {
            sink.moveCursor(delta)
            return
        }
        if (activePanel != null) return
        engine.moveCursor(delta)
    }

    override fun onPressFeedback(isFunctionKey: Boolean, isRepeat: Boolean) {
        val s = settings
        // Repeats do not buzz again: holding backspace would turn into a rattle.
        if (s.hapticsEnabled && !isRepeat) vibrate(s.hapticStrength)
        if (s.soundEnabled && !isRepeat) {
            audioManager?.playSoundEffect(
                // Letters and function keys get two different system sounds; the earlier code
                // passed the same constant in both branches, so the branch did nothing.
                if (isFunctionKey) AudioManager.FX_KEYPRESS_SPACEBAR else AudioManager.FX_KEYPRESS_STANDARD,
                0.6f
            )
        }
    }

    private fun vibrate(strength: Int) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && v.hasAmplitudeControl()) {
            val key = strength.coerceIn(1, 4)
            val effect = clickEffects.getOrPut(key) {
                VibrationEffect.createOneShot(16L, (key * 60).coerceIn(1, 255))
            }
            runCatching { v.vibrate(effect) }
        } else {
            keyboardView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    // ------------------------------------------------------------------ typing engine callbacks

    override fun onSuggestionsChanged(items: List<Suggestion>) {
        currentSuggestions = items
        renderStrip()
        maybeEnrichWithSystemSpellChecker(items)
    }

    /** Cached answer of "is there a system spell checker?" for the current field. */
    private fun spellCheckerAvailable(s: Settings): Boolean {
        if (spellCheckerSession != fieldSessionId) {
            spellCheckerSession = fieldSessionId
            spellCheckerWasAvailable = container.spellChecker.isAvailable
        }
        return spellCheckerWasAvailable
    }

    /**
     * Optional supplement: when the local lexicon knows nothing about the word being typed, ask
     * the device's own spell checker (official `TextServicesManager` API) for candidates.
     *
     * Every call is asynchronous, strictly bounded by the provider's timeout, and the answer is
     * discarded unless the same word is still being typed when it arrives — so a slow provider can
     * never block typing or replace a word the user has already moved on from. If the device has
     * no spell checker (or the user disabled it), nothing happens at all.
     */
    private fun maybeEnrichWithSystemSpellChecker(localItems: List<Suggestion>) {
        val s = settings
        if (!s.systemSpellChecker || !s.suggestionsEnabled) return
        if (localItems.isNotEmpty()) return
        // A field that asked for no personalized learning never reaches the platform spell
        // checker: that service is another app and may not be local.
        if (!engine.editor.systemSpellCheckerAllowed || engine.isTypingCommand) return
        val word = engine.composingWord
        if (word.length < MIN_WORD_FOR_SYSTEM_SPELLCHECK) return
        if (container.lexicon.lexicon()?.contains(word, s.primaryLanguage) == true) return
        // `isAvailable()` is a binder call to the system service; asking it on every unknown word
        // was an IPC on the typing path. One answer per field session is enough.
        if (!spellCheckerAvailable(s)) return
        val locale = if (s.primaryLanguage == Language.PT_BR) Locale.forLanguageTag("pt-BR") else Locale.US
        // The answer is only valid for the field it was asked for: a slow provider must never
        // paint suggestions over a password box the user moved to in the meantime.
        val session = fieldSessionId
        container.spellChecker.requestSuggestions(word, locale) { candidates ->
            if (candidates.isEmpty()) return@requestSuggestions
            val filtered = candidates
                .asSequence()
                .filter { !it.equals(word, ignoreCase = true) }
                .take(3)
                .map { Suggestion(it, SuggestionKind.CURRENT_WORD) }
                .toList()
            if (filtered.isEmpty()) return@requestSuggestions
            mainHandler.post {
                if (session != fieldSessionId) return@post
                if (!engine.editor.systemSpellCheckerAllowed) return@post
                if (engine.composingWord != word) return@post
                currentSuggestions = filtered
                renderStrip()
            }
        }
    }

    override fun onCommandChipChanged(command: Command?, typedToken: String) {
        pendingCommand = command
        renderStrip()
    }

    override fun onShiftStateChanged(shifted: Boolean, capsLock: Boolean) {
        if (::keyboardView.isInitialized) keyboardView.setShift(shifted, capsLock)
    }

    override fun onCorrectionApplied(original: String, corrected: String) {
        undoAvailable = true
        renderStrip()
    }

    /**
     * The user refused a correction and kept an unknown word: that is the clearest possible
     * signal that the word is theirs. It goes to the personal dictionary — never to a log, never
     * to a file that records the sentence it came from.
     */
    override fun onUnknownWordKept(word: String) {
        container.personalDictionary.add(word)
    }

    override fun onEditorActionChanged(actionId: Int) {
        if (!::keyboardView.isInitialized) return
        keyboardView.enterKey = KeyboardLayouts.enterKey(
            if (actionId > 0) actionId else null,
            labelFor = ::enterLabel
        )
    }

    /** The enter key's short label, in the keyboard's UI language. */
    private fun enterLabel(actionId: Int): String = when (actionId) {
        EditorInfo.IME_ACTION_SEARCH -> getString(R.string.key_enter_search)
        EditorInfo.IME_ACTION_SEND -> getString(R.string.key_enter_send)
        EditorInfo.IME_ACTION_DONE -> getString(R.string.key_enter_done)
        EditorInfo.IME_ACTION_NEXT -> getString(R.string.key_enter_next)
        EditorInfo.IME_ACTION_GO -> getString(R.string.key_enter_go)
        else -> ""
    }

    private fun syncUndo() {
        undoAvailable = engine.hasUndoableCorrection
        renderStrip()
    }

    private fun renderStrip() {
        if (stripRenderPosted) return
        stripRenderPosted = true
        mainHandler.post {
            stripRenderPosted = false
            renderStripNow()
        }
    }

    /**
     * Several engine callbacks can fire for one keystroke (command chip, suggestions, undo). They
     * all end here; the post above collapses them into a single render per frame.
     */
    private fun renderStripNow() {
        if (!::strip.isInitialized) return
        val s = settings
        // A pending command or an undoable correction is a decision the user has to be able to
        // make, so those keep the strip on screen even when word suggestions are turned off.
        val mustShow = pendingCommand != null || undoAvailable
        if (!s.showSuggestionStrip && !mustShow) {
            strip.visibility = View.GONE
            // The key area takes back the 30 dp the strip was occupying.
            if (strip.layoutParams?.height != 0) {
                strip.layoutParams = strip.layoutParams?.apply { height = 0 }
                applyPanelLayout()
            }
            return
        }
        strip.visibility = View.VISIBLE
        // `applyAppearance` collapses the strip to zero height when suggestions are off; a
        // decision that has to be made needs the room back — and the keys have to give it up.
        val wanted = dp(STRIP_HEIGHT_DP)
        if (strip.layoutParams?.height != wanted) {
            strip.layoutParams = strip.layoutParams?.apply { height = wanted }
            applyPanelLayout()
        }
        val items = if (currentSuggestions.isEmpty() && pendingCommand == null) {
            favoriteCommandSuggestions(s)
        } else {
            currentSuggestions
        }
        strip.render(
            colors = colors,
            suggestions = items,
            command = pendingCommand,
            prefix = s.commandPrefix,
            undoCorrection = undoAvailable
        )
    }

    private fun favoriteCommandSuggestions(s: Settings): List<Suggestion> {
        if (!s.commandSuggestionsEnabled) return emptyList()
        // Never in a password, numeric or URI field: the triggers (`/cpf`, `/senha`) are the
        // user's own data and must not be painted over a password box. Nothing could be
        // inserted there anyway.
        if (!currentProfile.expansionsAllowed) return emptyList()
        return container.commands.commands.value
            .asSequence()
            .filter { it.enabled && it.favorite }
            .take(3)
            .map { Suggestion(s.commandPrefix + it.trigger, SuggestionKind.FAVORITE_COMMAND) }
            .toList()
    }

    // ------------------------------------------------------------------ suggestion strip

    override fun onSuggestionClicked(suggestion: Suggestion) {
        engine.applySuggestion(suggestion)
        syncUndo()
    }

    override fun onCommandChipClicked(command: Command) {
        val inputs = VariableParser.extractInputs(command.body)
        if (inputs.isEmpty()) {
            val ok = engine.expandCommandAtCursor(command)
            if (ok) {
                pendingCommand = null
                closeVariableFormSilently()
            }
        } else {
            // One thing at a time: a panel behind the form would keep the keys to itself.
            closePanel()
            pendingVariableCommand = command
            pendingVariableReplacesToken = true
            val shown = variableForm.show(command, settings.primaryLanguage.tag)
            if (!shown) {
                pendingVariableCommand = null
            }
        }
        renderStrip()
    }

    override fun onUndoCorrectionClicked() {
        engine.undoLastCorrection()
        undoAvailable = false
        renderStrip()
    }
    // ------------------------------------------------------------------ variable form

    override fun onConfirm(values: Map<String, String>) {
        val command = pendingVariableCommand ?: return
        val ok = if (pendingVariableReplacesToken) {
            engine.expandCommandAtCursor(command, values)
        } else {
            engine.insertExpansion(command, values)
        }
        pendingVariableCommand = null
        variableForm.hide()
        if (ok) {
            pendingCommand = null
            undoAvailable = false
        }
        renderStrip()
    }

    override fun onCancel() {
        pendingVariableCommand = null
        variableForm.hide()
        renderStrip()
    }

    private fun closeVariableFormSilently() {
        pendingVariableCommand = null
        if (::variableForm.isInitialized) variableForm.hide()
    }

    // ------------------------------------------------------------------ panels

    private fun panelTextSink(): PanelTextSink? {
        // The variable form wins: it is drawn above the keys and, when it is open, it is what the
        // user is filling in — a panel left open behind it must not steal the keystrokes.
        if (::variableForm.isInitialized && variableForm.isShowing) return variableForm
        (activePanel as? PanelTextSink)?.let { return it }
        return null
    }
    private fun commandsPanelInstance(): KeyboardPanel {
        return commandsPanel ?: CommandPanelView(this, container.commands) { settings.commandPrefix }.also {
            it.setEventHandler { event -> handlePanelEvent(event) }
            it.setColorsProvider { colors }
            commandsPanel = it
        }
    }

    private fun clipboardPanelInstance(): KeyboardPanel {
        return clipboardPanel ?: ClipboardPanelView(this, container.clipboardStore).also {
            it.setEventHandler { event -> handlePanelEvent(event) }
            it.setColorsProvider { colors }
            clipboardPanel = it
        }
    }

    private fun toolsPanelInstance(): KeyboardPanel {
        return toolsPanel ?: ToolsPanelView(this) { voiceImeId() != null }.also {
            it.setEventHandler { event -> handlePanelEvent(event) }
            it.setOnVoice { switchToVoiceInput() }
            it.setColorsProvider { colors }
            toolsPanel = it
        }
    }

    private var emojiPanel: KeyboardPanel? = null

    private fun toggleEmojiPanel() {
        // Settings → "Emojis". The key is not drawn when this is off, and the tools entry says
        // why instead of opening a panel that the user disabled.
        if (!settings.emojiEnabled) {
            toast(R.string.toast_emoji_disabled)
            return
        }
        val panel = emojiPanel ?: createEmojiPanel().also { emojiPanel = it }
        togglePanel(panel)
    }

    private fun createEmojiPanel(): KeyboardPanel =
        EmojiPanelView(this, container.emojiRepository) { colors }.also {
            it.setOnEvent { event -> handlePanelEvent(event) }
        }

    private fun togglePanel(panel: KeyboardPanel) {
        if (activePanel === panel) {
            closePanel()
            return
        }
        // Single guard for every path that can open a panel: the toolbar button, the key, the
        // tools sheet. A panel that draws the user's own content is never opened in a field
        // where nothing could be inserted (password, number, e-mail, URI).
        if (panel.exposesUserData && !currentProfile.expansionsAllowed) {
            toast(R.string.toast_expansion_blocked)
            return
        }
        activePanel?.onClose()
        panelHost.removeAllViews()
        panelHost.addView(
            panel.view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        activePanel = panel
        applyPanelLayout()
        panel.onOpen()
    }

    private fun closePanel() {
        activePanel?.onClose()
        activePanel = null
        if (::panelHost.isInitialized) {
            panelHost.removeAllViews()
        }
        applyPanelLayout()
    }

    /**
     * Lays the content area out for whatever is open.
     *
     * A panel that takes typed text ([PanelTextSink] — the emoji and command searches) keeps the
     * keys on screen in the lower part while the panel sits above them: a text field inside the
     * IME window has no input method of its own, so hiding the keys made those searches
     * impossible to type (the `PanelTextSink` protocol existed for exactly this and had no view
     * behind it). Panels that only list things take the whole area and the keys hide.
     */
    private fun applyPanelLayout() {
        val frame = contentFrameHolder ?: return
        if (!::panelHost.isInitialized || !::keyboardView.isInitialized) return
        val s = settings
        val keysHeight = dp(keysHeightDp(s))
        val panel = activePanel
        val typingPanel = panel is PanelTextSink
        val panelHeight = if (typingPanel) dp(typingPanelHeightDp(s, keysHeight)) else keysHeight

        frame.layoutParams = frame.layoutParams.apply { height = keysHeight + (if (typingPanel) panelHeight else 0) }
        panelHost.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            panelHeight,
            android.view.Gravity.TOP
        )
        keyboardView.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            keysHeight,
            android.view.Gravity.BOTTOM
        )

        when {
            panel == null -> {
                panelHost.visibility = View.GONE
                keyboardView.visibility = View.VISIBLE
                keyboardView.interactive = true
            }

            typingPanel -> {
                panelHost.visibility = View.VISIBLE
                keyboardView.visibility = View.VISIBLE
                keyboardView.interactive = true
            }

            else -> {
                panelHost.visibility = View.VISIBLE
                keyboardView.visibility = View.GONE
                keyboardView.interactive = false
            }
        }
        frame.requestLayout()
    }

    private fun handlePanelEvent(event: PanelEvent) {
        when (event) {
            is PanelEvent.InsertText -> {
                engine.typeSymbol(event.text)
                if (!event.keepPanelOpen) closePanel()
            }

            is PanelEvent.ExpandCommand -> {
                val inputs = VariableParser.extractInputs(event.command.body)
                // In a password/number/URI field nothing may be expanded. The panel stays open
                // and says why, instead of closing as if it had worked.
                if (!engine.editor.expansionsAllowed) {
                    toast(R.string.toast_expansion_blocked)
                    return
                }
                closePanel()
                if (inputs.isEmpty()) {
                    // From the panel there is no token to replace: the text goes in at the caret.
                    if (!engine.insertExpansion(event.command)) {
                        toast(R.string.toast_expansion_blocked)
                    }
                } else {
                    pendingVariableCommand = event.command
                    pendingVariableReplacesToken = false
                    variableForm.show(event.command, settings.primaryLanguage.tag)
                }
            }

            PanelEvent.OpenEmojiPanel -> toggleEmojiPanel()
            PanelEvent.OpenClipboardPanel -> togglePanel(clipboardPanelInstance())
            PanelEvent.ClosePanel -> closePanel()
            PanelEvent.OpenSettings -> openManagementApp(MainActivity.EXTRA_SCREEN_SETTINGS)
            PanelEvent.OpenCommandManager -> openManagementApp(MainActivity.EXTRA_SCREEN_COMMANDS)
            PanelEvent.HideKeyboard -> requestHideSelf(0)
        }
    }

    /** Short, content-free feedback inside the IME window's own system toast. */
    private fun toast(messageRes: Int) {
        android.widget.Toast.makeText(this, messageRes, android.widget.Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------------------ language, voice, settings

    private fun otherLanguage(current: Language): Language =
        if (current == Language.PT_BR) Language.EN else Language.PT_BR

    private fun toggleLanguage() {
        val next = otherLanguage(settings.primaryLanguage)
        serviceScope.launch {
            container.settings.update { it.copy(primaryLanguage = next) }
            container.lexicon.ensureLoaded(next)
            engine.refresh()
        }
    }

    /**
     * Returns the id of an installed voice IME, or null when the device has none.
     *
     * Android does not expose a public constant for the voice subtype mode, so the documented
     * subtype mode string ("voice") is compared directly — this is the value AOSP's own
     * `InputMethodManager` uses.
     */
    private fun voiceImeId(): String? {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return null
        return try {
            imm.enabledInputMethodList.firstOrNull { info ->
                info.subtypeCount > 0 &&
                    info.getSubtypeAt(0).mode.equals(VOICE_SUBTYPE_MODE, ignoreCase = true)
            }?.id
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Voice typing through the device's own voice input method (the officially supported path).
     * Expansor asks the system to switch IMEs; it never records audio itself and needs no
     * microphone permission.
     */
    private fun switchToVoiceInput(): Boolean {
        val id = voiceImeId() ?: return false
        return try {
            switchInputMethod(id)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun openManagementApp(screen: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(MainActivity.EXTRA_SCREEN, screen)
        }
        runCatching { startActivity(intent) }
    }

    // ------------------------------------------------------------------ toolbar

    override fun onCommands() = togglePanel(commandsPanelInstance())

    override fun onOpenApp() = openManagementApp(MainActivity.EXTRA_SCREEN_COMMANDS)

    override fun onSettings() = openManagementApp(MainActivity.EXTRA_SCREEN_SETTINGS)

    override fun onClipboard() = togglePanel(clipboardPanelInstance())

    override fun onVoice() {
        switchToVoiceInput()
    }

    // ------------------------------------------------------------------ test/diagnostics hooks

    /**
     * Used by instrumented tests: exposes the live keyboard view so UiAutomator can assert on
     * key geometry. Not part of the user-facing behaviour.
     */
    fun keyboardViewForTests(): KeyboardView? = if (::keyboardView.isInitialized) keyboardView else null

    fun typingEngineForTests(): TypingEngine = engine

    /**
     * True when an editor is really bound. UiAutomator cannot tell a keyboard that is merely on
     * screen from one that already has an `InputConnection`, and a key pressed in that gap would
     * be silently lost — the instrumented tests wait on this before typing.
     */
    fun hasLiveEditorForTests(): Boolean = currentInputConnection != null

    companion object {
        /**
         * The live service instance, for instrumented tests only (they run in this process).
         * Cleared in [onDestroy] so it never keeps the service alive.
         */
        @Volatile
        var instanceForTests: ExpansorIme? = null
            private set

        /**
         * Suggestion strip height.
         *
         * The reference keyboard has no strip at all in the screenshots (the field was empty), so
         * it is kept thin — 30 dp is the three-chip band plus its icons and nothing else.
         */
        private const val STRIP_HEIGHT_DP = 30

        /** Icon toolbar height, measured from the reference keyboard screenshots (68 px @ 2x). */
        private const val TOOLBAR_HEIGHT_DP = 34

        /**
         * Height the emoji/command search panel takes above the keys while it is open. The keys
         * stay visible below it because a text field inside the IME window has no input method of
         * its own — the keyboard itself has to feed the search field.
         */
        private const val PANEL_TYPING_HEIGHT_DP = 220

        /** Never take the panel below this, even on a screen too short to fit the preferred size. */
        private const val MIN_PANEL_HEIGHT_DP = 120

        /** Vertical space kept for the application's field while a search panel is open. */
        private const val MIN_EDITOR_AREA_DP = 120

        /** Below this length the system spell checker is not worth asking (and usually wrong). */
        private const val MIN_WORD_FOR_SYSTEM_SPELLCHECK = 4

        /** The subtype mode string AOSP uses for voice input methods. */
        private const val VOICE_SUBTYPE_MODE = "voice"
    }
}
