package com.expansor.keyboard.core.typing

import com.expansor.keyboard.core.expansion.CommandIndex
import com.expansor.keyboard.core.input.FieldProfile
import com.expansor.keyboard.core.model.Command
import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.core.suggest.AutocorrectDecision
import com.expansor.keyboard.core.suggest.AutocorrectEngine
import com.expansor.keyboard.core.suggest.Suggestion
import com.expansor.keyboard.core.suggest.SuggestionKind
import com.expansor.keyboard.core.suggest.SuggestionProvider
import com.expansor.keyboard.core.suggest.SuggestionRequest
import com.expansor.keyboard.testing.FakeInputSession
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Behavioural tests of the typing state machine, run on the JVM against [FakeInputSession].
 *
 * These are the tests that protect the keyboard's most important promise: what the user types is
 * what ends up in the field, autocorrect only fires when it should, and a command is only ever
 * replaced when it is still exactly where the user typed it.
 */
class TypingEngineTest {

    // ------------------------------------------------------------------ harness

    private class RecordingListener : TypingEngine.Listener {
        var suggestions: List<Suggestion> = emptyList()
        var command: Command? = null
        var typedToken: String = ""
        var shift = false
        var caps = false
        var corrections = mutableListOf<Pair<String, String>>()
        var actionId: Int = 0

        override fun onSuggestionsChanged(items: List<Suggestion>) {
            suggestions = items
        }

        override fun onCommandChipChanged(command: Command?, typedToken: String) {
            this.command = command
            this.typedToken = typedToken
        }

        override fun onShiftStateChanged(shifted: Boolean, capsLock: Boolean) {
            shift = shifted
            caps = capsLock
        }

        override fun onCorrectionApplied(original: String, corrected: String) {
            corrections += original to corrected
        }

        override fun onEditorActionChanged(actionId: Int) {
            this.actionId = actionId
        }
    }

    private class Harness(
        initialText: String = "",
        settings: Settings = Settings(autoCapitalize = false, autocorrect = true),
        profile: FieldProfile = FieldProfile.DEFAULT,
        commands: List<Command> = emptyList()
    ) {
        val session = FakeInputSession(initialText)
        val settingsFlow = MutableStateFlow(settings)
        val listener = RecordingListener()
        val autocorrect: AutocorrectEngine = object : AutocorrectEngine {
            override fun evaluate(
                word: String,
                contextBefore: CharSequence,
                language: Language,
                level: com.expansor.keyboard.core.model.AutocorrectLevel
            ): AutocorrectDecision = when (word) {
                "nao" -> AutocorrectDecision("não", 0.9, "diacritics")
                "voce" -> AutocorrectDecision("você", 0.9, "diacritics")
                "qasa" -> AutocorrectDecision("casa", 0.8, "typo-1")
                else -> AutocorrectDecision.NONE
            }
        }
        val suggestions: SuggestionProvider = object : SuggestionProvider {
            override fun suggest(request: SuggestionRequest): List<Suggestion> =
                if (request.currentWord.isEmpty()) {
                    listOf(Suggestion("próxima", SuggestionKind.NEXT_WORD))
                } else {
                    listOf(
                        Suggestion(request.currentWord.uppercase() + "-sug", SuggestionKind.CURRENT_WORD)
                    )
                }
        }
        val engine = TypingEngine(
            session = session,
            settings = { settingsFlow.value },
            language = { settingsFlow.value.primaryLanguage },
            commandIndex = { CommandIndex(commands, settingsFlow.value.commandPrefix) },
            autocorrect = autocorrect,
            suggestions = suggestions,
            listener = listener
        )

        init {
            engine.onStartInput(profile)
        }

        fun type(text: String) {
            for (c in text) {
                if (c.isLetter()) engine.typeCharacter(c) else engine.onPunctuation(c)
            }
        }
    }

    private fun command(trigger: String, body: String, id: String = trigger) = Command(
        id = id,
        trigger = trigger,
        name = trigger,
        body = body
    )

    // ------------------------------------------------------------------ basic typing

    @Test
    fun `typing letters puts them in the field`() {
        val h = Harness()
        h.type("casa")
        assertEquals("casa", h.session.text())
    }

