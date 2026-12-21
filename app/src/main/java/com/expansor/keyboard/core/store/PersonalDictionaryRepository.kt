package com.expansor.keyboard.core.store

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

/**
 * Words the user taught the keyboard: names, brands, slang.
 *
 * Personal words are never autocorrected away and are always accepted as valid. Stored as a
 * plain JSON array in private storage — nothing else about the typing session is kept. The
 * repository does not record where or when a word was seen.
 */
class PersonalDictionaryRepository(
    context: Context,
    private val scope: CoroutineScope,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    private val file = File(context.filesDir, FILE_NAME)
    private val _words = MutableStateFlow<Set<String>>(emptySet())
    val words: StateFlow<Set<String>> = _words.asStateFlow()

    private val lock = Any()

    /** Monotonic snapshot counter: only the newest write may reach the disk (see [persist]). */
    @Volatile
    private var writeRevision = 0

    init {
        // Off the main thread: the IME builds this object while it is starting.
        scope.launch {
            val loaded = load()
            synchronized(lock) {
                if (writeRevision == 0) _words.value = loaded
            }
        }
    }

    fun contains(word: String): Boolean =
        _words.value.contains(normalizeWord(word))

    /**
     * Adds [word] when it looks like a word we should remember. Returns false for empty or
     * oversized entries and for inputs that are not words at all.
     */
    fun add(word: String): Boolean {
        val clean = word.trim()
        if (clean.length !in 2..40) return false
        if (clean.any { it.isWhitespace() }) return false
        if (clean.none { it.isLetter() }) return false
        val key = normalizeWord(clean)
        synchronized(lock) {
            if (_words.value.contains(key)) return true
            _words.value = _words.value + key
            persist()
        }
        return true
    }

    fun remove(word: String): Boolean {
        val key = normalizeWord(word)
        synchronized(lock) {
            if (!_words.value.contains(key)) return false
            _words.value = _words.value - key
            persist()
        }
        return true
    }

    fun replaceAll(words: Collection<String>) {
        synchronized(lock) {
            _words.value = words.map { normalizeWord(it) }.filter { it.isNotEmpty() }.toSet()
            persist()
        }
    }

    fun clear() = replaceAll(emptyList())

    private fun persist() {
        val snapshot = _words.value.sorted()
        // The JSON encoding of the whole list happens off the caller's thread (this is called
        // from the IME while the user is typing) and only the newest snapshot may reach disk —
        // the check runs inside the file lock (AtomicFiles).
        val revision = ++writeRevision
        scope.launch {
            val payload = json.encodeToString(ListSerializer(String.serializer()), snapshot)
            val wanted = { revision >= writeRevision }
            if (!AtomicFiles.writeText(file, payload, wanted)) {
                AtomicFiles.writeText(file, payload, wanted)
            }
        }
    }

    private fun load(): Set<String> = try {
        val raw = AtomicFiles.readText(file) ?: return emptySet()
        json.decodeFromString(ListSerializer(String.serializer()), raw).toSet()
    } catch (_: Throwable) {
        emptySet()
    }

    private fun normalizeWord(word: String): String = word.trim().lowercase(Locale.ROOT)

    private companion object {
        const val FILE_NAME = "personal_dictionary.json"
    }
}
