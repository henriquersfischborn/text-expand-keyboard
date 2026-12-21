package com.expansor.keyboard.core.expansion

import com.expansor.keyboard.core.model.Command
import java.util.Locale

/**
 * Normalizes and validates command triggers.
 *
 * Policy (predictable and documented in the user guide):
 *  * the prefix is not part of the trigger — typing `/bomdia` stores `bomdia`;
 *  * leading/trailing spaces are trimmed, inner spaces are forbidden;
 *  * matching is case-insensitive: everything is stored lower-case;
 *  * the accepted alphabet is `a-z 0-9 _ -`, 1..32 chars, starting with a letter or digit;
 *  * duplicates (case-insensitively) are rejected, so `/bom` and `/BOM` cannot coexist.
 */
object TriggerValidator {

    const val MAX_LENGTH = 32

    private val ALLOWED = Regex("^[a-z0-9_\\-]{1,$MAX_LENGTH}$")

    sealed interface Result {
        data class Ok(val trigger: String) : Result
        data class Error(val reason: Reason) : Result
    }

    enum class Reason { EMPTY, HAS_SPACES, BAD_CHARACTERS, TOO_LONG, DUPLICATE, PREFIX_ONLY }

    /** Lower-cases, trims and removes a leading prefix if the user typed it by accident. */
    fun normalize(raw: String, prefix: String = "/"): String {
        var t = raw.trim()
        if (prefix.isNotEmpty() && t.startsWith(prefix)) t = t.removePrefix(prefix)
        t = t.trim()
        return t.lowercase(Locale.ROOT)
    }

    /**
     * Validates [raw] against the [existing] commands. [ignoreId] lets an editing command keep
     * its own trigger.
     */
    fun validate(
        raw: String,
        existing: List<Command>,
        ignoreId: String? = null,
        prefix: String = "/"
    ): Result {
        val trigger = normalize(raw, prefix)
        if (trigger.isEmpty()) return Result.Error(Reason.EMPTY)
        if (trigger.any { it.isWhitespace() }) return Result.Error(Reason.HAS_SPACES)
        if (trigger.length > MAX_LENGTH) return Result.Error(Reason.TOO_LONG)
        if (!ALLOWED.matches(trigger)) return Result.Error(Reason.BAD_CHARACTERS)
        val clash = existing.any { it.id != ignoreId && it.trigger.lowercase(Locale.ROOT) == trigger }
        if (clash) return Result.Error(Reason.DUPLICATE)
        return Result.Ok(trigger)
    }

    fun describe(reason: Reason): String = when (reason) {
        Reason.EMPTY -> "Informe um comando."
        Reason.HAS_SPACES -> "O comando não pode conter espaços."
        Reason.BAD_CHARACTERS -> "Use apenas letras sem acento, números, _ e -."
        Reason.TOO_LONG -> "O comando deve ter no máximo $MAX_LENGTH caracteres."
        Reason.DUPLICATE -> "Já existe um comando com esse nome."
        Reason.PREFIX_ONLY -> "Digite algo depois do prefixo."
    }

    /** Suggests a free trigger derived from [base] (`bomdia`, `bomdia-2`, ...). */
    fun uniqueFrom(base: String, existing: List<Command>): String {
        val root = normalize(base.ifBlank { "comando" }).ifEmpty { "comando" }
            .let { candidate ->
                if (ALLOWED.matches(candidate)) candidate else candidate.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
                    .ifEmpty { "comando" }
            }
        val taken = existing.mapTo(HashSet()) { it.trigger.lowercase(Locale.ROOT) }
        if (root !in taken) return root
        var n = 2
        while ("$root-$n" in taken) n++
        return "$root-$n"
    }
}
