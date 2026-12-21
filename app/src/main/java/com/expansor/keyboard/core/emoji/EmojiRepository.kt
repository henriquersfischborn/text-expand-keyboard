package com.expansor.keyboard.core.emoji

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.Normalizer

/** One emoji of the catalogue. */
data class EmojiEntry(
    /** The full UTF-8 sequence, ready to be inserted in the editor. */
    val emoji: String,
    /** Human name in pt-BR, shown by accessibility services and used by search. */
    val name: String,
    /** Search keywords, lowercase, pt-BR and English mixed on purpose. */
    val keywords: List<String>,
    /** True when the emoji accepts a skin-tone modifier (U+1F3FB..U+1F3FF). */
    val skinTones: Boolean
)

/** A section of the panel: one entry per tab. */
data class EmojiCategory(
    /** Stable id used by the JSON asset and by the panel to pick its label. */
    val id: String,
    /** pt-BR label baked into the asset; the panel prefers its own string resource. */
    val label: String,
    val emojis: List<EmojiEntry>
)

/** What the repository knows about the asset right now. */
sealed interface EmojiLoadState {
    /** Nothing has been requested yet. */
    data object Idle : EmojiLoadState

    /** The asset is being read/parsed on a background thread. */
    data object Loading : EmojiLoadState

    /** Ready to serve. [total] is the number of emojis in the asset. */
    data class Ready(val categories: List<EmojiCategory>, val total: Int) : EmojiLoadState

    /** The asset is missing or corrupt; the panel shows an empty state instead of crashing. */
    data class Failed(val message: String) : EmojiLoadState
}

/** Where the raw JSON comes from — an asset in production, a string or a file in tests. */
fun interface EmojiSource {
    suspend fun read(): String

    companion object {
        /** Reads `assets/emoji/emojis.json` off the main thread. */
        fun fromAssets(context: Context, path: String = ASSET_PATH): EmojiSource {
            val assets = context.applicationContext.assets
            return EmojiSource { withContext(Dispatchers.IO) { assets.open(path).bufferedReader().use { it.readText() } } }
        }

        const val ASSET_PATH = "emoji/emojis.json"
    }
}

/**
 * The emoji catalogue: categories, search and the in-memory "Recentes" list.
 *
 * The asset (~120 KB of JSON, ~1.100 emojis) is parsed **once**, on [parseDispatcher], the
 * first time the panel asks for it — never on the main thread of the IME and never again
 * afterwards. Everything else (search, recents, skin tones) is a plain in-memory call and is
 * expected to be used from the main thread.
 *
 * Privacy: the "Recentes" list lives in RAM only and dies with the process. Tapping an emoji
 * writes nothing to disk, so the keyboard keeps no trace of what the user sent.
 */
