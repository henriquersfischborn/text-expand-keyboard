package com.expansor.keyboard.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expansor.keyboard.AppContainer
import com.expansor.keyboard.ExpansorApp
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.ui.screens.BackupScreen
import com.expansor.keyboard.ui.screens.CommandEditScreen
import com.expansor.keyboard.ui.screens.CommandListScreen
import com.expansor.keyboard.ui.screens.DictionaryScreen
import com.expansor.keyboard.ui.screens.HomeScreen
import com.expansor.keyboard.ui.screens.OnboardingScreen
import com.expansor.keyboard.ui.screens.SettingsScreen
import com.expansor.keyboard.ui.theme.ExpansorAppTheme
import com.expansor.keyboard.ui.viewmodel.SettingsViewModel

/**
 * The management app: keyboard status, commands, settings, personal dictionary, backup and
 * onboarding.
 *
 * The keyboard opens this activity directly on a screen through [EXTRA_SCREEN]. Both delivery
 * paths are honoured:
 *
 *  * cold start — [onCreate] reads the extra (a non-null `savedInstanceState` means a recreation,
 *    not a launch, so the intent is never replayed and the screen comes back from
 *    `rememberSaveable`);
 *  * activity already alive — [onNewIntent], which also calls [setIntent] so `getIntent()` can
 *    never report a stale navigation request afterwards.
 *
 * `singleTask` in the manifest is what makes the second path reachable in every situation: a plain
 * re-launch (`FLAG_ACTIVITY_NEW_TASK` onto an activity that is already open) brings the task to the
 * front *without* delivering the intent under the standard launch mode — with `singleTask` Android
 * routes it to the live instance instead. The code itself does not depend on it: an instance
 * created anyway still receives the extra through [onCreate]. Navigation itself is a [Navigator]
 * held in `rememberSaveable`, which is why a configuration change restores the exact back stack.
 */
class MainActivity : ComponentActivity() {

    /** Pending screen requested by an intent, `null` when there is none. */
    private var requestedScreen by mutableStateOf<Screen?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            requestedScreen = screenFromExtra(intent?.getStringExtra(EXTRA_SCREEN))
        }
        val container = (application as ExpansorApp).container
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle()
            ExpansorAppTheme(themeMode = settings.themeMode, accent = settings.accent) {
                ExpansorRoot(
                    container = container,
                    settings = settings,
                    requestedScreen = requestedScreen,
                    onRequestHandled = { requestedScreen = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        screenFromExtra(intent.getStringExtra(EXTRA_SCREEN))?.let { requestedScreen = it }
    }

    companion object {
        /**
         * Contract with the keyboard (`ExpansorIme.openManagementApp`): it starts
         * `Intent(context, MainActivity::class.java).putExtra(EXTRA_SCREEN, <value>)` with
         * `FLAG_ACTIVITY_NEW_TASK`. Unknown values fall back to Home.
         */
        const val EXTRA_SCREEN = "com.expansor.keyboard.extra.SCREEN"

        const val EXTRA_SCREEN_SETTINGS = "settings"
        const val EXTRA_SCREEN_COMMANDS = "commands"
        const val EXTRA_SCREEN_BACKUP = "backup"
        const val EXTRA_SCREEN_DICTIONARY = "dictionary"
        const val EXTRA_SCREEN_ONBOARDING = "onboarding"

        /** Translates the keyboard's intent extra; `null` means "no request". */
        fun screenFromExtra(value: String?): Screen? = when (value) {
            null -> null
            EXTRA_SCREEN_SETTINGS -> Screen.Settings
            EXTRA_SCREEN_COMMANDS -> Screen.Commands
            EXTRA_SCREEN_BACKUP -> Screen.Backup
            EXTRA_SCREEN_DICTIONARY -> Screen.Dictionary
            EXTRA_SCREEN_ONBOARDING -> Screen.Onboarding
            else -> Screen.Home
        }
    }
}

/**
 * Root of the Compose tree: a `when` over the current [Screen] plus a [BackHandler] that pops
 * the in-memory stack before letting the system close the activity.
 */
@Composable
private fun ExpansorRoot(
    container: AppContainer,
    settings: Settings,
    requestedScreen: Screen?,
    onRequestHandled: () -> Unit
) {
    val navigator = rememberSaveable(saver = Navigator.NavSaver) {
        Navigator(
            listOf(if (settings.onboardingCompleted) Screen.Home else Screen.Onboarding)
        )
    }

    // A screen asked for by the keyboard's intent is applied once, on top of Home.
    LaunchedEffect(requestedScreen) {
        val requested = requestedScreen ?: return@LaunchedEffect
        navigator.resetTo(Screen.Home)
        if (requested != Screen.Home) navigator.push(requested)
        onRequestHandled()
    }

    BackHandler(enabled = navigator.canGoBack) { navigator.pop() }

    val settingsViewModel: SettingsViewModel = viewModel()
    val openEditor: (String?) -> Unit = { id ->
        navigator.push(Screen.CommandEdit(id, System.nanoTime()))
    }

    when (val screen = navigator.current) {
        Screen.Home -> HomeScreen(
            onOpenCommands = { navigator.push(Screen.Commands) },
            onOpenSettings = { navigator.push(Screen.Settings) },
            onOpenBackup = { navigator.push(Screen.Backup) },
            onOpenDictionary = { navigator.push(Screen.Dictionary) },
            onOpenOnboarding = { navigator.push(Screen.Onboarding) }
        )

        Screen.Commands -> CommandListScreen(
            onBack = { navigator.pop() },
            onEdit = openEditor
        )

        is Screen.CommandEdit -> CommandEditScreen(
            commandId = screen.commandId,
            session = screen.session,
            onBack = { navigator.pop() },
            onSaved = { navigator.pop() }
        )

        Screen.Settings -> SettingsScreen(onBack = { navigator.pop() })

        Screen.Dictionary -> DictionaryScreen(onBack = { navigator.pop() })

        Screen.Backup -> BackupScreen(onBack = { navigator.pop() })

        Screen.Onboarding -> OnboardingScreen(
            onFinish = {
                settingsViewModel.update { it.copy(onboardingCompleted = true) }
                navigator.resetTo(Screen.Home)
            },
            onCreateCommand = { openEditor(null) },
            onSkip = {
                // Skipping also stores the flag: the wizard stays reachable from the Home card,
                // but it never blocks a launch the user did not ask for.
                settingsViewModel.update { it.copy(onboardingCompleted = true) }
                navigator.resetTo(Screen.Home)
            }
        )
    }
}
