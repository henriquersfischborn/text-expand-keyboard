package com.expansor.keyboard.core.suggest

import com.expansor.keyboard.core.model.AutocorrectLevel
import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.model.Settings

/** Where a suggestion strip entry came from; drives its styling and click behaviour. */
enum class SuggestionKind {
    /** Completion or correction of the word being typed. */
    CURRENT_WORD,

    /** The verbatim word the user typed (offered so autocorrect can be refused). */
    TYPED_WORD,

    /** Prediction for the next word. */
    NEXT_WORD,

    /** A command trigger, e.g. `/bomdia`. */
    COMMAND,

    /** A one-tap text expansion, e.g. the user's favourite command. */
    FAVORITE_COMMAND
}

/** A single chip of the suggestion strip. */
data class Suggestion(
    val text: String,
    val kind: SuggestionKind,
    val confidence: Double = 0.0
)

/** Input for a suggestion query. */
data class SuggestionRequest(
    /** Text between the start of the field and the cursor (bounded by the caller to ~200 chars). */
    val before: CharSequence,
    /** The word being typed at the cursor (may be empty). */
    val currentWord: String,
    val language: Language,
    val settings: Settings,
    /** True when the field is a password/secure field: no suggestions at all. */
    val secureField: Boolean = false,
    val max: Int = 3
)

/** Result of asking the autocorrect engine about a finished word. */
data class AutocorrectDecision(
    val replacement: String?,
    val confidence: Double = 0.0,
    /** Short explanation used by the "desfazer" chip and by the tests. */
    val reason: String = ""
) {
    val isCorrection: Boolean get() = replacement != null

    companion object {
        val NONE = AutocorrectDecision(null)
    }
}

/**
 * Autocorrect policy, separate from candidate generation.
 *
 * The engine decides whether the keyboard may silently replace a word. Implementations must
 * never touch protected words (see [com.expansor.keyboard.core.text.TextRules.isProtectedWord]),
 * URLs, e-mails or command triggers, and must respect [AutocorrectLevel].
 */
interface AutocorrectEngine {
    fun evaluate(
        word: String,
        contextBefore: CharSequence,
        language: Language,
        level: AutocorrectLevel
    ): AutocorrectDecision
}

/** Produces the chips shown above the keyboard. */
interface SuggestionProvider {
    fun suggest(request: SuggestionRequest): List<Suggestion>
}
