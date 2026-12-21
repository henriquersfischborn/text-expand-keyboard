package com.expansor.keyboard.ui

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList

/**
 * Every destination of the management app.
 *
 * Navigation is deliberately hand-rolled (a sealed interface + a state list saved with
 * `rememberSaveable`) instead of pulling `navigation-compose`: the app has seven flat
 * destinations, no deep links and no arguments beyond a command id, so a library would add a
 * dependency and a graph for nothing.
 */
sealed interface Screen {

    data object Home : Screen

    data object Commands : Screen

    /**
     * `null` [commandId] creates a new command. [session] is a per-visit token: the editor
     * ViewModel is keyed on it, so leaving and re-entering the editor starts from a clean form
     * while a rotation keeps the same ViewModel (and therefore the unsaved edits).
     */
    data class CommandEdit(val commandId: String? = null, val session: Long = 0L) : Screen

    data object Settings : Screen

    data object Dictionary : Screen

    data object Backup : Screen

    data object Onboarding : Screen
}

private const val KEY_HOME = "home"
private const val KEY_COMMANDS = "commands"
private const val KEY_EDIT = "edit:"
private const val KEY_SETTINGS = "settings"
private const val KEY_DICTIONARY = "dictionary"
private const val KEY_BACKUP = "backup"
private const val KEY_ONBOARDING = "onboarding"

internal fun Screen.toKey(): String = when (this) {
    Screen.Home -> KEY_HOME
    Screen.Commands -> KEY_COMMANDS
    is Screen.CommandEdit -> "$KEY_EDIT$session:${commandId ?: ""}"
    Screen.Settings -> KEY_SETTINGS
    Screen.Dictionary -> KEY_DICTIONARY
    Screen.Backup -> KEY_BACKUP
    Screen.Onboarding -> KEY_ONBOARDING
}

internal fun screenFromKey(key: String): Screen = when {
    key == KEY_HOME -> Screen.Home
    key == KEY_COMMANDS -> Screen.Commands
    key.startsWith(KEY_EDIT) -> {
        val rest = key.removePrefix(KEY_EDIT)
        val separator = rest.indexOf(':')
        if (separator < 0) {
            Screen.CommandEdit(rest.ifEmpty { null })
        } else {
            val session = rest.substring(0, separator).toLongOrNull() ?: 0L
            val id = rest.substring(separator + 1)
            Screen.CommandEdit(id.ifEmpty { null }, session)
        }
    }
    key == KEY_SETTINGS -> Screen.Settings
    key == KEY_DICTIONARY -> Screen.Dictionary
    key == KEY_BACKUP -> Screen.Backup
    key == KEY_ONBOARDING -> Screen.Onboarding
    else -> Screen.Home
}

/**
 * A tiny back stack that survives process death and configuration changes.
 *
 * The list is a [SnapshotStateList], so reading [current] or [canGoBack] inside a composable
 * triggers recomposition exactly when the stack changes.
 */
class Navigator(initial: List<Screen> = listOf(Screen.Home)) {

    private val stack: SnapshotStateList<Screen> = mutableStateListOf<Screen>().apply {
        addAll(if (initial.isEmpty()) listOf(Screen.Home) else initial)
    }

    val current: Screen get() = stack.last()

    val canGoBack: Boolean get() = stack.size > 1

    val depth: Int get() = stack.size

    fun push(screen: Screen) {
        if (stack.last() != screen) stack.add(screen)
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    /** Replaces the current destination (used when the editor saves and must not be revisited). */
    fun replace(screen: Screen) {
        stack[stack.lastIndex] = screen
    }

    /** Clears the whole stack and starts again (used when onboarding finishes). */
    fun resetTo(screen: Screen) {
        stack.clear()
        stack.add(screen)
    }

    fun keys(): List<String> = stack.map { it.toKey() }

    companion object {
        fun restore(keys: List<String>): Navigator =
            Navigator(if (keys.isEmpty()) listOf(Screen.Home) else keys.map { screenFromKey(it) })

        /** Saves the stack as a list of stable keys, so it survives process death. */
        val NavSaver: Saver<Navigator, Any> = listSaver(
            save = { it.keys() },
            restore = { Navigator.restore(it) }
        )
    }
}
