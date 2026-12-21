package com.expansor.keyboard.lang

import com.expansor.keyboard.core.lang.LanguageDetector
import com.expansor.keyboard.core.lang.Lexicon
import com.expansor.keyboard.core.model.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bilingual router: one word must not flip the keyboard, a whole sentence must. */
class LanguageDetectorTest {

    private val lexicon: Lexicon = LexiconFixture.pt

    @Test
    fun `portuguese words score positive, english words negative`() {
        val detector = LanguageDetector(Language.PT_BR, Language.EN)
        assertTrue(detector.score("não", null) > 0)
        assertTrue(detector.score("coração", null) > 0)
        assertTrue(detector.score("informação", null) > 0)
        assertTrue(detector.score("the", null) < 0)
        assertTrue(detector.score("keyboard", null) < 0)
        assertTrue(detector.score("programming", null) < 0)
    }

    @Test
    fun `single words are routed to their language`() {
        val detector = LanguageDetector(Language.PT_BR, Language.EN)
        assertEquals(Language.PT_BR, detector.detectWord("não", null))
        assertEquals(Language.EN, detector.detectWord("the", null))
    }

    @Test
    fun `dictionary hits break the tie for ambiguous words`() {
        val detector = LanguageDetector(Language.PT_BR, Language.EN)
        // "casa" is in the Portuguese fixture and not in the English one.
        assertEquals(Language.PT_BR, detector.detectWord("casa", lexicon))
    }

    @Test
    fun `rolling estimate needs more than one word`() {
        val detector = LanguageDetector(Language.PT_BR, Language.EN)
        assertEquals(Language.PT_BR, detector.current)

        detector.observe("the", lexicon)
        detector.observe("keyboard", lexicon)
        assertEquals(Language.EN, detector.current)

        detector.observe("não", lexicon)
        detector.observe("coração", lexicon)
        detector.observe("informação", lexicon)
        detector.observe("não", lexicon)
        detector.observe("coração", lexicon)
        assertEquals(Language.PT_BR, detector.current)
    }

    @Test
    fun `numbers and empty words are ignored`() {
        val detector = LanguageDetector(Language.PT_BR, Language.EN)
        detector.observe("12345", lexicon)
        detector.observe("", lexicon)
        assertEquals(Language.PT_BR, detector.current)
    }

    @Test
    fun `reset goes back to the primary language`() {
        val detector = LanguageDetector(Language.PT_BR, Language.EN)
        detector.observe("the", lexicon)
        detector.observe("keyboard", lexicon)
        assertEquals(Language.EN, detector.current)
        detector.reset()
        assertEquals(Language.PT_BR, detector.current)
    }

    @Test
    fun `works with the english lexicon too`() {
        val detector = LanguageDetector(Language.EN, Language.PT_BR)
        detector.observe("the", LexiconFixture.en)
        detector.observe("keyboard", LexiconFixture.en)
        assertEquals(Language.EN, detector.current)
    }
}
