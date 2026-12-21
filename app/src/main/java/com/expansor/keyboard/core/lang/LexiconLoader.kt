package com.expansor.keyboard.core.lang

import com.expansor.keyboard.core.model.Language
import java.util.Locale

/** The asset is not a lexicon at all (wrong file, truncated download, binary garbage…). */
class LexiconFormatException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

/**
 * Turns the text assets produced by `tools/build-lexicon.ps1` into a [DictionaryLexicon].
 *
 * Format (UTF-8, LF):
 *
 * ```
 * pt_br.txt         que<TAB>15044152
 *                   não<TAB>12169729
 *                   …                                  (frequency DESC)
 * pt_br_bigrams.txt que você<TAB>10568
 *                   eu não<TAB>10435                    (frequency DESC)
 * ```
 *
 * The parser is deliberately tolerant, because it runs against whatever is inside the APK and
 * must never take the keyboard down: blank lines and `#` comments are skipped, unknown or
 * malformed entries are dropped one by one, and the whole load only fails when the file yields
 * *no* usable word at all (which is what a corrupt or missing asset looks like).
 */
object LexiconLoader {

    /** Security ceiling: an asset with more words than this is treated as corrupt. */
    const val MAX_WORDS = 200_000

    /** Security ceiling for the bigram asset. */
    const val MAX_BIGRAMS = 500_000

    /** Frequencies are clamped so a corrupt file cannot overflow the ranking maths. */
    const val MAX_FREQUENCY = 1_000_000_000

    /** Same rule as the build script: letters (diacritics included) joined by inner `'`/`-`. */
    private val WORD_PATTERN = Regex("^[\\p{L}\\p{M}]+(?:['\\-][\\p{L}\\p{M}]+)*$")

    /**
     * Builds the lexicon for [language] from the lines of its two assets.
     *
     * @param wordLines lines of `pt_br.txt` / `en.txt`
     * @param bigramLines lines of `pt_br_bigrams.txt` / `en_bigrams.txt`, or null
     * @throws LexiconFormatException when no word could be read
     */
    fun build(
        language: Language,
        wordLines: Sequence<String>,
        bigramLines: Sequence<String>? = null
    ): DictionaryLexicon {
        val builder = WordTrie.Builder(MAX_WORDS / 8)
        var accepted = 0

        for (line in wordLines) {
            if (accepted >= MAX_WORDS) break
            val entry = splitEntry(line) ?: continue
            val word = normalizeWord(entry.first) ?: continue
            if (builder.containsWord(word)) continue
            builder.add(word, parseFrequency(entry.second))
            accepted++
        }
        if (accepted == 0) {
            throw LexiconFormatException("No usable word in the ${language.tag} lexicon asset")
        }

        val trie = builder.build()
        val bigrams = if (bigramLines == null) {
            BigramModel.empty()
        } else {
            buildBigrams(trie, bigramLines)
        }
        return DictionaryLexicon(language, trie, bigrams)
    }

    /** Builds a lexicon from in-memory word/frequency pairs (tests, fixtures). */
    fun buildFromPairs(
        language: Language,
        words: Sequence<Pair<String, Int>>,
        bigrams: Sequence<Triple<String, String, Int>> = emptySequence()
    ): DictionaryLexicon {
        val wordText = words.map { (word, frequency) -> "$word\t$frequency" }
        val bigramText = bigrams.map { (previous, next, count) -> "$previous $next\t$count" }
        return build(language, wordText, bigramText)
    }

    /**
     * The word of one `word<TAB>frequency` line, normalised and validated, or null when the line
     * must be dropped. Exposed for tests and for diagnostics.
     */
    fun parseWord(line: String): String? = splitEntry(line)?.let { normalizeWord(it.first) }

    /** Trims, lower-cases and validates one raw word. Null when it is not a usable word. */
    fun normalizeWord(raw: String): String? {
        var word = raw.trim()
        if (word.isEmpty() || word.length > WordTrie.MAX_WORD_LENGTH) return null
        if (word.any { it.isUpperCase() }) word = word.lowercase(Locale.ROOT)
        if (word.length > WordTrie.MAX_WORD_LENGTH) return null
        if (!WORD_PATTERN.matches(word)) return null
        return word
    }

    private fun parseFrequency(raw: String): Int {
        val value = raw.trim().toLongOrNull() ?: return 0
        return when {
            value < 0 -> 0
            value > MAX_FREQUENCY -> MAX_FREQUENCY
            else -> value.toInt()
        }
    }

    /** Splits `a<TAB>b`, falling back to the last space when the file lost its tabs. */
    private fun splitEntry(line: String): Pair<String, String>? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed[0] == '#') return null
        val tab = trimmed.lastIndexOf('\t')
        if (tab > 0 && tab < trimmed.length - 1) {
            return trimmed.substring(0, tab) to trimmed.substring(tab + 1)
        }
        val space = trimmed.lastIndexOf(' ')
        if (space > 0 && space < trimmed.length - 1) {
            return trimmed.substring(0, space) to trimmed.substring(space + 1)
        }
        return null
    }

    private fun buildBigrams(trie: WordTrie, lines: Sequence<String>): BigramModel {
        val pairs = ArrayList<BigramModel.Pair>(64)
        for (line in lines) {
            if (pairs.size >= MAX_BIGRAMS) break
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed[0] == '#') continue
            val tab = trimmed.lastIndexOf('\t')
            val split = if (tab > 0) {
                trimmed.substring(0, tab) to trimmed.substring(tab + 1)
            } else {
                val space = trimmed.lastIndexOf(' ')
                if (space <= 0) continue
                trimmed.substring(0, space) to trimmed.substring(space + 1)
            }
            val pair = split.first
            val count = split.second.trim().toIntOrNull() ?: 0
            if (count <= 0) continue
            val space = pair.indexOf(' ')
            if (space <= 0 || space >= pair.length - 1) continue
            val previous = trie.indexOf(pair.substring(0, space).lowercase(Locale.ROOT))
            val next = trie.indexOf(pair.substring(space + 1).lowercase(Locale.ROOT))
            if (previous < 0 || next < 0) continue
            pairs.add(BigramModel.Pair(previous, next, count))
        }
        return BigramModel.build(trie.wordCount, pairs)
    }
}
