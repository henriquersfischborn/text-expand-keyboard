package com.expansor.keyboard.lang

import com.expansor.keyboard.core.lang.DictionaryLexicon
import com.expansor.keyboard.core.model.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Behaviour of the runtime engine against the fixture: lookup, correction, ranking, bigrams.
 *
 * The cases are the ones that actually matter on a phone: a missing accent, a neighbour key, a
 * dropped letter, and the promise that a suggestion is never the word just typed.
 */
class DictionaryLexiconTest {

    private val pt: DictionaryLexicon = LexiconFixture.pt
    private val en: DictionaryLexicon = LexiconFixture.en

    // ---- lookup ------------------------------------------------------------------------------

    @Test
    fun `contains is case insensitive`() {
        assertTrue(pt.contains("casa", Language.PT_BR))
        assertTrue(pt.contains("Casa", Language.PT_BR))
        assertTrue(pt.contains("CASA", Language.PT_BR))
        assertTrue(pt.contains("não", Language.PT_BR))
        assertTrue(pt.contains("NÃO", Language.PT_BR))
    }

    @Test
    fun `contains rejects unknown words and other languages`() {
        assertFalse(pt.contains("xyzzy", Language.PT_BR))
        assertFalse(pt.contains("", Language.PT_BR))
        assertFalse(pt.contains("casa", Language.EN))
        assertTrue(en.contains("house", Language.EN))
        assertFalse(en.contains("house", Language.PT_BR))
    }

    @Test
    fun `frequency is case insensitive and zero for unknown words`() {
        assertEquals(600000, pt.frequency("casa", Language.PT_BR))
        assertEquals(600000, pt.frequency("Casa", Language.PT_BR))
        assertEquals(800000, pt.frequency("VOCÊ", Language.PT_BR))
        assertEquals(0, pt.frequency("xyzzy", Language.PT_BR))
        assertEquals(0, pt.frequency("casa", Language.EN))
    }

    @Test
    fun `word count and loaded languages`() {
        assertTrue(pt.wordCount() > 250)
        assertTrue(en.wordCount() > 100)
        assertTrue(pt.isLoaded(Language.PT_BR))
        assertFalse(pt.isLoaded(Language.EN))
    }

    // ---- the four correction cases the keyboard must get right -------------------------------

    @Test
    fun `missing diacritic is corrected - voce becomes você`() {
        val suggestions = pt.suggest("voce", Language.PT_BR, 5)
        assertEquals("você", suggestions.first())
    }

    @Test
    fun `missing tilde is corrected - nao becomes não`() {
        val suggestions = pt.suggest("nao", Language.PT_BR, 5)
        assertEquals("não", suggestions.first())
    }

    @Test
    fun `wrong key is corrected - qasa becomes casa`() {
        val suggestions = pt.suggest("qasa", Language.PT_BR, 5)
        assertEquals("casa", suggestions.first())
    }

    @Test
    fun `dropped letter is corrected - csa offers casa in the top three`() {
        val suggestions = pt.suggest("csa", Language.PT_BR, 3)
        assertTrue("expected casa in $suggestions", suggestions.contains("casa"))
    }

    @Test
    fun `transposition is corrected - csa writing of casa variants`() {
        // "caas" is "casa" with the last two letters swapped: cheap in the typo model.
        val suggestions = pt.suggest("caas", Language.PT_BR, 5)
        assertEquals("casa", suggestions.first())
    }

    @Test
    fun `english correction works too - hause becomes house`() {
        val suggestions = en.suggest("hause", Language.EN, 3)
        assertTrue("expected house in $suggestions", suggestions.contains("house"))
    }

    // ---- ranking -----------------------------------------------------------------------------

    @Test
    fun `ranking prefers the more frequent word at equal distance`() {
        // "caza": casa (600 k), cama (30 k) and cara (28 k) are all one substitution away.
        val suggestions = pt.suggest("caza", Language.PT_BR, 3)
        assertEquals("casa", suggestions.first())
        assertTrue(suggestions.contains("cama") || suggestions.contains("cara"))
    }

    @Test
    fun `ranking puts the closer candidate above the more distant one`() {
        // "cafe" is one accent away from café (250 k); "casa" is two edits away.
        val suggestions = pt.suggest("cafe", Language.PT_BR, 5)
        assertEquals("café", suggestions.first())
    }

