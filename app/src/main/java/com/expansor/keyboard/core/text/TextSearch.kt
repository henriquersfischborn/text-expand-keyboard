package com.expansor.keyboard.core.text

import java.text.Normalizer
import java.util.Locale

/**
 * Accent- and case-insensitive text matching used by the command/clipboard searches.
 *
 * "Coração" matches "coracao", "SÃO" matches "sao". A single implementation keeps the keyboard
 * panels and the management app behaving the same way.
 */
object TextSearch {

    /** Lower-cases and strips diacritics. Cheap enough to run over a few hundred commands. */
    fun normalize(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        for (c in decomposed) {
            if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) sb.append(c)
        }
        return sb.toString().lowercase(Locale.ROOT)
    }

    fun matches(needle: String, vararg haystacks: String?): Boolean {
        val n = normalize(needle)
        if (n.isEmpty()) return true
        for (h in haystacks) {
            if (h != null && normalize(h).contains(n)) return true
        }
        return false
    }
}
