package com.expansor.keyboard.core.lang

import com.expansor.keyboard.core.model.Language

/**
 * Lifecycle of the word knowledge base, as seen by the IME.
 *
 * The IME only needs two facts: "can I ask for suggestions yet" ([Ready]) and "is the keyboard
 * degraded because a lexicon is unusable" ([Failed]). Everything else is diagnostic.
 */
sealed interface LexiconStatus {

    /** Nothing has been requested yet. */
    data object Idle : LexiconStatus

    /** At least one requested language is being read from the APK assets. */
    data class Loading(val language: Language) : LexiconStatus

    /** Every requested language is loaded. [wordCount] is the total across languages. */
    data class Ready(val wordCount: Int) : LexiconStatus

    /**
     * A requested language could not be loaded (missing or corrupt asset, out of memory…).
     * The keyboard keeps working: suggestions and autocorrect are simply unavailable for that
     * language, and [com.expansor.keyboard.core.lang.LexiconProvider.lexicon] stays null for it.
     */
    data class Failed(val reason: String) : LexiconStatus
}
