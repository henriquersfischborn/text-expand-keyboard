package com.expansor.keyboard.core.lang

/**
 * "What comes after this word" model, stored as two flat arrays.
 *
 * The asset is `word1 word2<TAB>frequency`. At load time each word is resolved to its trie pool
 * index and the pairs are sorted by (previous word, frequency DESC), so the followers of a word
 * are a contiguous slice of [followers]: `starts[i] until starts[i + 1]`. That is 8 bytes per
 * bigram instead of a `HashMap<String, IntArray>` (~150 bytes per entry), and [predictNext] is a
 * trie lookup plus one array copy — no allocation beyond the returned list.
 *
 * A word with no followers has an empty slice; the model can be empty when the assets were built
 * with `-SkipBigrams`.
 */
internal class BigramModel private constructor(
    private val starts: IntArray,
    private val followers: IntArray,
    private val counts: IntArray
) {

    /** Number of indexed bigrams (diagnostics). */
    val size: Int get() = followers.size

    fun isEmpty(): Boolean = followers.isEmpty()

    /** Followers of pool word [wordIndex], best first, at most [max] of them. */
    fun followersOf(wordIndex: Int, max: Int, out: IntArray): Int {
        if (wordIndex < 0 || wordIndex >= starts.size - 1 || max <= 0) return 0
        val from = starts[wordIndex]
        val to = starts[wordIndex + 1]
        val count = minOf(to - from, max, out.size)
        var i = 0
        while (i < count) {
            out[i] = followers[from + i]
            i++
        }
        return count
    }

    /** Raw bigram count for diagnostics and tests. */
    fun countFor(wordIndex: Int, follower: Int): Int {
        if (wordIndex < 0 || wordIndex >= starts.size - 1) return 0
        var i = starts[wordIndex]
        val to = starts[wordIndex + 1]
        while (i < to) {
            if (followers[i] == follower) return counts[i]
            i++
        }
        return 0
    }

    /** One `previous → next` entry, as read from the asset. */
    internal data class Pair(val previous: Int, val next: Int, val count: Int)

    companion object {
        private val EMPTY = BigramModel(IntArray(1), IntArray(0), IntArray(0))

        fun empty(): BigramModel = EMPTY

        /**
         * Builds the model from [pairs] for a vocabulary of [wordCount] words. Entries whose
         * words are unknown (`previous`/`next` < 0) are ignored.
         */
        fun build(wordCount: Int, pairs: List<Pair>): BigramModel {
            if (pairs.isEmpty() || wordCount <= 0) return empty()
            val valid = pairs.filter { it.previous in 0 until wordCount && it.next in 0 until wordCount && it.count > 0 }
            if (valid.isEmpty()) return empty()

            val sorted = valid.sortedWith(
                compareBy<Pair> { it.previous }.thenByDescending { it.count }.thenBy { it.next }
            )
            val starts = IntArray(wordCount + 1)
            val followers = IntArray(sorted.size)
            val counts = IntArray(sorted.size)
            var cursor = 0
            for (i in 0 until wordCount) {
                starts[i] = cursor
                while (cursor < sorted.size && sorted[cursor].previous == i) {
                    followers[cursor] = sorted[cursor].next
                    counts[cursor] = sorted[cursor].count
                    cursor++
                }
            }
            starts[wordCount] = cursor
            return BigramModel(starts, followers, counts)
        }
    }
}
