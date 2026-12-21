package com.expansor.keyboard.suggest

import com.expansor.keyboard.core.model.AutocorrectLevel
import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.core.suggest.PolicyAutocorrectEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Policy tests for [PolicyAutocorrectEngine].
 *
 * Two halves, and the second half matters more than the first: corrections that MUST happen, and
 * words that must never be touched.
 */
class PolicyAutocorrectEngineTest {

    private val lexicon = FakeLexicon.bilingual()

    private fun engine(
        personal: Set<String> = emptySet(),
        commandPrefix: String = "/"
    ) = PolicyAutocorrectEngine(
        lexicon = { lexicon },
        personalWords = { personal },
        commandPrefix = { commandPrefix }
    )

    private fun evaluate(
        word: String,
        level: AutocorrectLevel = AutocorrectLevel.MODERATE,
        language: Language = Language.PT_BR,
        before: CharSequence = "",
        personal: Set<String> = emptySet(),
        prefix: String = "/"
    ) = engine(personal, prefix).evaluate(word, before, language, level)

    // ------------------------------------------------------------ must correct

    @Test
    fun `restores missing accents`() {
        assertEquals("não", evaluate("nao").replacement)
        assertEquals("você", evaluate("voce").replacement)
        assertEquals("ação", evaluate("acao").replacement)
        assertEquals("coração", evaluate("coracao").replacement)
        assertEquals("inglês", evaluate("ingles").replacement)
    }

    @Test
    fun `accent corrections are labelled`() {
        val decision = evaluate("nao")
        assertEquals("diacritics", decision.reason)
        assertTrue(decision.confidence > 0.9)
        assertTrue(decision.isCorrection)
    }

    @Test
    fun `fixes single substitution typos`() {
        val qasa = evaluate("qasa")
        assertEquals("casa", qasa.replacement)
        assertEquals("typo-1", qasa.reason)

        assertEquals("casa", evaluate("csa").replacement)
        assertEquals("typo-1", evaluate("csa").reason)
    }

    @Test
    fun `fixes abbreviations when the frequency margin is overwhelming`() {
        val hj = evaluate("hj")
        assertEquals("hoje", hj.replacement)
        assertEquals("frequency", hj.reason)

        val vc = evaluate("vc")
        assertEquals("você", vc.replacement)
        assertEquals("frequency", vc.reason)
    }

    @Test
    fun `aggressive accepts a distance two typo that moderate refuses`() {
        // "trbalhu" -> "trabalho": two edits, no other word anywhere near it.
        assertNull(evaluate("trbalhu", AutocorrectLevel.MODERATE).replacement)
        val aggressive = evaluate("trbalhu", AutocorrectLevel.AGGRESSIVE)
        assertEquals("trabalho", aggressive.replacement)
        assertEquals("typo-2", aggressive.reason)
    }

    @Test
    fun `aggressive also takes the short path for abbreviations`() {
        val decision = evaluate("hj", AutocorrectLevel.AGGRESSIVE)
        assertEquals("hoje", decision.replacement)
        assertEquals("typo-2", decision.reason)
    }

    // ------------------------------------------------------------ capitals

    @Test
    fun `keeps the capitalisation of the typed word`() {
        assertEquals("Casa", evaluate("Qasa").replacement)
        assertEquals("Não", evaluate("Nao").replacement)
        assertEquals("Você", evaluate("Voce").replacement)
    }

    @Test
    fun `all caps words are never corrected`() {
        assertFalse(evaluate("PETROBRAS").isCorrection)
        assertFalse(evaluate("CASA").isCorrection)
        assertFalse(evaluate("VOCE").isCorrection)
    }

    @Test
    fun `mixed case words are never corrected`() {
        assertFalse(evaluate("iPhone").isCorrection)
        assertFalse(evaluate("QasaCasa").isCorrection)
    }

    // ------------------------------------------------------------ must NOT correct

    @Test
    fun `known words are accepted verbatim`() {
        for (word in listOf("casa", "para", "não", "hoje", "você", "que", "coração")) {
            assertFalse("should not touch '$word'", evaluate(word).isCorrection)
        }
    }

    @Test
    fun `words with digits or url punctuation are not words`() {
        assertFalse(evaluate("mp3").isCorrection)
        assertFalse(evaluate("site.com.br").isCorrection)
        assertFalse(evaluate("a@b.com").isCorrection)
    }

    @Test
    fun `command tokens are never corrected`() {
        assertFalse(evaluate("/bomdia", prefix = "/").isCorrection)
        assertFalse(evaluate("!bomdia", prefix = "!").isCorrection)
    }

    @Test
    fun `words inside a url or an email are never corrected`() {
        assertFalse(evaluate("nao", before = "https://exemplo.com/nao").isCorrection)
        assertFalse(evaluate("nao", before = "www.nao").isCorrection)
        assertFalse(evaluate("nao", before = "joao@nao").isCorrection)
        // ...but the same word outside those contexts is still corrected.
        assertEquals("não", evaluate("nao", before = "hoje nao").replacement)
    }

    @Test
    fun `personal dictionary words are accepted`() {
        val decision = evaluate("Expanzor", personal = setOf("expanzor"))
        assertFalse(decision.isCorrection)
    }

    @Test
    fun `single characters are never corrected`() {
        assertFalse(evaluate("a").isCorrection)
        assertFalse(evaluate("e").isCorrection)
    }

    @Test
    fun `unknown words with no close candidate are left alone`() {
        assertFalse(evaluate("xqzwv").isCorrection)
    }

    @Test
    fun `words known by the other language are left alone`() {
        // "house" and "hello" only exist in the English half of the fixture: real words, not typos.
        assertFalse(evaluate("house").isCorrection)
        assertFalse(evaluate("hello").isCorrection)
        assertFalse(evaluate("zzzq").isCorrection)
    }

    // ------------------------------------------------------------ switches

    @Test
    fun `level off disables every correction`() {
        val off = engine()
        for (word in listOf("nao", "voce", "qasa", "hj")) {
            val decision = off.evaluate(word, "", Language.PT_BR, AutocorrectLevel.OFF)
            assertFalse("'$word' must survive level OFF", decision.isCorrection)
        }
    }

    @Test
    fun `settings autocorrect false disables everything`() {
        val disabled = engine().evaluate(
            "nao",
            "",
            Language.PT_BR,
            Settings(autocorrect = false)
        )
        assertFalse(disabled.isCorrection)

        val enabled = engine().evaluate(
            "nao",
            "",
            Language.PT_BR,
            Settings(autocorrect = true, autocorrectLevel = AutocorrectLevel.MODERATE)
        )
        assertEquals("não", enabled.replacement)
    }

    @Test
    fun `settings overload honours the configured command prefix`() {
        val custom = engine().evaluate(
            "!nao",
            "",
            Language.PT_BR,
            Settings(commandPrefix = "!")
        )
        assertFalse(custom.isCorrection)
    }

    @Test
    fun `an unloaded lexicon makes the engine abstain`() {
        val none = PolicyAutocorrectEngine(lexicon = { null })
        assertFalse(none.evaluate("nao", "", Language.PT_BR, AutocorrectLevel.AGGRESSIVE).isCorrection)

        // English was never loaded: the engine must not guess in a language it does not have.
        val onlyPortuguese = FakeLexicon.portugueseOnly()
        val notLoaded = PolicyAutocorrectEngine(lexicon = { onlyPortuguese })
        assertFalse(
            notLoaded.evaluate("nao", "", Language.EN, AutocorrectLevel.AGGRESSIVE).isCorrection
        )
    }
}
