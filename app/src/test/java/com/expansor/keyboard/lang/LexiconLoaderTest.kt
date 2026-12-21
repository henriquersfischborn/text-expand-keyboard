package com.expansor.keyboard.lang

import com.expansor.keyboard.core.lang.LexiconFormatException
import com.expansor.keyboard.core.lang.LexiconLoader
import com.expansor.keyboard.core.lang.WordTrie
import com.expansor.keyboard.core.model.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The parser is the only part of the engine that touches untrusted bytes (the APK asset). */
class LexiconLoaderTest {

    private fun build(vararg lines: String, bigrams: List<String> = emptyList()) =
        LexiconLoader.build(Language.PT_BR, lines.asSequence(), bigrams.asSequence())

    @Test
    fun `reads tab and space separated entries`() {
        val lexicon = build("casa\t600000", "café 250000", "  não\t900000  ")
        assertEquals(3, lexicon.wordCount())
        assertEquals(600000, lexicon.frequency("casa", Language.PT_BR))
        assertEquals(250000, lexicon.frequency("café", Language.PT_BR))
        assertEquals(900000, lexicon.frequency("não", Language.PT_BR))
    }

    @Test
    fun `ignores comments, blank lines and junk`() {
        val lexicon = build(
            "# generated file",
            "",
            "   ",
            "casa\t600000",
            "no-tab-and-no-space",
            "casa\t",
            "\t600000",
            "c1asa\t10",
            "http://example.com\t10",
            "casa.casa\t10",
            ("supercalifragilisticoespialidosisimo\t10")
        )
        assertEquals(1, lexicon.wordCount())
        assertTrue(lexicon.contains("casa", Language.PT_BR))
    }

    @Test
    fun `lower cases words`() {
        val lexicon = build("Casa\t100", "BRASIL\t50")
        assertTrue(lexicon.contains("casa", Language.PT_BR))
        assertTrue(lexicon.contains("brasil", Language.PT_BR))
        assertEquals(100, lexicon.frequency("CASA", Language.PT_BR))
    }

    @Test
    fun `keeps inner apostrophes and hyphens`() {
        val lexicon = build("d'água\t100", "guarda-roupa\t50", "'quoted\t10", "trailing-\t10")
        assertTrue(lexicon.contains("d'água", Language.PT_BR))
        assertTrue(lexicon.contains("guarda-roupa", Language.PT_BR))
        assertEquals(2, lexicon.wordCount())
    }

    @Test
    fun `deduplicates while keeping the first frequency`() {
        val lexicon = build("casa\t600000", "casa\t100", "Casa\t5")
        assertEquals(1, lexicon.wordCount())
        assertEquals(600000, lexicon.frequency("casa", Language.PT_BR))
    }

    @Test
    fun `clamps nonsense frequencies`() {
        val lexicon = build("casa\t999999999999", "café\t-5", "não\tabc")
        assertEquals(LexiconLoader.MAX_FREQUENCY, lexicon.frequency("casa", Language.PT_BR))
        assertEquals(0, lexicon.frequency("café", Language.PT_BR))
        assertEquals(0, lexicon.frequency("não", Language.PT_BR))
        assertEquals(3, lexicon.wordCount())
    }

    @Test
    fun `empty input is a format failure`() {
        try {
            LexiconLoader.build(Language.PT_BR, emptySequence(), null)
            fail("expected LexiconFormatException")
        } catch (expected: LexiconFormatException) {
            assertTrue(expected.message!!.isNotEmpty())
        }
    }

    @Test
    fun `binary garbage is a format failure, not a crash`() {
        val garbage = (0 until 500).map { index -> "\u0000\u0001\u0002 garbage $index \u00FF" }
        try {
            LexiconLoader.build(Language.PT_BR, garbage.asSequence(), null)
            fail("expected LexiconFormatException")
        } catch (expected: LexiconFormatException) {
            assertTrue(expected.message!!.isNotEmpty())
        }
    }

    @Test
    fun `bigrams are validated against the vocabulary`() {
        val lexicon = build(
            "de\t100", "que\t90", "não\t80", "casa\t70",
            bigrams = listOf(
                "de que\t50",
                "de não\t40",
                "de xyz\t999",     // unknown follower
                "xyz de\t999",     // unknown previous word
                "malformed",
                "de\t10"
            )
        )
        assertEquals(listOf("que", "não"), lexicon.predictNext("de", Language.PT_BR, 5))
        assertTrue(lexicon.predictNext("xyz", Language.PT_BR, 5).isEmpty())
    }

    @Test
    fun `bigrams are ordered by frequency`() {
        val lexicon = build(
            "de\t100", "que\t90", "não\t80", "casa\t70",
            bigrams = listOf("de não\t10", "de que\t99", "de casa\t50")
        )
        assertEquals(listOf("que", "casa", "não"), lexicon.predictNext("de", Language.PT_BR, 3))
    }

    @Test
    fun `missing bigram asset leaves prediction empty but the lexicon usable`() {
        val lexicon = build("casa\t600000", "que\t900000")
        assertEquals(0, lexicon.bigramCount)
        assertTrue(lexicon.predictNext("que", Language.PT_BR, 3).isEmpty())
        assertTrue(lexicon.contains("casa", Language.PT_BR))
    }

    @Test
    fun `parseWord is exposed and validates the same way as the asset`() {
        assertEquals("casa", LexiconLoader.parseWord("Casa\t100"))
        assertEquals("não", LexiconLoader.parseWord("não 10"))
        assertNull(LexiconLoader.parseWord("123\t10"))
        assertNull(LexiconLoader.parseWord(""))
        assertNull(LexiconLoader.parseWord("# comment"))
        assertNull(LexiconLoader.parseWord("a".repeat(WordTrie.MAX_WORD_LENGTH + 1) + "\t10"))
    }

    @Test
    fun `suggestions never crash on a lexicon of one word`() {
        val lexicon = build("a\t10")
        assertEquals(1, lexicon.wordCount())
        assertTrue(lexicon.suggest("a", Language.PT_BR, 3).isEmpty())
        assertFalse(lexicon.suggest("b", Language.PT_BR, 3).contains("a").not())
    }
}
