package com.expansor.keyboard.emoji

import com.expansor.keyboard.core.emoji.EmojiLoadState
import com.expansor.keyboard.core.emoji.EmojiRepository
import com.expansor.keyboard.core.emoji.EmojiSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * Tests of the emoji catalogue against the real bundled asset.
 *
 * The JSON is the single source of truth shipped in the APK, so the tests read the very file
 * that `tools/build-emoji.ps1` generates instead of a fixture: a broken asset fails the build.
 */
class EmojiRepositoryTest {

    companion object {
        private lateinit var json: String

        @JvmStatic
        @BeforeClass
        fun loadAsset() {
            val candidates = listOf(
                File("src/main/assets/emoji/emojis.json"),
                File("app/src/main/assets/emoji/emojis.json")
            )
            val file = candidates.firstOrNull { it.isFile }
                ?: error("asset emoji/emojis.json nao encontrado a partir de ${File(".").absolutePath}")
            json = file.readText()
        }

        /** Counts printed by `tools/build-emoji.ps1`; a mismatch means the asset changed. */
        private val EXPECTED_COUNTS = linkedMapOf(
            "carinhas" to 116,
            "pessoas" to 157,
            "animais" to 133,
            "comidas" to 116,
            "atividades" to 81,
            "viagem" to 113,
            "objetos" to 125,
            "simbolos" to 177,
            "bandeiras" to 58
        )
        private const val EXPECTED_TOTAL = 1076
    }

    private fun repository(): EmojiRepository {
        val repository = EmojiRepository(
            source = EmojiSource { json },
            scope = CoroutineScope(Dispatchers.Unconfined),
            parseDispatcher = Dispatchers.Unconfined
        )
        runBlocking { repository.loadNow() }
        return repository
    }

    // ------------------------------------------------------------------ asset

    @Test
    fun `asset parses and publishes every category`() {
        val repository = repository()
        assertTrue("estado deveria estar Ready", repository.state.value is EmojiLoadState.Ready)
        val categories = repository.categories()
        assertEquals(EXPECTED_COUNTS.keys.toList(), categories.map { it.id })
        for (category in categories) {
            assertEquals(
                "contagem de '${category.id}'",
                EXPECTED_COUNTS[category.id],
                category.emojis.size
            )
        }
        assertEquals(EXPECTED_TOTAL, repository.totalEmojis())
        assertEquals(EXPECTED_TOTAL, categories.sumOf { it.emojis.size })
    }

    @Test
    fun `every entry has a name, keywords and a unique emoji`() {
        val seen = HashSet<String>()
        for (category in repository().categories()) {
            for (entry in category.emojis) {
                assertTrue("emoji vazio em '${category.id}'", entry.emoji.isNotEmpty())
                assertTrue("nome vazio para '${entry.emoji}'", entry.name.isNotBlank())
                assertTrue(
                    "palavras-chave insuficientes para '${entry.emoji}'",
                    entry.keywords.size >= 2
                )
                assertTrue(
                    "palavra-chave vazia para '${entry.emoji}'",
                    entry.keywords.none { it.isBlank() }
                )
                assertTrue(
                    "palavra-chave repetida para '${entry.emoji}'",
                    entry.keywords.size == entry.keywords.toSet().size
                )
                assertTrue(
                    "emoji duplicado '${entry.emoji}' (${category.id})",
                    seen.add(entry.emoji)
                )
            }
        }
    }

    @Test
    fun `every emoji is a single well formed code point sequence`() {
        var tonable = 0
        for (category in repository().categories()) {
            for (entry in category.emojis) {
                val emoji = entry.emoji
                // 1. UTF-16 is well formed: no unpaired surrogate anywhere.
                var i = 0
                while (i < emoji.length) {
                    val ch = emoji[i]
                    if (Character.isHighSurrogate(ch)) {
                        assertTrue(
                            "'$emoji' tem surrogate alto sem par",
                            i + 1 < emoji.length && Character.isLowSurrogate(emoji[i + 1])
                        )
                        i += 2
                    } else {
                        assertFalse("'$emoji' tem surrogate baixo solto", Character.isLowSurrogate(ch))
                        i += 1
                    }
                }
                // 2. It starts with a base character, never with a modifier/joiner/selector.
                val first = emoji.codePointAt(0)
                assertFalse("'$emoji' comeca com modificador de tom", first in 0x1F3FB..0x1F3FF)
                assertFalse("'$emoji' comeca com ZWJ", first == 0x200D)
                assertFalse("'$emoji' comeca com seletor de variacao", first == 0xFE0F)
                // 3. A sane upper bound for one grapheme cluster (family sequences reach 7 code points).
                val codePoints = emoji.codePointCount(0, emoji.length)
                assertTrue("'$emoji' tem $codePoints code points", codePoints in 1..11)
                // 4. The catalogue never ships pre-toned emoji; tones are applied by the panel.
                assertTrue(
                    "'$emoji' ja tem modificador de tom no asset",
                    (0x1F3FB..0x1F3FF).none { emoji.indexOfCodePoint(it) >= 0 }
                )
                if (entry.skinTones) tonable++
            }
        }
        assertTrue("poucos emojis com tom de pele: $tonable", tonable >= 100)
    }

