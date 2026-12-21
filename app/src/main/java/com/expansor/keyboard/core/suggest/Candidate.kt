package com.expansor.keyboard.core.suggest

import com.expansor.keyboard.core.lang.Lexicon
import com.expansor.keyboard.core.model.Language

/**
 * A word the lexicon (or the personal dictionary) offers for what the user typed, with the two
 * signals both the strip and the autocorrect policy rank on.
 *
 * * [distance] — edit distance between the accent-folded forms, so `nao`/`não` is 0.
 * * [frequency] — corpus frequency; 0 means "the lexicon does not know it as a word".
 */
internal data class Candidate(
    val text: String,
    val distance: Int,
    val frequency: Int,
    /** True when the candidate is a filled-out abbreviation of the typed word (`hj` -> `hoje`). */
    val abbreviation: Boolean = false
) {
    companion object {
        /**
         * Closest first, then most frequent, then alphabetical (deterministic output: the strip
         * must not shuffle between two identical calls).
         */
        val ORDER: Comparator<Candidate> = Comparator { a, b ->
            var r = a.distance.compareTo(b.distance)
            if (r != 0) return@Comparator r
            r = b.frequency.compareTo(a.frequency)
            if (r != 0) return@Comparator r
            a.text.compareTo(b.text)
        }
    }
}

/**
 * Turns raw [`Lexicon.suggest`] output into comparable [Candidate]s.
 *
 * Shared by [EngineSuggestionProvider] and [PolicyAutocorrectEngine] so the strip and the policy
 * can never disagree about what the lexicon offered or how close it is.
 */
internal object CandidateCollector {

    fun collect(
        lex: Lexicon,
        typed: String,
        folded: String,
        language: Language,
        limit: Int,
        maxDistance: Int = 3
    ): ArrayList<Candidate> {
        val raw = try {
            lex.suggest(folded, language, limit)
        } catch (_: Throwable) {
            return ArrayList(0)
        }
        val out = ArrayList<Candidate>(raw.size)
        for (item in raw) {
            val text = item.trim()
            if (text.length < 2) continue
            // The user's own word is not a candidate; its accented or completed form is.
            if (text.equals(typed, ignoreCase = true)) continue
            val key = WordShape.fold(text)
            val distance = TypoMath.distance(folded, key, maxDistance)
            if (distance == TypoMath.TOO_FAR) continue
            val frequency = try {
                lex.frequency(text, language)
            } catch (_: Throwable) {
                0
            }
            out.add(
                Candidate(
                    text = text,
                    distance = distance,
                    frequency = frequency,
                    abbreviation = WordShape.isSubsequence(folded, key)
                )
            )
        }
        return out
    }
}

