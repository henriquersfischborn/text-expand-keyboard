package com.expansor.keyboard.core.typing

import android.view.KeyEvent
import com.expansor.keyboard.core.expansion.CommandIndex
import com.expansor.keyboard.core.expansion.CommandTokenDetector
import com.expansor.keyboard.core.expansion.VariableParser
import com.expansor.keyboard.core.input.FieldProfile
import com.expansor.keyboard.core.input.InputSession
import com.expansor.keyboard.core.model.Command
import com.expansor.keyboard.core.model.CommandActivation
import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.core.suggest.AutocorrectDecision
import com.expansor.keyboard.core.suggest.AutocorrectEngine
import com.expansor.keyboard.core.suggest.Suggestion
import com.expansor.keyboard.core.suggest.SuggestionKind
import com.expansor.keyboard.core.suggest.SuggestionProvider
import com.expansor.keyboard.core.suggest.SuggestionRequest
import com.expansor.keyboard.core.text.TextRules
import java.util.Locale

/**
 * The typing state machine: composing word, shift/caps, autocorrect at word commit, command
 * detection, deletion, cursor movement.
 *
 * Design notes
 * ------------
 * * The word being typed lives in the editor's *composing region* (`setComposingText`), exactly
 *   like a stock keyboard. That is what makes underline/undo/arrow-key behaviour inside other
 *   apps work, and it means we always know the precise text we are allowed to replace.
 * * Autocorrect is decided only when a word is *committed* (space, punctuation, enter). Deciding
 *   per keystroke would either slow typing down or flicker corrections while the user types.
 * * The text around the cursor is cached once per edit ([contextBefore]) instead of being
 *   re-fetched by every rule: each `InputConnection` read is an IPC, so this keeps a keystroke
 *   at one round trip.
 * * Every destructive operation re-reads the field immediately before acting, so a cursor move
 *   or a dead connection can never destroy text.
 * * Nothing typed here is ever persisted, except words the user explicitly adds to the personal
 *   dictionary.
 */