    @Test
    fun `skin tone flag marks the emoji that accept a modifier`() {
        val repository = repository()
        assertTrue(repository.supportsSkinTone("👍"))
        assertTrue(repository.supportsSkinTone("🙏"))
        assertTrue(repository.supportsSkinTone("💪"))
        assertFalse(repository.supportsSkinTone("🍕"))
        assertFalse(repository.supportsSkinTone("❤️"))
    }

    // ------------------------------------------------------------------ search

    @Test
    fun `search finds emoji by pt-br name and keyword`() {
        val repository = repository()
        assertTrue("❤️ nao veio em 'coração'", repository.search("coração").contains("❤️"))
        assertTrue("💖 nao veio em 'coração'", repository.search("coração").contains("💖"))
        assertTrue("🐶 nao veio em 'cachorro'", repository.search("cachorro").contains("🐶"))
        assertTrue("🔥 nao veio em 'fogo'", repository.search("fogo").contains("🔥"))
        assertTrue("🍕 nao veio em 'pizza'", repository.search("pizza").contains("🍕"))
        assertTrue("🇧🇷 nao veio em 'brasil'", repository.search("brasil").contains("🇧🇷"))
        assertTrue("😂 nao veio em 'risada'", repository.search("risada").contains("😂"))
    }

    @Test
    fun `search finds emoji by english keyword`() {
        val repository = repository()
        assertTrue(repository.search("dog").contains("🐶"))
        assertTrue(repository.search("fire").contains("🔥"))
        assertTrue(repository.search("pizza").contains("🍕"))
        assertTrue(repository.search("heart").contains("❤️"))
    }

    @Test
    fun `search is accent insensitive on both sides`() {
        val repository = repository()
        assertEquals(repository.search("coração"), repository.search("coracao"))
        assertEquals(repository.search("CORAÇÃO"), repository.search("coracao"))
        assertTrue(repository.search("coracao").contains("❤️"))
        assertTrue(repository.search("pao").isNotEmpty())
        assertTrue(repository.search("limao").contains("🍋"))
    }

    @Test
    fun `empty query returns nothing and results are capped`() {
        val repository = repository()
        assertTrue(repository.search("").isEmpty())
        assertTrue(repository.search("   ").isEmpty())
        assertEquals(60, repository.search("a", limit = 60).size)
        assertEquals(5, repository.search("a", limit = 5).size)
        assertTrue(repository.search("a", limit = 0).isEmpty())
        assertTrue(repository.search("zzzzzznadaaqui").isEmpty())
    }

    @Test
    fun `name prefix matches come first`() {
        val repository = repository()
        val results = repository.search("pizza")
        assertEquals("🍕", results.first())
    }

    // ------------------------------------------------------------------ skin tones

    @Test
    fun `skin tone uses the right code points`() {
        val repository = repository()
        assertEquals("👍🏽", repository.applySkinTone("👍", 3))
        assertEquals(listOf(0x1F44D, 0x1F3FD), repository.applySkinTone("👍", 3).codePointList())
        assertEquals("👍🏻", repository.applySkinTone("👍", 1))
        assertEquals("👍🏿", repository.applySkinTone("👍", 5))
        // A toned emoji can be re-toned: the old modifier is replaced, never stacked.
        assertEquals("👍🏾", repository.applySkinTone("👍🏽", 4))
        assertEquals(2, repository.applySkinTone("👍🏽", 4).codePointCount(0, repository.applySkinTone("👍🏽", 4).length))
    }

    @Test
    fun `skin tone keeps zwj sequences valid`() {
        val repository = repository()
        val toned = repository.applySkinTone("🧑‍💻", 3)
        assertEquals(listOf(0x1F9D1, 0x1F3FD, 0x200D, 0x1F4BB), toned.codePointList())
    }

