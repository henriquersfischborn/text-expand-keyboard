package com.expansor.keyboard.core.lang

import com.expansor.keyboard.core.model.Language

/**
 * Read-only word knowledge base.
 *
 * Implementations must be safe to call from the IME thread and fast: [contains] and
 * [frequency] are expected to run in a few microseconds, [suggest] in well under 5 ms for the
 * first page of candidates.
 *
 * The contract deliberately hides the storage format (compressed asset, trie, personal
 * dictionary overlays) so the keyboard does not need to know whether a given language was
 * loaded from an asset, from the network (never) or from the user's personal dictionary.
 */
interface Lexicon {

    fun isLoaded(language: Language): Boolean

    /** True when [word] is a known word of [language] (case-insensitive). */
    fun contains(word: String, language: Language): Boolean

    /** Corpus frequency of [word] (0 when unknown). Higher is more common. */
    fun frequency(word: String, language: Language): Int

    /**
     * Spell-style candidates for [word], best first. Implementations may use an edit-distance
     * index, a trie walk or both. Must never return [word] itself unless it is a valid
     * (different-case) normalisation.
     */
    fun suggest(word: String, language: Language, max: Int): List<String>

    /**
     * Words that commonly follow [previousWord] (bigram model). Empty when no model is loaded.
     */
    fun predictNext(previousWord: String, language: Language, max: Int): List<String>

    /** Total number of loaded words, for diagnostics. */
    fun wordCount(): Int
}
