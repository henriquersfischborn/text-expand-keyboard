package com.expansor.keyboard.core.suggest

import com.expansor.keyboard.core.model.Language

/**
 * Last-query cache for the suggestion strip.
 *
 * Typing produces a different query per keystroke, but the keyboard asks more than once for the
 * same (word, language, max) — after a shift change, after the strip is re-laid out, on a
 * re-render — and deletion walks back over words it has already computed. The last slot is a
 * plain field comparison (no key allocation at all); the small map behind it catches the
 * backspace case.
 *
 * Not thread-safe: only the IME thread queries it.
 */
internal class SuggestionCache(private val capacity: Int = 8) {

    private data class Key(val word: String, val language: Language, val max: Int, val bilingual: Boolean)

    private var lastKey: Key? = null
    private var lastResult: List<Suggestion> = emptyList()

    private val map = object : LinkedHashMap<Key, List<Suggestion>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, List<Suggestion>>): Boolean =
            size > capacity
    }

    fun get(word: String, language: Language, max: Int, bilingual: Boolean): List<Suggestion>? {
        val last = lastKey
        if (last != null && last.word == word && last.language == language &&
            last.max == max && last.bilingual == bilingual
        ) {
            return lastResult
        }
        val key = Key(word, language, max, bilingual)
        val hit = map[key] ?: return null
        lastKey = key
        lastResult = hit
        return hit
    }

    fun put(word: String, language: Language, max: Int, bilingual: Boolean, result: List<Suggestion>) {
        val key = Key(word, language, max, bilingual)
        lastKey = key
        lastResult = result
        map[key] = result
    }

    /** Drops everything; call it when the lexicon finishes loading or the personal words change. */
    fun clear() {
        lastKey = null
        lastResult = emptyList()
        map.clear()
    }
}
