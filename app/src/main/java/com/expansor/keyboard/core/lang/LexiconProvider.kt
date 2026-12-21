package com.expansor.keyboard.core.lang

import android.content.Context
import android.content.res.AssetManager
import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.store.PersonalDictionaryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Where the word assets come from.
 *
 * The IME uses [AssetManager] through [AssetLexiconSource]; the JVM unit tests inject an
 * in-memory implementation, which keeps the whole loading path testable without an emulator.
 */
interface LexiconAssetSource {
    /**
     * Streams the lines of one asset into [block]. Returns null (and never throws for a missing
     * file) when the asset does not exist; a corrupt asset is reported by [block] itself.
     */
    fun <T> readLines(name: String, block: (Sequence<String>) -> T): T?
}

/** Reads from the APK assets: `assets/lexicon/pt_br.txt` and friends. */
class AssetLexiconSource(
    private val assets: AssetManager,
    private val directory: String = LexiconProvider.DEFAULT_ASSET_DIR
) : LexiconAssetSource {

    override fun <T> readLines(name: String, block: (Sequence<String>) -> T): T? {
        val path = if (directory.isEmpty()) name else "$directory/$name"
        return try {
            assets.open(path, AssetManager.ACCESS_STREAMING).bufferedReader().use { reader ->
                block(reader.lineSequence())
            }
        } catch (missing: IOException) {
            null
        }
    }
}

/**
 * Loads and owns the word knowledge bases.
 *
 * The contract the IME relies on:
 *
 *  * [ensureLoaded] is idempotent and returns immediately: the actual reading happens on the
 *    [dispatcher] (Default by default), never on the caller's thread — the IME must not block
 *    its first draw on a 600 KB asset;
 *  * [status] is a [StateFlow] the IME can collect to refresh the suggestion strip;
 *  * [lexicon] is null until the requested language is ready, and stays null forever if the
 *    asset is missing or corrupt — a broken asset disables suggestions, it never crashes the
 *    keyboard ([status] then reports [LexiconStatus.Failed] with the reason).
 */
class LexiconProvider(
    private val source: LexiconAssetSource,
    private val scope: CoroutineScope,
    private val personal: PersonalDictionaryRepository? = null,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default
) {

    /** Convenience constructor for the app: reads the lexicon assets of [context]. */
    constructor(
        context: Context,
        scope: CoroutineScope,
        personal: PersonalDictionaryRepository,
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        assetDirectory: String = DEFAULT_ASSET_DIR
    ) : this(AssetLexiconSource(context.applicationContext.assets, assetDirectory), scope, personal, dispatcher)

    private val multi = MultiLexicon(personal)
    private val lock = Any()
    private val jobs = HashMap<Language, Job>()
    private val results = HashMap<Language, LexiconStatus>()

    @Volatile
    private var requested: Language? = null

    private val _status = MutableStateFlow<LexiconStatus>(LexiconStatus.Idle)

    /** Aggregate state of every language requested so far. */
    val status: StateFlow<LexiconStatus> = _status.asStateFlow()

    /**
     * Starts loading [language] in the background if it is not loaded or loading already.
     * Safe to call on every keystroke and from any thread.
     */
    fun ensureLoaded(language: Language) {
        requested = language
        val start: Boolean
        synchronized(lock) {
            if (jobs.containsKey(language) || results[language] is LexiconStatus.Ready) return
            results[language] = LexiconStatus.Loading(language)
            jobs[language] = scope.launch(dispatcher) { load(language) }
            start = true
        }
        if (start) publish()
    }

    /**
     * The loaded lexicon for the last language passed to [ensureLoaded], or null while it is
     * still loading (or when it failed to load).
     */
    fun lexicon(): Lexicon? {
        val language = requested ?: return null
        return if (multi.isLoaded(language)) multi else null
    }

    /** The loaded lexicon of one language, or null. */
    fun lexiconFor(language: Language): DictionaryLexicon? = multi.lexiconFor(language)

    /** True when suggestions can be served for [language] right now. */
    fun isReady(language: Language): Boolean = multi.isLoaded(language)

    /** Total number of loaded words across languages (0 while nothing is ready). */
    fun wordCount(): Int = multi.wordCount()

    /** Languages that finished loading. */
    fun loadedLanguages(): Set<Language> = multi.loadedLanguages()

    /** Cancels in-flight loads and forgets everything (tests, and language switch in settings). */
    fun reset() {
        val pending: List<Job>
        synchronized(lock) {
            pending = jobs.values.toList()
            jobs.clear()
            results.clear()
            requested = null
        }
        pending.forEach { it.cancel() }
        multi.loadedLanguages().forEach { multi.remove(it) }
        _status.value = LexiconStatus.Idle
    }

    private suspend fun load(language: Language) {
        val status = try {
            val lexicon = read(language)
            if (lexicon == null) {
                LexiconStatus.Failed("asset ${assetBaseName(language)}.txt not found")
            } else {
                multi.put(lexicon)
                LexiconStatus.Ready(lexicon.size)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            // A broken asset must degrade the keyboard, never crash it.
            LexiconStatus.Failed(failure.message ?: failure.javaClass.simpleName)
        }

        synchronized(lock) {
            results[language] = status
            jobs.remove(language)
        }
        publish()
    }

    private fun read(language: Language): DictionaryLexicon? {
        val base = assetBaseName(language)
        return source.readLines("$base.txt") { wordLines ->
            source.readLines("${base}_bigrams.txt") { bigramLines ->
                LexiconLoader.build(language, wordLines, bigramLines)
            } ?: LexiconLoader.build(language, wordLines, null)
        }
    }

    private fun publish() {
        _status.value = synchronized(lock) {
            if (results.isEmpty()) {
                LexiconStatus.Idle
            } else {
                val failure = results.values.filterIsInstance<LexiconStatus.Failed>().firstOrNull()
                val loading = results.values.filterIsInstance<LexiconStatus.Loading>().firstOrNull()
                when {
                    failure != null -> failure
                    loading != null -> loading
                    else -> LexiconStatus.Ready(multi.wordCount())
                }
            }
        }
    }

    companion object {
        /** Asset folder, relative to the APK root. */
        const val DEFAULT_ASSET_DIR = "lexicon"

        /** Asset base name for [language]: `pt_br` or `en`. */
        fun assetBaseName(language: Language): String = when (language) {
            Language.PT_BR -> "pt_br"
            Language.EN -> "en"
        }
    }
}
