package com.expansor.keyboard.core.input

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * Turns the raw [EditorInfo] bitmasks into the small [FieldProfile] the keyboard uses.
 *
 * Kept free of Android object instances (only constant ints) so it can be unit-tested on the JVM.
 */
object EditorProfile {

    /**
     * The definitive predicate for "never look at this field's content".
     *
     * Covers text passwords (incl. visible and web variants) and numeric PIN fields.
     */
    fun isSecure(inputType: Int): Boolean {
        val cls = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when (cls) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    fun isNumeric(inputType: Int): Boolean {
        val cls = inputType and InputType.TYPE_MASK_CLASS
        return cls == InputType.TYPE_CLASS_NUMBER ||
            cls == InputType.TYPE_CLASS_PHONE ||
            cls == InputType.TYPE_CLASS_DATETIME
    }

    fun isEmail(inputType: Int): Boolean {
        if (inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
    }

    fun isUri(inputType: Int): Boolean {
        if (inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return variation == InputType.TYPE_TEXT_VARIATION_URI ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
    }

    fun describe(
        packageName: String?,
        inputType: Int,
        imeOptions: Int,
        userWordLearningAllowed: Boolean
    ): FieldProfile {
        val secure = isSecure(inputType)
        val noSuggestionsFlag = (inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        val noPersonalized = (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        val multiline = (inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val actionId = imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        return FieldProfile(
            packageName = packageName,
            inputType = inputType,
            imeOptions = imeOptions,
            secure = secure,
            noSuggestions = noSuggestionsFlag,
            noPersonalizedLearning = noPersonalized,
            multiline = multiline,
            numeric = isNumeric(inputType),
            email = isEmail(inputType),
            uri = isUri(inputType),
            actionId = if (actionId == EditorInfo.IME_ACTION_NONE) 0 else actionId,
            noEnterAction = noEnterAction,
            userWordLearningAllowed = userWordLearningAllowed
        )
    }
}
