package com.expansor.keyboard.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expansor.keyboard.R
import com.expansor.keyboard.core.model.Command
import com.expansor.keyboard.ui.components.AppScaffold
import com.expansor.keyboard.ui.components.ConfirmDialog
import com.expansor.keyboard.ui.components.EmptyState
import com.expansor.keyboard.ui.viewmodel.CommandsViewModel
import kotlinx.coroutines.launch

/**
 * Command list: search, per-row enable/favourite switches and the edit/duplicate/delete menu.
 */
@Composable
fun CommandListScreen(
    onBack: () -> Unit,
    onEdit: (String?) -> Unit,
    viewModel: CommandsViewModel = viewModel()
) {
    val commands by viewModel.commands.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val visible = remember(commands, query) { CommandsViewModel.filtered(commands, query) }

    var pendingDelete by remember { mutableStateOf<Command?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val deletedMessage = stringResource(R.string.app_commands_deleted)
    val duplicatedMessage = stringResource(R.string.app_commands_duplicated)

    AppScaffold(
        title = stringResource(R.string.app_commands_title),
        onBack = onBack,
        snackbarHostState = snackbar,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onEdit(null) },
                icon = { Icon(painterResource(R.drawable.ic_app_commands), null) },
                text = { Text(stringResource(R.string.app_commands_new)) }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 96.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = viewModel::setQuery,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                    leadingIcon = {
                        Icon(painterResource(R.drawable.ic_app_search), contentDescription = null)
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setQuery("") }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_app_close),
                                    contentDescription = stringResource(R.string.app_action_clear)
                                )
                            }
                        }
                    },
                    placeholder = { Text(stringResource(R.string.app_commands_search_hint)) }
                )
            }
            item {
                Text(
                    text = stringResource(
                        R.string.app_commands_count,
                        commands.size,
                        commands.count { it.enabled }
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
                )
            }
            if (visible.isEmpty()) {
                item {
                    if (commands.isEmpty()) {
                        EmptyState(
                            title = stringResource(R.string.app_commands_empty_title),
                            message = stringResource(R.string.app_commands_empty_message),
                            actionLabel = stringResource(R.string.app_commands_empty_create),
                            onAction = { onEdit(null) }
                        )
                    } else {
                        EmptyState(
                            title = stringResource(R.string.app_commands_empty_search),
                            message = stringResource(R.string.app_commands_empty_search_message)
                        )
                    }
                }
            } else {
                items(items = visible, key = { it.id }) { command ->
                    CommandRow(
                        command = command,
                        prefix = settings.commandPrefix,
                        onEdit = { onEdit(command.id) },
                        onToggleEnabled = { viewModel.toggleEnabled(command) },
                        onToggleFavorite = { viewModel.toggleFavorite(command) },
                        onDuplicate = {
                            if (viewModel.duplicate(command)) {
                                scope.launch { snackbar.showSnackbar(duplicatedMessage) }
                            }
                        },
                        onDelete = { pendingDelete = command }
                    )
                }
            }
        }
    }

    val toDelete = pendingDelete
    if (toDelete != null) {
        ConfirmDialog(
            title = stringResource(R.string.app_commands_delete_title),
            message = stringResource(
                R.string.app_commands_delete_message,
                settings.commandPrefix + toDelete.trigger
            ),
            confirmLabel = stringResource(R.string.app_commands_delete_confirm),
            onConfirm = {
                viewModel.delete(toDelete)
                pendingDelete = null
                scope.launch { snackbar.showSnackbar(deletedMessage) }
            },
            onDismiss = { pendingDelete = null }
        )
    }
}

@Composable
private fun CommandRow(
    command: Command,
    prefix: String,
    onEdit: () -> Unit,
    onToggleEnabled: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onEdit)
                .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TriggerBadge(text = prefix + command.trigger, enabled = command.enabled)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = command.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (command.enabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Spacer(Modifier.size(6.dp))
                Text(
                    text = command.body.ifBlank { "—" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Switch(
                    checked = command.enabled,
                    onCheckedChange = { onToggleEnabled() },
                    modifier = Modifier.padding(end = 8.dp)
                )
                Row {
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            painter = painterResource(
                                if (command.favorite) {
                                    R.drawable.ic_app_star
                                } else {
                                    R.drawable.ic_app_star_outline
                                }
                            ),
                            contentDescription = stringResource(
                                if (command.favorite) {
                                    R.string.app_commands_favorite_remove
                                } else {
                                    R.string.app_commands_favorite_add
                                }
                            ),
                            tint = if (command.favorite) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_app_more),
                                contentDescription = stringResource(
                                    R.string.app_commands_more_options,
                                    command.displayName
                                )
                            )
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.app_action_edit)) },
                                leadingIcon = {
                                    Icon(painterResource(R.drawable.ic_app_edit), null)
                                },
                                onClick = {
                                    menuOpen = false
                                    onEdit()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.app_action_duplicate)) },
                                leadingIcon = {
                                    Icon(painterResource(R.drawable.ic_app_duplicate), null)
                                },
                                onClick = {
                                    menuOpen = false
                                    onDuplicate()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.app_action_delete),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_app_delete),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    onDelete()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The `/bomdia` chip shown in front of every command name. */
@Composable
internal fun TriggerBadge(text: String, enabled: Boolean = true) {
    Box(
        modifier = Modifier
            .background(
                color = if (enabled) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                shape = RoundedCornerShape(6.dp)
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
            color = if (enabled) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}
