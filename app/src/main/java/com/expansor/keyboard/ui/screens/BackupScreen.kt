package com.expansor.keyboard.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expansor.keyboard.R
import com.expansor.keyboard.core.backup.BackupError
import com.expansor.keyboard.core.backup.BackupResult
import com.expansor.keyboard.core.backup.ImportMode
import com.expansor.keyboard.ui.components.AppScaffold
import com.expansor.keyboard.ui.components.ConfirmDialog
import com.expansor.keyboard.ui.components.GroupCard
import com.expansor.keyboard.ui.components.InfoBanner
import com.expansor.keyboard.ui.components.RowDivider
import com.expansor.keyboard.ui.components.SectionHeader
import com.expansor.keyboard.ui.viewmodel.BackupViewModel
import kotlinx.coroutines.launch

/** Export/import through the Storage Access Framework, with a mode choice for imports. */
@Composable
fun BackupScreen(
    onBack: () -> Unit,
    viewModel: BackupViewModel = viewModel()
) {
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val result by viewModel.result.collectAsStateWithLifecycle()
    var mode by rememberSaveable { mutableStateOf(ImportMode.MERGE) }
    var pendingReplaceUri by remember { mutableStateOf<Uri?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportTo(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            if (mode == ImportMode.REPLACE) {
                pendingReplaceUri = uri
            } else {
                viewModel.importFrom(uri, mode)
            }
        }
    }

    // Every finished operation is reported once: success goes to the snackbar, a bad file to a
    // dialog that explains exactly why it was refused.
    LaunchedEffect(result) {
        when (val outcome = result) {
            null -> Unit
            is BackupResult.Exported -> {
                scope.launch {
                    snackbar.showSnackbar(
                        context.getString(
                            R.string.app_backup_exported,
                            outcome.commands,
                            outcome.words
                        )
                    )
                }
                viewModel.clearResult()
            }
            is BackupResult.Success -> {
                scope.launch {
                    val base = context.getString(
                        R.string.app_backup_imported,
                        outcome.added,
                        outcome.replaced
                    )
                    val extra = if (outcome.skipped > 0) {
                        " " + context.getString(R.string.app_backup_skipped, outcome.skipped)
                    } else {
                        ""
                    }
                    snackbar.showSnackbar(base + extra)
                }
                viewModel.clearResult()
            }
            is BackupResult.InvalidFile -> {
                errorText = context.getString(errorRes(outcome.reason))
                viewModel.clearResult()
            }
            is BackupResult.IoError -> {
                errorText = context.getString(errorRes(outcome.reason))
                viewModel.clearResult()
            }
        }
    }

    AppScaffold(
        title = stringResource(R.string.app_backup_title),
        onBack = onBack,
        snackbarHostState = snackbar
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 32.dp
            )
        ) {
            item {
                Text(
                    text = stringResource(R.string.app_backup_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 12.dp)
                )
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_app_backup),
                                contentDescription = null,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.size(12.dp))
                            Text(
                                text = stringResource(R.string.app_backup_export),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = stringResource(R.string.app_backup_export_desc),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.size(16.dp))
                        Button(
                            onClick = { exportLauncher.launch("expansor-backup.json") },
                            enabled = !busy
                        ) {
                            Text(stringResource(R.string.app_backup_export))
                        }
                    }
                }
            }
            item { SectionHeader(stringResource(R.string.app_backup_import)) }
            item {
                GroupCard {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(
                            text = stringResource(R.string.app_backup_import_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.size(10.dp))
                        Text(
                            text = stringResource(R.string.app_backup_mode),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(Modifier.size(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = mode == ImportMode.MERGE,
                                onClick = { mode = ImportMode.MERGE },
                                label = { Text(stringResource(R.string.app_backup_mode_merge)) }
                            )
                            FilterChip(
                                selected = mode == ImportMode.REPLACE,
                                onClick = { mode = ImportMode.REPLACE },
                                label = { Text(stringResource(R.string.app_backup_mode_replace)) }
                            )
                        }
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = stringResource(
                                if (mode == ImportMode.MERGE) {
                                    R.string.app_backup_mode_merge_desc
                                } else {
                                    R.string.app_backup_mode_replace_desc
                                }
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (mode == ImportMode.REPLACE) {
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = stringResource(R.string.app_backup_replace_warning),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Spacer(Modifier.size(16.dp))
                        OutlinedButton(
                            onClick = {
                                importLauncher.launch(
                                    arrayOf(
                                        "application/json",
                                        "text/plain",
                                        "application/octet-stream"
                                    )
                                )
                            },
                            enabled = !busy
                        ) {
                            Text(stringResource(R.string.app_backup_import))
                        }
                    }
                    RowDivider()
                }
            }
            if (busy) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                }
            }
            item {
                InfoBanner(
                    text = stringResource(R.string.app_backup_privacy),
                    modifier = Modifier.padding(top = 16.dp)
                )
            }
        }
    }

    val replaceUri = pendingReplaceUri
    if (replaceUri != null) {
        ConfirmDialog(
            title = stringResource(R.string.app_backup_confirm_replace_title),
            message = stringResource(R.string.app_backup_confirm_replace_message),
            confirmLabel = stringResource(R.string.app_backup_confirm_replace_action),
            onConfirm = {
                pendingReplaceUri = null
                viewModel.importFrom(replaceUri, ImportMode.REPLACE)
            },
            onDismiss = { pendingReplaceUri = null }
        )
    }

    val error = errorText
    if (error != null) {
        AlertDialog(
            onDismissRequest = { errorText = null },
            title = { Text(stringResource(R.string.app_backup_error_title)) },
            text = { Text(error) },
            confirmButton = {
                TextButton(onClick = { errorText = null }) {
                    Text(stringResource(R.string.app_action_close))
                }
            }
        )
    }
}

/** Maps a codec error to the sentence the user reads (no strings in the core layer). */
private fun errorRes(error: BackupError): Int = when (error) {
    BackupError.EMPTY_FILE -> R.string.app_backup_error_empty
    BackupError.TOO_LARGE -> R.string.app_backup_error_too_large
    BackupError.NOT_JSON -> R.string.app_backup_error_not_json
    BackupError.WRONG_SHAPE -> R.string.app_backup_error_wrong_shape
    BackupError.UNSUPPORTED_VERSION -> R.string.app_backup_error_unsupported
    BackupError.NO_CONTENT -> R.string.app_backup_error_no_content
    BackupError.PERMISSION_DENIED -> R.string.app_backup_error_permission
    BackupError.READ_FAILED -> R.string.app_backup_error_read
    BackupError.WRITE_FAILED -> R.string.app_backup_error_write
}
