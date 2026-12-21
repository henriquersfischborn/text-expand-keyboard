package com.expansor.keyboard.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.expansor.keyboard.R
import com.expansor.keyboard.ui.ImeStatus
import com.expansor.keyboard.ui.ImeStatusChecker
import com.expansor.keyboard.ui.components.AppScaffold

private const val STEP_COUNT = 5

/**
 * Five short steps: what Expansor is, how to enable the IME, how to select it, how to create
 * the first command and how to test it / come back to the previous keyboard.
 *
 * Steps 2 and 3 read the real platform state, so the user sees "Concluído" only when the
 * keyboard really is enabled and selected.
 */
@Composable
fun OnboardingScreen(
    onFinish: () -> Unit,
    onCreateCommand: () -> Unit,
    onSkip: () -> Unit
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
    var status by remember { mutableStateOf(ImeStatusChecker.read(context)) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) status = ImeStatusChecker.read(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AppScaffold(
        title = stringResource(R.string.app_home_entry_onboarding),
        actions = {
            TextButton(onClick = onSkip) {
                Text(stringResource(R.string.app_action_skip))
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 24.dp,
                end = 24.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Column {
                    Text(
                        text = stringResource(R.string.app_onboarding_step, step + 1, STEP_COUNT),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.size(8.dp))
                    LinearProgressIndicator(
                        progress = { (step + 1).toFloat() / STEP_COUNT },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            item {
                Text(
                    text = stringResource(stepTitle(step)),
                    style = MaterialTheme.typography.headlineSmall
                )
            }
            item {
                Text(
                    text = stringResource(stepBody(step)),
                    style = MaterialTheme.typography.bodyLarge
                )
            }
            when (step) {
                1 -> {
                    item { StatusLineRow(stringResource(R.string.app_home_status_enabled), status.enabled) }
                    item {
                        Button(
                            onClick = { context.openImeSettings() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.app_onboarding_2_button))
                        }
                    }
                }
                2 -> {
                    item { StatusLineRow(stringResource(R.string.app_home_status_active), status.active) }
                    item {
                        Button(
                            onClick = { context.chooseKeyboard() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.app_onboarding_3_button))
                        }
                    }
                }
                3 -> {
                    item {
                        Button(
                            onClick = onCreateCommand,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.app_onboarding_4_button))
                        }
                    }
                }
                else -> Unit
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (step > 0) {
                        OutlinedButton(
                            onClick = { step-- },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.app_action_previous))
                        }
                    }
                    Button(
                        onClick = { if (step < STEP_COUNT - 1) step++ else onFinish() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            stringResource(
                                if (step < STEP_COUNT - 1) {
                                    R.string.app_action_next
                                } else {
                                    R.string.app_onboarding_finish
                                }
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusLineRow(label: String, value: Boolean?) {
    val text = when (value) {
        true -> stringResource(R.string.app_onboarding_status_done)
        false -> stringResource(R.string.app_onboarding_status_pending)
        null -> stringResource(R.string.app_onboarding_status_unknown)
    }
    val color = when (value) {
        true -> MaterialTheme.colorScheme.primary
        false -> MaterialTheme.colorScheme.error
        null -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(if (value == true) R.drawable.ic_app_check else R.drawable.ic_app_warning),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.size(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Text(text = text, style = MaterialTheme.typography.titleSmall, color = color)
    }
}

private fun stepTitle(step: Int): Int = when (step) {
    0 -> R.string.app_onboarding_1_title
    1 -> R.string.app_onboarding_2_title
    2 -> R.string.app_onboarding_3_title
    3 -> R.string.app_onboarding_4_title
    else -> R.string.app_onboarding_5_title
}

private fun stepBody(step: Int): Int = when (step) {
    0 -> R.string.app_onboarding_1_body
    1 -> R.string.app_onboarding_2_body
    2 -> R.string.app_onboarding_3_body
    3 -> R.string.app_onboarding_4_body
    else -> R.string.app_onboarding_5_body
}