    @Test
    fun `auto capitalization at the start of the field`() {
        val h = Harness(settings = Settings(autoCapitalize = true))
        h.type("bom dia")
        assertTrue("buffer was ${h.session.text()}", h.session.text().startsWith("B"))
    }

    /**
     * Regression: on device the caret is unknown (`-1`) until the editor reports it, and the
     * framework reports the new selection right after our first edit. That report used to be
     * mistaken for "the user moved the caret", the composing word was dropped, and the *next*
     * keystroke replaced the first letter instead of appending to it — typing "bom" produced
     * "om". (Found by ImeEndToEndTest on the emulator.)
     */
    @Test
    fun `first keystroke survives the first selection report`() {
        val h = Harness()
        h.session.reportUnknownSelection = true
        h.engine.typeCharacter('b')
        h.engine.onUpdateSelection(newSelStart = 1, composingStart = 0, composingEnd = 1)
        h.session.reportUnknownSelection = false
        h.type("om")
        assertEquals("bom", h.session.text())
    }

    @Test
    fun `auto capitalization after a sentence`() {
        val h = Harness("Oi. ", settings = Settings(autoCapitalize = true))
        h.type("tudo")
        assertEquals("Oi. Tudo", h.session.text())
    }

    @Test
    fun `shift only affects one character`() {
        val h = Harness()
        h.engine.onShiftTapped()
        h.type("a")
        h.type("b")
        assertEquals("Ab", h.session.text())
    }

    @Test
    fun `double shift engages caps lock for several characters`() {
        val h = Harness()
        h.engine.onShiftTapped()
        h.engine.onShiftTapped()
        h.type("abc")
        assertEquals("ABC", h.session.text())
        assertTrue(h.engine.isCapsLock)
    }

    @Test
    fun `space commits the word and adds a space`() {
        val h = Harness()
        h.type("oi")
        h.engine.onSpace()
        assertEquals("oi ", h.session.text())
    }

    @Test
    fun `backspace deletes one character at a time`() {
        val h = Harness()
        h.type("abc")
        h.engine.onBackspace()
        assertEquals("ab", h.session.text())
        h.engine.onBackspace()
        assertEquals("a", h.session.text())
    }

    @Test
    fun `delete word removes the whole previous word`() {
        val h = Harness("bom dia ")
        h.engine.onDeleteWord()
        assertEquals("bom ", h.session.text())
    }

    // ------------------------------------------------------------------ autocorrect

    @Test
    fun `autocorrect restores missing diacritics on word commit`() {
        val h = Harness()
        h.type("nao")
        h.engine.onSpace()
        assertEquals("não ", h.session.text())
        assertTrue(h.listener.corrections.isNotEmpty())
    }

    @Test
    fun `backspace right after an autocorrect restores what was typed`() {
        val h = Harness()
        h.type("nao")
        h.engine.onSpace()
        assertEquals("não ", h.session.text())
        h.engine.onBackspace()
        assertEquals("nao ", h.session.text())
    }

    @Test
    fun `autocorrect is skipped for protected words`() {
        val h = Harness()
        h.type("NASA")
        // typeCharacter upper-cases only when shift is active; use caps lock to simulate ALL CAPS
        h.engine.onShiftTapped()
        h.engine.onShiftTapped()
        h.type("TESTE")
        h.engine.onSpace()
        assertTrue(h.session.text().contains("TESTE"))
    }

    @Test
    fun `autocorrect can be disabled by settings`() {
        val h = Harness(settings = Settings(autocorrect = false, autoCapitalize = false))
        h.type("nao")
        h.engine.onSpace()
        assertEquals("nao ", h.session.text())
    }

    @Test
    fun `secure field never autocorrects nor suggests`() {
        val h = Harness(profile = FieldProfile(secure = true))
        h.type("nao")
        h.engine.onSpace()
        assertEquals("nao ", h.session.text())
        assertTrue(h.listener.suggestions.isEmpty())
    }

    // ------------------------------------------------------------------ punctuation

    @Test
    fun `comma gets a space after it`() {
        val h = Harness()
        h.type("oi")
        h.engine.onPunctuation(',')
        assertEquals("oi, ", h.session.text())
    }

