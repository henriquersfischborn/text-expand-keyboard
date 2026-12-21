package com.expansor.keyboard.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.annotation.RequiresApi
import com.expansor.keyboard.ime.ExpansorIme

/**
 * What the system reports about the Expansor keyboard.
 *
 * Every field is a tri-state: `true`/`false` when the check actually succeeded and `null` when
 * it could not be performed (no `InputMethodManager`, an OEM ROM that hides the list, an
 * exception). The screens render `null` as "não verificado" instead of guessing — the one
 * thing a status card must never do is claim the keyboard is active when it is not.
 */
data class ImeStatus(
    /** The IME service is registered with the system (installed and known). */
    val installed: Boolean? = null,
    /** The user ticked Expansor in Settings > System > Languages & input > Keyboards. */
    val enabled: Boolean? = null,
    /** Expansor is the input method currently selected for the system. */
    val active: Boolean? = null,
    /** Human label of the IME that is currently selected, when it could be resolved. */
    val currentImeLabel: String? = null
) {
    /** Installed, enabled and selected: the keyboard is ready to use. */
    val allGood: Boolean get() = installed == true && enabled == true && active == true

    /** Enabled in settings but another keyboard is doing the typing. */
    val needsSelection: Boolean get() = enabled == true && active == false
}

/** Reads [ImeStatus] from the platform. Never throws: an unavailable check yields `null`. */
object ImeStatusChecker {

    fun read(context: Context): ImeStatus {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            ?: return ImeStatus()
        val component = ComponentName(context, ExpansorIme::class.java)

        val installed = runCatching {
            imm.inputMethodList.any { it.matches(component) }
        }.getOrNull()

        val enabled = runCatching {
            imm.enabledInputMethodList.any { it.matches(component) }
        }.getOrNull()

        val currentId = currentInputMethodId(imm, context)
        val ourId = "${component.packageName}/${component.className}"
        val active = currentId?.let { it == ourId }

        val label = runCatching {
            currentId?.let { id ->
                imm.inputMethodList
                    .firstOrNull { "${it.packageName}/${it.serviceName}" == id }
                    ?.loadLabel(context.packageManager)
                    ?.toString()
            }
        }.getOrNull()

        return ImeStatus(
            installed = installed,
            enabled = enabled,
            active = active,
            currentImeLabel = label
        )
    }

    /**
     * `InputMethodManager.getCurrentInputMethodInfo()` (API 34) is the authoritative answer;
     * below that, and as a fallback when it returns null, the secure setting that Android
     * itself writes when the user picks a keyboard is used.
     */
    private fun currentInputMethodId(imm: InputMethodManager, context: Context): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val fromImm = runCatching { currentInfoId(imm) }.getOrNull()
            if (!fromImm.isNullOrEmpty()) return fromImm
        }
        return runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun currentInfoId(imm: InputMethodManager): String? =
        imm.currentInputMethodInfo?.let { "${it.packageName}/${it.serviceName}" }

    private fun android.view.inputmethod.InputMethodInfo.matches(component: ComponentName): Boolean =
        packageName == component.packageName && serviceName == component.className

    /** Android's own screen where an installed IME gets enabled. */
    fun settingsIntent(): Intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)

    /**
     * Opens the system keyboard picker — the only supported way to change the active IME
     * (an app cannot select an input method for the user). Returns false when no
     * [InputMethodManager] is available so the caller can fall back to the settings screen.
     */
    fun showPicker(context: Context): Boolean {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            ?: return false
        return runCatching {
            imm.showInputMethodPicker()
            true
        }.getOrDefault(false)
    }
}
