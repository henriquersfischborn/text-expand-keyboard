package com.expansor.keyboard.suggest

import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.core.suggest.SpellService
import com.expansor.keyboard.core.suggest.SuggestionRequest
import com.expansor.keyboard.core.suggest.SystemSpellCheckerProvider
import com.expansor.keyboard.core.suggest.TimeoutScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Generation, timeout and cancellation logic of [SystemSpellCheckerProvider], driven by a fake
 * spell-checker service and a fake clock. No Android framework involved.
 */
class SystemSpellCheckerProviderTest {

    private class FakeSpellService(var available: Boolean = true) : SpellService {
        val requestedGenerations = mutableListOf<Long>()
        var lastWord: String? = null
        var lastLocale: Locale? = null
        var pending: ((Long, List<String>) -> Unit)? = null
        var cancellations = 0
        var shutdowns = 0

        override fun isAvailable(): Boolean = available

        override fun request(
            word: String,
            locale: Locale,
            limit: Int,
            generation: Long,
            onResult: (Long, List<String>) -> Unit
        ) {
            requestedGenerations += generation
            lastWord = word
            lastLocale = locale
            pending = onResult
        }

        override fun cancelPending() {
            cancellations++
        }

        override fun shutdown() {
            shutdowns++
        }

        fun answer(words: List<String>, generation: Long = requestedGenerations.last()) {
            pending?.invoke(generation, words)
        }
    }

    private class FakeScheduler : TimeoutScheduler {
        private val tasks = mutableListOf<Pair<Long, () -> Unit>>()

        override fun postDelayed(delayMs: Long, action: () -> Unit): () -> Unit {
            val entry = delayMs to action
            tasks += entry
            return { tasks.remove(entry) }
        }

        val pending: Int get() = tasks.size

        fun fireTimeout() {
            val snapshot = tasks.toList()
            tasks.clear()
            for ((_, action) in snapshot) action()
        }
    }

    private class Harness(available: Boolean = true) {
        val service = FakeSpellService(available)
        val scheduler = FakeScheduler()
        val provider = SystemSpellCheckerProvider.withSeams(service, scheduler)
    }

    @Test
    fun `results are delivered once and the timeout is cancelled`() {
        val harness = Harness()
        val results = mutableListOf<List<String>>()
        harness.provider.requestSuggestions("nao", Locale("pt", "BR")) { results += it }

        assertEquals(1, harness.service.requestedGenerations.size)
        harness.service.answer(listOf("não", "no"))

        assertEquals(listOf(listOf("não", "no")), results)
        assertEquals(0, harness.scheduler.pending)

        // A duplicated callback from the service must not reach the caller twice.
        harness.service.answer(listOf("outra"))
        assertEquals(1, results.size)
    }

    @Test
    fun `a newer request settles the previous one with an empty list`() {
        val harness = Harness()
        val first = mutableListOf<List<String>>()
        val second = mutableListOf<List<String>>()
        harness.provider.requestSuggestions("nao", Locale("pt", "BR")) { first += it }
        val firstGeneration = harness.service.requestedGenerations.last()
        harness.provider.requestSuggestions("voce", Locale("pt", "BR")) { second += it }
        val secondGeneration = harness.service.requestedGenerations.last()

        assertEquals(listOf(emptyList<String>()), first)
        assertTrue(second.isEmpty())
        assertEquals(1, harness.scheduler.pending)

        // The late answer for the superseded request is dropped by the generation counter.
        harness.service.answer(listOf("não"), firstGeneration)
        assertTrue(second.isEmpty())

        harness.service.answer(listOf("você"), secondGeneration)
        assertEquals(listOf(listOf("você")), second)
    }

    @Test
    fun `a slow service times out, answers empty and is cancelled`() {
        val harness = Harness()
        val results = mutableListOf<List<String>>()
        harness.provider.requestSuggestions("nao", Locale("pt", "BR"), timeoutMs = 250) { results += it }

        harness.scheduler.fireTimeout()

        assertEquals(listOf(emptyList<String>()), results)
        assertEquals(1, harness.service.cancellations)
        assertEquals(0, harness.scheduler.pending)

        harness.service.answer(listOf("não"))
        assertEquals(1, results.size)
    }

    @Test
    fun `an unavailable service answers immediately without a request`() {
        val harness = Harness(available = false)
        var calls = 0
        harness.provider.requestSuggestions("nao", Locale("pt", "BR")) { calls++ }

        assertEquals(1, calls)
        assertTrue(harness.service.requestedGenerations.isEmpty())
        assertFalse(harness.provider.isAvailable())
    }

    @Test
    fun `secure fields and the setting short-circuit the service`() {
        val harness = Harness()
        var calls = 0

        harness.provider.requestFor(
            SuggestionRequest("senha", "senha", Language.PT_BR, Settings(), secureField = true)
        ) { calls++ }
        harness.provider.requestFor(
            SuggestionRequest(
                before = "senha",
                currentWord = "senha",
                language = Language.PT_BR,
                settings = Settings(systemSpellChecker = false)
            )
        ) { calls++ }

        assertEquals(2, calls)
        assertTrue(harness.service.requestedGenerations.isEmpty())
    }

    @Test
    fun `requestFor maps the keyboard language to a locale`() {
        val harness = Harness()
        harness.provider.requestFor(
            SuggestionRequest("nao", "nao", Language.PT_BR, Settings())
        ) { }
        assertEquals("nao", harness.service.lastWord)
        assertEquals(Locale.forLanguageTag("pt-BR"), harness.service.lastLocale)
    }

    @Test
    fun `close shuts the service down and silences later requests`() {
        val harness = Harness()
        val results = mutableListOf<List<String>>()
        harness.provider.requestSuggestions("nao", Locale("pt", "BR")) { results += it }

        harness.provider.close()

        assertEquals(1, harness.service.shutdowns)
        assertEquals(listOf(emptyList<String>()), results)

        var afterClose = -1
        harness.provider.requestSuggestions("voce", Locale("pt", "BR")) { afterClose = it.size }
        assertEquals(0, afterClose)
        assertEquals(1, harness.service.requestedGenerations.size)
        assertFalse(harness.provider.isAvailable())
    }

    @Test
    fun `an empty word never reaches the service`() {
        val harness = Harness()
        var calls = 0
        harness.provider.requestSuggestions("", Locale("pt", "BR")) { calls++ }
        assertEquals(1, calls)
        assertTrue(harness.service.requestedGenerations.isEmpty())
    }
}