    @Test
    fun `double space becomes period and space`() {
        val h = Harness()
        h.type("oi")
        h.engine.onSpace()
        assertEquals("oi ", h.session.text())
        h.engine.onSpace()
        assertEquals("oi. ", h.session.text())
    }

    // ------------------------------------------------------------------ commands

    @Test
    fun `typing a complete command exposes it in the strip`() {
        val h = Harness(commands = listOf(command("bomdia", "Bom dia!")))
        h.type("/")
        h.type("bomdia")
        assertNotNull(h.listener.command)
        assertEquals("bomdia", h.listener.command?.trigger)
    }

    @Test
    fun `a shorter command does not block a longer one while typing`() {
        val h = Harness(
            commands = listOf(command("bom", "Bom!"), command("bomdia", "Bom dia!"))
        )
        h.type("/")
        h.type("bom")
        assertEquals("bom", h.listener.command?.trigger)
        h.type("dia")
        assertEquals("bomdia", h.listener.command?.trigger)
    }

    @Test
    fun `word suggestions are suppressed while typing a command`() {
        val h = Harness(commands = listOf(command("bomdia", "Bom dia!")))
        h.type("/")
        h.type("bom")
        assertTrue(h.listener.suggestions.isEmpty())
    }

    @Test
    fun `expanding a command replaces the token with the text`() {
        val h = Harness()
        val cmd = command("bomdia", "Bom dia! Tudo bem?")
        h.type("/")
        h.type("bomdia")
        val ok = h.engine.expandCommand(cmd)
        assertTrue(ok)
        assertEquals("Bom dia! Tudo bem?", h.session.text())
    }

    @Test
    fun `expansion is refused when the caret moved elsewhere`() {
        val h = Harness()
        val cmd = command("bomdia", "Bom dia!")
        h.type("/")
        h.type("bomdia")
        val typed = h.session.text()
        h.session.moveCaretTo(0)
        h.engine.onUpdateSelection(0, -1, -1)
        val ok = h.engine.expandCommand(cmd)
        assertFalse(ok)
        assertEquals(typed, h.session.text())
    }

    @Test
    fun `expansion is refused in a secure field`() {
        val h = Harness(profile = FieldProfile(secure = true))
        val cmd = command("bomdia", "Bom dia!")
        h.type("/")
        h.type("bomdia")
        assertFalse(h.engine.expandCommand(cmd))
    }

    @Test
    fun `expansion with variables renders the values`() {
        val h = Harness()
        val cmd = command("bomdia", "Bom dia, {{nome}}!")
        h.type("/")
        h.type("bomdia")
        assertTrue(h.engine.expandCommand(cmd, mapOf("nome" to "Henrique")))
        assertEquals("Bom dia, Henrique!", h.session.text())
    }

    @Test
    fun `expansion keeps the caret usable for further typing`() {
        val h = Harness()
        val cmd = command("email", "contato@exemplo.com")
        h.type("/")
        h.type("email")
        assertTrue(h.engine.expandCommand(cmd))
        h.engine.onSpace()
        h.type("obrigado")
        assertEquals("contato@exemplo.com obrigado", h.session.text())
    }

    // ------------------------------------------------------------------ suggestions

    @Test
    fun `suggestions are produced for the current word`() {
        val h = Harness()
        h.type("ca")
        assertTrue(h.listener.suggestions.isNotEmpty())
    }

    @Test
    fun `next word prediction appears when no word is being typed`() {
        val h = Harness("bom dia ")
        h.engine.refresh()
        assertEquals("próxima", h.listener.suggestions.firstOrNull()?.text)
        assertEquals(SuggestionKind.NEXT_WORD, h.listener.suggestions.firstOrNull()?.kind)
    }

    @Test
    fun `accepting a suggestion replaces the typed word`() {
        val h = Harness()
        h.type("ca")
        val suggestion = h.listener.suggestions.first()
        assertTrue(h.engine.applySuggestion(suggestion))
        assertEquals(suggestion.text, h.session.text())
    }

    // ------------------------------------------------------------------ cursor

