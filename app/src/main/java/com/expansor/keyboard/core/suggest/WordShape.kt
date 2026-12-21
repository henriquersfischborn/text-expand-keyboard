package com.expansor.keyboard.core.suggest

import com.expansor.keyboard.core.text.TextRules
import java.text.Normalizer
import java.util.Locale

/** How the user capitalised the word being typed. */
enum class CasePattern {
    /** `casa` */
    LOWER,

    /** `Casa` */
    TITLE,

    /** `CASA` — never autocorrected, but completions mirror it. */
    UPPER,

    /** `iPhone`, `McDonald` — deliberate spellings, never touched. */
    MIXED
}

/**
 * Case, accent and shape helpers shared by [EngineSuggestionProvider] and
 * [PolicyAutocorrectEngine].
 *
 * Everything here is a pure function over a short string and allocation-light: it runs inside the
 * typing hot path (every keystroke builds a suggestion request).
 */
object WordShape {

    /** Lowercase, accent-free form used for all distance comparisons. */
    fun fold(text: String): String = stripDiacritics(text.lowercase(Locale.ROOT))

    /**
     * Removes diacritics (`ção` -> `cao`). ASCII strings are returned as-is, so the common case
     * allocates nothing.
     */
    fun stripDiacritics(text: String): String {
        var ascii = true
        for (c in text) {
            if (c.code >= 0x80) {
                ascii = false
                break
            }
        }
        if (ascii) return text
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        val out = StringBuilder(decomposed.length)
        var i = 0
        while (i < decomposed.length) {
            val c = decomposed[i]
            // Drop the combining marks, keep everything else.
            if (c.code !in 0x0300..0x036F) out.append(c)
            i++
        }
        return out.toString()
    }

    /** True when the text carries at least one diacritic (`ação` -> true, `voce` -> false). */
    fun hasDiacritics(text: String): Boolean = stripDiacritics(text) != text

    /** Capitalisation pattern of a word, ignoring digits and punctuation. */
    fun patternOf(word: String): CasePattern {
        var sawLetter = false
        var firstUpper = false
        var sawUpper = false
        var sawLower = false
        for (c in word) {
            if (!c.isLetter()) continue
            if (!sawLetter) {
                firstUpper = c.isUpperCase()
                sawLetter = true
            }
            if (c.isUpperCase()) sawUpper = true else if (c.isLowerCase()) sawLower = true
        }
        if (!sawLetter || !sawUpper) return CasePattern.LOWER
        if (!sawLower) return CasePattern.UPPER
        return if (firstUpper) CasePattern.TITLE else CasePattern.MIXED
    }

    /** Re-applies the user's capitalisation to a dictionary candidate. */
    fun applyTo(candidate: String, pattern: CasePattern): String = when (pattern) {
        CasePattern.UPPER -> candidate.uppercase(Locale.ROOT)
        CasePattern.TITLE -> if (candidate.isEmpty()) {
            candidate
        } else {
            candidate[0].uppercaseChar().toString() + candidate.substring(1)
        }
        CasePattern.LOWER, CasePattern.MIXED -> candidate
    }

    /** Number of letters (diacritics included) in [text]. */
    fun letterCount(text: String): Int {
        var n = 0
        for (c in text) if (c.isLetter()) n++
        return n
    }

    /**
     * True when the string could be a word the user is actually typing: at least [minLetters]
     * letters and only letters plus the inner separators `'` and `-`.
     */
    fun isPlainWord(word: String, minLetters: Int = 2): Boolean {
        var letters = 0
        for (c in word) {
            when {
                c.isLetter() -> letters++
                c == '\'' || c == '\u2019' || c == '-' -> Unit
                else -> return false
            }
        }
        return letters >= minLetters
    }

    /** True when [abbrev] can be obtained by deleting characters from [word] (`hj` in `hoje`). */
    fun isSubsequence(abbrev: String, word: String): Boolean {
        if (abbrev.isEmpty() || abbrev.length >= word.length) return false
        var i = 0
        for (c in word) {
            if (i < abbrev.length && abbrev[i] == c) i++
            if (i == abbrev.length) return true
        }
        return false
    }

    /**
     * The word that ends immediately before [before], skipping trailing separators.
     *
     * `"Olá mundo "` -> `"mundo"`. This complements [TextRules.wordBeforeLast], which returns
     * null once the cursor sits after the space that closed the previous word.
     */
    fun lastWordEndingBefore(before: CharSequence): String? {
        var end = before.length
        while (end > 0 && !TextRules.isInnerWordChar(before[end - 1])) end--
        if (end == 0) return null
        var start = end
        while (start > 0 && TextRules.isInnerWordChar(before[start - 1])) start--
        if (start == end) return null
        return before.subSequence(start, end).toString()
    }
}
