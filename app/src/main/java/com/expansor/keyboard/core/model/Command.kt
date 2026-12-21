package com.expansor.keyboard.core.model

import kotlinx.serialization.Serializable

/**
 * A user-defined text expansion.
 *
 * [trigger] is stored WITHOUT the user's prefix (the default prefix `/` lives in
 * settings), always lower-case and already validated by [com.expansor.keyboard.core.expansion.TriggerValidator].
 * Example: typing `/bomdia` stores `trigger = "bomdia"`.
 *
 * [body] is the text that replaces the command. It may contain `{{variable}}` placeholders and
 * `{{variable=default}}` placeholders; see [com.expansor.keyboard.core.expansion.VariableParser].
 */
@Serializable
data class Command(
    val id: String,
    val trigger: String,
    val name: String,
    val body: String,
    val description: String = "",
    val enabled: Boolean = true,
    val favorite: Boolean = false,
    /** When true the IME asks for confirmation before replacing the typed command. */
    val confirmBeforeExpand: Boolean = true,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    val displayName: String get() = name.ifBlank { trigger }
}

/** Serialized envelope for the command file and for backups. */
@Serializable
data class CommandFile(
    val version: Int = CURRENT_VERSION,
    val commands: List<Command> = emptyList()
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}
