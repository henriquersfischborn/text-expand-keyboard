package com.expansor.keyboard.core.lang

import com.expansor.keyboard.core.model.Language
import java.util.Locale

/**
 * Cheap "which language is this?" estimator, used to route suggestions in a bilingual keyboard.
 *
 * Two levels:
 *
 *  * [detectWord] scores a single word from its shape (accents, endings, frequent words) and from
 *    a dictionary hit. It never allocates unless the word needs lower-casing, so it is safe to
 *    call while the user is typing.
 *  * [observe] adds that estimate to a small rolling window and updates [current], which is what
 *    the suggestion strip should use: one ambiguous word ("no", "a", "e") must not flip the
 *    keyboard, three Portuguese words in a row must.
 *
 * The score is always "Portuguese affinity minus English affinity", so it does not depend on
 * which language is the primary one; [primary] is only the tie-breaker and the starting value.
 *
 * The detector is stateful but not thread-safe on purpose: it belongs to one typing session,
 * driven from the IME thread. The lexicons it queries are thread-safe.
 */
class LanguageDetector(
    private val primary: Language = Language.PT_BR,
    private val secondary: Language = Language.EN,
    private val windowSize: Int = 6
) {

    init {
        require(primary != secondary) { "the detector needs two different languages" }
    }

    private val votes = IntArray(windowSize.coerceAtLeast(1))
    private var cursor = 0
    private var samples = 0

    @Volatile
    var current: Language = primary
        private set

    /** Estimate for the last word passed to [observe]. */
    @Volatile
    var lastEstimate: Language = primary
        private set

    /** Forget the window (new field, new sentence, language changed by the user). */
    fun reset() {
        votes.fill(0)
        cursor = 0
        samples = 0
        current = primary
        lastEstimate = primary
    }

    /**
     * Portuguese affinity minus English affinity for one word: positive favours pt-BR, negative
     * favours English, 0 when the word says nothing. Exposed for tests and for debugging.
     */
    fun score(word: String, lexicon: Lexicon?): Int {
        if (word.isEmpty()) return 0
        val key = if (hasUpperCase(word)) word.lowercase(Locale.ROOT) else word
        var score = 0

        // --- 1. characters that exist in one language and not the other ---
        var index = 0
        val length = key.length
        while (index < length) {
            when (key[index]) {
                'ã', 'õ', 'ç', 'á', 'â', 'ê', 'é', 'í', 'ó', 'ô', 'ú', 'à' -> score += 3
                'k', 'w', 'y' -> score -= 1
                else -> Unit
            }
            index++
        }

        // --- 2. endings ---
        score += endingsScore(key)

        // --- 3. dictionary hits (always in the fixed pt-BR / English convention) ---
        if (lexicon != null) {
            val inPortuguese = lexicon.contains(key, Language.PT_BR)
            val inEnglish = lexicon.contains(key, Language.EN)
            when {
                inPortuguese && !inEnglish -> score += 4
                inEnglish && !inPortuguese -> score -= 4
            }
        }
        return score
    }

    /** Estimates the language of [word] without touching the rolling window. */
    fun detectWord(word: String, lexicon: Lexicon?): Language = languageFor(score(word, lexicon))

    /**
     * Feeds one committed word into the rolling estimate and returns it. Returns the current
     * estimate for empty or purely numeric input (nothing is learned from "123").
     */
    fun observe(word: String, lexicon: Lexicon?): Language {
        if (word.isEmpty() || word.none { it.isLetter() }) return current
        val score = score(word, lexicon)
        lastEstimate = languageFor(score)
        votes[cursor] = score
        cursor = (cursor + 1) % votes.size
        if (samples < votes.size) samples++

        var total = 0
        for (i in 0 until samples) total += votes[i]
        if (total != 0) current = languageFor(total)
        return current
    }

    private fun languageFor(score: Int): Language = when {
        score > 0 -> Language.PT_BR
        score < 0 -> Language.EN
        else -> primary
    }

    private fun endingsScore(key: String): Int {
        var score = 0
        // Portuguese: -ção / -ções / -mente, nh/lh digraphs, and the very frequent "-ão".
        if (key.endsWith("ção") || key.endsWith("ções")) score += 4
        else if (key.endsWith("mente")) score += 3
        else if (key.endsWith("nh") || key.endsWith("ão")) score += 2
        // English: -ing / -tion / -ly / -ous.
        if (key.endsWith("ing")) score -= 3
        if (key.endsWith("tion") || key.endsWith("ly") || key.endsWith("ous")) score -= 2
        score += stopWordScore(key)
        return score
    }

    /**
     * The fifty most frequent words of each language. A `when` on the whole string is compiled to
     * a hash switch, so this costs one hash and one comparison — no allocation, no map lookup.
     */
    private fun stopWordScore(key: String): Int = when (key) {
        "o", "a", "os", "as", "de", "que", "não", "uma", "para", "com", "você", "mais",
        "como", "mas", "isso", "ele", "ela", "eu", "se", "por", "muito", "aqui", "já",
        "também", "quando", "porque", "agora", "está", "sou", "obrigado", "oi", "tudo",
        "bem", "então", "vamos", "vocês", "eles", "elas", "foi", "tem", "vou", "nós" -> 5
        "the", "and", "to", "of", "is", "you", "that", "it", "in", "was", "for", "on",
        "are", "with", "be", "this", "have", "from", "or", "one", "had", "by",
        "but", "not", "what", "all", "were", "when", "we", "there", "can", "an", "your",
        "which", "their", "said", "if", "do", "will", "each", "about", "how", "up",
        "out", "them", "then", "she", "he", "i" -> -5
        else -> 0
    }

    private fun hasUpperCase(word: String): Boolean {
        for (i in word.indices) if (word[i].isUpperCase()) return true
        return false
    }
}
