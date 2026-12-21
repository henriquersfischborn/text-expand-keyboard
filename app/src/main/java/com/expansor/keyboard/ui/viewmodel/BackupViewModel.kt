package com.expansor.keyboard.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expansor.keyboard.BuildConfig
import com.expansor.keyboard.ExpansorApp
import com.expansor.keyboard.core.backup.BackupResult
import com.expansor.keyboard.core.backup.BackupService
import com.expansor.keyboard.core.backup.ImportMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Backup screen.
 *
 * The screen only supplies the `content://` uri produced by the Storage Access Framework
 * launchers; all IO and parsing happens in [BackupService] on the IO dispatcher. While an
 * operation runs, [busy] keeps the buttons disabled so the same file cannot be imported twice.
 */
class BackupViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as ExpansorApp).container

    private val service = BackupService(
        context = app,
        commands = container.commands,
        settings = container.settings,
        personalDictionary = container.personalDictionary,
        appVersion = BuildConfig.VERSION_NAME
    )

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _result = MutableStateFlow<BackupResult?>(null)
    val result: StateFlow<BackupResult?> = _result.asStateFlow()

    fun exportTo(uri: Uri) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            _result.value = service.exportTo(uri)
            _busy.value = false
        }
    }

    fun importFrom(uri: Uri, mode: ImportMode) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            _result.value = service.importFrom(uri, mode)
            _busy.value = false
        }
    }

    fun clearResult() {
        _result.value = null
    }
}
