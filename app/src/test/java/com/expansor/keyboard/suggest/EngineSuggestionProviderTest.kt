package com.expansor.keyboard.suggest

import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.core.suggest.EngineSuggestionProvider
import com.expansor.keyboard.core.suggest.LanguageGate
import com.expansor.keyboard.core.suggest.Suggestion
import com.expansor.keyboard.core.suggest.SuggestionKind
import com.expansor.keyboard.core.suggest.SuggestionRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Strip behaviour: ordering, the typed-word chip, caps, bilingual merge, prediction, cache. */
class EngineSuggestionProviderTest {

    private val lexicon = FakeLexicon.bilingual()

    private fun provider(
        personal: Set<String> = emptySet(),
        gate: LanguageGate? = null
    ) = EngineSuggestionProvider(lexicon = { lexicon }, personalWords = { personal }, languageGate = gate)

    private fun request(
        word: String,
        before: String = "",
        max: Int = 3,
        settings: Settings = Settings(bilingualSuggestions = false),
        language: Language = Language.PT_BR,
        secure: Boolean = false
    ) = SuggestionRequest(
        before = before,
        currentWord = word,
        language = language,
        settings = settings,
        secureField = secure,
        max = max
    )

    private fun EngineSuggestionProvider.texts(request: SuggestionRequest): List<String> =
        suggest(request).map(Suggestion::text)

    // ------------------------------------------------------------ current word

    @Test
    fun `best candidate comes first and the typed word is the refusal chip`() {
        val chips = provider().suggest(request("cas"))
        assertEquals(listOf("cas", "casa", "caso"), chips.map(Suggestion::text))
        assertEquals(SuggestionKind.TYPED_WORD, chips[0].kind)
        assertEquals(SuggestionKind.CURRENT_WORD, chips[1].kind)
        assertEquals(SuggestionKind.CURRENT_WORD, chips[2].kind)
    }

    @Test
    fun `accent candidate is offered with the typed word first`() {
        val chips = provider().suggest(request("voce"))
        assertEquals("voce", chips[0].text)
        assertEquals(SuggestionKind.TYPED_WORD, chips[0].kind)
        assertEquals("você", chips[1].text)
        assertEquals(SuggestionKind.CURRENT_WORD, chips[1].kind)
    }

    @Test
    fun `a known word is shown as itself and never duplicated`() {
        val chips = provider().suggest(request("casa"))
        assertEquals(SuggestionKind.CURRENT_WORD, chips[0].kind)
        assertEquals("casa", chips[0].text)
        assertFalse(chips.any { it.kind == SuggestionKind.TYPED_WORD })
        val lower = chips.map { it.text.lowercase() }
        assertEquals(lower.size, lower.toSet().size)
    }

    @Test
    fun `capitalisation is mirrored`() {
        assertEquals("Casa", provider().suggest(request("Qasa"))[1].text)
        val caps = provider().suggest(request("CAS")).map(Suggestion::text)
        assertEquals(listOf("CAS", "CASA", "CASO"), caps)
    }

    @Test
    fun `max is respected exactly`() {
        val one = provider().suggest(request("cas", max = 1))
        assertEquals(1, one.size)
        val two = provider().suggest(request("cas", max = 2))
        assertEquals(2, two.size)
        assertTrue(two.size <= 2)
    }

    @Test
    fun `no duplicate chips, ever`() {
        for (word in listOf("cas", "casa", "voce", "nao", "hj")) {
            val texts = provider().texts(request(word, max = 6)).map { it.lowercase() }
            assertEquals("duplicate chips for '$word'", texts.size, texts.toSet().size)
        }
    }

    @Test
    fun `personal words are recognised and kept`() {
        val chips = provider(personal = setOf("expanzor")).suggest(request("Expanzor"))
        assertEquals("Expanzor", chips.first().text)
        assertEquals(SuggestionKind.CURRENT_WORD, chips.first().kind)
    }

    @Test
    fun `unknown word with no candidates yields nothing`() {
        assertTrue(provider().suggest(request("xqzwv")).isEmpty())
    }

    // ------------------------------------------------------------ never suggest

    @Test
    fun `secure fields produce nothing`() {
        assertTrue(provider().suggest(request("cas", secure = true)).isEmpty())
        assertTrue(provider().suggest(request("", before = "muito ", secure = true)).isEmpty())
    }

