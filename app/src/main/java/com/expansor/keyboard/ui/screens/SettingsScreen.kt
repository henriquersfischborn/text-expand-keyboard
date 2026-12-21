package com.expansor.keyboard.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expansor.keyboard.R
import com.expansor.keyboard.core.model.AccentPalette
import com.expansor.keyboard.core.model.AutocorrectLevel
import com.expansor.keyboard.core.model.CommandActivation
import com.expansor.keyboard.core.model.KeyboardHeight
import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.model.ThemeMode
import com.expansor.keyboard.ui.components.AppScaffold
import com.expansor.keyboard.ui.components.Choice
import com.expansor.keyboard.ui.components.ChoiceChipsRow
import com.expansor.keyboard.ui.components.GroupCard
import com.expansor.keyboard.ui.components.SectionHeader
import com.expansor.keyboard.ui.components.SwitchRow
import com.expansor.keyboard.ui.theme.accentColorOf
import com.expansor.keyboard.ui.viewmodel.SettingsViewModel
import kotlin.math.roundToInt

/** Every keyboard preference, grouped and written straight through to the repository. */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = viewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    AppScaffold(
        title = stringResource(R.string.app_settings_title),
        onBack = onBack
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 32.dp
            )
        ) {
            // ------------------------------------------------------ aparência
            item { SectionHeader(stringResource(R.string.app_settings_section_appearance)) }
            item {
                GroupCard {
                    ChoiceChipsRow(
                        title = stringResource(R.string.app_settings_theme),
                        subtitle = stringResource(R.string.app_settings_theme_desc),
                        options = listOf(
                            Choice(ThemeMode.SYSTEM, stringResource(R.string.app_settings_theme_system)),
                            Choice(ThemeMode.LIGHT, stringResource(R.string.app_settings_theme_light)),
                            Choice(ThemeMode.DARK, stringResource(R.string.app_settings_theme_dark))
                        ),
                        selected = settings.themeMode,
                        onSelect = { value -> viewModel.update { it.copy(themeMode = value) } }
                    )
                    AccentRow(
                        selected = settings.accent,
                        dark = dark,
                        onSelect = { value -> viewModel.update { it.copy(accent = value) } }
                    )
                    HeightRow(
                        selected = settings.keyboardHeight,
                        onSelect = { value -> viewModel.update { it.copy(keyboardHeight = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_number_row),
                        subtitle = stringResource(R.string.app_settings_number_row_desc),
                        checked = settings.numberRow,
                        onCheckedChange = { value -> viewModel.update { it.copy(numberRow = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_key_borders),
                        subtitle = stringResource(R.string.app_settings_key_borders_desc),
                        checked = settings.keyBorders,
                        onCheckedChange = { value -> viewModel.update { it.copy(keyBorders = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_key_preview),
                        subtitle = stringResource(R.string.app_settings_key_preview_desc),
                        checked = settings.keyPreview,
                        onCheckedChange = { value -> viewModel.update { it.copy(keyPreview = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_suggestion_strip),
                        subtitle = stringResource(R.string.app_settings_suggestion_strip_desc),
                        checked = settings.showSuggestionStrip,
                        onCheckedChange = { value -> viewModel.update { it.copy(showSuggestionStrip = value) } },
                        showDivider = false
                    )
                }
            }

            // ------------------------------------------------------ feedback
            item { SectionHeader(stringResource(R.string.app_settings_section_feedback)) }
            item {
                GroupCard {
                    SwitchRow(
                        title = stringResource(R.string.app_settings_haptics),
                        subtitle = stringResource(R.string.app_settings_haptics_desc),
                        checked = settings.hapticsEnabled,
                        onCheckedChange = { value -> viewModel.update { it.copy(hapticsEnabled = value) } }
                    )
                    HapticStrengthRow(
                        strength = settings.hapticStrength,
                        enabled = settings.hapticsEnabled,
                        onChange = { value -> viewModel.update { it.copy(hapticStrength = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_sound),
                        subtitle = stringResource(R.string.app_settings_sound_desc),
                        checked = settings.soundEnabled,
                        onCheckedChange = { value -> viewModel.update { it.copy(soundEnabled = value) } },
                        showDivider = false
                    )
                }
            }

            // ------------------------------------------------------ digitação
            item { SectionHeader(stringResource(R.string.app_settings_section_typing)) }
            item {
                GroupCard {
                    SwitchRow(
                        title = stringResource(R.string.app_settings_double_space),
                        subtitle = stringResource(R.string.app_settings_double_space_desc),
                        checked = settings.doubleSpacePeriod,
                        onCheckedChange = { value -> viewModel.update { it.copy(doubleSpacePeriod = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_space_cursor),
                        subtitle = stringResource(R.string.app_settings_space_cursor_desc),
                        checked = settings.spaceCursorMove,
                        onCheckedChange = { value -> viewModel.update { it.copy(spaceCursorMove = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_auto_capitalize),
                        subtitle = stringResource(R.string.app_settings_auto_capitalize_desc),
                        checked = settings.autoCapitalize,
                        onCheckedChange = { value -> viewModel.update { it.copy(autoCapitalize = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_smart_punctuation),
                        subtitle = stringResource(R.string.app_settings_smart_punctuation_desc),
                        checked = settings.smartPunctuation,
                        onCheckedChange = { value -> viewModel.update { it.copy(smartPunctuation = value) } },
                        showDivider = false
                    )
                }
            }

            // ------------------------------------------------------ idioma
            item { SectionHeader(stringResource(R.string.app_settings_section_language)) }
            item {
                GroupCard {
                    ChoiceChipsRow(
                        title = stringResource(R.string.app_settings_language),
                        subtitle = stringResource(R.string.app_settings_language_desc),
                        options = listOf(
                            Choice(Language.PT_BR, stringResource(R.string.app_language_pt)),
                            Choice(Language.EN, stringResource(R.string.app_language_en))
                        ),
                        selected = settings.primaryLanguage,
                        onSelect = { value -> viewModel.update { it.copy(primaryLanguage = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_bilingual),
                        subtitle = stringResource(R.string.app_settings_bilingual_desc),
                        checked = settings.bilingualSuggestions,
                        onCheckedChange = { value -> viewModel.update { it.copy(bilingualSuggestions = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_suggestions),
                        subtitle = stringResource(R.string.app_settings_suggestions_desc),
                        checked = settings.suggestionsEnabled,
                        onCheckedChange = { value -> viewModel.update { it.copy(suggestionsEnabled = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_next_word),
                        subtitle = stringResource(R.string.app_settings_next_word_desc),
                        checked = settings.nextWordPrediction,
                        onCheckedChange = { value -> viewModel.update { it.copy(nextWordPrediction = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_autocorrect),
                        subtitle = stringResource(R.string.app_settings_autocorrect_desc),
                        checked = settings.autocorrect,
                        onCheckedChange = { value -> viewModel.update { it.copy(autocorrect = value) } }
                    )
                    ChoiceChipsRow(
                        title = stringResource(R.string.app_settings_autocorrect_level),
                        subtitle = stringResource(R.string.app_settings_autocorrect_level_desc),
                        options = listOf(
                            Choice(AutocorrectLevel.OFF, stringResource(R.string.app_autocorrect_off)),
                            Choice(AutocorrectLevel.MODERATE, stringResource(R.string.app_autocorrect_moderate)),
                            Choice(AutocorrectLevel.AGGRESSIVE, stringResource(R.string.app_autocorrect_aggressive))
                        ),
                        selected = settings.autocorrectLevel,
                        onSelect = { value -> viewModel.update { it.copy(autocorrectLevel = value) } },
                        enabled = settings.autocorrect
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_user_learning),
                        subtitle = stringResource(R.string.app_settings_user_learning_desc),
                        checked = settings.userWordLearning,
                        onCheckedChange = { value -> viewModel.update { it.copy(userWordLearning = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_system_spellcheck),
                        subtitle = stringResource(R.string.app_settings_system_spellcheck_desc),
                        checked = settings.systemSpellChecker,
                        onCheckedChange = { value -> viewModel.update { it.copy(systemSpellChecker = value) } },
                        showDivider = false
                    )
                }
            }

            // ------------------------------------------------------ comandos
            item { SectionHeader(stringResource(R.string.app_settings_section_commands)) }
            item {
                GroupCard {
                    PrefixRow(
                        prefix = settings.commandPrefix,
                        onChange = { value -> viewModel.update { it.copy(commandPrefix = value) } }
                    )
                    ChoiceChipsRow(
                        title = stringResource(R.string.app_settings_command_activation),
                        subtitle = stringResource(R.string.app_settings_command_activation_desc),
                        options = listOf(
                            Choice(CommandActivation.CONFIRM, stringResource(R.string.app_activation_confirm)),
                            Choice(CommandActivation.AUTOMATIC, stringResource(R.string.app_activation_automatic))
                        ),
                        selected = settings.commandActivation,
                        onSelect = { value -> viewModel.update { it.copy(commandActivation = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_command_suggestions),
                        subtitle = stringResource(R.string.app_settings_command_suggestions_desc),
                        checked = settings.commandSuggestionsEnabled,
                        onCheckedChange = { value -> viewModel.update { it.copy(commandSuggestionsEnabled = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_command_button),
                        subtitle = stringResource(R.string.app_settings_command_button_desc),
                        checked = settings.showCommandButton,
                        onCheckedChange = { value -> viewModel.update { it.copy(showCommandButton = value) } },
                        showDivider = false
                    )
                }
            }

            // ------------------------------------------------------ painéis
            item { SectionHeader(stringResource(R.string.app_settings_section_panels)) }
            item {
                GroupCard {
                    SwitchRow(
                        title = stringResource(R.string.app_settings_emoji),
                        subtitle = stringResource(R.string.app_settings_emoji_desc),
                        checked = settings.emojiEnabled,
                        onCheckedChange = { value -> viewModel.update { it.copy(emojiEnabled = value) } }
                    )
                    EmojiRecentsRow(
                        limit = settings.emojiRecentsLimit,
                        enabled = settings.emojiEnabled,
                        onChange = { value -> viewModel.update { it.copy(emojiRecentsLimit = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_clipboard),
                        subtitle = stringResource(R.string.app_settings_clipboard_desc),
                        checked = settings.clipboardEnabled,
                        onCheckedChange = { value -> viewModel.update { it.copy(clipboardEnabled = value) } }
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_settings_voice),
                        subtitle = stringResource(R.string.app_settings_voice_desc),
                        checked = settings.voiceInputEnabled,
                        onCheckedChange = { value -> viewModel.update { it.copy(voiceInputEnabled = value) } },
                        showDivider = false
                    )
                }
            }

            item {
                Text(
                    text = stringResource(R.string.app_settings_privacy),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 16.dp)
                )
            }
        }
    }
}

@Composable
private fun AccentRow(selected: AccentPalette, dark: Boolean, onSelect: (AccentPalette) -> Unit) {
    Column {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = stringResource(R.string.app_settings_accent),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.size(2.dp))
            Text(
                text = stringResource(R.string.app_settings_accent_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (palette in AccentPalette.entries) {
                    FilterChip(
                        selected = palette == selected,
                        onClick = { onSelect(palette) },
                        leadingIcon = {
                            Box(
                                Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(accentColorOf(palette, dark))
                            )
                        },
                        label = { Text(accentLabel(palette)) }
                    )
                }
            }
        }
        com.expansor.keyboard.ui.components.RowDivider()
    }
}

@Composable
private fun HeightRow(selected: KeyboardHeight, onSelect: (KeyboardHeight) -> Unit) {
    Column {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = stringResource(R.string.app_settings_height),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.size(2.dp))
            Text(
                text = stringResource(
                    R.string.app_settings_height_desc,
                    heightLabel(selected),
                    selected.dp
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(10.dp))
            // Preview: the bar height is proportional to the real keyboard height.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height((selected.dp / 5).dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = heightLabel(selected),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.size(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (preset in KeyboardHeight.entries) {
                    FilterChip(
                        selected = preset == selected,
                        onClick = { onSelect(preset) },
                        label = { Text(heightLabel(preset)) }
                    )
                }
            }
        }
        com.expansor.keyboard.ui.components.RowDivider()
    }
}

@Composable
private fun HapticStrengthRow(strength: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    Column {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.app_settings_haptic_strength),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = stringResource(R.string.app_settings_haptic_strength_desc, strength),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Slider(
                value = strength.toFloat(),
                onValueChange = { onChange(it.roundToInt().coerceIn(1, 4)) },
                valueRange = 1f..4f,
                steps = 2,
                enabled = enabled
            )
        }
        com.expansor.keyboard.ui.components.RowDivider()
    }
}

@Composable
private fun EmojiRecentsRow(limit: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    val options = remember { listOf(20, 40, 60, 80) }
    Column {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = stringResource(R.string.app_settings_emoji_recents),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.size(2.dp))
            Text(
                text = stringResource(R.string.app_settings_emoji_recents_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in options) {
                    FilterChip(
                        selected = limit == option,
                        onClick = { onChange(option) },
                        enabled = enabled,
                        label = {
                            Text(stringResource(R.string.app_settings_emoji_recents_value, option))
                        }
                    )
                }
            }
        }
        com.expansor.keyboard.ui.components.RowDivider()
    }
}

/** Command prefix: 1 or 2 characters, validated before it is written. */
@Composable
private fun PrefixRow(prefix: String, onChange: (String) -> Unit) {
    var text by remember(prefix) { mutableStateOf(prefix) }
    val valid = text.length in 1..2 && text.none { it.isWhitespace() }
    Column {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { value ->
                    text = value
                    if (value.length in 1..2 && value.none { it.isWhitespace() }) onChange(value)
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                isError = !valid,
                label = { Text(stringResource(R.string.app_settings_command_prefix)) },
                supportingText = {
                    if (valid) {
                        Text(stringResource(R.string.app_settings_command_prefix_desc))
                    } else {
                        Text(
                            text = stringResource(R.string.app_settings_command_prefix_error),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
            )
        }
        com.expansor.keyboard.ui.components.RowDivider()
    }
}

@Composable
private fun heightLabel(height: KeyboardHeight): String = stringResource(
    when (height) {
        KeyboardHeight.COMPACT -> R.string.app_height_compact
        KeyboardHeight.SMALL -> R.string.app_height_small
        KeyboardHeight.MEDIUM -> R.string.app_height_medium
        KeyboardHeight.TALL -> R.string.app_height_tall
        KeyboardHeight.EXTRA -> R.string.app_height_extra
    }
)

@Composable
private fun accentLabel(palette: AccentPalette): String = stringResource(
    when (palette) {
        AccentPalette.MINT -> R.string.app_accent_mint
        AccentPalette.VIOLET -> R.string.app_accent_violet
        AccentPalette.OCEAN -> R.string.app_accent_ocean
        AccentPalette.AMBER -> R.string.app_accent_amber
        AccentPalette.ROSE -> R.string.app_accent_rose
        AccentPalette.GRAPHITE -> R.string.app_accent_graphite
    }
)
