package com.expansor.keyboard.core.input

/**
 * What the editor told us about the field we are typing into.
 *
 * Built once per [android.inputmethodservice.InputMethodService.onStartInput] from
 * [android.view.inputmethod.EditorInfo]; the keyboard never inspects the raw inputType again.
 */
data class FieldProfile(
    val packageName: String? = null,
    val inputType: Int = 0,
    val imeOptions: Int = 0,
    /** Password / visible-password / web password: nothing is learned, suggested or expanded. */
    val secure: Boolean = false,
    /** The app asked for no suggestions/composing UI. */
    val noSuggestions: Boolean = false,
    /** IME_FLAG_NO_PERSONALIZED_LEARNING or incognito: no learning, no personal data use. */
    val noPersonalizedLearning: Boolean = false,
    val multiline: Boolean = false,
    /** Numeric-only field: no autocorrect, numeric layout by default. */
    val numeric: Boolean = false,
    val email: Boolean = false,
    val uri: Boolean = false,
    /** Action id of the enter key (IME_ACTION_*), or 0 when there is none. */
    val actionId: Int = 0,
    val noEnterAction: Boolean = false,
    /** The user's "aprender palavras novas" preference for this session. */
    val userWordLearningAllowed: Boolean = true
) {
    /**
     * Fields where text expansions must never run.
     *
     * E-mail is here too: `/bomdia` in the "To:" field is an address fragment, not prose, and the
     * command panel would paste a whole paragraph into an address.
     */
    val expansionsAllowed: Boolean get() = !secure && !numeric && !uri && !email

    /**
     * Fields where word suggestions/autocorrect make no sense.
     *
     * E-mail is included because autocorrection of the local part is destructive: `joao` becomes
     * `joão` and the address silently stops existing.
     */
    val suggestionsAllowed: Boolean
        get() = !secure && !noSuggestions && !numeric && !uri && !email

    /** Whether the keyboard may remember words typed in this field. */
    val learningAllowed: Boolean
        get() = userWordLearningAllowed && !secure && !noPersonalizedLearning && !numeric

    /**
     * Whether the word being typed may be handed to the platform spell checker.
     *
     * That service belongs to another app (on most devices one with network access), so a field
     * that asked for no personalized learning — incognito, private mode, IME_FLAG_NO_-
     * PERSONALIZED_LEARNING — never reaches it.
     */
    val systemSpellCheckerAllowed: Boolean
        get() = suggestionsAllowed && !noPersonalizedLearning

    companion object {
        val DEFAULT = FieldProfile()
    }
}
