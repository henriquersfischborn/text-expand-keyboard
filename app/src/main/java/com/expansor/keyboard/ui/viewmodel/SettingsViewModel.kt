package com.expansor.keyboard.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expansor.keyboard.ExpansorApp
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.core.store.SettingsRepository
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Settings screen.
 *
 * Every control writes through [SettingsRepository.update] — a single DataStore transaction —
 * and the screen renders the StateFlow that comes back, so a switch can never show a state the
 * keyboard does not actually have.
 */
class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    private val repository: SettingsRepository = (app as ExpansorApp).container.settings

    val settings: StateFlow<Settings> = repository.settings

    fun update(transform: (Settings) -> Settings) {
        viewModelScope.launch { repository.update(transform) }
    }
}