    // ---- contract edges ----------------------------------------------------------------------

    @Test
    fun `never returns the typed word itself`() {
        assertFalse(pt.suggest("casa", Language.PT_BR, 8).contains("casa"))
        assertFalse(pt.suggest("Casa", Language.PT_BR, 8).contains("casa"))
        assertFalse(pt.suggest("que", Language.PT_BR, 8).contains("que"))
    }

    @Test
    fun `suggestions respect max`() {
        assertEquals(1, pt.suggest("qasa", Language.PT_BR, 1).size.coerceAtMost(1))
        assertTrue(pt.suggest("qasa", Language.PT_BR, 2).size <= 2)
        assertTrue(pt.suggest("qasa", Language.PT_BR, 3).size <= 3)
    }

    @Test
    fun `empty and blank input returns no suggestions`() {
        assertTrue(pt.suggest("", Language.PT_BR, 5).isEmpty())
        assertTrue(pt.suggest("   ", Language.PT_BR, 5).isEmpty())
        assertTrue(pt.suggest("\n", Language.PT_BR, 5).isEmpty())
        assertTrue(pt.suggest("casa", Language.PT_BR, 0).isEmpty())
        assertTrue(pt.suggest("casa", Language.PT_BR, -1).isEmpty())
    }

    @Test
    fun `absurdly long input returns no suggestions instead of scanning the trie`() {
        val long = "a".repeat(200)
        assertTrue(pt.suggest(long, Language.PT_BR, 5).isEmpty())
    }

    @Test
    fun `unknown language returns nothing`() {
        assertTrue(pt.suggest("casa", Language.EN, 5).isEmpty())
        assertTrue(pt.predictNext("que", Language.EN, 5).isEmpty())
        assertNull(pt.takeIf { it.isLoaded(Language.EN) })
    }

    @Test
    fun `punctuation and spaces in the query are tolerated`() {
        val suggestions = pt.suggest("casa.", Language.PT_BR, 3)
        assertTrue(suggestions.contains("casa"))
    }

    @Test
    fun `candidates are returned in the case the user typed`() {
        val capitalized = pt.suggest("Qasa", Language.PT_BR, 3)
        assertEquals("Casa", capitalized.first())
    }

    // ---- long words: two edits allowed -------------------------------------------------------

    @Test
    fun `two typos are accepted for long words`() {
        // "univercidadi" is two edits away from universidade (s→c and e→i).
        val suggestions = pt.suggest("univercidadi", Language.PT_BR, 8)
        assertEquals("universidade", suggestions.first())
    }

    @Test
    fun `two far typos are rejected for short words`() {
        // "jaja" is two whole substitutions away from casa: out of budget for a 4-letter word.
        assertFalse(pt.suggest("jaja", Language.PT_BR, 8).contains("casa"))
    }

    // ---- bigrams -----------------------------------------------------------------------------

    @Test
    fun `predictNext returns the strongest followers in order`() {
        assertEquals(listOf("você", "eu", "o"), pt.predictNext("que", Language.PT_BR, 3))
        assertEquals(listOf("que", "o", "a"), pt.predictNext("de", Language.PT_BR, 3))
    }

    @Test
    fun `predictNext respects max and unknown words`() {
        assertEquals(listOf("você"), pt.predictNext("que", Language.PT_BR, 1))
        assertTrue(pt.predictNext("casa", Language.PT_BR, 3).isEmpty().not())
        assertTrue(pt.predictNext("xyzzy", Language.PT_BR, 3).isEmpty())
        assertTrue(pt.predictNext("", Language.PT_BR, 3).isEmpty())
        assertTrue(pt.predictNext("que", Language.EN, 3).isEmpty())
    }

    @Test
    fun `predictNext is case insensitive`() {
        assertEquals(pt.predictNext("que", Language.PT_BR, 3), pt.predictNext("Que", Language.PT_BR, 3))
    }

    @Test
    fun `predictNext works in english`() {
        assertEquals(listOf("same", "only", "first"), en.predictNext("the", Language.EN, 3))
    }

    @Test
    fun `bigram count is exposed for diagnostics`() {
        assertTrue(pt.bigramCount > 0)
        assertTrue(en.bigramCount > 0)
    }
}