class TypingEngine(
    private val session: InputSession,
    private val settings: () -> Settings,
    private val language: () -> Language,
    private val commandIndex: () -> CommandIndex,
    private val autocorrect: AutocorrectEngine?,
    private val suggestions: SuggestionProvider?,
    private val listener: Listener
) {

    interface Listener {
        fun onSuggestionsChanged(items: List<Suggestion>)
        fun onCommandChipChanged(command: Command?, typedToken: String)
        fun onShiftStateChanged(shifted: Boolean, capsLock: Boolean)
        fun onCorrectionApplied(original: String, corrected: String)
        /** The editor action to display on the enter key (0 = plain newline). */
        fun onEditorActionChanged(actionId: Int)
        /**
         * The user refused a correction and kept a word the dictionary did not know. Only fires
         * when the field, the settings and the word itself allow personal learning.
         */
        fun onUnknownWordKept(word: String) {}
    }

    var editor: FieldProfile = FieldProfile.DEFAULT
        private set

    /** The word currently in the composing region. */
    private val composing = StringBuilder()

    /** Text before the caret, cached once per edit (see class docs). */
    private var contextBefore: String = ""

    /** Cursor position we expect after our own edits; a mismatch means the user moved it. */
    private var expectedCursor = -1

    private var shiftPressed = false
    private var capsLock = false

    /** Last automatic correction, kept so backspace can undo it. */
    private var lastCorrection: CorrectionRecord? = null

    /**
     * True when the space right before the caret was inserted by smart punctuation. Only then is
     * a following space tap swallowed — otherwise the key would refuse to type two spaces at all
     * (the user may want indentation, and "ponto por espaço duplo" can be turned off).
     */
    private var lastSpaceWasAutomatic = false

    val composingWord: String get() = composing.toString()

    val isCapsLock: Boolean get() = capsLock

    val isShiftActive: Boolean
        get() = shiftPressed || capsLock || autoShiftActive()

    /** True when a command token is being typed at the cursor. */
    val isTypingCommand: Boolean
        get() = editor.expansionsAllowed &&
            CommandTokenDetector.detect(contextBefore, settings().commandPrefix) != null

    // ------------------------------------------------------------------ lifecycle

    fun onStartInput(profile: FieldProfile) {
        editor = profile
        resetComposing()
        lastCorrection = null
        shiftPressed = false
        capsLock = false
        listener.onEditorActionChanged(if (profile.noEnterAction) 0 else profile.actionId)
        refreshContext()
        refresh()
    }

    fun onFinishInput() {
        resetComposing()
        lastCorrection = null
        contextBefore = ""
        listener.onSuggestionsChanged(emptyList())
        listener.onCommandChipChanged(null, "")
    }

    /** Called by the IME when the editor reports a new selection. */
    fun onUpdateSelection(newSelStart: Int, composingStart: Int, composingEnd: Int) {
        // The editor mirrors our own edits; only a *different* cursor means the user (or the
        // app) moved it, and in that case a composing word we still hold is stale.
        if (expectedCursor >= 0 && newSelStart != expectedCursor) {
            resetComposing()
        } else if (expectedCursor < 0) {
            // We had no prediction to compare against — the first edit in a field, or right
            // after a key event. What the editor reports is the truth: adopt it and keep the
            // word we are composing, otherwise the next keystroke would *replace* the first
            // letter instead of appending to it (a real bug found on device).
            expectedCursor = newSelStart
        }
        refreshContext()
        refresh()
    }

    private fun resetComposing() {
        composing.setLength(0)
        expectedCursor = -1
    }

    // ------------------------------------------------------------------ letters

    fun typeCharacter(raw: Char) {
        if (!session.isAlive) return
        lastSpaceWasAutomatic = false
        val upper = isShiftActive
        val c = if (raw.isLetter() && upper) raw.uppercaseChar() else raw
        composing.append(c)
        session.setComposingText(composing, 1)
        syncCursor()
        shiftPressed = false
        lastCorrection = null
        afterEdit()
    }

    /** Inserts text that cannot belong to a word (symbol, emoji, formatting character). */
    fun typeSymbol(text: CharSequence) {
        if (!session.isAlive) return
        lastCorrection = null
        lastSpaceWasAutomatic = false
        // A symbol is a one-shot: shift never stays armed after it (a symbol has no case).
        shiftPressed = false
        if (composing.isNotEmpty()) {
            // A symbol terminates the word but must not be autocorrected away.
            session.commitText(composing.toString(), 1)
            composing.setLength(0)
        }
        session.commitText(text, 1)
        syncCursor()
        afterEdit()
    }

    // ------------------------------------------------------------------ space / enter

    fun onSpace() {
        if (!session.isAlive) return
        val s = settings()

        // Automatic command expansion: the user finished typing a complete command. It runs
        // before the word is committed — the trigger may still be in the composing region.
        if (autoExpandCommand()) {
            session.commitText(" ", 1)
            syncCursor()
            afterEdit()
            return
        }

        if (composing.isNotEmpty()) {
            commitComposingWord(keepTrailingSpace = true)
            afterEdit()
            return
        }

        if (s.doubleSpacePeriod && !editor.uri && !editor.email && shouldTurnDoubleSpaceIntoPeriod()) {
            session.deleteSurroundingText(1, 0)
            session.commitText(". ", 1)
            syncCursor()
            lastCorrection = null
            afterEdit()
            return
        }

        // The caret already follows the space our own punctuation inserted: stacking another
        // one produced "oi.  ". A space the user typed is never swallowed.
        if (lastSpaceWasAutomatic && contextBefore.endsWith(" ")) return

        session.commitText(" ", 1)
        lastSpaceWasAutomatic = false
        syncCursor()
        afterEdit()
    }

    /**
     * Expands the command right before the caret when the user chose automatic activation.
     * Returns true when something was expanded (the caller then adds its terminator).
     */
    private fun autoExpandCommand(): Boolean {
        val s = settings()
        if (s.commandActivation != CommandActivation.AUTOMATIC) return false
        if (!editor.expansionsAllowed) return false
        val command = commandBeforeCursor() ?: return false
        // `Command.confirmBeforeExpand` governs the *chip* path, where the tap is the
        // confirmation. Choosing "Automática" in Settings is the user's global answer to the same
        // question, and it has to win here: refusing to expand would leave the token committed
        // with the terminator, after which it can no longer be expanded at all.
        return expandCommandAtCursor(command)
    }

    /**
     * Expands [command] over the token that is actually at the cursor, in whatever case the user
     * typed it (`/BomDia`): the command list is matched case-insensitively, so the replacement
     * has to be too. Callers that pass only the command used to fail silently on mixed case.
     */
    fun expandCommandAtCursor(command: Command, values: Map<String, String> = emptyMap()): Boolean {
        val prefix = settings().commandPrefix
        val typed = CommandTokenDetector.detect(contextBefore, prefix)?.trigger
        return expandCommand(command, values, typedTrigger = typed ?: command.trigger)
    }

    private fun shouldTurnDoubleSpaceIntoPeriod(): Boolean {
        // contextBefore ends with exactly one space that follows a word character.
        val before = contextBefore
        if (before.length < 2) return false
        return before[before.length - 1] == ' ' && TextRules.isWordChar(before[before.length - 2])
    }

    fun onEnter() {
        if (!session.isAlive) return
        lastSpaceWasAutomatic = false
        autoExpandCommand()
        if (composing.isNotEmpty()) commitComposingWord(keepTrailingSpace = false)
        val action = if (editor.noEnterAction) 0 else editor.actionId
        if (action != 0 && !editor.multiline) {
            session.performEditorAction(action)
        } else {
            session.commitText("\n", 1)
        }
        syncCursor()
        afterEdit()
    }

    // ------------------------------------------------------------------ punctuation

    /**
     * Punctuation and closing marks. Applies smart spacing exactly once and never inside
     * URLs/e-mails, where the user is typing syntax rather than prose.
     */
    fun onPunctuation(p: Char) {
        if (!session.isAlive) return
        val s = settings()
        // A complete command followed by punctuation expands instead of being committed.
        autoExpandCommand()
        // Whether the caret sits in address/number syntax rather than in a sentence. This has to
        // be decided *before* the punctuation is inserted: at `ana` + `.` the text before the
        // caret cannot yet look like a domain, so the e-mail/URL field itself is the signal.
        val inSyntax = editor.email || editor.uri || editor.numeric ||
            TextRules.insideUrlOrEmail(contextBefore) ||
            TextRules.punctuationContinuesSyntax(contextBefore, p)
        if (composing.isNotEmpty()) {
            commitComposingWord(keepTrailingSpace = false)
        } else if (s.smartPunctuation && !inSyntax && p != '\'') {
            val before = contextBefore
            if (before.length >= 2 &&
                before[before.length - 1] == ' ' &&
                TextRules.isWordChar(before[before.length - 2])
            ) {
                session.deleteSurroundingText(1, 0)
            }
        }
        session.commitText(p.toString(), 1)
        syncCursor()
        shiftPressed = false
        var insertedSpace = false
        if (s.smartPunctuation && !inSyntax && TextRules.needsSpaceAfter(p)) {
            val after = session.textAfterCursor(1)?.toString()
            if (after.isNullOrEmpty() || (after[0] != ' ' && !TextRules.isClosingPunctuation(after[0]))) {
                session.commitText(" ", 1)
                insertedSpace = true
            }
        }
        lastSpaceWasAutomatic = insertedSpace
        syncCursor()
        afterEdit()
    }

    // ------------------------------------------------------------------ deletion

    fun onBackspace() {
        if (!session.isAlive) return
        lastSpaceWasAutomatic = false

        // Undo an autocorrect first: restoring the typed word is what users expect.
        if (lastCorrection != null && composing.isEmpty()) {
            if (undoLastCorrection()) {
                afterEdit()
                return
            }
            lastCorrection = null
        }

        if (composing.isNotEmpty()) {
            composing.removeLastCodePoint()
            if (composing.isEmpty()) session.finishComposingText() else session.setComposingText(composing, 1)
            syncCursor()
            afterEdit()
            return
        }
        deleteBeforeCodePoints(1)
        afterEdit()
    }

    /** Deletes the word before the caret (long-press backspace). */
    fun onDeleteWord() {
        if (!session.isAlive) return
        lastCorrection = null
        if (composing.isNotEmpty()) {
            composing.setLength(0)
            session.finishComposingText()
            deleteBeforeCodePoints(1)
            afterEdit()
            return
        }
        val before = textBefore(64)
        var i = before.length
        while (i > 0 && !TextRules.isWordChar(before[i - 1])) i--
        while (i > 0 && (TextRules.isWordChar(before[i - 1]) || before[i - 1] == '\'')) i--
        val count = before.length - i
        deleteBeforeCodePoints(if (count > 0) count else 1)
        afterEdit()
    }

    // ------------------------------------------------------------------ shift / caps

    /** Cycles shift -> caps lock -> off, matching the double-tap convention. */
    fun onShiftTapped() {
        when {
            capsLock -> {
                capsLock = false
                shiftPressed = false
            }
            shiftPressed -> {
                shiftPressed = false
                capsLock = true
            }
            else -> shiftPressed = true
        }
        emitShiftState()
    }

    fun resetShift() {
        if (shiftPressed || capsLock) {
            shiftPressed = false
            capsLock = false
            emitShiftState()
        }
    }

    private fun autoShiftActive(): Boolean {
        val s = settings()
        if (!s.autoCapitalize) return false
        if (editor.secure || editor.numeric || editor.uri || editor.email) return false
        return TextRules.shouldCapitalizeNext(contextBefore)
    }

    private fun emitShiftState() {
        listener.onShiftStateChanged(isShiftActive, capsLock)
    }

    // ------------------------------------------------------------------ cursor

    /**
     * Moves the caret by [delta] characters using DPAD key events — the only portable way for
     * an IME to move a caret (there is no public InputConnection API for it). Never moves past
     * the beginning/end of the editor.
     */
    fun moveCursor(delta: Int): Boolean {
        if (!session.isAlive || delta == 0) return false
        // The word we were composing is no longer ours to replace; closing the composing region
        // first keeps editors that ignore caret moves inside a composition (WebView) from
        // letting the next letter replace the whole word.
        if (composing.isNotEmpty()) session.finishComposingText()
        resetComposing()
        val available = if (delta < 0) {
            session.textBeforeCursor(kotlin.math.abs(delta))?.length ?: 0
        } else {
            session.textAfterCursor(kotlin.math.abs(delta))?.length ?: 0
        }
        if (available == 0) return false
        val key = if (delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(kotlin.math.abs(delta).coerceAtMost(available)) { session.sendKeyEvent(key) }
        syncCursor()
        afterEdit()
        return true
    }

    // ------------------------------------------------------------------ suggestions

    /** Recomputes the strip and the shift state. Runs once per edit. */
    fun refresh() {
        if (!session.isAlive) return
        val s = settings()
        emitShiftState()

        val exact = commandBeforeCursor()
        listener.onCommandChipChanged(exact, exact?.let { it.trigger } ?: "")

        if (isTypingCommand) {
            // While a command is being typed the strip belongs to the command, not to words.
            listener.onSuggestionsChanged(emptyList())
            return
        }
        if (!editor.suggestionsAllowed || !s.suggestionsEnabled) {
            listener.onSuggestionsChanged(emptyList())
            return
        }
        val provider = suggestions
        if (provider == null) {
            listener.onSuggestionsChanged(emptyList())
            return
        }
        val request = SuggestionRequest(
            before = contextBefore,
            currentWord = composing.toString(),
            language = language(),
            settings = s,
            secureField = editor.secure,
            max = 3
        )
        val items = try {
            provider.suggest(request)
        } catch (_: Throwable) {
            emptyList()
        }
        listener.onSuggestionsChanged(items)
    }

    // ------------------------------------------------------------------ commands

    private fun commandBeforeCursor(): Command? {
        if (!editor.expansionsAllowed) return null
        val token = CommandTokenDetector.detect(contextBefore, settings().commandPrefix) ?: return null
        return commandIndex().exact(token.trigger)
    }

    /** Prefix matches for the command panel while the user types. */
    fun commandSuggestionsForCurrentToken(limit: Int = 6): List<Command> {
        val token = CommandTokenDetector.detect(contextBefore, settings().commandPrefix) ?: return emptyList()
        return commandIndex().prefixMatches(token.trigger, limit)
    }

    /**
     * Replaces the typed command with its rendered text.
     *
     * This is the only operation that deletes text the user did not explicitly delete, so it
     * validates everything again immediately before touching the editor:
     *  1. the connection is alive;
     *  2. the field is not secure/numeric/URI;
     *  3. the exact `/command` (optionally followed by a single space) is still right before the
     *     caret.
     * If any check fails it returns false and the text is left untouched.
     */
    fun expandCommand(
        command: Command,
        values: Map<String, String> = emptyMap(),
        typedTrigger: String = command.trigger
    ): Boolean {
        val s = settings()
        if (!session.isAlive || !editor.expansionsAllowed) return false
        // The trigger is usually still in the composing region: close it before editing, or
        // editors that ignore deleteSurroundingText inside a composition (WebView) duplicate
        // the expansion.
        if (composing.isNotEmpty()) {
            session.finishComposingText()
            composing.setLength(0)
        }
        val tokenText = s.commandPrefix + typedTrigger
        val deleteChars = tokenText.length + 1 // +1 probe for the optional trailing space
        val before = textBefore(deleteChars + 1)
        val withSpace = before.endsWith("$tokenText ")
        if (!withSpace && !before.endsWith(tokenText)) return false

        val rendered = VariableParser.render(command.body, values, language().tag)
        if (rendered.isEmpty()) return false

        val lengthToDelete = tokenText.length + if (withSpace) 1 else 0
        val tail = before.takeLast(lengthToDelete)
        val codePoints = tail.codePointCount(0, tail.length)

        session.beginBatchEdit()
        val deleted = deleteBeforeCodePoints(codePoints)
        if (!deleted) {
            session.endBatchEdit()
            return false
        }
        session.commitText(rendered, 1)
        if (withSpace) session.commitText(" ", 1)
        session.endBatchEdit()
        composing.setLength(0)
        syncCursor()
        afterEdit()
        return true
    }

    /** Convenience for the command panel: expands and returns false when the guard refused. */
    fun expandCommandById(command: Command, values: Map<String, String>): Boolean =
        expandCommand(command, values)

    /** Replaces a command that is *not* at the cursor (quick access to favourites). */
    fun insertExpansion(command: Command, values: Map<String, String> = emptyMap()): Boolean {
        if (!session.isAlive || !editor.expansionsAllowed) return false
        val rendered = VariableParser.render(command.body, values, language().tag)
        if (rendered.isEmpty()) return false
        if (composing.isNotEmpty()) {
            session.commitText(composing.toString(), 1)
            composing.setLength(0)
        }
        session.commitText(rendered, 1)
        syncCursor()
        afterEdit()
        return true
    }

    // ------------------------------------------------------------------ suggestion click

    fun applySuggestion(suggestion: Suggestion): Boolean {
        if (!session.isAlive) return false
        when (suggestion.kind) {
            SuggestionKind.CURRENT_WORD, SuggestionKind.TYPED_WORD -> {
                if (composing.isEmpty()) return false
                val kept = suggestion.text
                val learnable = suggestion.kind == SuggestionKind.TYPED_WORD &&
                    editor.learningAllowed &&
                    settings().userWordLearning &&
                    isLearnableWord(kept)
                session.commitText(kept, 1)
                composing.setLength(0)
                lastCorrection = null
                syncCursor()
                afterEdit()
                if (learnable) listener.onUnknownWordKept(kept)
                return true
            }

            SuggestionKind.NEXT_WORD -> {
                if (composing.isNotEmpty()) {
                    session.commitText(composing.toString(), 1)
                    composing.setLength(0)
                    session.commitText(" ", 1)
                } else if (!contextBefore.endsWith(" ")) {
                    session.commitText(" ", 1)
                }
                session.commitText(suggestion.text, 1)
                syncCursor()
                afterEdit()
                return true
            }

            SuggestionKind.COMMAND, SuggestionKind.FAVORITE_COMMAND -> {
                val trigger = suggestion.text.removePrefix(settings().commandPrefix).lowercase(Locale.ROOT)
                val command = commandIndex().exact(trigger) ?: return false
                // While a command token is being typed, either chip must *replace* it: appending
                // the expansion after the token produced "/boBom dia!".
                val token = CommandTokenDetector.detect(contextBefore, settings().commandPrefix)
                return if (suggestion.kind == SuggestionKind.COMMAND || token != null) {
                    expandCommand(command, typedTrigger = token?.trigger ?: command.trigger)
                } else {
                    insertExpansion(command)
                }
            }
        }
    }

    /**
     * Restores the word that an automatic correction replaced (the "desfazer" action).
     *
     * The correction may have been followed by punctuation and a space (correction happens on
     * `.` and `,` too), so the text after the corrected word is validated as "trailing
     * separators only" and then put back verbatim: `não, ` becomes `nao, `.
     */
    fun undoLastCorrection(): Boolean {
        val record = lastCorrection ?: return false
        lastCorrection = null
        if (!session.isAlive) return false
        val before = textBefore(record.corrected.length + UNDO_LOOKBEHIND)
        val index = before.lastIndexOf(record.corrected)
        if (index < 0) return false
        val suffix = before.substring(index + record.corrected.length)
        if (suffix.any { it !in UNDO_TRAILING_CHARS }) return false
        val toReplace = record.corrected + suffix
        session.beginBatchEdit()
        deleteBeforeCodePoints(toReplace.codePointCount(0, toReplace.length))
        session.commitText(record.original + suffix, 1)
        session.endBatchEdit()
        composing.setLength(0)
        syncCursor()
        afterEdit()
        return true
    }

    val hasUndoableCorrection: Boolean
        get() = lastCorrection != null

    /** Keeps exactly what the user typed, refusing the pending correction. */
    fun keepTypedWord(): Boolean {
        if (composing.isEmpty()) return false
        return applySuggestion(Suggestion(composing.toString(), SuggestionKind.TYPED_WORD))
    }

    /** A word worth remembering: letters, apostrophes and hyphens, long enough to be a word. */
    private fun isLearnableWord(word: String): Boolean {
        if (word.length < MIN_WORD_TO_LEARN) return false
        if (TextRules.isProtectedWord(word)) return false
        return word.all { it.isLetter() || it == '\'' || it == '-' }
    }

    // ------------------------------------------------------------------ helpers

    private fun commitComposingWord(keepTrailingSpace: Boolean) {
        val word = composing.toString()
        composing.setLength(0)
        if (word.isEmpty()) {
            if (keepTrailingSpace) {
                session.commitText(" ", 1)
                syncCursor()
            }
            return
        }
        val s = settings()
        val correctionAllowed =
            editor.suggestionsAllowed && s.autocorrect && !TextRules.isProtectedWord(word) && !isTypingCommand

        var finalWord = word
        if (correctionAllowed && autocorrect != null) {
            val decision: AutocorrectDecision = try {
                autocorrect.evaluate(word, contextBefore, language(), s.autocorrectLevel)
            } catch (_: Throwable) {
                AutocorrectDecision.NONE
            }
            val replacement = decision.replacement
            if (replacement != null && replacement != word) {
                finalWord = replacement
                lastCorrection = CorrectionRecord(word, replacement, keepTrailingSpace)
                listener.onCorrectionApplied(word, replacement)
            }
        }
        lastSpaceWasAutomatic = false
        session.commitText(finalWord, 1)
        if (keepTrailingSpace) session.commitText(" ", 1)
        syncCursor()
    }

    private fun textBefore(limit: Int): String = session.textBeforeCursor(limit)?.toString() ?: ""

    private fun refreshContext() {
        contextBefore = textBefore(CONTEXT_LIMIT)
    }

    private fun syncCursor() {
        session.refreshSelection()
        val sel = session.selectionStart
        expectedCursor = if (sel >= 0) sel else -1
    }

    private fun afterEdit() {
        refreshContext()
        refresh()
    }

    /** Deletes [count] code points before the caret, falling back to UTF-16 units. */
    private fun deleteBeforeCodePoints(count: Int): Boolean {
        if (count <= 0) return true
        if (session.deleteSurroundingCodePoints(count, 0)) {
            syncCursor()
            return true
        }
        var remaining = count
        while (remaining > 0) {
            val before = textBefore(2)
            val units = if (before.length >= 2 && Character.isHighSurrogate(before[before.length - 2])) 2 else 1
            if (!session.deleteSurroundingText(units, 0)) return false
            remaining--
        }
        syncCursor()
        return true
    }

    private fun StringBuilder.removeLastCodePoint() {
        if (isEmpty()) return
        if (length >= 2 && Character.isLowSurrogate(this[length - 1]) && Character.isHighSurrogate(this[length - 2])) {
            setLength(length - 2)
        } else {
            setLength(length - 1)
        }
    }

    private data class CorrectionRecord(
        val original: String,
        val corrected: String,
        val hadTrailingSpace: Boolean
    )

    companion object {
        /** How much text before the caret we inspect (bounds every IPC read). */
        const val CONTEXT_LIMIT = 200

        /** Shortest word that may be learned into the personal dictionary. */
        const val MIN_WORD_TO_LEARN = 3

        /** Extra characters read past a corrected word when looking for its separators. */
        private const val UNDO_LOOKBEHIND = 4

        /** Separators that may follow a corrected word and are put back by the undo. */
        private const val UNDO_TRAILING_CHARS = " \t.,;:!?…)]}\"'_"
    }
}

