package com.expansor.keyboard.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expansor.keyboard.ExpansorApp
import com.expansor.keyboard.R
import com.expansor.keyboard.core.expansion.TriggerValidator
import com.expansor.keyboard.core.expansion.VariableParser
import com.expansor.keyboard.ui.components.AppScaffold
import com.expansor.keyboard.ui.components.GroupCard
import com.expansor.keyboard.ui.components.SwitchRow
import com.expansor.keyboard.ui.viewmodel.CommandEditViewModel
import com.expansor.keyboard.ui.viewmodel.SaveOutcome

/** Variables offered in the chip bar, in the order they are most useful. */
private val VARIABLE_TOKENS = listOf("nome", "data", "hora", "ano", "dia_semana")

/**
 * Command editor: name, trigger, body with a variable chip bar, a live preview rendered by the
 * same [VariableParser] the keyboard uses, and a "try it" dialog.
 */
@Composable
fun CommandEditScreen(
    commandId: String?,
    session: Long,
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val app = LocalContext.current.applicationContext as ExpansorApp
    val viewModel: CommandEditViewModel = viewModel(key = "edit:$session") {
        CommandEditViewModel(app, commandId)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()

    // The body field owns its selection (the ViewModel owns only the text), so inserting a
    // variable can put the caret right after the inserted token.
    var bodyValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(state.body))
    }
    LaunchedEffect(state.body) {
        if (state.body != bodyValue.text) bodyValue = bodyValue.copy(text = state.body)
    }

    var showTest by remember { mutableStateOf(false) }
    var showBodyHint by remember { mutableStateOf(false) }

    val languageTag = viewModel.languageTag
    val preview = remember(state.body, languageTag) {
        renderPreview(state.body, languageTag)
    }

    fun insertToken(token: String) {
        val text = bodyValue.text
        val start = bodyValue.selection.start.coerceIn(0, text.length)
        val end = bodyValue.selection.end.coerceIn(start, text.length)
        val inserted = "{{$token}}"
        val next = text.substring(0, start) + inserted + text.substring(end)
        viewModel.onBodyChange(next)
        bodyValue = TextFieldValue(next, selection = TextRange(start + inserted.length))
    }

    AppScaffold(
        title = stringResource(
            if (state.isNew) R.string.app_edit_title_new else R.string.app_edit_title_edit
        ),
        onBack = onBack
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = viewModel::onNameChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = state.nameError,
                    label = { Text(stringResource(R.string.app_edit_name)) },
                    placeholder = { Text(stringResource(R.string.app_edit_name_hint)) },
                    supportingText = {
                        if (state.nameError) {
                            Text(
                                text = stringResource(R.string.app_edit_error_name),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Next
                    )
                )
            }
            item {
                OutlinedTextField(
                    value = state.trigger,
                    onValueChange = viewModel::onTriggerChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = state.triggerError != null,
                    label = { Text(stringResource(R.string.app_edit_trigger)) },
                    placeholder = { Text(stringResource(R.string.app_edit_trigger_hint)) },
                    prefix = {
                        Text(
                            text = viewModel.prefix,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    },
                    supportingText = {
                        val error = triggerErrorText(state.triggerError)
                        Text(
                            text = error ?: stringResource(
                                R.string.app_edit_trigger_help,
                                viewModel.prefix + TriggerValidator.normalize(state.trigger, viewModel.prefix)
                            ),
                            color = if (error != null) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                )
            }
            item {
                Column {
                    OutlinedTextField(
                        value = bodyValue,
                        onValueChange = {
                            bodyValue = it
                            viewModel.onBodyChange(it.text)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 168.dp),
                        isError = state.bodyError || (showBodyHint && state.body.isBlank()),
                        label = { Text(stringResource(R.string.app_edit_body)) },
                        placeholder = { Text(stringResource(R.string.app_edit_body_hint)) },
                        supportingText = {
                            if (state.bodyError || (showBodyHint && state.body.isBlank())) {
                                Text(
                                    text = stringResource(R.string.app_edit_error_body),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences
                        )
                    )
                }
            }
            item {
                Column {
                    Text(
                        text = stringResource(R.string.app_edit_variables),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (token in VARIABLE_TOKENS) {
                            FilterChip(
                                selected = false,
                                onClick = { insertToken(token) },
                                label = { Text("{{$token}}") }
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.app_edit_variables_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_app_keyboard),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.app_edit_preview),
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = preview.ifBlank {
                                stringResource(R.string.app_edit_preview_empty)
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Spacer(Modifier.size(10.dp))
                        Text(
                            text = stringResource(R.string.app_edit_preview_caption),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                        )
                    }
                }
            }
            item {
                GroupCard {
                    SwitchRow(
                        title = stringResource(R.string.app_edit_enabled),
                        subtitle = stringResource(R.string.app_edit_enabled_desc),
                        checked = state.enabled,
                        onCheckedChange = viewModel::onEnabledChange
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_edit_favorite),
                        subtitle = stringResource(R.string.app_edit_favorite_desc),
                        checked = state.favorite,
                        onCheckedChange = viewModel::onFavoriteChange
                    )
                    SwitchRow(
                        title = stringResource(R.string.app_edit_confirm),
                        subtitle = stringResource(R.string.app_edit_confirm_desc),
                        checked = state.confirmBeforeExpand,
                        onCheckedChange = viewModel::onConfirmChange,
                        showDivider = false
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            showBodyHint = state.body.isBlank()
                            if (state.body.isNotBlank()) showTest = true
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_app_play),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.app_edit_test))
                    }
                    Button(
                        onClick = {
                            showBodyHint = true
                            if (viewModel.save() == SaveOutcome.SAVED) onSaved()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.app_edit_save))
                    }
                }
            }
        }
    }

    if (showTest) {
        AlertDialog(
            onDismissRequest = { showTest = false },
            title = { Text(stringResource(R.string.app_edit_test_title)) },
            text = {
                Column {
                    Text(
                        text = preview.ifBlank {
                            stringResource(R.string.app_edit_preview_empty)
                        },
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Spacer(Modifier.size(12.dp))
                    Text(
                        text = stringResource(R.string.app_edit_test_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showTest = false }) {
                    Text(stringResource(R.string.app_action_close))
                }
            }
        )
    }
}

/**
 * Renders [body] the way the keyboard will, using the parser's own built-ins and, for the
 * variables the user must fill, an obvious placeholder so the preview never shows a hole.
 */
internal fun renderPreview(body: String, languageTag: String): String {
    if (body.isBlank()) return ""
    val values = VariableParser.extractInputs(body)
        .associate { spec -> spec.key to (spec.defaultValue ?: "<${spec.displayName}>") }
    return VariableParser.render(body, values, languageTag)
}

@Composable
private fun triggerErrorText(reason: TriggerValidator.Reason?): String? = when (reason) {
    null -> null
    TriggerValidator.Reason.EMPTY -> stringResource(R.string.app_edit_trigger_error_empty)
    TriggerValidator.Reason.HAS_SPACES -> stringResource(R.string.app_edit_trigger_error_spaces)
    TriggerValidator.Reason.BAD_CHARACTERS -> stringResource(R.string.app_edit_trigger_error_chars)
    TriggerValidator.Reason.TOO_LONG ->
        stringResource(R.string.app_edit_trigger_error_long, TriggerValidator.MAX_LENGTH)
    TriggerValidator.Reason.DUPLICATE -> stringResource(R.string.app_edit_trigger_error_duplicate)
    TriggerValidator.Reason.PREFIX_ONLY -> stringResource(R.string.app_edit_trigger_error_prefix)
}