class EmojiRepository(
    private val source: EmojiSource,
    private val scope: CoroutineScope,
    private val parseDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val json: Json = DefaultJson
) {
    private val _state = MutableStateFlow<EmojiLoadState>(EmojiLoadState.Idle)

    /** Observable load state; the panel collects it to render as soon as the asset is ready. */
    val state: StateFlow<EmojiLoadState> = _state.asStateFlow()

    private val loadLock = Mutex()

    @Volatile
    private var categories: List<EmojiCategory> = emptyList()

    @Volatile
    private var index: List<IndexedEntry> = emptyList()

    @Volatile
    private var byBase: Map<String, EmojiEntry> = emptyMap()

    private val recentList = ArrayList<String>()

    /** How many emojis "Recentes" keeps. Matches `Settings.emojiRecentsLimit`. */
    var recentsLimit: Int = DEFAULT_RECENTS_LIMIT
        set(value) {
            field = value.coerceIn(0, MAX_RECENTS_LIMIT)
            trimRecents()
        }

    /** True once the asset has been parsed successfully. */
    val isReady: Boolean
        get() = _state.value is EmojiLoadState.Ready

    /** Starts the background load unless it already ran or is running. Cheap to call on every open. */
    fun preload() {
        if (_state.value is EmojiLoadState.Ready) return
        if (_state.value is EmojiLoadState.Loading) return
        scope.launch { loadNow() }
    }

    /**
     * Loads the asset in the calling coroutine and returns true when it worked.
     * Idempotent: a second call while ready returns immediately.
     */
    suspend fun loadNow(): Boolean {
        if (_state.value is EmojiLoadState.Ready) return true
        return loadLock.withLock {
            if (_state.value is EmojiLoadState.Ready) return@withLock true
            _state.value = EmojiLoadState.Loading
            try {
                val raw = source.read()
                val parsed = withContext(parseDispatcher) { parse(raw) }
                categories = parsed.categories
                index = parsed.index
                byBase = parsed.byBase
                _state.value = EmojiLoadState.Ready(parsed.categories, parsed.index.size)
                true
            } catch (error: Throwable) {
                // A broken asset must never take the keyboard down: the panel degrades to empty.
                categories = emptyList()
                index = emptyList()
                byBase = emptyMap()
                _state.value = EmojiLoadState.Failed(error.message ?: error.javaClass.simpleName)
                false
            }
        }
    }

    /** Categories in display order. Empty until [preload] finishes. */
    fun categories(): List<EmojiCategory> = categories

    /** Total number of emojis loaded (0 before the asset is parsed). */
    fun totalEmojis(): Int = index.size

    /** The catalogue entry behind [emoji] (skin-tone modifiers are stripped before the lookup). */
    fun entryOf(emoji: String): EmojiEntry? {
        val base = stripTone(emoji)
        return byBase[base] ?: if (base.indexOf(VARIATION_SELECTOR_16_CHAR) >= 0) {
            byBase[base.replace(VARIATION_SELECTOR_16_CHAR.toString(), "")]
        } else {
            null
        }
    }

    /** True when [emoji] officially supports a skin-tone modifier. */
    fun supportsSkinTone(emoji: String): Boolean = entryOf(emoji)?.skinTones == true

    /**
     * Searches names and keywords, accent-insensitively, in a single pass over the catalogue.
     *
     * Ordering: prefix matches on the name come first, then prefix matches on a keyword, then
     * substring matches on the name, then substring matches on a keyword; ties keep the asset
     * order. An empty/blank query returns an empty list — the panel shows the category instead.
     *
     * The panel debounces keystrokes, so this runs at most once per burst of typing.
     */
    fun search(query: String, limit: Int = DEFAULT_SEARCH_LIMIT): List<String> {
        if (limit <= 0) return emptyList()
        val needle = EmojiText.normalize(query)
        if (needle.isEmpty()) return emptyList()
        val entries = index
        if (entries.isEmpty()) return emptyList()

        // Four buckets instead of a sort: no comparator allocation and results come out ordered.
        val byNamePrefix = ArrayList<String>(8)
        val byKeywordPrefix = ArrayList<String>(8)
        val byNameContains = ArrayList<String>(16)
        val byKeywordContains = ArrayList<String>(16)

        for (i in entries.indices) {
            val item = entries[i]
            val nameKey = item.nameKey
            val namePrefix = nameKey.startsWith(needle)
            var keywordPrefix = false
            var keywordContains = false
            if (!namePrefix) {
                val keywords = item.keywordKeys
                for (k in keywords.indices) {
                    val keyword = keywords[k]
                    if (!keywordPrefix && keyword.startsWith(needle)) keywordPrefix = true
                    else if (!keywordContains && keyword.contains(needle)) keywordContains = true
                    if (keywordPrefix) break
                }
            }
            val nameContains = !namePrefix && nameKey.contains(needle)
            when {
                namePrefix -> byNamePrefix.add(item.entry.emoji)
                keywordPrefix -> byKeywordPrefix.add(item.entry.emoji)
                nameContains -> byNameContains.add(item.entry.emoji)
                keywordContains -> byKeywordContains.add(item.entry.emoji)
            }
        }

        val out = ArrayList<String>(minOf(limit, 64))
        for (bucket in arrayOf(byNamePrefix, byKeywordPrefix, byNameContains, byKeywordContains)) {
            for (i in bucket.indices) {
                out.add(bucket[i])
                if (out.size >= limit) return out
            }
        }
        return out
    }

    /** Records [emoji] as the most recent one, de-duplicating and honouring [recentsLimit]. */
    @Synchronized
    fun recordRecent(emoji: String) {
        if (emoji.isEmpty()) return
        recentList.remove(emoji)
        recentList.add(0, emoji)
        trimRecents()
    }

    /** Most recent first, at most [recentsLimit] items. In memory only — never persisted. */
    @Synchronized
    fun recents(): List<String> = if (recentList.isEmpty()) emptyList() else ArrayList(recentList)

    @Synchronized
    fun clearRecents() {
        recentList.clear()
    }

    /**
     * Applies skin tone [tone] (1 = lightest .. 5 = darkest, anything else = no tone) to [base].
     *
     * The modifier goes right after the base code point, which is what Unicode expects even for
     * ZWJ sequences (`🧑‍💻` + medium becomes `🧑🏽‍💻`). A stray variation selector that followed
     * the base is dropped, because the tone replaces it in the qualified form.
     */
    fun applySkinTone(base: String, tone: Int): String {
        val clean = stripTone(base)
        if (clean.isEmpty() || tone !in 1..5) return clean
        // Never forge a sequence Unicode does not define: the catalogue says who accepts a tone.
        val known = entryOf(clean)
        if (known != null && !known.skinTones) return clean
        val first = clean.codePointAt(0)
        val firstLength = if (Character.isSupplementaryCodePoint(first)) 2 else 1
        var next = firstLength
        if (next < clean.length && clean.codePointAt(next) == VARIATION_SELECTOR_16) next += 1
        return buildString(clean.length + 2) {
            append(clean, 0, firstLength)
            append(SKIN_TONES[tone - 1])
            append(clean, next, clean.length)
        }
    }

    /** Removes any skin-tone modifier from [emoji]. */
    fun stripTone(emoji: String): String {
        if (emoji.isEmpty()) return emoji
        var clean = emoji
        for (tone in SKIN_TONES) {
            if (clean.contains(tone)) clean = clean.replace(tone, "")
        }
        return clean
    }

    private fun trimRecents() {
        val limit = recentsLimit
        while (recentList.size > limit) recentList.removeAt(recentList.size - 1)
    }

    // ---------------------------------------------------------------- parsing

    private class IndexedEntry(val entry: EmojiEntry, val nameKey: String, val keywordKeys: List<String>)

    private class Parsed(
        val categories: List<EmojiCategory>,
        val index: List<IndexedEntry>,
        val byBase: Map<String, EmojiEntry>
    )

    private fun parse(raw: String): Parsed {
        val asset = json.decodeFromString<EmojiAssetDto>(raw)
        val categories = ArrayList<EmojiCategory>(asset.categories.size)
        val index = ArrayList<IndexedEntry>(asset.categories.size * 120)
        val byBase = HashMap<String, EmojiEntry>(asset.categories.size * 120)

        for (categoryDto in asset.categories) {
            val entries = ArrayList<EmojiEntry>(categoryDto.emojis.size)
            for (entryDto in categoryDto.emojis) {
                val emoji = entryDto.emoji
                if (emoji.isEmpty()) continue
                val keywords = if (entryDto.keywords.isEmpty()) emptyList() else ArrayList(entryDto.keywords)
                val entry = EmojiEntry(
                    emoji = emoji,
                    name = entryDto.name,
                    keywords = keywords,
                    skinTones = entryDto.skinTones
                )
                entries.add(entry)
                index.add(
                    IndexedEntry(
                        entry = entry,
                        nameKey = EmojiText.normalize(entry.name),
                        keywordKeys = if (keywords.isEmpty()) emptyList() else {
                            val keys = ArrayList<String>(keywords.size)
                            for (keyword in keywords) keys.add(EmojiText.normalize(keyword))
                            keys
                        }
                    )
                )
                byBase.putIfAbsent(emoji, entry)
                // Also index the form without the variation selector, because applying a skin
                // tone to "☝️" yields "☝🏽", whose base ("☝") has no selector left.
                if (emoji.indexOf(VARIATION_SELECTOR_16_CHAR) >= 0) {
                    byBase.putIfAbsent(emoji.replace(VARIATION_SELECTOR_16_CHAR.toString(), ""), entry)
                }
            }
            categories.add(EmojiCategory(id = categoryDto.id, label = categoryDto.label, emojis = entries))
        }
        return Parsed(categories, index, byBase)
    }

    companion object {
        const val DEFAULT_SEARCH_LIMIT = 60
        const val DEFAULT_RECENTS_LIMIT = 40
        const val MAX_RECENTS_LIMIT = 200

        /** U+1F3FB..U+1F3FF, lightest to darkest. */
        val SKIN_TONES: List<String> = listOf(
            "\uD83C\uDFFB",
            "\uD83C\uDFFC",
            "\uD83C\uDFFD",
            "\uD83C\uDFFE",
            "\uD83C\uDFFF"
        )

        private const val VARIATION_SELECTOR_16 = 0xFE0F
        private const val VARIATION_SELECTOR_16_CHAR = '\uFE0F'

        private val DefaultJson = Json { ignoreUnknownKeys = true }

        /** Production factory: reads the bundled asset. */
        fun fromAssets(context: Context, scope: CoroutineScope): EmojiRepository =
            EmojiRepository(EmojiSource.fromAssets(context), scope)

        /** Test/advanced factory: any suspend source of the same JSON. */
        fun fromJson(scope: CoroutineScope, parseDispatcher: CoroutineDispatcher, source: EmojiSource): EmojiRepository =
            EmojiRepository(source, scope, parseDispatcher)
    }
}

