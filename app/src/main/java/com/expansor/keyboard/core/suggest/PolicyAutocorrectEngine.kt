package com.expansor.keyboard.core.suggest

import com.expansor.keyboard.core.lang.Lexicon
import com.expansor.keyboard.core.model.AutocorrectLevel
import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.core.text.TextRules
import java.util.Locale

/**
 * The autocorrect policy: decides whether the keyboard may silently replace a word the user just
 * committed.
 *
 * The order of the guards in [decide] *is* the policy, and it is not negotiable:
 *
 *  1. `OFF` level, one-character words, protected shapes, URL/e-mail context, command tokens;
 *  2. a word in the personal dictionary;
 *  3. **a word the lexicon knows — the single most important rule**: a known word is never
 *     replaced, which is what stops the classic "the keyboard corrected a correct word" failure;
 *  4. diacritics restoration (always allowed, at every level above `OFF`);
 *  5. distance-1 fixes at `MODERATE`, distance-2 and touch typos too at `AGGRESSIVE`;
 *  6. abbreviations (`hj` -> `hoje`), which need a much larger frequency margin.
 *
 * Every guard fails *closed*: when the lexicon is not loaded, or a value looks odd, the word is
 * committed untouched.
 */
class PolicyAutocorrectEngine(
    private val lexicon: () -> Lexicon?,
    /** Personal dictionary snapshot, lowercased. Those words are always accepted as typed. */
    private val personalWords: () -> Set<String> = { emptySet() },
    /**
     * Trigger prefix; a token starting with it is a command, never a word. A provider, not a
     * value: the engine is built once and the user may change the prefix in Settings later.
     */
    private val commandPrefix: () -> String = { "/" },
    /** Minimum corpus frequency of a candidate at `MODERATE`. */
    private val moderateMinFrequency: Int = 100,
    /** Minimum corpus frequency of a candidate at `AGGRESSIVE`. */
    private val aggressiveMinFrequency: Int = 20,
    /** A candidate at distance 2 must be this many times more frequent than its runner-up. */
    private val farMargin: Int = 20,
    /** A touch typo (`qasa` -> `casa` on a QWERTY board) only needs this smaller margin. */
    private val touchMargin: Int = 4
) : AutocorrectEngine {

    override fun evaluate(
        word: String,
        contextBefore: CharSequence,
        language: Language,
        level: AutocorrectLevel
    ): AutocorrectDecision = decide(word, contextBefore, language, level, commandPrefix())

    /**
     * Convenience overload for callers that hold the whole [Settings] object: honours
     * `autocorrect`, `autocorrectLevel` and `commandPrefix` in one call.
     */
    fun evaluate(
        word: String,
        contextBefore: CharSequence,
        language: Language,
        settings: Settings
    ): AutocorrectDecision {
        if (!settings.autocorrect) return AutocorrectDecision.NONE
        return decide(word, contextBefore, language, settings.autocorrectLevel, settings.commandPrefix)
    }

    // ------------------------------------------------------------------ policy

    private fun decide(
        word: String,
        contextBefore: CharSequence,
        language: Language,
        level: AutocorrectLevel,
        prefix: String
    ): AutocorrectDecision {
        if (level == AutocorrectLevel.OFF) return AutocorrectDecision.NONE
        if (word.length < 2) return AutocorrectDecision.NONE
        // ALL CAPS, CamelCase, digits, "."/"/"/"@" inside the token.
        if (TextRules.isProtectedWord(word)) return AutocorrectDecision.NONE
        if (TextRules.insideUrlOrEmail(contextBefore)) return AutocorrectDecision.NONE
        if (prefix.isNotEmpty() && word.startsWith(prefix)) return AutocorrectDecision.NONE
        if (WordShape.patternOf(word) == CasePattern.MIXED) return AutocorrectDecision.NONE

        val personal = personalWords()
        if (personal.isNotEmpty() && personal.contains(word.lowercase(Locale.ROOT))) {
            return AutocorrectDecision.NONE
        }

        val lex = lexicon() ?: return AutocorrectDecision.NONE
        if (!safeIsLoaded(lex, language)) return AutocorrectDecision.NONE

        // THE safeguard: a word the *primary* language knows is a word, full stop.
        if (safeContains(lex, word, language)) return AutocorrectDecision.NONE

        val folded = WordShape.fold(word)
        val pattern = WordShape.patternOf(word)

        // 1. Accents: the cheapest, safest and most common fix ("nao" -> "não").
        //
        // This runs *before* the bilingual guard on purpose. The English corpus carries foreign
        // noise ("nao", "voce", "porque"), and a word that is a plain misspelling in the primary
        // language must not be sheltered by that noise: if the primary language has the accented
        // spelling of the same fold, the accent is the answer. A real English word ("house") has
        // no accented sibling in Portuguese, so it still reaches the bilingual guard below.
        accentCandidate(word, folded, language, lex)?.let { accented ->
            val replacement = WordShape.applyTo(accented, pattern)
            if (replacement != word) {
                return AutocorrectDecision(replacement, REASON_DIACRITICS_CONFIDENCE, REASON_DIACRITICS)
            }
        }

        // Bilingual guard: a word the *other* language knows is left alone.
        val other = if (language == Language.PT_BR) Language.EN else Language.PT_BR
        if (safeIsLoaded(lex, other) && safeContains(lex, word, other)) {
            return AutocorrectDecision.NONE
        }

        // 2. Typos.
        val candidates = CandidateCollector.collect(lex, word, folded, language, CANDIDATE_LIMIT, 2)
        candidates.sortWith(Candidate.ORDER)
        val maxDistance = if (level == AutocorrectLevel.AGGRESSIVE) 2 else 1
        val minFrequency = if (level == AutocorrectLevel.AGGRESSIVE) {
            aggressiveMinFrequency
        } else {
            moderateMinFrequency
        }

        val usable = ArrayList<Candidate>(candidates.size)
        for (candidate in candidates) {
            if (candidate.distance > maxDistance) continue
            if (candidate.frequency < minFrequency) continue
            usable.add(candidate)
        }
        if (usable.isNotEmpty()) {
            val best = usable[0]
            val accepted = if (best.distance <= 1) true else passesFarMargin(best, usable, folded)
            if (accepted) {
                val replacement = WordShape.applyTo(best.text, pattern)
                if (replacement != word) {
                    val touch = TypoMath.isTouchTypo(folded, WordShape.fold(best.text))
                    return when {
                        best.distance <= 1 -> AutocorrectDecision(replacement, TYPO_1_CONFIDENCE, REASON_TYPO_1)
                        touch -> AutocorrectDecision(replacement, TYPO_2_TOUCH_CONFIDENCE, REASON_TYPO_2)
                        else -> AutocorrectDecision(replacement, TYPO_2_CONFIDENCE, REASON_TYPO_2)
                    }
                }
            }
        }

        // 3. Abbreviations ("hj" -> "hoje", "vc" -> "você"): pure frequency evidence.
        abbreviation(word, folded, candidates, pattern, minFrequency)?.let { return it }

        return AutocorrectDecision.NONE
    }

    /**
     * Distance-2 candidates need evidence: a candidate that is `farMargin` times more frequent
     * than the next closest alternative wins, and a QWERTY neighbour mistake (`qasa` -> `casa`)
     * needs only `touchMargin`.
     */
    private fun passesFarMargin(best: Candidate, usable: List<Candidate>, folded: String): Boolean {
        val runnerUp = usable.getOrNull(1)?.frequency ?: 0
        if (runnerUp == 0) return true
        val margin = if (TypoMath.isTouchTypo(folded, WordShape.fold(best.text))) touchMargin else farMargin
        return best.frequency.toLong() >= margin.toLong() * runnerUp.toLong()
    }

    /**
     * `hj` -> `hoje`, `vc` -> `você`, `pq` -> `porque`.
     *
     * Only candidates that literally contain the typed letters in order compete here, so this
     * path cannot be "won" by an unrelated word that merely has a high frequency.
     */
    private fun abbreviation(
        word: String,
        folded: String,
        candidates: List<Candidate>,
        pattern: CasePattern,
        minFrequency: Int
    ): AutocorrectDecision? {
        var best: Candidate? = null
        var second = 0
        for (candidate in candidates) {
            if (!candidate.abbreviation) continue
            if (candidate.distance < 2) continue
            if (candidate.frequency < minFrequency) continue
            val current = best
            when {
                current == null -> best = candidate
                candidate.frequency > current.frequency -> {
                    second = maxOf(second, current.frequency)
                    best = candidate
                }
                else -> second = maxOf(second, candidate.frequency)
            }
        }
        val winner = best ?: return null
        if (winner.frequency.toLong() < farMargin.toLong() * second.toLong()) return null
        val replacement = WordShape.applyTo(winner.text, pattern)
        if (replacement == word) return null
        return AutocorrectDecision(replacement, ABBREVIATION_CONFIDENCE, REASON_FREQUENCY)
    }

    // ------------------------------------------------------------------ accents

    /**
     * The accented spelling of an unaccented word, when the lexicon vouches for it.
     *
     * Two sources, in order: whatever the lexicon itself offers (works for any language) and
     * [AccentTable] (a floor for the most frequent Portuguese mistakes). In both cases the
     * accented form must be a word the lexicon knows — the table can never invent one.
     */
    private fun accentCandidate(word: String, folded: String, language: Language, lex: Lexicon): String? {
        if (WordShape.hasDiacritics(word)) return null
        val offered = try {
            lex.suggest(folded, language, ACCENT_LOOKUP)
        } catch (_: Throwable) {
            emptyList()
        }
        for (candidate in offered) {
            val candidateKey = WordShape.fold(candidate)
            if (candidateKey != folded || candidate == folded) continue
            if (safeContains(lex, candidate, language)) return candidate
        }
        if (language != Language.PT_BR) return null
        val restored = AccentTable.restored(folded) ?: return null
        return if (safeContains(lex, restored, language)) restored else null
    }

    // ------------------------------------------------------------------ helpers

    private fun safeContains(lex: Lexicon, word: String, language: Language): Boolean = try {
        lex.contains(word, language)
    } catch (_: Throwable) {
        false
    }

    private fun safeIsLoaded(lex: Lexicon, language: Language): Boolean = try {
        lex.isLoaded(language)
    } catch (_: Throwable) {
        false
    }

    private companion object {
        const val CANDIDATE_LIMIT = 10
        const val ACCENT_LOOKUP = 12

        const val REASON_DIACRITICS = "diacritics"
        const val REASON_TYPO_1 = "typo-1"
        const val REASON_TYPO_2 = "typo-2"
        const val REASON_FREQUENCY = "frequency"

        const val REASON_DIACRITICS_CONFIDENCE = 0.97
        const val TYPO_1_CONFIDENCE = 0.90
        const val TYPO_2_CONFIDENCE = 0.82
        const val TYPO_2_TOUCH_CONFIDENCE = 0.86
        const val ABBREVIATION_CONFIDENCE = 0.78
    }
}