    @Test
    fun `skin tone is refused for emoji that do not support it`() {
        val repository = repository()
        assertEquals("🍕", repository.applySkinTone("🍕", 3))
        assertEquals("❤️", repository.applySkinTone("❤️", 3))
        // tone 0 / out of range means "no tone"
        assertEquals("👍", repository.applySkinTone("👍", 0))
        assertEquals("👍", repository.applySkinTone("👍", 7))
        assertEquals("👍", repository.stripTone("👍🏽"))
    }

    @Test
    fun `every tonable emoji produces five distinct valid variants`() {
        val repository = repository()
        for (category in repository.categories()) {
            for (entry in category.emojis) {
                if (!entry.skinTones) continue
                val variants = (1..5).map { repository.applySkinTone(entry.emoji, it) }
                assertEquals("tone de '${entry.emoji}'", 5, variants.toSet().size)
                for (variant in variants) {
                    assertTrue("tom nao aplicado em '${entry.emoji}'", variant != entry.emoji)
                    assertEquals(
                        "'$variant' deveria manter o code point base",
                        entry.emoji.codePointAt(0),
                        variant.codePointAt(0)
                    )
                    assertEquals(
                        "entryOf('$variant') deveria resolver para '${entry.emoji}'",
                        entry.emoji,
                        repository.entryOf(variant)?.emoji
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------ recents

    @Test
    fun `recents are most recent first and de-duplicated`() {
        val repository = repository()
        repository.recordRecent("😀")
        repository.recordRecent("🐶")
        repository.recordRecent("🍕")
        assertEquals(listOf("🍕", "🐶", "😀"), repository.recents())

        repository.recordRecent("😀") // tapping an old one moves it to the front, no duplicate
        assertEquals(listOf("😀", "🍕", "🐶"), repository.recents())
        assertEquals(3, repository.recents().size)
    }

    @Test
    fun `recents respect the limit`() {
        val repository = repository()
        repository.recentsLimit = 3
        for (emoji in listOf("😀", "🐶", "🍕", "🔥", "❤️")) repository.recordRecent(emoji)
        assertEquals(listOf("❤️", "🔥", "🍕"), repository.recents())

        repository.recentsLimit = 1
        assertEquals(listOf("❤️"), repository.recents())

        repository.recentsLimit = 0
        assertTrue(repository.recents().isEmpty())

        repository.recentsLimit = 40
        repository.recordRecent("😀")
        assertEquals(listOf("😀"), repository.recents())
    }

    @Test
    fun `default recents limit is forty`() {
        val repository = repository()
        assertEquals(40, repository.recentsLimit)
        for (index in 0 until 60) repository.recordRecent("emoji-$index")
        assertEquals(40, repository.recents().size)
        assertEquals("emoji-59", repository.recents().first())
    }

    @Test
    fun `recents ignore empty input`() {
        val repository = repository()
        repository.recordRecent("")
        assertTrue(repository.recents().isEmpty())
        repository.recordRecent("😀")
        repository.clearRecents()
        assertTrue(repository.recents().isEmpty())
    }

    // ------------------------------------------------------------------ load state

    @Test
    fun `broken asset fails softly`() {
        val repository = EmojiRepository(
            source = EmojiSource { "{ not json" },
            scope = CoroutineScope(Dispatchers.Unconfined),
            parseDispatcher = Dispatchers.Unconfined
        )
        runBlocking { assertFalse(repository.loadNow()) }
        assertTrue(repository.state.value is EmojiLoadState.Failed)
        assertTrue(repository.categories().isEmpty())
        assertTrue(repository.search("pizza").isEmpty())
        assertNotNull(repository.state.value)
    }

    @Test
    fun `loading twice reuses the parsed catalogue`() = runBlocking {
        var reads = 0
        val repository = EmojiRepository(
            source = EmojiSource { reads++; json },
            scope = CoroutineScope(Dispatchers.Unconfined),
            parseDispatcher = Dispatchers.Unconfined
        )
        assertTrue(repository.loadNow())
        assertTrue(repository.loadNow())
        assertEquals(1, reads)
        assertEquals(EXPECTED_TOTAL, repository.totalEmojis())
    }

    // ------------------------------------------------------------------ helpers

    /** Not `codePoints()`: that name is a real member of [CharSequence] and would win the call. */
    private fun String.codePointList(): List<Int> {
        val out = ArrayList<Int>(length)
        var i = 0
        while (i < length) {
            val codePoint = codePointAt(i)
            out.add(codePoint)
            i += Character.charCount(codePoint)
        }
        return out
    }

    private fun String.indexOfCodePoint(codePoint: Int): Int {
        var i = 0
        while (i < length) {
            val current = codePointAt(i)
            if (current == codePoint) return i
            i += Character.charCount(current)
        }
        return -1
    }
}