/** Lowercase, accent-free, punctuation-free form used by search on both sides of the comparison. */
internal object EmojiText {
    fun normalize(value: String): String {
        if (value.isEmpty()) return ""
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        val out = StringBuilder(decomposed.length)
        for (ch in decomposed) {
            when {
                ch.isLetterOrDigit() -> out.append(ch.lowercaseChar())
                ch == ' ' || ch == '-' || ch == '_' || ch == '\'' || ch.isWhitespace() -> {
                    if (out.isNotEmpty() && out[out.length - 1] != ' ') out.append(' ')
                }
                else -> Unit // combining marks after NFD and any other symbol are dropped
            }
        }
        var end = out.length
        while (end > 0 && out[end - 1] == ' ') end--
        return if (end == out.length) out.toString() else out.substring(0, end)
    }
}

// -------------------------------------------------------------------- asset DTOs

@Serializable
internal data class EmojiAssetDto(
    val version: Int = 1,
    val categories: List<EmojiCategoryDto> = emptyList()
)

@Serializable
internal data class EmojiCategoryDto(
    val id: String = "",
    val label: String = "",
    val emojis: List<EmojiEntryDto> = emptyList()
)

@Serializable
internal data class EmojiEntryDto(
    val emoji: String = "",
    val name: String = "",
    val keywords: List<String> = emptyList(),
    val skinTones: Boolean = false
)
