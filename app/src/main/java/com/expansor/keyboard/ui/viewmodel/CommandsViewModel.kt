package com.expansor.keyboard.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.expansor.keyboard.ExpansorApp
import com.expansor.keyboard.core.model.Command
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.core.store.CommandRepository
import com.expansor.keyboard.ui.TextSearch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Command list.
 *
 * The repository is the single source of truth and is exposed untouched; the search text is
 * kept here so a rotation does not clear it (the ViewModel outlives the configuration change).
 * Filtering is a pure function of (commands, query) so it can be reasoned about — and tested —
 * without a coroutine in the middle.
 */
class CommandsViewModel(app: Application) : AndroidViewModel(app) {

    private val repository: CommandRepository = (app as ExpansorApp).container.commands

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    val commands: StateFlow<List<Command>> = repository.commands
    val settings: StateFlow<Settings> = (app as ExpansorApp).container.settings.settings

    fun setQuery(value: String) {
        _query.value = value
    }

    fun toggleEnabled(command: Command) {
        repository.setEnabled(command.id, !command.enabled)
    }

    fun toggleFavorite(command: Command) {
        repository.setFavorite(command.id, !command.favorite)
    }

    fun delete(command: Command) {
        repository.delete(command.id)
    }

    /** Returns true when a copy was created. */
    fun duplicate(command: Command): Boolean = repository.duplicate(command.id) != null

    companion object {
        /**
         * Favourites first, then alphabetically by display name, keeping only the commands
         * that match [query] in the name, the trigger or the body.
         */
        fun filtered(commands: List<Command>, query: String): List<Command> {
            val matching = if (query.isBlank()) {
                commands
            } else {
                commands.filter { command ->
                    TextSearch.matches(command.name, query) ||
                        TextSearch.matches(command.trigger, query) ||
                        TextSearch.matches(command.body, query)
                }
            }
            return matching.sortedWith(
                compareByDescending<Command> { it.favorite }
                    .thenBy { it.displayName.lowercase() }
            )
        }
    }
}
