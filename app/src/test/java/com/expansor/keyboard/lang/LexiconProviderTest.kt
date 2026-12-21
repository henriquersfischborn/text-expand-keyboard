package com.expansor.keyboard.lang

import com.expansor.keyboard.core.lang.LexiconAssetSource
import com.expansor.keyboard.core.lang.LexiconProvider
import com.expansor.keyboard.core.lang.LexiconStatus
import com.expansor.keyboard.core.model.Language
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The provider is the part that has to survive a bad APK: a missing or corrupt asset must leave
 * the keyboard usable, with [LexiconStatus.Failed] as the only trace.
 *
 * The assets are injected through [LexiconAssetSource], so the whole path — background dispatch,
 * parsing, status transitions — runs on the JVM without an emulator.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LexiconProviderTest {

    private class MemorySource(private val files: Map<String, String>) : LexiconAssetSource {
        val opened = mutableListOf<String>()

        override fun <T> readLines(name: String, block: (Sequence<String>) -> T): T? {
            opened += name
            val content = files[name] ?: return null
            return block(content.lineSequence())
        }
    }

    private val words = "casa\t600000\nque\t900000\nnão\t800000\n"
    private val bigrams = "que casa\t10\n"

    @Test
    fun `loading happens off the caller thread and ends in Ready`() = runTest {
        val source = MemorySource(mapOf("pt_br.txt" to words, "pt_br_bigrams.txt" to bigrams))
        val dispatcher = StandardTestDispatcher(testScheduler)
        val provider = LexiconProvider(source, this, null, dispatcher)

        assertEquals(LexiconStatus.Idle, provider.status.value)
        assertNull(provider.lexicon())

        provider.ensureLoaded(Language.PT_BR)

        // The call returned without doing the work: this is what keeps the IME's first frame fast.
        assertNull(provider.lexicon())
        assertEquals(LexiconStatus.Loading(Language.PT_BR), provider.status.value)
        assertTrue(source.opened.isEmpty())

        advanceUntilIdle()

        assertEquals(LexiconStatus.Ready(3), provider.status.value)
        assertNotNull(provider.lexicon())
        assertEquals(3, provider.wordCount())
        assertEquals(3, provider.lexicon()!!.wordCount())
        assertEquals(listOf("casa"), provider.lexicon()!!.predictNext("que", Language.PT_BR, 3))
        assertEquals(listOf("casa"), provider.lexiconFor(Language.PT_BR)!!.suggest("csa", Language.PT_BR, 1))
    }

    @Test
    fun `ensureLoaded is idempotent`() = runTest {
        val source = MemorySource(mapOf("pt_br.txt" to words, "pt_br_bigrams.txt" to bigrams))
        val provider = LexiconProvider(source, this, null, StandardTestDispatcher(testScheduler))

        provider.ensureLoaded(Language.PT_BR)
        provider.ensureLoaded(Language.PT_BR)
        advanceUntilIdle()
        provider.ensureLoaded(Language.PT_BR)
        advanceUntilIdle()

        assertEquals(2, source.opened.size) // the word asset and the bigram asset, once
        assertEquals(LexiconStatus.Ready(3), provider.status.value)
    }

    @Test
    fun `missing asset disables suggestions instead of crashing`() = runTest {
        val provider = LexiconProvider(MemorySource(emptyMap()), this, null, StandardTestDispatcher(testScheduler))

        provider.ensureLoaded(Language.PT_BR)
        advanceUntilIdle()

        val status = provider.status.value
        assertTrue("expected Failed but was $status", status is LexiconStatus.Failed)
        assertNull(provider.lexicon())
        assertFalse(provider.safeContains("casa")) // no lexicon, no crash
    }

    @Test
    fun `corrupt asset disables suggestions instead of crashing`() = runTest {
        val source = MemorySource(mapOf("pt_br.txt" to "\u0000\u0001 not a lexicon \uFFFD"))
        val provider = LexiconProvider(source, this, null, StandardTestDispatcher(testScheduler))

        provider.ensureLoaded(Language.PT_BR)
        advanceUntilIdle()

        assertTrue(provider.status.value is LexiconStatus.Failed)
        assertNull(provider.lexicon())
    }

    @Test
    fun `missing bigram asset still loads the words`() = runTest {
        val source = MemorySource(mapOf("pt_br.txt" to words))
        val provider = LexiconProvider(source, this, null, StandardTestDispatcher(testScheduler))

        provider.ensureLoaded(Language.PT_BR)
        advanceUntilIdle()

        assertEquals(LexiconStatus.Ready(3), provider.status.value)
        assertTrue(provider.lexicon()!!.predictNext("que", Language.PT_BR, 3).isEmpty())
        assertTrue(provider.lexicon()!!.contains("casa", Language.PT_BR))
    }

    @Test
    fun `both languages can be loaded and are counted together`() = runTest {
        val source = MemorySource(
            mapOf(
                "pt_br.txt" to "casa\t10\n",
                "en.txt" to "house\t10\nthe\t20\n"
            )
        )
        val provider = LexiconProvider(source, this, null, StandardTestDispatcher(testScheduler))

        provider.ensureLoaded(Language.PT_BR)
        advanceUntilIdle()
        provider.ensureLoaded(Language.EN)
        advanceUntilIdle()

        assertEquals(LexiconStatus.Ready(3), provider.status.value)
        assertEquals(setOf(Language.PT_BR, Language.EN), provider.loadedLanguages())
        assertTrue(provider.lexiconFor(Language.EN)!!.contains("house", Language.EN))
        assertEquals(Language.EN, provider.lexicon()?.let { if (it.contains("house", Language.EN)) Language.EN else null })
    }

    @Test
    fun `reset returns to Idle`() = runTest {
        val source = MemorySource(mapOf("pt_br.txt" to words))
        val provider = LexiconProvider(source, this, null, StandardTestDispatcher(testScheduler))

        provider.ensureLoaded(Language.PT_BR)
        advanceUntilIdle()
        provider.reset()

        assertEquals(LexiconStatus.Idle, provider.status.value)
        assertNull(provider.lexicon())
        assertTrue(provider.loadedLanguages().isEmpty())
    }

    private fun LexiconProvider.safeContains(word: String): Boolean =
        lexicon()?.contains(word, Language.PT_BR) ?: false
}
