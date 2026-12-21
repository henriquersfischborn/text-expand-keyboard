package com.expansor.keyboard.core.lang

import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.store.PersonalDictionaryRepository
import java.util.Locale

/**
 * One language, fully loaded in memory, backed by a [WordTrie] and an optional [BigramModel].
 *
 * Instances are immutable and thread-safe; [suggest] allocates only its small result buffers, so
 * it can be called from the IME thread on every keystroke.
 */
class DictionaryLexicon internal constructor(
    val language: Language,
    private val trie: WordTrie,
    private val bigrams: BigramModel
) : Lexicon {

    /** Number of words in this language. */
    val size: Int get() = trie.wordCount

    /** Number of bigrams in this language (0 when the assets have no bigram model). */
    val bigramCount: Int get() = bigrams.size

    /** Number of trie nodes, for memory diagnostics. */
    internal val nodeCount: Int get() = trie.nodeCount

    override fun isLoaded(language: Language): Boolean = language == this.language

    override fun contains(word: String, language: Language): Boolean {
        if (language != this.language || word.isEmpty()) return false
        return trie.contains(lookupKey(word))
    }

    override fun frequency(word: String, language: Language): Int {
        if (language != this.language || word.isEmpty()) return 0
        return trie.frequencyAt(trie.indexOf(lookupKey(word)))
    }

    override fun suggest(word: String, language: Language, max: Int): List<String> {
        if (language != this.language || max <= 0) return emptyList()
        val query = lookupKey(word.trim())
        if (query.isEmpty() || query.length > WordTrie.MAX_QUERY_LENGTH) return emptyList()

        val limit = if (max > MAX_RESULTS) MAX_RESULTS else max
        val indices = IntArray(limit)
        val scores = FloatArray(limit)

        // First pass: every single typo, cheap enough to run on each keystroke. Only when it
        // finds nothing do we pay for the wide pass that also accepts two whole edits.
        val tightBudget = KeyboardModel.tightBudgetFor(query.length)
        var found = trie.search(
            query = query,
            maxCost = tightBudget,
            maxResults = limit,
            maxNodes = WordTrie.MAX_SEARCH_NODES,
            resultIndices = indices,
            resultScores = scores
        )
        val wideBudget = KeyboardModel.budgetFor(query.length)
        if (found == 0 && wideBudget > tightBudget) {
            found = trie.search(
                query = query,
                maxCost = wideBudget,
                maxResults = limit,
                maxNodes = WordTrie.MAX_SEARCH_NODES,
                resultIndices = indices,
                resultScores = scores
            )
        }
        if (found == 0) return emptyList()

        val capitalize = word.isNotEmpty() && word[0].isUpperCase()
        val result = ArrayList<String>(found)
        for (i in 0 until found) {
            val candidate = trie.wordAt(indices[i])
            result.add(if (capitalize) capitalizeFirst(candidate) else candidate)
        }
        return result
    }

    override fun predictNext(previousWord: String, language: Language, max: Int): List<String> {
        if (language != this.language || max <= 0 || bigrams.isEmpty()) return emptyList()
        val previous = previousWord.trim()
        if (previous.isEmpty()) return emptyList()
        val index = trie.indexOf(lookupKey(previous))
        if (index < 0) return emptyList()

        val limit = if (max > MAX_RESULTS) MAX_RESULTS else max
        val buffer = IntArray(limit)
        val count = bigrams.followersOf(index, limit, buffer)
        if (count == 0) return emptyList()
        val result = ArrayList<String>(count)
        for (i in 0 until count) result.add(trie.wordAt(buffer[i]))
        return result
    }

    override fun wordCount(): Int = trie.wordCount

    /** The word as stored, for diagnostics and tests. */
    internal fun wordAt(index: Int): String = trie.wordAt(index)

    private fun lookupKey(word: String): String {
        for (i in word.indices) {
            if (word[i].isUpperCase()) return word.lowercase(Locale.ROOT)
        }
        return word
    }

    private fun capitalizeFirst(word: String): String {
        if (word.isEmpty()) return word
        val first = word[0]
        if (!first.isLowerCase()) return word
        return first.uppercaseChar() + word.substring(1)
    }

    companion object {
        /** Hard ceiling on candidates per call, whatever the caller asks for. */
        const val MAX_RESULTS = 16
    }
}

/**
 * The object the IME holds: whichever languages are loaded, plus the user's personal dictionary
 * overlaid on top, behind a single [Lexicon].
 *
 * Personal words are always accepted ([contains] is true, [frequency] returns
 * [PERSONAL_FREQUENCY]) and are never corrected: [suggest] returns an empty list for a word the
 * user taught, so the keyboard can never "fix" a name or a brand into a dictionary word.
 */
class MultiLexicon internal constructor(
    private val personal: PersonalDictionaryRepository?
) : Lexicon {

    @Volatile
    private var dictionaries: Map<Language, DictionaryLexicon> = emptyMap()

    /** Replaces the loaded set; called by [LexiconProvider] once a language finishes loading. */
    internal fun put(dictionary: DictionaryLexicon) {
        dictionaries = dictionaries + (dictionary.language to dictionary)
    }

    internal fun remove(language: Language) {
        dictionaries = dictionaries - language
    }

    /** The loaded lexicon of [language], or null. */
    fun lexiconFor(language: Language): DictionaryLexicon? = dictionaries[language]

    fun loadedLanguages(): Set<Language> = dictionaries.keys

    override fun isLoaded(language: Language): Boolean = dictionaries.containsKey(language)

    override fun contains(word: String, language: Language): Boolean {
        if (word.isEmpty()) return false
        dictionaries[language]?.let { if (it.contains(word, language)) return true }
        return personal?.contains(word) == true
    }

    override fun frequency(word: String, language: Language): Int {
        if (word.isEmpty()) return 0
        val corpus = dictionaries[language]?.frequency(word, language) ?: 0
        if (corpus > 0) return corpus
        return if (personal?.contains(word) == true) PERSONAL_FREQUENCY else 0
    }

    override fun suggest(word: String, language: Language, max: Int): List<String> {
        // A word the user taught is never "wrong": do not propose to change it.
        if (personal?.contains(word) == true) return emptyList()
        return dictionaries[language]?.suggest(word, language, max) ?: emptyList()
    }

    override fun predictNext(previousWord: String, language: Language, max: Int): List<String> {
        return dictionaries[language]?.predictNext(previousWord, language, max) ?: emptyList()
    }

    override fun wordCount(): Int = dictionaries.values.sumOf { it.wordCount() }

    companion object {
        /** Frequency reported for a word that only exists in the personal dictionary. */
        const val PERSONAL_FREQUENCY = 1
    }
}
