package com.expansor.keyboard.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.expansor.keyboard.ExpansorApp
import com.expansor.keyboard.core.expansion.TriggerValidator
import com.expansor.keyboard.core.model.Command
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Everything the editor form shows. One immutable object so the UI cannot drift. */
data class EditState(
    val id: String? = null,
    val name: String = "",
    val trigger: String = "",
    val body: String = "",
    val enabled: Boolean = true,
    val favorite: Boolean = false,
    val confirmBeforeExpand: Boolean = true,
    val nameError: Boolean = false,
    val bodyError: Boolean = false,
    val triggerError: TriggerValidator.Reason? = null
) {
    val isNew: Boolean get() = id == null
}

/** What [CommandEditViewModel.save] did, so the screen can navigate or stay and show errors. */
enum class SaveOutcome { SAVED, INVALID }

/**
 * Command editor.
 *
 * Validation is the same [TriggerValidator] the keyboard uses, so a command that the editor
 * accepts is exactly a command the IME can expand — duplicate triggers included. Every field
 * lives in one [MutableStateFlow] and the save path re-validates from scratch instead of
 * trusting the flags computed while typing.
 */
class CommandEditViewModel(
    app: Application,
    private val commandId: String?
) : AndroidViewModel(app) {

    private val container = (app as ExpansorApp).container
    private val repository = container.commands

    private val _state: MutableStateFlow<EditState>
    val state: StateFlow<EditState>

    /** The stored command, kept so `createdAt` survives an edit. */
    private var original: Command? = null

    val prefix: String get() = container.settings.current.commandPrefix
    val languageTag: String get() = container.settings.current.primaryLanguage.tag

    init {
        val existing = commandId?.let { id -> repository.commands.value.firstOrNull { it.id == id } }
        original = existing
        _state = MutableStateFlow(
            if (existing == null) {
                EditState()
            } else {
                EditState(
                    id = existing.id,
                    name = existing.name,
                    trigger = existing.trigger,
                    body = existing.body,
                    enabled = existing.enabled,
                    favorite = existing.favorite,
                    confirmBeforeExpand = existing.confirmBeforeExpand
                )
            }
        )
        state = _state.asStateFlow()
    }

    fun onNameChange(value: String) {
        _state.value = _state.value.copy(name = value, nameError = false)
    }

    fun onTriggerChange(value: String) {
        val current = _state.value
        _state.value = current.copy(
            trigger = value,
            triggerError = validateTrigger(value, current.id)
        )
    }

    fun onBodyChange(value: String) {
        _state.value = _state.value.copy(body = value, bodyError = false)
    }

    fun onEnabledChange(value: Boolean) {
        _state.value = _state.value.copy(enabled = value)
    }

    fun onFavoriteChange(value: Boolean) {
        _state.value = _state.value.copy(favorite = value)
    }

    fun onConfirmChange(value: Boolean) {
        _state.value = _state.value.copy(confirmBeforeExpand = value)
    }

    private fun validateTrigger(raw: String, ignoreId: String?): TriggerValidator.Reason? =
        when (val result = TriggerValidator.validate(raw, repository.commands.value, ignoreId, prefix)) {
            is TriggerValidator.Result.Ok -> null
            is TriggerValidator.Result.Error -> result.reason
        }

    /** Validates everything and writes. Returns [SaveOutcome.INVALID] without writing on error. */
    fun save(): SaveOutcome {
        val current = _state.value
        val triggerResult = TriggerValidator.validate(
            raw = current.trigger,
            existing = repository.commands.value,
            ignoreId = current.id,
            prefix = prefix
        )
        val nameError = current.name.isBlank()
        val bodyError = current.body.isBlank()
        val triggerError = (triggerResult as? TriggerValidator.Result.Error)?.reason

        if (nameError || bodyError || triggerError != null) {
            _state.value = current.copy(
                nameError = nameError,
                bodyError = bodyError,
                triggerError = triggerError
            )
            return SaveOutcome.INVALID
        }

        val trigger = (triggerResult as TriggerValidator.Result.Ok).trigger
        val base = Command(
            id = current.id.orEmpty(),
            trigger = trigger,
            name = current.name.trim(),
            body = current.body,
            enabled = current.enabled,
            favorite = current.favorite,
            confirmBeforeExpand = current.confirmBeforeExpand,
            createdAt = original?.createdAt ?: 0L
        )
        if (current.id == null) {
            val stored = repository.add(base)
            _state.value = current.copy(
                id = stored.id,
                name = stored.name,
                trigger = stored.trigger,
                nameError = false,
                bodyError = false,
                triggerError = null
            )
        } else {
            repository.update(base)
            _state.value = current.copy(
                name = base.name,
                trigger = trigger,
                nameError = false,
                bodyError = false,
                triggerError = null
            )
        }
        return SaveOutcome.SAVED
    }
}