    @Test
    fun `suggestions disabled produces nothing`() {
        assertTrue(provider().suggest(request("cas", settings = Settings(suggestionsEnabled = false))).isEmpty())
    }

    @Test
    fun `numbers, url punctuation and camel case are left alone`() {
        assertTrue(provider().suggest(request("mp3")).isEmpty())
        assertTrue(provider().suggest(request("site.com")).isEmpty())
        assertTrue(provider().suggest(request("iPhone")).isEmpty())
    }

    @Test
    fun `url and email context suppress the strip`() {
        assertTrue(provider().suggest(request("com", before = "a@b.com")).isEmpty())
        assertTrue(provider().suggest(request("com", before = "www.site.com")).isEmpty())
    }

    @Test
    fun `command tokens do not get word chips`() {
        assertTrue(provider().suggest(request("/bom")).isEmpty())
        val custom = Settings(bilingualSuggestions = false, commandPrefix = "!")
        assertTrue(provider().suggest(request("!bom", settings = custom)).isEmpty())
    }

    @Test
    fun `an unloaded lexicon produces nothing`() {
        val empty = EngineSuggestionProvider(lexicon = { null })
        assertTrue(empty.suggest(request("cas")).isEmpty())
    }

    // ------------------------------------------------------------ prediction

    @Test
    fun `predicts the next word from the bigram model`() {
        val chips = provider().suggest(request("", before = "muito "))
        assertEquals(listOf("obrigado", "bem"), chips.map(Suggestion::text))
        assertTrue(chips.all { it.kind == SuggestionKind.NEXT_WORD })
    }

    @Test
    fun `prediction after a sentence end is capitalised`() {
        val chips = provider().suggest(request("", before = "Oi. "))
        assertEquals(listOf("Tudo"), chips.map(Suggestion::text))
    }

    @Test
    fun `no prediction when the previous word is unknown`() {
        assertTrue(provider().suggest(request("", before = "zzz ")).isEmpty())
    }

    @Test
    fun `no prediction when the feature is off`() {
        val settings = Settings(nextWordPrediction = false)
        assertTrue(provider().suggest(request("", before = "muito ", settings = settings)).isEmpty())
    }

    // ------------------------------------------------------------ bilingual

    @Test
    fun `bilingual merge adds the other language when the primary ran short`() {
        val english = Settings(bilingualSuggestions = true)
        val chips = provider().suggest(request("wha", settings = english))
        assertEquals("what", chips.first().text)
        assertTrue(chips.all { it.kind == SuggestionKind.CURRENT_WORD })
        // Nothing from the Portuguese table leaks into the merge.
        assertFalse(chips.any { it.text.lowercase() in setOf("casa", "hoje", "para") })
    }

    @Test
    fun `bilingual merge is off when the setting is off`() {
        assertTrue(provider().suggest(request("wha")).isEmpty())
    }

    @Test
    fun `a known portuguese word never gets an english suggestion`() {
        val english = Settings(bilingualSuggestions = true)
        val texts = provider().texts(request("casa", max = 6, settings = english))
        assertFalse(texts.any { it.equals("cash", ignoreCase = true) })
        assertFalse(texts.any { it.equals("case", ignoreCase = true) })
        assertEquals("casa", texts.first())
    }

    @Test
    fun `the language gate can veto the merge`() {
        val english = Settings(bilingualSuggestions = true)
        val vetoed = provider(gate = LanguageGate { _, _ -> false })
        assertTrue(vetoed.suggest(request("wha", settings = english)).isEmpty())
    }

    @Test
    fun `the language gate can be supplied by a real detector`() {
        val english = Settings(bilingualSuggestions = true)
        val alwaysEnglish = provider(gate = LanguageGate { _, language -> language == Language.EN })
        assertEquals("what", alwaysEnglish.suggest(request("wha", settings = english)).first().text)
    }

    // ------------------------------------------------------------ cache

    @Test
    fun `identical queries are served from the cache`() {
        val provider = provider()
        val query = request("cas")
        val first = provider.suggest(query)
        val second = provider.suggest(query)
        assertSame(first, second)
    }

    @Test
    fun `invalidate drops the cache`() {
        val provider = provider()
        val query = request("cas")
        val first = provider.suggest(query)
        provider.invalidate()
        val second = provider.suggest(query)
        assertEquals(first, second)
        assertFalse(first === second)
    }
}
