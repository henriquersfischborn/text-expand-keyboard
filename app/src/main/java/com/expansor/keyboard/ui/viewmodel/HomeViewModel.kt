package com.expansor.keyboard.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.expansor.keyboard.ExpansorApp
import com.expansor.keyboard.core.model.Command
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.ui.ImeStatus
import com.expansor.keyboard.ui.ImeStatusChecker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Home/status screen.
 *
 * The keyboard state is read from the system on creation and again every time the screen
 * comes back to the foreground (the user leaves to the Android settings and returns), which
 * is what makes the card reflect reality instead of a cached guess.
 */
class HomeViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as ExpansorApp).container

    private val _status = MutableStateFlow(ImeStatus())
    val status: StateFlow<ImeStatus> = _status.asStateFlow()

    val commands: StateFlow<List<Command>> = container.commands.commands
    val words: StateFlow<Set<String>> = container.personalDictionary.words
    val settings: StateFlow<Settings> = container.settings.settings

    init {
        refresh()
    }

    fun refresh() {
        _status.value = ImeStatusChecker.read(getApplication())
    }
}
