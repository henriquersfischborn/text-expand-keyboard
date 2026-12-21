package com.expansor.keyboard.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expansor.keyboard.R
import com.expansor.keyboard.ui.ImeStatus
import com.expansor.keyboard.ui.ImeStatusChecker
import com.expansor.keyboard.ui.components.AppScaffold
import com.expansor.keyboard.ui.components.GroupCard
import com.expansor.keyboard.ui.components.InfoBanner
import com.expansor.keyboard.ui.components.NavRow
import com.expansor.keyboard.ui.viewmodel.HomeViewModel

/**
 * Status/home screen: the truthful state of the keyboard (installed / enabled / active) and
 * the entry point of every other screen.
 */
@Composable
fun HomeScreen(
    onOpenCommands: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenDictionary: () -> Unit,
    onOpenOnboarding: () -> Unit,
    viewModel: HomeViewModel = viewModel()
) {
    val status by viewModel.status.collectAsStateWithLifecycle()
    val commands by viewModel.commands.collectAsStateWithLifecycle()
    val words by viewModel.words.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // The user leaves to the Android settings to enable the keyboard and comes back:
    // re-read the platform state every time this screen is resumed.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AppScaffold(
        title = stringResource(R.string.app_home_title),
        actions = {
            IconButton(onClick = onOpenOnboarding) {
                Icon(
                    painter = painterResource(R.drawable.ic_app_help),
                    contentDescription = stringResource(R.string.app_home_entry_onboarding)
                )
            }
        }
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
            item { HeroHeader() }
            item { StatusCard(status = status) }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { context.openImeSettings() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.app_home_open_settings))
                    }
                    Button(
                        onClick = { context.chooseKeyboard() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.app_home_choose_keyboard))
                    }
                }
            }
            item {
                Text(
                    text = stringResource(
                        R.string.app_home_counts,
                        commands.size,
                        commands.count { it.enabled },
                        words.size
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp, start = 4.dp)
                )
            }
            item {
                GroupCard(Modifier.padding(top = 20.dp)) {
                    NavRow(
                        icon = painterResource(R.drawable.ic_app_commands),
                        title = stringResource(R.string.app_home_entry_commands),
                        subtitle = stringResource(R.string.app_home_entry_commands_desc),
                        onClick = onOpenCommands
                    )
                    NavRow(
                        icon = painterResource(R.drawable.ic_app_settings),
                        title = stringResource(R.string.app_home_entry_settings),
                        subtitle = stringResource(R.string.app_home_entry_settings_desc),
                        onClick = onOpenSettings
                    )
                    NavRow(
                        icon = painterResource(R.drawable.ic_app_dictionary),
                        title = stringResource(R.string.app_home_entry_dictionary),
                        subtitle = stringResource(R.string.app_home_entry_dictionary_desc),
                        onClick = onOpenDictionary
                    )
                    NavRow(
                        icon = painterResource(R.drawable.ic_app_backup),
                        title = stringResource(R.string.app_home_entry_backup),
                        subtitle = stringResource(R.string.app_home_entry_backup_desc),
                        onClick = onOpenBackup,
                        showDivider = false
                    )
                }
            }
            item {
                GroupCard(Modifier.padding(top = 12.dp)) {
                    NavRow(
                        icon = painterResource(R.drawable.ic_app_help),
                        title = stringResource(R.string.app_home_entry_onboarding),
                        subtitle = stringResource(R.string.app_home_entry_onboarding_desc),
                        onClick = onOpenOnboarding,
                        showDivider = false
                    )
                }
            }
            item {
                InfoBanner(
                    text = stringResource(R.string.app_home_privacy),
                    modifier = Modifier.padding(vertical = 20.dp)
                )
            }
        }
    }
}

@Composable
private fun HeroHeader() {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 4.dp, bottom = 16.dp)
    ) {
        Text(
            text = stringResource(R.string.app_home_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StatusCard(status: ImeStatus) {
    val headline = when {
        status.allGood -> stringResource(R.string.app_home_all_good)
        status.needsSelection -> stringResource(R.string.app_home_needs_select)
        status.enabled == false || status.installed == false ->
            stringResource(R.string.app_home_needs_enable)
        else -> stringResource(R.string.app_home_needs_unknown)
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_app_keyboard),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.app_home_status_title),
                    style = MaterialTheme.typography.titleMedium
                )
            }
            Spacer(Modifier.size(16.dp))
            StatusLine(
                label = stringResource(R.string.app_home_status_installed),
                value = status.installed
            )
            StatusLine(
                label = stringResource(R.string.app_home_status_enabled),
                value = status.enabled
            )
            StatusLine(
                label = stringResource(R.string.app_home_status_active),
                value = status.active
            )
            Spacer(Modifier.size(16.dp))
            Text(text = headline, style = MaterialTheme.typography.bodyMedium)
            val label = status.currentImeLabel
            if (label != null && status.active != true) {
                Text(
                    text = stringResource(R.string.app_home_status_active_other, label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun StatusLine(label: String, value: Boolean?) {
    val text = when (value) {
        true -> stringResource(R.string.app_home_status_yes)
        false -> stringResource(R.string.app_home_status_no)
        null -> stringResource(R.string.app_home_status_unknown)
    }
    val color = when (value) {
        true -> MaterialTheme.colorScheme.primary
        false -> MaterialTheme.colorScheme.error
        null -> MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Text(text = text, style = MaterialTheme.typography.titleSmall, color = color)
    }
}

/** Opens the Android screen where an input method gets enabled. */
internal fun Context.openImeSettings() {
    runCatching {
        startActivity(ImeStatusChecker.settingsIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Opens the system keyboard picker; falls back to the settings screen when unavailable. */
internal fun Context.chooseKeyboard() {
    if (!ImeStatusChecker.showPicker(this)) openImeSettings()
}
