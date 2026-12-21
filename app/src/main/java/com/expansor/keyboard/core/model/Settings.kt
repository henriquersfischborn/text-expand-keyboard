package com.expansor.keyboard.core.model

import kotlinx.serialization.Serializable

/** Interface language of the keyboard. */
enum class Language(val tag: String, val displayName: String) {
    PT_BR("pt_BR", "Português"),
    EN("en_US", "English");

    companion object {
        fun fromTag(tag: String?): Language =
            if (tag != null && tag.replace('-', '_').lowercase().startsWith("en")) EN else PT_BR
    }
}

/** Light/dark/system appearance of the keyboard surface. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Keyboard height presets. Values are the total height in dp including the toolbar and the suggestion strip. */
enum class KeyboardHeight(val dp: Int, val label: String) {
    COMPACT(288, "Compacto"),
    SMALL(310, "Pequeno"),
    MEDIUM(332, "Médio"),
    TALL(356, "Alto"),
    EXTRA(384, "Extra alto")
}

/** Original accent palette; each entry defines the accent pairs used by the keyboard and the app. */
enum class AccentPalette(val label: String) {
    MINT("Menta"),
    VIOLET("Violeta"),
    OCEAN("Oceano"),
    AMBER("Âmbar"),
    ROSE("Rosa"),
    GRAPHITE("Grafite")
}

/** How bold the autocorrect engine may be. */
enum class AutocorrectLevel(val label: String) {
    /** Never replaces automatically; only offers suggestions. */
    OFF("Desligada"),

    /** Replaces only when the typed word is unknown and the candidate is clearly better. */
    MODERATE("Moderada"),

    /** Also fixes likely touch typos and frequent accents mistakes. */
    AGGRESSIVE("Agressiva")
}

/** What happens when a complete command is typed. */
enum class CommandActivation(val label: String) {
    /** Show a confirmation chip; expand only after the user taps it. Default. */
    CONFIRM("Confirmar"),

    /** Expand as soon as the trigger is complete (followed by space/punctuation/enter). */
    AUTOMATIC("Automática")
}

/**
 * Every user-visible preference of the keyboard.
 *
 * One immutable object, persisted key-by-key in DataStore, exposed as a StateFlow. The IME
 * reads [com.expansor.keyboard.core.store.SettingsRepository.current] on every input start,
 * so a settings change is picked up the next time the keyboard is shown.
 */
@Serializable
data class Settings(
    // ---- appearance ----
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accent: AccentPalette = AccentPalette.VIOLET,
    val keyboardHeight: KeyboardHeight = KeyboardHeight.COMPACT,
    val numberRow: Boolean = true,
    val keyBorders: Boolean = false,
    val keyPreview: Boolean = true,
    val showSuggestionStrip: Boolean = true,
    val showToolbar: Boolean = true,

    // ---- feedback ----
    val hapticsEnabled: Boolean = true,
    val hapticStrength: Int = 2, // 1..4, mapped to HapticFeedbackConstants / VibrationEffect amplitude
    val soundEnabled: Boolean = false,

    // ---- gesture ----
    val doubleSpacePeriod: Boolean = true,
    val spaceCursorMove: Boolean = true,
    val autoCapitalize: Boolean = true,
    val smartPunctuation: Boolean = true,

    // ---- language / suggestions ----
    val primaryLanguage: Language = Language.PT_BR,
    val bilingualSuggestions: Boolean = true,
    val suggestionsEnabled: Boolean = true,
    val nextWordPrediction: Boolean = true,
    val autocorrect: Boolean = true,
    val autocorrectLevel: AutocorrectLevel = AutocorrectLevel.MODERATE,
    val userWordLearning: Boolean = true,
    val systemSpellChecker: Boolean = true,

    // ---- commands ----
    val commandPrefix: String = "/",
    val commandActivation: CommandActivation = CommandActivation.CONFIRM,
    val commandSuggestionsEnabled: Boolean = true,
    val showCommandButton: Boolean = true,

    // ---- panels ----
    val emojiEnabled: Boolean = true,
    val emojiRecentsLimit: Int = 40,
    val clipboardEnabled: Boolean = true,

    // ---- optional features that need an explicit opt-in ----
    /**
     * Shows the microphone on the toolbar. Voice typing is delegated to a voice input method
     * already installed on the device; when there is none, the button is hidden regardless.
     */
    val voiceInputEnabled: Boolean = true,

    // ---- lifecycle ----
    val onboardingCompleted: Boolean = false
) {
    /** True when the user asked the keyboard to never touch the network (always true: no INTERNET permission). */
    val offlineOnly: Boolean get() = true
}
