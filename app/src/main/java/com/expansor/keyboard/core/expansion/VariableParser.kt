package com.expansor.keyboard.core.expansion

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * One `{{variable}}` found inside a command body.
 *
 * [key] is the case-insensitive identity used for storage/lookup, [displayName] is the
 * spelling of the first occurrence (what the form shows to the user), [defaultValue] comes
 * from the `{{name=default}}` syntax.
 */
data class VariableSpec(
    val key: String,
    val displayName: String,
    val defaultValue: String? = null,
    val builtin: Boolean = false
)

/**
 * Parser/renderer for the `{{variable}}` template language.
 *
 * Rules (deliberately simple so a non-programmer can use it):
 *  * `{{nome}}`            -> user-provided value.
 *  * `{{nome=Henrique}}`   -> user-provided value, pre-filled with "Henrique".
 *  * `{{ nome }}`          -> whitespace around the name is ignored.
 *  * `{{data}}`, `{{hora}}`, `{{ano}}`, `{{dia_semana}}`, `{{data_hora}}`, `{{saudacao}}`
 *                          -> resolved automatically by the keyboard, never asked.
 *  * Anything that does not match the name grammar is left untouched, so a literal
 *    `{{` in the text survives.
 *
 * Variable names may contain letters (including accented ones), digits, `_` and `-`,
 * must start with a letter or `_`, and are limited to 32 characters.
 */
object VariableParser {

    /** Built-in variables, in the order they are documented to the user. */
    val BUILTIN_NAMES: Set<String> = linkedSetOf(
        "data", "data_hora", "hora", "ano", "dia_semana", "saudacao"
    )

    private val NAME_PATTERN = Regex("^[\\p{L}_][\\p{L}0-9_-]{0,31}$")

    /**
     * Extracts the variables of [template] in order of first appearance, de-duplicated by
     * [VariableSpec.key]. Built-ins are included so callers can decide to hide them.
     */
    fun extract(template: String): List<VariableSpec> {
        val out = LinkedHashMap<String, VariableSpec>()
        var i = 0
        while (i < template.length - 1) {
            if (template[i] != '{' || template[i + 1] != '{') {
                i++
                continue
            }
            val close = template.indexOf("}}", i + 2)
            if (close < 0) break
            val inner = template.substring(i + 2, close)
            val spec = parseInner(inner)
            if (spec == null) {
                i += 2
                continue
            }
            out.putIfAbsent(spec.key, spec)
            i = close + 2
        }
        return out.values.toList()
    }

    /** Only the variables the user must fill (built-ins excluded). */
    fun extractInputs(template: String): List<VariableSpec> =
        extract(template).filter { !it.builtin }

    private fun parseInner(inner: String): VariableSpec? {
        val trimmed = inner.trim()
        if (trimmed.isEmpty()) return null
        val eq = trimmed.indexOf('=')
        val rawName = if (eq >= 0) trimmed.substring(0, eq).trim() else trimmed
        val rawDefault = if (eq >= 0) trimmed.substring(eq + 1) else null
        if (!NAME_PATTERN.matches(rawName)) return null
        val key = rawName.lowercase(Locale.ROOT)
        return VariableSpec(
            key = key,
            displayName = rawName,
            defaultValue = rawDefault,
            builtin = key in BUILTIN_NAMES
        )
    }

    /**
     * Renders [template] with [values] (keyed by [VariableSpec.key]; a lookup with the raw
     * display name also works) plus the built-ins for [now].
     *
     * Missing values fall back to the declared default, then to an empty string. The original
     * template is never mutated and accents/emojis/newlines are preserved byte for byte.
     */
    fun render(
        template: String,
        values: Map<String, String>,
        language: String = "pt_BR",
        now: LocalDateTime = LocalDateTime.now()
    ): String {
        val builtins = builtinsFor(now, language)
        val normalized = values.mapKeys { it.key.trim().lowercase(Locale.ROOT) }
        val sb = StringBuilder(template.length + 32)
        var i = 0
        while (i < template.length) {
            if (i < template.length - 1 && template[i] == '{' && template[i + 1] == '{') {
                val close = template.indexOf("}}", i + 2)
                if (close >= 0) {
                    val spec = parseInner(template.substring(i + 2, close))
                    if (spec != null) {
                        // A value the user explicitly cleared is a value: it wins over the
                        // default the command was written with (`{{nome=Ana}}` + empty field
                        // used to come back as "Ana").
                        val displayKey = spec.displayName.lowercase(Locale.ROOT)
                        val providedKey = when {
                            normalized.containsKey(spec.key) -> spec.key
                            normalized.containsKey(displayKey) -> displayKey
                            else -> null
                        }
                        val replacement = when {
                            providedKey != null -> normalized[providedKey].orEmpty()
                            else -> builtins[spec.key] ?: spec.defaultValue ?: ""
                        }
                        sb.append(replacement)
                        i = close + 2
                        continue
                    }
                }
            }
            sb.append(template[i])
            i++
        }
        return sb.toString()
    }

    /** Values of the automatic variables at [now], localized by [language]. */
    fun builtinsFor(now: LocalDateTime, language: String): Map<String, String> {
        val locale = if (language.startsWith("en")) Locale.US else Locale.forLanguageTag("pt-BR")
        val date = DateTimeFormatter.ofPattern("dd/MM/yyyy", locale).format(now)
        val dateEn = DateTimeFormatter.ofPattern("MM/dd/yyyy", locale).format(now)
        val time = DateTimeFormatter.ofPattern("HH:mm", locale).format(now)
        val dayName = now.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
        val greeting = when (now.hour) {
            in 5..11 -> if (locale == Locale.US) "Good morning" else "Bom dia"
            in 12..17 -> if (locale == Locale.US) "Good afternoon" else "Boa tarde"
            else -> if (locale == Locale.US) "Good evening" else "Boa noite"
        }
        val primaryDate = if (locale == Locale.US) dateEn else date
        return mapOf(
            "data" to primaryDate,
            "data_hora" to "$primaryDate $time",
            "hora" to time,
            "ano" to now.year.toString(),
            "dia_semana" to dayName,
            "saudacao" to greeting
        )
    }
}
