package com.expansor.keyboard.ui

import java.text.Normalizer
import java.util.Locale

/**
 * Accent- and case-insensitive search used by the command list and the personal dictionary.
 *
 * "BomDia", "bomdia" and "bomdiá" all normalise to `bomdia`, so the user does not have to
 * remember whether a command was written with an accent — triggers cannot contain accents in
 * the first place, but names and bodies can.
 */
object TextSearch {

    private val DIACRITICS = Regex("\\p{M}+")

    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(DIACRITICS, "")
            .lowercase(Locale.ROOT)

    /** True when every whitespace-separated token of [query] appears in [haystack]. */
    fun matches(haystack: String, query: String): Boolean {
        val needle = normalize(query).trim()
        if (needle.isEmpty()) return true
        val normalizedHaystack = normalize(haystack)
        return needle.split(' ').filter { it.isNotEmpty() }.all { normalizedHaystack.contains(it) }
    }
}
