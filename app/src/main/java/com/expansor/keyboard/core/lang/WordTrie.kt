package com.expansor.keyboard.core.lang

import kotlin.math.ln
import kotlin.math.min

/**
 * The word knowledge base: one compact trie over the whole vocabulary plus a character pool.
 *
 * Why a trie and not a hash map + SymSpell delete index (the other design that reaches the same
 * latency)? Because the trie answers *both* questions the keyboard asks with the same structure:
 *
 *  * "is this a word, and how frequent is it" is a walk of `length` nodes — at most ~10 sibling
 *    comparisons per character, no hashing of a `String`, no allocation;
 *  * "which words are within k typos of this prefix" is a depth-first walk that prunes a whole
 *    subtree as soon as the cheapest cell of the edit-distance row exceeds the budget.
 *
 * A SymSpell index of the same vocabulary needs ~320 k string-keyed delete entries for distance
 * 1 and ~1.4 M for distance 2 (tens of megabytes of `HashMap` overhead on a phone); the trie
 * needs one node per character (~14 bytes), i.e. ~5 MB for a 46 k-word language, and it gives
 * *exact* distances for the whole weighted model instead of a candidate superset that has to be
 * verified afterwards. See docs/research/D-LEX-notes.md for the measurements.
 *
 * Layout:
 *  * `pool` + `offsets` + `lengths` hold each word once, in frequency order (index 0 is the most
 *    frequent word of the language);
 *  * `frequencies[i]` is the corpus frequency of word `i`;
 *  * the trie is stored in parallel arrays (`nodeChar`, `firstChild`, `nextSibling`, `nodeWord`):
 *    node 0 is the root, children are a singly linked list, `nodeWord` maps a terminal node back
 *    to its pool index (-1 for inner nodes).
 *
 * Every method is safe to call concurrently: the structure is immutable after [Builder.build].
 */