    @Test
    fun `cursor can be moved with the space bar gesture`() {
        val h = Harness("abcd")
        assertTrue(h.engine.moveCursor(-2))
        assertEquals(2, h.session.cursor)
    }

    @Test
    fun `cursor movement stops at the beginning of the field`() {
        val h = Harness("", )
        assertFalse(h.engine.moveCursor(-1))
    }

    // ------------------------------------------------------------------ review regressions
    // Every test here pins a defect found in the quality review: they must never come back.

    @Test
    fun `space after a punctuation that already spaced does not add a second space`() {
        val h = Harness()
        h.type("oi")
        h.engine.onPunctuation('.')
        assertEquals("oi. ", h.session.text())
        h.engine.onSpace()
        assertEquals("oi. ", h.session.text())
        h.engine.onSpace()
        assertEquals("oi. ", h.session.text())
    }

    @Test
    fun `smart punctuation never separates an email typed in an email field`() {
        val h = Harness(profile = FieldProfile(email = true))
        h.type("ana")
        h.engine.onPunctuation('.')
        h.type("silva")
        assertEquals("ana.silva", h.session.text())
    }

    @Test
    fun `a decimal number keeps its dot`() {
        val h = Harness()
        h.engine.typeCharacter('3')
        h.engine.onPunctuation('.')
        h.engine.typeCharacter('1')
        h.engine.typeCharacter('4')
        assertEquals("3.14", h.session.text())
    }

    @Test
    fun `automatic activation expands a command when the space is pressed`() {
        val h = Harness(
            settings = Settings(
                autoCapitalize = false,
                commandActivation = com.expansor.keyboard.core.model.CommandActivation.AUTOMATIC
            ),
            commands = listOf(command("bomdia", "Bom dia!"))
        )
        h.engine.typeSymbol("/")
        h.type("bomdia")
        h.engine.onSpace()
        assertEquals("Bom dia! ", h.session.text())
    }

    @Test
    fun `favorite command chip replaces the token being typed`() {
        val h = Harness(commands = listOf(command("bomdia", "Bom dia!")))
        h.engine.typeSymbol("/")
        h.type("bo")
        val chip = Suggestion("/bomdia", SuggestionKind.FAVORITE_COMMAND)
        assertTrue(h.engine.applySuggestion(chip))
        assertEquals("Bom dia!", h.session.text())
    }

    @Test
    fun `undo after a correction made on punctuation restores the typed word`() {
        val h = Harness()
        h.type("nao")
        h.engine.onPunctuation(',')
        assertEquals("não, ", h.session.text())
        assertTrue(h.engine.undoLastCorrection())
        assertEquals("nao, ", h.session.text())
    }

    @Test
    fun `moving the cursor closes the composing region`() {
        val h = Harness("abcd")
        h.type("xy")
        assertTrue(h.engine.moveCursor(-1))
        assertEquals(-1, h.session.composingEnd)
    }

    @Test
    fun `an accented token is never treated as a command`() {
        val h = Harness(commands = listOf(command("nao", "Não")))
        h.engine.typeSymbol("/")
        h.type("não")
        assertFalse(h.engine.isTypingCommand)
    }

    @Test
    fun `a command typed in mixed case still expands`() {
        // The audit found the chip and the automatic activation passing only the command, so the
        // text before the caret ("/BomDia") never matched the lowercase trigger and nothing
        // happened — silently.
        val h = Harness(commands = listOf(command("bomdia", "Bom dia!")))
        h.engine.typeSymbol("/")
        for (c in "BomDia") {
            if (c.isUpperCase()) h.engine.onShiftTapped()
            h.engine.typeCharacter(c.lowercaseChar())
        }
        assertEquals("/BomDia", h.session.text())
        assertTrue(h.engine.expandCommandAtCursor(h.listener.command!!))
        assertEquals("Bom dia!", h.session.text())
    }

    @Test
    fun `an email field never autocorrects the address being typed`() {
        // `joao` -> `joão` in a "To:" field silently breaks the address.
        val h = Harness(profile = FieldProfile(email = true))
        h.type("nao")
        h.engine.onPunctuation('.')
        assertEquals("nao.", h.session.text())
    }
}
