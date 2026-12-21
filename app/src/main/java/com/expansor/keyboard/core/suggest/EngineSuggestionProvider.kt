package com.expansor.keyboard.core.suggest

import com.expansor.keyboard.core.lang.Lexicon
import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.core.text.TextRules
import java.util.Locale

/**
 * The chips above the keyboard, computed entirely in memory.
 *
 * Contract (see [SuggestionProvider]):
 * * secure fields, `settings.suggestionsEnabled = false`, protected words, URL/e-mail context and
 *   command tokens produce **nothing**;
 * * with a word under the cursor it returns candidates from the lexicon merged with the personal
 *   dictionary, best first, capped at `request.max`;
 * * when the best candidate is not what the user typed, the typed word itself becomes the first
 *   chip ([SuggestionKind.TYPED_WORD]) so the correction can be refused with one tap;
 * * with no word under the cursor it predicts the next word from the bigram model, or returns
 *   nothing at all (never a random word);
 * * bilingual candidates are appended only when the primary language ran short and the word
 *   passes the [LanguageGate];
 * * never IO, never blocking. Target: well under 5 ms per call on the IME thread.
 *
 * The returned list is immutable and may be shared with [SuggestionCache]; callers must not
 * mutate it.
 */
class EngineSuggestionProvider(
    private val lexicon: () -> Lexicon?,
    /** Snapshot of the personal dictionary, already lowercased (see PersonalDictionaryRepository). */
    private val personalWords: () -> Set<String> = { emptySet() },
    /** Seam for a real language detector; defaults to the lexicon-backed heuristic. */
    languageGate: LanguageGate? = null
) : SuggestionProvider {

    private val cache = SuggestionCache()
    private val explicitGate: LanguageGate? = languageGate
    private var cachedLexicon: Lexicon? = null
    private var heuristicGate: LanguageGate = LanguageGate.NONE

    override fun suggest(request: SuggestionRequest): List<Suggestion> {
        if (request.secureField) return NO_SUGGESTIONS
        val settings = request.settings
        if (!settings.suggestionsEnabled) return NO_SUGGESTIONS
        val max = request.max.coerceIn(0, MAX_CHIPS)
        if (max == 0) return NO_SUGGESTIONS
        val lex = lexicon() ?: return NO_SUGGESTIONS
        val language = request.language
        if (!lex.isLoaded(language)) return NO_SUGGESTIONS
        val word = request.currentWord
        return if (word.isEmpty()) {
            predict(request, lex, max)
        } else {
            currentWord(request, lex, max)
        }
    }

    /** Drops the cache: call after the lexicon finishes loading or a personal word is added. */
    fun invalidate() {
        cache.clear()
    }

    // --------------------------------------------------------------- next word

    private fun predict(request: SuggestionRequest, lex: Lexicon, max: Int): List<Suggestion> {
        if (!request.settings.nextWordPrediction) return NO_SUGGESTIONS
        val previous = WordShape.lastWordEndingBefore(request.before) ?: return NO_SUGGESTIONS
        val previousKey = previous.lowercase(Locale.ROOT)
        val next = try {
            lex.predictNext(previousKey, request.language, max)
        } catch (_: Throwable) {
            return NO_SUGGESTIONS
        }
        if (next.isEmpty()) return NO_SUGGESTIONS
        val capitalize = TextRules.shouldCapitalizeNext(request.before)
        val out = ArrayList<Suggestion>(minOf(next.size, max))
        for (raw in next) {
            if (out.size >= max) break
            val text = raw.trim()
            if (text.isEmpty() || text.equals(previous, ignoreCase = true)) continue
            val rendered = if (capitalize) WordShape.applyTo(text, CasePattern.TITLE) else text
            out.add(Suggestion(rendered, SuggestionKind.NEXT_WORD, confidence = 0.8 - 0.05 * out.size))
        }
        return if (out.isEmpty()) NO_SUGGESTIONS else out
    }

    // --------------------------------------------------------------- current word

    private fun currentWord(request: SuggestionRequest, lex: Lexicon, max: Int): List<Suggestion> {
        val settings = request.settings
        val word = request.currentWord
        val language = request.language

        if (isCommandToken(word, settings)) return NO_SUGGESTIONS
        if (isUntouchable(word)) return NO_SUGGESTIONS
        if (TextRules.insideUrlOrEmail(request.before)) return NO_SUGGESTIONS

        cache.get(word, language, max, settings.bilingualSuggestions)?.let { return it }

        val gate = gateFor(lex)
        val folded = WordShape.fold(word)
        val pattern = WordShape.patternOf(word)
        val personal = personalWords()
        val personalHit = personalExact(personal, word)
        val known = personalHit != null || safeContains(lex, word, language)

        // A word the dictionaries already know needs no fuzzy search: the strip shows the word
        // itself, so the whole trie scan used to be paid for and then thrown away — on every
        // keystroke, on the UI thread.
        val ranked: List<Candidate> = if (known) {
            emptyList()
        } else {
            CandidateCollector.collect(lex, word, folded, language, SUGGEST_LIMIT, MAX_DISTANCE)
                .also { it.sortWith(Candidate.ORDER) }
        }

        val out = ArrayList<Suggestion>(max)
        if (known) {
            // The user typed a real word: it stays in the strip, first, exactly as typed.
            out.add(Suggestion(word, SuggestionKind.CURRENT_WORD, confidence = 1.0))
        } else if (ranked.isNotEmpty() && WordShape.isPlainWord(word)) {
            // Offer the verbatim word so one tap refuses the correction.
            out.add(Suggestion(word, SuggestionKind.TYPED_WORD, confidence = 0.0))
        }
        appendCandidates(out, ranked, pattern, max)

        if (settings.bilingualSuggestions && out.size < max && !known) {
            appendBilingual(out, lex, gate, word, folded, language, pattern, max)
        }

        val result: List<Suggestion> = if (out.isEmpty()) NO_SUGGESTIONS else out
        cache.put(word, language, max, settings.bilingualSuggestions, result)
        return result
    }

    private fun appendCandidates(
        out: MutableList<Suggestion>,
        ranked: List<Candidate>,
        pattern: CasePattern,
        max: Int
    ) {
        for (candidate in ranked) {
            if (out.size >= max) return
            val text = WordShape.applyTo(candidate.text, pattern)
            if (isDuplicate(out, text)) continue
            out.add(Suggestion(text, SuggestionKind.CURRENT_WORD, confidence = 0.95 - 0.08 * out.size))
        }
    }

    /**
     * Second-language candidates, appended after the primary ones.
     *
     * Two conditions, both required: the word has to be plausible for the other language, and the
     * primary language must have run short. A word the primary lexicon already knows never gets
     * a foreign correction (`casa` must not become `cash`).
     */
    private fun appendBilingual(
        out: MutableList<Suggestion>,
        lex: Lexicon,
        gate: LanguageGate,
        word: String,
        folded: String,
        language: Language,
        pattern: CasePattern,
        max: Int
    ) {
        val other = if (language == Language.PT_BR) Language.EN else Language.PT_BR
        if (!safeIsLoaded(lex, other)) return
        if (!gate.isPlausible(word, other)) return
        val candidates = CandidateCollector.collect(lex, word, folded, other, SUGGEST_LIMIT, MAX_DISTANCE)
        candidates.sortWith(Candidate.ORDER)
        for (candidate in candidates) {
            if (out.size >= max) return
            val text = WordShape.applyTo(candidate.text, pattern)
            if (safeContains(lex, text, language)) continue // never "correct" into the other language
            if (isDuplicate(out, text)) continue
            out.add(Suggestion(text, SuggestionKind.CURRENT_WORD, confidence = 0.5 - 0.05 * out.size))
        }
    }

    // --------------------------------------------------------------- helpers

    private fun gateFor(lex: Lexicon): LanguageGate {
        explicitGate?.let { return it }
        if (cachedLexicon !== lex) {
            cachedLexicon = lex
            heuristicGate = LexiconLanguageGate { lex }
        }
        return heuristicGate
    }

    /** Words we publish no chips for at all: digits, URL punctuation, deliberate camel case. */
    private fun isUntouchable(word: String): Boolean {
        var letters = 0
        for (c in word) {
            when {
                c.isDigit() -> return true
                c == '@' || c == '/' || c == '.' || c == ':' || c == '\\' -> return true
                c.isLetter() -> letters++
            }
        }
        if (letters == 0) return true
        return WordShape.patternOf(word) == CasePattern.MIXED
    }

    private fun isCommandToken(word: String, settings: Settings): Boolean {
        val prefix = settings.commandPrefix
        return prefix.isNotEmpty() && word.startsWith(prefix)
    }

    private fun isDuplicate(out: List<Suggestion>, text: String): Boolean {
        for (existing in out) {
            if (existing.text.equals(text, ignoreCase = true)) return true
        }
        return false
    }

    private fun personalExact(personal: Set<String>, word: String): String? {
        if (personal.isEmpty()) return null
        val key = word.lowercase(Locale.ROOT)
        return if (personal.contains(key)) key else null
    }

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
        const val MAX_CHIPS = 6
        const val MAX_DISTANCE = 3
        const val SUGGEST_LIMIT = 12
    }
}

/** Shared empty result: the strip asks for this constantly, so never allocate it twice. */
internal val NO_SUGGESTIONS: List<Suggestion> = emptyList()
