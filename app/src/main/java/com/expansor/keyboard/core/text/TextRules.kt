package com.expansor.keyboard.core.text

/**
 * Character classification and context heuristics shared by the typing engine, the
 * suggestion engine and the command engine.
 *
 * Everything here is pure functions over the text around the cursor: no Android types, so the
 * rules can be unit-tested exhaustively on the JVM.
 */
object TextRules {

    /** True for letters/digits (any script) — the characters that belong to a "word". */
    fun isWordChar(c: Char): Boolean = c.isLetterOrDigit()

    /** Characters that may appear inside a word we are composing (keeps `d'água` together). */
    fun isInnerWordChar(c: Char): Boolean =
        c.isLetterOrDigit() || c == '\'' || c == '\u2019' || c == '-'

    /** The run of word characters that ends at the cursor. Empty when the cursor follows a space. */
    fun wordBefore(before: CharSequence): String {
        var i = before.length
        // Skip the characters that cannot belong to the word being typed.
        while (i > 0 && !isWordChar(before[i - 1])) break
        val end = i
        while (i > 0 && (isWordChar(before[i - 1]) || (before[i - 1] == '\'' && i - 2 >= 0 && isWordChar(before[i - 2])))) i--
        return before.subSequence(i, end).toString()
    }

    /** The word that immediately precedes the word being typed (used for bigram prediction). */
    fun wordBeforeLast(before: CharSequence): String? {
        var i = before.length
        while (i > 0 && isWordChar(before[i - 1])) i--
        // now i points at the first char after the previous word; skip separators
        val firstSkip = i
        while (i > 0 && !isWordChar(before[i - 1])) i--
        if (i == 0 && firstSkip == before.length) return null
        val end = i
        while (i > 0 && isWordChar(before[i - 1])) i--
        if (end == i) return null
        return before.subSequence(i, end).toString()
    }

    /**
     * True when the text before the cursor is inside a URL, an e-mail address or a path.
     * Used to disable autocorrect and command expansion there.
     */
    fun insideUrlOrEmail(before: CharSequence, lookBehind: Int = 40): Boolean {
        val from = (before.length - lookBehind).coerceAtLeast(0)
        val slice = before.subSequence(from, before.length)
        if (slice.contains("://")) return true
        if (slice.contains('@') && !slice.contains(' ')) return true
        // "www." or a dotted token such as "site.com.br" with no space after it
        if (Regex("""\b[\p{L}0-9-]+(\.[\p{L}0-9-]{2,})+$""").containsMatchIn(slice)) return true
        return false
    }

    /**
     * True when [p], typed right after [before], continues address/number syntax instead of
     * ending a sentence — so smart punctuation must not add a space after it.
     *
     * This is what keeps `ana.silva`, `3.14`, `www.site`, `12:30` and `http://` from becoming
     * `ana. silva`, `3. 14`, `www. site`… in a plain text field, where the editor does not tell
     * us the field is an e-mail/URL.
     */
    fun punctuationContinuesSyntax(before: CharSequence, p: Char): Boolean {
        var i = before.length
        while (i > 0 && !before[i - 1].isWhitespace()) i--
        val token = before.subSequence(i, before.length)
        // A token that already contains syntax characters is an address, path, time or decimal.
        if (token.any { it == '@' || it == '/' || it == ':' || it == '.' }) return true
        if (token.any { it.isDigit() }) return true
        if (p == ':' || p == '-' || p == '@' || p == '/') return true
        return false
    }

    /** True when [before] ends a sentence (terminal punctuation, optional closing quotes). */    fun endsSentence(before: CharSequence): Boolean {
        var i = before.length - 1
        while (i >= 0 && (before[i] == '"' || before[i] == '\'' || before[i] == ')' || before[i] == ']')) i--
        if (i < 0) return false
        val c = before[i]
        if (c != '.' && c != '!' && c != '?' && c != '\u2026') return false
        // "3." inside a number is not a sentence end; "1." at the start of a list is.
        if (c == '.' && i > 0 && before[i - 1].isDigit()) {
            val prevPrev = if (i - 2 >= 0) before[i - 2] else ' '
            return prevPrev.isWhitespace()
        }
        return true
    }

    /**
     * Whether to start the next word with a capital letter.
     * True at the beginning of the field, after a sentence end, and after a line break.
     */
    fun shouldCapitalizeNext(before: CharSequence): Boolean {
        if (before.isEmpty()) return true
        var i = before.length - 1
        // Ignore spaces/tabs: "Oi. " -> capitalize, but "Oi." followed by nothing yet.
        var sawSpace = false
        while (i >= 0 && (before[i] == ' ' || before[i] == '\t')) {
            i--
            sawSpace = true
        }
        if (i < 0) return sawSpace // field starts with spaces: keep the sentence rule off
        if (before[i] == '\n') return true
        if (!sawSpace) return false
        return endsSentence(before.subSequence(0, i + 1))
    }

    /** Characters we normalize when comparing user input with the dictionary. */
    fun normalizeWord(word: String): String = word.lowercase()

    /**
     * True when the word should never be autocorrected: all caps, mixed-case brand names,
     * contains digits, is a command token, a URL fragment or an e-mail.
     */
    fun isProtectedWord(word: String): Boolean {
        if (word.isEmpty()) return true
        if (word.any { it.isDigit() }) return true
        if (word.any { it == '@' || it == '/' || it == '.' || it == ':' }) return true
        val letters = word.filter { it.isLetter() }
        if (letters.length > 1) {
            val upper = letters.count { it.isUpperCase() }
            // ALLCAPS ("ONU") or CamelCase ("iPhone", "McDonald") are intentional.
            if (upper == letters.length) return true
            if (word.first().isLowerCase() && word.drop(1).any { it.isUpperCase() }) return true
        }
        return false
    }

    /** Punctuation that must not be preceded by a space (closing marks, comma, period…). */
    fun isClosingPunctuation(c: Char): Boolean =
        c == ',' || c == '.' || c == ';' || c == ':' || c == '!' || c == '?' || c == ')' ||
            c == ']' || c == '}' || c == '%' || c == '\u2026'

    /** Punctuation that must be followed by a space (smart punctuation inserts it). */
    fun needsSpaceAfter(c: Char): Boolean = isClosingPunctuation(c)
}
