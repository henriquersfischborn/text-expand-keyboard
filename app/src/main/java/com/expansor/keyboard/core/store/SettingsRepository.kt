package com.expansor.keyboard.core.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.expansor.keyboard.core.model.AccentPalette
import com.expansor.keyboard.core.model.AutocorrectLevel
import com.expansor.keyboard.core.model.CommandActivation
import com.expansor.keyboard.core.model.KeyboardHeight
import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.core.model.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * Persisted user preferences (DataStore Preferences).
 *
 * [current] reads a [StateFlow] that is filled by a background DataStore read started here. The
 * keyboard therefore never blocks its first frame on disk IO: it runs with the defaults for the
 * few milliseconds before the read lands, and the same flow updates every view that listens.
 */
class SettingsRepository(
    private val context: Context,
    scope: CoroutineScope
) {
    /** Defaults until the first DataStore read completes; then the stored values. */
    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    /** Latest known settings. Cheap: reads the cached StateFlow. */
    val current: Settings
        get() = _settings.value

    init {
        scope.launch {
            context.settingsDataStore.data.collectLatest { prefs ->
                _settings.value = prefs.toSettings()
            }
        }
    }

    /** Reads the settings from disk, bypassing the cache (backup restore / first launch). */
    suspend fun reload(): Settings {
        val s = runCatching { context.settingsDataStore.data.first().toSettings() }.getOrDefault(Settings())
        _settings.value = s
        return s
    }

    suspend fun update(transform: (Settings) -> Settings) {
        context.settingsDataStore.edit { prefs ->
            prefs.applySettings(transform(prefs.toSettings()))
        }
    }

    /** Applies a full settings object (used by the settings screen and by import). */
    suspend fun write(settings: Settings) {
        context.settingsDataStore.edit { prefs ->
            prefs.clear()
            prefs.applySettings(settings)
        }
        _settings.value = settings
    }

    suspend fun setOnboardingCompleted() = update { it.copy(onboardingCompleted = true) }

    // ---------------------------------------------------------------- mapping

    private fun Preferences.toSettings(): Settings {
        val d = Settings()
        return Settings(
            themeMode = this[KEY_THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.themeMode,
            accent = this[KEY_ACCENT]?.let { runCatching { AccentPalette.valueOf(it) }.getOrNull() } ?: d.accent,
            keyboardHeight = this[KEY_HEIGHT]?.let { runCatching { KeyboardHeight.valueOf(it) }.getOrNull() } ?: d.keyboardHeight,
            numberRow = this[KEY_NUMBER_ROW] ?: d.numberRow,
            keyBorders = this[KEY_KEY_BORDERS] ?: d.keyBorders,
            keyPreview = this[KEY_KEY_PREVIEW] ?: d.keyPreview,
            showSuggestionStrip = this[KEY_SUGGESTION_STRIP] ?: d.showSuggestionStrip,
            showToolbar = this[KEY_TOOLBAR] ?: d.showToolbar,
            hapticsEnabled = this[KEY_HAPTICS] ?: d.hapticsEnabled,
            hapticStrength = this[KEY_HAPTIC_STRENGTH] ?: d.hapticStrength,
            soundEnabled = this[KEY_SOUND] ?: d.soundEnabled,
            doubleSpacePeriod = this[KEY_DOUBLE_SPACE] ?: d.doubleSpacePeriod,
            spaceCursorMove = this[KEY_SPACE_CURSOR] ?: d.spaceCursorMove,
            autoCapitalize = this[KEY_AUTO_CAPITALIZE] ?: d.autoCapitalize,
            smartPunctuation = this[KEY_SMART_PUNCTUATION] ?: d.smartPunctuation,
            primaryLanguage = this[KEY_LANGUAGE]?.let { runCatching { Language.valueOf(it) }.getOrNull() } ?: d.primaryLanguage,
            bilingualSuggestions = this[KEY_BILINGUAL] ?: d.bilingualSuggestions,
            suggestionsEnabled = this[KEY_SUGGESTIONS] ?: d.suggestionsEnabled,
            nextWordPrediction = this[KEY_NEXT_WORD] ?: d.nextWordPrediction,
            autocorrect = this[KEY_AUTOCORRECT] ?: d.autocorrect,
            autocorrectLevel = this[KEY_AUTOCORRECT_LEVEL]?.let { runCatching { AutocorrectLevel.valueOf(it) }.getOrNull() } ?: d.autocorrectLevel,
            userWordLearning = this[KEY_USER_LEARNING] ?: d.userWordLearning,
            systemSpellChecker = this[KEY_SYSTEM_SPELLCHECK] ?: d.systemSpellChecker,
            commandPrefix = this[KEY_COMMAND_PREFIX] ?: d.commandPrefix,
            commandActivation = this[KEY_COMMAND_ACTIVATION]?.let { runCatching { CommandActivation.valueOf(it) }.getOrNull() } ?: d.commandActivation,
            commandSuggestionsEnabled = this[KEY_COMMAND_SUGGESTIONS] ?: d.commandSuggestionsEnabled,
            showCommandButton = this[KEY_COMMAND_BUTTON] ?: d.showCommandButton,
            emojiEnabled = this[KEY_EMOJI] ?: d.emojiEnabled,
            emojiRecentsLimit = this[KEY_EMOJI_RECENTS] ?: d.emojiRecentsLimit,
            clipboardEnabled = this[KEY_CLIPBOARD] ?: d.clipboardEnabled,
            voiceInputEnabled = this[KEY_VOICE] ?: d.voiceInputEnabled,
            onboardingCompleted = this[KEY_ONBOARDING] ?: d.onboardingCompleted
        )
    }

    private fun MutablePreferences.applySettings(s: Settings) {
        this[KEY_THEME] = s.themeMode.name
        this[KEY_ACCENT] = s.accent.name
        this[KEY_HEIGHT] = s.keyboardHeight.name
        this[KEY_NUMBER_ROW] = s.numberRow
        this[KEY_KEY_BORDERS] = s.keyBorders
        this[KEY_KEY_PREVIEW] = s.keyPreview
        this[KEY_SUGGESTION_STRIP] = s.showSuggestionStrip
        this[KEY_TOOLBAR] = s.showToolbar
        this[KEY_HAPTICS] = s.hapticsEnabled
        this[KEY_HAPTIC_STRENGTH] = s.hapticStrength
        this[KEY_SOUND] = s.soundEnabled
        this[KEY_DOUBLE_SPACE] = s.doubleSpacePeriod
        this[KEY_SPACE_CURSOR] = s.spaceCursorMove
        this[KEY_AUTO_CAPITALIZE] = s.autoCapitalize
        this[KEY_SMART_PUNCTUATION] = s.smartPunctuation
        this[KEY_LANGUAGE] = s.primaryLanguage.name
        this[KEY_BILINGUAL] = s.bilingualSuggestions
        this[KEY_SUGGESTIONS] = s.suggestionsEnabled
        this[KEY_NEXT_WORD] = s.nextWordPrediction
        this[KEY_AUTOCORRECT] = s.autocorrect
        this[KEY_AUTOCORRECT_LEVEL] = s.autocorrectLevel.name
        this[KEY_USER_LEARNING] = s.userWordLearning
        this[KEY_SYSTEM_SPELLCHECK] = s.systemSpellChecker
        this[KEY_COMMAND_PREFIX] = s.commandPrefix
        this[KEY_COMMAND_ACTIVATION] = s.commandActivation.name
        this[KEY_COMMAND_SUGGESTIONS] = s.commandSuggestionsEnabled
        this[KEY_COMMAND_BUTTON] = s.showCommandButton
        this[KEY_EMOJI] = s.emojiEnabled
        this[KEY_EMOJI_RECENTS] = s.emojiRecentsLimit
        this[KEY_CLIPBOARD] = s.clipboardEnabled
        this[KEY_VOICE] = s.voiceInputEnabled
        this[KEY_ONBOARDING] = s.onboardingCompleted
    }

    private companion object {
        val KEY_THEME = stringPreferencesKey("theme_mode")
        val KEY_ACCENT = stringPreferencesKey("accent")
        val KEY_HEIGHT = stringPreferencesKey("keyboard_height")
        val KEY_NUMBER_ROW = booleanPreferencesKey("number_row")
        val KEY_KEY_BORDERS = booleanPreferencesKey("key_borders")
        val KEY_KEY_PREVIEW = booleanPreferencesKey("key_preview")
        val KEY_SUGGESTION_STRIP = booleanPreferencesKey("suggestion_strip")
        val KEY_TOOLBAR = booleanPreferencesKey("toolbar_visible")
        val KEY_HAPTICS = booleanPreferencesKey("haptics")
        val KEY_HAPTIC_STRENGTH = intPreferencesKey("haptic_strength")
        val KEY_SOUND = booleanPreferencesKey("sound")
        val KEY_DOUBLE_SPACE = booleanPreferencesKey("double_space_period")
        val KEY_SPACE_CURSOR = booleanPreferencesKey("space_cursor")
        val KEY_AUTO_CAPITALIZE = booleanPreferencesKey("auto_capitalize")
        val KEY_SMART_PUNCTUATION = booleanPreferencesKey("smart_punctuation")
        val KEY_LANGUAGE = stringPreferencesKey("primary_language")
        val KEY_BILINGUAL = booleanPreferencesKey("bilingual")
        val KEY_SUGGESTIONS = booleanPreferencesKey("suggestions")
        val KEY_NEXT_WORD = booleanPreferencesKey("next_word")
        val KEY_AUTOCORRECT = booleanPreferencesKey("autocorrect")
        val KEY_AUTOCORRECT_LEVEL = stringPreferencesKey("autocorrect_level")
        val KEY_USER_LEARNING = booleanPreferencesKey("user_learning")
        val KEY_SYSTEM_SPELLCHECK = booleanPreferencesKey("system_spellcheck")
        val KEY_COMMAND_PREFIX = stringPreferencesKey("command_prefix")
        val KEY_COMMAND_ACTIVATION = stringPreferencesKey("command_activation")
        val KEY_COMMAND_SUGGESTIONS = booleanPreferencesKey("command_suggestions")
        val KEY_COMMAND_BUTTON = booleanPreferencesKey("command_button")
        val KEY_EMOJI = booleanPreferencesKey("emoji")
        val KEY_EMOJI_RECENTS = intPreferencesKey("emoji_recents")
        val KEY_CLIPBOARD = booleanPreferencesKey("clipboard")
        val KEY_VOICE = booleanPreferencesKey("voice")
        val KEY_ONBOARDING = booleanPreferencesKey("onboarding")
    }
}
