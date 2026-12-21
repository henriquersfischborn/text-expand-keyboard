package com.expansor.keyboard.core.suggest

import com.expansor.keyboard.core.lang.Lexicon
import com.expansor.keyboard.core.model.Language
import java.util.Locale

/**
 * Gate used by bilingual suggestions: would [word] be a plausible word of [language]?
 *
 * This is the seam where a real language detector plugs in. `core/lang/LanguageDetector` (owned
 * by the `lang` package) can be wrapped in one line:
 *
 * ```
 * LanguageGate { word, language -> detector.detect(word, lexicon) == language }
 * ```
 *
 * The default implementation, [LexiconLanguageGate], is deliberately *conservative*: it only
 * merges the other language when there is positive evidence for it, because the failure mode of
 * bilingual keyboards is mixing languages at random.
 */
fun interface LanguageGate {
    fun isPlausible(word: String, language: Language): Boolean

    companion object {
        /** Never merges. Used when no lexicon is available. */
        val NONE: LanguageGate = LanguageGate { _, _ -> false }
    }
}

/**
 * Heuristic [LanguageGate]: a word is plausible for a language when it is a known word of that
 * language, or when it carries that language's spelling markers and none of the other's.
 */
class LexiconLanguageGate(private val lexicon: () -> Lexicon?) : LanguageGate {

    override fun isPlausible(word: String, language: Language): Boolean {
        if (word.isEmpty()) return false
        val lex = lexicon()
        if (lex != null && lex.isLoaded(language) && lex.contains(word, language)) return true
        val folded = WordShape.fold(word)
        if (folded.length < 2) return false
        val other = other(language)
        val evidence = LanguageMarkers.score(word, folded, language)
        if (evidence <= 0) return false
        // Reject when the word looks more like the *primary* language than the candidate one.
        return evidence > LanguageMarkers.score(word, folded, other)
    }

    /** The language bilingual suggestions supplement [language] with. */
    private fun other(language: Language): Language =
        if (language == Language.PT_BR) Language.EN else Language.PT_BR
}

/**
 * Spelling markers of the two supported languages.
 *
 * Diacritics are checked on the raw word (folding would erase `ã`, `ç`, `ê`); letter and bigram
 * markers on the folded form, so `Você` and `voce` score the same.
 */
object LanguageMarkers {

    private val PT_CHARS = "ãõçáâêôàéíóú"
    private val EN_LETTERS = "wky"
    private val PT_BIGRAMS = arrayOf("nh", "lh", "ão", "õe", "ões", "ção")
    private val EN_BIGRAMS = arrayOf("th", "wh", "gh", "ck", "sh", "tion", "ing", "kn", "wr", "ght")

    /** Positive evidence count. 0 means "no opinion". */
    fun score(raw: String, folded: String, language: Language): Int {
        val lowerRaw = raw.lowercase(Locale.ROOT)
        return when (language) {
            Language.PT_BR -> {
                var score = 0
                for (c in lowerRaw) if (PT_CHARS.indexOf(c) >= 0) score += 2
                for (bigram in PT_BIGRAMS) if (folded.contains(bigram) || lowerRaw.contains(bigram)) score += 2
                score
            }
            Language.EN -> {
                var score = 0
                for (c in folded) if (EN_LETTERS.indexOf(c) >= 0) score += 2
                for (bigram in EN_BIGRAMS) if (folded.contains(bigram)) score += 2
                // A doubled consonant that Portuguese does not use ("tt", "ll" inside a word).
                if (folded.length > 2) {
                    for (i in 1 until folded.length - 1) {
                        if (folded[i] == folded[i - 1] && folded[i] in "tbdlps") score += 1
                    }
                }
                score
            }
        }
    }
}
