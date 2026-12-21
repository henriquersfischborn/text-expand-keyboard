package com.expansor.keyboard.core.expansion

import com.expansor.keyboard.core.model.Command
import java.util.Locale

/**
 * Detects the command token the user is typing and resolves it against the command list.
 *
 * Detection rules:
 *  * the token must start with the configured prefix (default `/`);
 *  * the character before the prefix must be a boundary (start of field, whitespace, or one of
 *    `(`, `[`, `{`, `"`, `'`, `-`, `:` followed by a space) — so `https://x/bomdia` and
 *    `and/or` are never treated as commands;
 *  * the token body may only contain `a-z 0-9 _ -`;
 *  * matching is case-insensitive.
 *
 * Ambiguity policy: a shorter command (`/bom`) never blocks a longer one (`/bomdia`). The
 * matcher returns every prefix match and marks the exact match separately; the IME only ever
 * expands on an exact, complete match.
 */
object CommandTokenDetector {

    data class Token(
        /** Text without the prefix, in the original case. */
        val trigger: String,
        /** Index in the inspected text where the prefix starts. */
        val startIndex: Int
    ) {
        /** Length of the whole `/command` string. */
        val fullLength: Int get() = trigger.length + 1
    }

    private val TOKEN_CHARS = Regex("[\\p{L}0-9_-]+$")

    /**
     * Extracts the command token that ends at the cursor of [textBeforeCursor].
     * Returns null when the cursor is not inside a plausible command.
     */
    fun detect(textBeforeCursor: CharSequence, prefix: String): Token? {
        if (prefix.isEmpty()) return null
        if (textBeforeCursor.length < prefix.length + 1) return null
        val end = textBeforeCursor.length
        // Find the start of the trailing run of allowed characters.
        var start = end
        while (start > 0 && isTriggerChar(textBeforeCursor[start - 1])) start--
        if (start == end) return null
        val prefixStart = start - prefix.length
        if (prefixStart < 0) return null
        if (!textBeforeCursor.startsWith(prefix, prefixStart)) {
            // The user may have typed the prefix directly against a word ("x/bomdia"),
            // which is a URL path, not a command.
            return null
        }
        if (prefixStart > 0) {
            val before = textBeforeCursor[prefixStart - 1]
            if (!isBoundary(before)) return null
        }
        val trigger = textBeforeCursor.subSequence(start, end).toString()
        if (trigger.isEmpty()) return null
        return Token(trigger, prefixStart)
    }

    /**
     * Characters a trigger may contain: exactly the set `TriggerValidator` accepts, so a token
     * that can never match a command (`/não`) is never treated as one while it is being typed.
     */
    private fun isTriggerChar(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-'

    private fun isBoundary(c: Char): Boolean =
        c.isWhitespace() || c == '(' || c == '[' || c == '{' || c == '"' || c == '\''

    /**
     * Given raw typed text, returns the fully typed trigger (`/bomdia` -> `bomdia`) or null when
     * the typed chars cannot be a trigger at all (e.g. contain an accent).
     */
    fun typedTrigger(textBeforeCursor: CharSequence, prefix: String): String? =
        detect(textBeforeCursor, prefix)
            ?.trigger
            ?.lowercase(Locale.ROOT)
            ?.takeIf { t -> t.isNotEmpty() && t.all { isTriggerChar(it) } }
}

/**
 * Index over the user's commands, rebuilt only when the command list or the prefix changes.
 * Lookups are O(1) for the exact match and O(k) for prefix suggestions.
 */
class CommandIndex(
    commands: List<Command>,
    prefix: String
) {
    private val byTrigger: Map<String, Command>
    private val sorted: List<Command>
    val prefix: String = prefix

    init {
        val enabled = commands.filter { it.enabled }
        byTrigger = enabled.associateBy { it.trigger.lowercase(Locale.ROOT) }
        // Longest triggers first so prefix matching is stable and the list is deterministic.
        sorted = enabled.sortedWith(
            compareByDescending<Command> { it.favorite }
                .thenByDescending { it.trigger.length }
                .thenBy { it.trigger }
        )
    }

    val size: Int get() = byTrigger.size

    fun exact(typedTrigger: String): Command? =
        byTrigger[typedTrigger.lowercase(Locale.ROOT)]

    /** Commands whose trigger starts with [typedTrigger], best-first. */
    fun prefixMatches(typedTrigger: String, limit: Int = 6): List<Command> {
        if (typedTrigger.isEmpty()) return emptyList()
        val needle = typedTrigger.lowercase(Locale.ROOT)
        val out = ArrayList<Command>(limit)
        for (c in sorted) {
            if (c.trigger.startsWith(needle)) {
                out.add(c)
                if (out.size >= limit) break
            }
        }
        return out
    }

    /**
     * Whether the typed token is a strict prefix of some longer command — used to avoid
     * expanding or autocorrecting while the user is still typing a longer command.
     */
    fun isPrefixOfLonger(typedTrigger: String): Boolean {
        val needle = typedTrigger.lowercase(Locale.ROOT)
        if (needle.isEmpty()) return false
        return sorted.any { it.trigger.length > needle.length && it.trigger.startsWith(needle) }
    }
}