internal class WordTrie(
    private val pool: CharArray,
    private val offsets: IntArray,
    private val lengths: IntArray,
    val frequencies: IntArray,
    private val nodeChar: CharArray,
    private val firstChild: IntArray,
    private val nextSibling: IntArray,
    private val nodeWord: IntArray
) {

    val wordCount: Int get() = frequencies.size

    /** Number of trie nodes (one per distinct prefix), for memory diagnostics. */
    val nodeCount: Int get() = nodeChar.size

    /** The longest word in the vocabulary. */
    val maxWordLength: Int = lengths.maxOrNull() ?: 0

    fun wordAt(index: Int): String = String(pool, offsets[index], lengths[index])

    fun frequencyAt(index: Int): Int = if (index < 0 || index >= frequencies.size) 0 else frequencies[index]

    /**
     * Pool index of [word] (already lower-case), or -1. Allocation-free: walks the trie directly
     * over the caller's characters.
     */
    fun indexOf(word: CharSequence): Int {
        var node = 0
        var i = 0
        val n = word.length
        while (i < n) {
            val c = word[i]
            var child = firstChild[node]
            while (child != -1 && nodeChar[child] != c) child = nextSibling[child]
            if (child == -1) return -1
            node = child
            i++
        }
        return nodeWord[node]
    }

    fun contains(word: CharSequence): Boolean = indexOf(word) >= 0

    /**
     * Weighted Damerau-Levenshtein walk over the trie.
     *
     * Writes the best [maxResults] pool indices into [resultIndices] and their scores into
     * [resultScores] (lower is better), returning how many were written. The caller supplies the
     * buffers so that a keystroke does not allocate a `List` per candidate.
     *
     * @param query lower-case word being typed, length 1..[MAX_QUERY_LENGTH]
     * @param maxCost cost budget; see [KeyboardModel.budgetFor]
     * @param maxNodes hard cap on visited nodes, so a pathological query cannot stall the IME
     */
    fun search(
        query: CharSequence,
        maxCost: Float,
        maxResults: Int,
        maxNodes: Int,
        resultIndices: IntArray,
        resultScores: FloatArray
    ): Int {
        val n = query.length
        if (n == 0 || maxResults <= 0) return 0

        val depthLimit = min(n + 1 + maxCost.toInt(), maxWordLength + 1)
        val stride = n + 1
        val rows = FloatArray((depthLimit + 2) * stride)

        // Row 0: the empty trie prefix against every query prefix.
        for (j in 0..n) rows[j] = j.toFloat()

        val nodeStack = IntArray(depthLimit + 1)
        val cursorStack = IntArray(depthLimit + 1)
        var found = 0
        var visits = 0

        nodeStack[0] = 0
        cursorStack[0] = firstChild[0]
        var depth = 0

        while (depth >= 0) {
            val cursor = cursorStack[depth]
            if (cursor == -1) {
                depth--
                continue
            }
            cursorStack[depth] = nextSibling[cursor]
            if (++visits > maxNodes) break

            val parentCharacter = nodeChar[nodeStack[depth]]
            val character = nodeChar[cursor]
            val childDepth = depth + 1
            val prevBase = depth * stride
            val currentBase = childDepth * stride
            val prevPrevBase = prevBase - stride

            rows[currentBase] = childDepth.toFloat() // childDepth deletions
            var minimum = rows[currentBase]
            for (j in 1..n) {
                var best = min(rows[prevBase + j] + KeyboardModel.DELETE_COST, rows[currentBase + j - 1] + KeyboardModel.INSERT_COST)
                best = min(best, rows[prevBase + j - 1] + KeyboardModel.substitutionCost(query[j - 1], character))
                // Transposition: the parent character and the current one are the query's next
                // two characters, in the wrong order.
                if (depth >= 1 && j >= 2 && query[j - 1] == parentCharacter && query[j - 2] == character) {
                    best = min(best, rows[prevPrevBase + j - 2] + KeyboardModel.TRANSPOSE_COST)
                }
                rows[currentBase + j] = best
                if (best < minimum) minimum = best
            }

            if (minimum > maxCost) continue // no word under this node can be good enough

            val wordIndex = nodeWord[cursor]
            if (wordIndex >= 0) {
                val cost = rows[currentBase + n]
                if (cost <= maxCost && !sameAsQuery(wordIndex, query)) {
                    found = offer(wordIndex, cost, found, maxResults, resultIndices, resultScores)
                }
            }

            if (childDepth < depthLimit && firstChild[cursor] != -1) {
                depth = childDepth
                nodeStack[depth] = cursor
                cursorStack[depth] = firstChild[cursor]
            }
        }
        return found
    }

    /** True when the pool word at [index] is exactly [query] (case is already normalised). */
    private fun sameAsQuery(index: Int, query: CharSequence): Boolean {
        val length = lengths[index]
        if (length != query.length) return false
        val offset = offsets[index]
        for (i in 0 until length) {
            if (pool[offset + i] != query[i]) return false
        }
        return true
    }

    /**
     * Insertion into the fixed-size top-N ranking (N ≤ 32, so a linear insert is cheaper than
     * any heap and produces a stable order).
     */
    private fun offer(index: Int, cost: Float, found: Int, maxResults: Int, indices: IntArray, scores: FloatArray): Int {
        val score = cost - KeyboardModel.FREQUENCY_WEIGHT * ln(1f + frequencies[index])
        var position = min(found, maxResults)
        if (position == maxResults && score >= scores[maxResults - 1]) return found
        if (position == maxResults) position--
        while (position > 0 && scores[position - 1] > score) {
            indices[position] = indices[position - 1]
            scores[position] = scores[position - 1]
            position--
        }
        indices[position] = index
        scores[position] = score
        return if (found < maxResults) found + 1 else found
    }

    // -----------------------------------------------------------------------------------------
    // Builder
    // -----------------------------------------------------------------------------------------

    /**
     * Builds a [WordTrie] in one pass. Words must be added most-frequent first; the order is the
     * pool index and is relied upon by the bigram model and by the ranking tie-breaks.
     */
    class Builder(private val expectedWords: Int = 4096) {

        private var pool = CharArray(expectedWords * 8)
        private var poolSize = 0
        private var offsets = IntArray(expectedWords)
        private var lengths = IntArray(expectedWords)
        private var frequencies = IntArray(expectedWords)
        private var wordCount = 0

        private var nodeCapacity = expectedWords * 8 + 1
        private var nodeChar = CharArray(nodeCapacity)
        private var firstChild = IntArray(nodeCapacity) { -1 }
        private var nextSibling = IntArray(nodeCapacity) { -1 }
        private var nodeWord = IntArray(nodeCapacity) { -1 }
        private var nodeCount = 1 // node 0 is the root

        /** Adds [word] (lower-case, already validated) and returns its pool index, or -1. */
        fun add(word: String, frequency: Int): Int {
            if (word.isEmpty() || word.length > MAX_WORD_LENGTH) return -1
            if (wordCount == offsets.size) growWords()
            val index = wordCount
            offsets[index] = poolSize
            lengths[index] = word.length
            frequencies[index] = if (frequency < 0) 0 else frequency
            if (poolSize + word.length > pool.size) {
                pool = pool.copyOf(max(pool.size * 2, poolSize + word.length))
            }
            word.toCharArray(pool, poolSize)
            poolSize += word.length
            wordCount++

            var node = 0
            for (i in word.indices) {
                val c = word[i]
                var child = firstChild[node]
                while (child != -1 && nodeChar[child] != c) child = nextSibling[child]
                if (child == -1) {
                    if (nodeCount == nodeCapacity) growNodes()
                    child = nodeCount++
                    nodeChar[child] = c
                    nextSibling[child] = firstChild[node]
                    firstChild[node] = child
                }
                node = child
            }
            nodeWord[node] = index
            return index
        }

        /**
         * True when [word] was already added. Used by the loader to deduplicate an asset without
         * keeping a second copy of every word in a `HashSet`.
         */
        fun containsWord(word: String): Boolean {
            var node = 0
            for (i in word.indices) {
                var child = firstChild[node]
                while (child != -1 && nodeChar[child] != word[i]) child = nextSibling[child]
                if (child == -1) return false
                node = child
            }
            return nodeWord[node] >= 0
        }

        private fun growWords() {            val capacity = offsets.size * 2
            offsets = offsets.copyOf(capacity)
            lengths = lengths.copyOf(capacity)
            frequencies = frequencies.copyOf(capacity)
        }

        private fun growNodes() {
            val capacity = nodeCapacity * 2
            nodeChar = nodeChar.copyOf(capacity)
            firstChild = firstChild.copyOf(capacity)
            nextSibling = nextSibling.copyOf(capacity)
            nodeWord = nodeWord.copyOf(capacity)
            nodeCapacity = capacity
        }

        fun build(): WordTrie {
            return WordTrie(
                pool = pool.copyOf(poolSize),
                offsets = offsets.copyOf(wordCount),
                lengths = lengths.copyOf(wordCount),
                frequencies = frequencies.copyOf(wordCount),
                nodeChar = nodeChar.copyOf(nodeCount),
                firstChild = firstChild.copyOf(nodeCount),
                nextSibling = nextSibling.copyOf(nodeCount),
                nodeWord = nodeWord.copyOf(nodeCount)
            )
        }

        private fun max(a: Int, b: Int) = if (a > b) a else b
    }

    companion object {
        /** Longest word the engine keeps (matches tools/build-lexicon.ps1). */
        const val MAX_WORD_LENGTH = 32

        /** Longest query [search] accepts; the IME should not send longer words. */
        const val MAX_QUERY_LENGTH = 40

        /** Upper bound on visited trie nodes per query, to keep the IME responsive. */
        const val MAX_SEARCH_NODES = 120_000
    }
}
