package com.expansor.keyboard.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expansor.keyboard.R
import com.expansor.keyboard.ui.TextSearch
import com.expansor.keyboard.ui.components.AppScaffold
import com.expansor.keyboard.ui.components.EmptyState
import com.expansor.keyboard.ui.components.InfoBanner
import com.expansor.keyboard.ui.viewmodel.DictionaryViewModel
import kotlinx.coroutines.launch

/** Personal dictionary: search, add and remove the words the corrector must respect. */
@Composable
fun DictionaryScreen(
    onBack: () -> Unit,
    viewModel: DictionaryViewModel = viewModel()
) {
    val words by viewModel.words.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var input by rememberSaveable { mutableStateOf("") }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val addedMessage = stringResource(R.string.app_dictionary_added)
    val invalidMessage = stringResource(R.string.app_dictionary_invalid)
    val removedMessage = stringResource(R.string.app_dictionary_removed)

    val visible = remember(words, query) {
        words.filter { TextSearch.matches(it, query) }.sorted()
    }

    fun submit() {
        val text = input.trim()
        if (text.isEmpty()) return
        if (viewModel.add(text)) {
            input = ""
            scope.launch { snackbar.showSnackbar(addedMessage) }
        } else {
            scope.launch { snackbar.showSnackbar(invalidMessage) }
        }
    }

    AppScaffold(
        title = stringResource(R.string.app_dictionary_title),
        onBack = onBack,
        snackbarHostState = snackbar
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
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    text = stringResource(R.string.app_dictionary_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                )
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        label = { Text(stringResource(R.string.app_dictionary_add_hint)) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() })
                    )
                    Spacer(Modifier.size(8.dp))
                    IconButton(
                        onClick = { submit() },
                        enabled = input.isNotBlank()
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_app_add),
                            contentDescription = stringResource(R.string.app_action_add),
                            tint = if (input.isNotBlank()) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.app_dictionary_count, words.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (words.size > 3) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        leadingIcon = {
                            Icon(painterResource(R.drawable.ic_app_search), null)
                        },
                        placeholder = { Text(stringResource(R.string.app_dictionary_search_hint)) }
                    )
                }
            }
            if (visible.isEmpty()) {
                item {
                    EmptyState(
                        title = stringResource(
                            if (words.isEmpty()) {
                                R.string.app_dictionary_empty_title
                            } else {
                                R.string.app_dictionary_empty_search
                            }
                        ),
                        message = stringResource(R.string.app_dictionary_empty_message)
                    )
                }
            } else {
                items(items = visible, key = { it }) { word ->
                    WordRow(
                        word = word,
                        onRemove = {
                            viewModel.remove(word)
                            scope.launch { snackbar.showSnackbar(removedMessage) }
                        }
                    )
                }
            }
            item {
                InfoBanner(
                    text = stringResource(R.string.app_dictionary_privacy),
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun WordRow(word: String, onRemove: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = word,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onRemove) {
                Icon(
                    painter = painterResource(R.drawable.ic_app_delete),
                    contentDescription = stringResource(R.string.app_dictionary_remove, word),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
