package com.expansor.keyboard.core.suggest

import kotlin.math.abs

/**
 * Edit distance and touch-typo geometry.
 *
 * Deliberately tiny and allocation-free (two int rows): this is called a handful of times per
 * keystroke on words of at most a few dozen characters.
 */
object TypoMath {

    /** Sentinel returned when the real distance is larger than the requested bound. */
    const val TOO_FAR = Int.MAX_VALUE

    /**
     * Optimal-string-alignment distance (Levenshtein plus adjacent transposition), bounded by
     * [max]: any result larger than [max] comes back as [TOO_FAR].
     */
    fun distance(a: String, b: String, max: Int = 2): Int {
        if (a == b) return 0
        val la = a.length
        val lb = b.length
        if (abs(la - lb) > max) return TOO_FAR
        if (la == 0) return if (lb <= max) lb else TOO_FAR
        if (lb == 0) return if (la <= max) la else TOO_FAR

        var twoBack = IntArray(lb + 1)
        var previous = IntArray(lb + 1) { it }
        var current = IntArray(lb + 1)

        for (i in 1..la) {
            current[0] = i
            var rowMin = current[0]
            val ca = a[i - 1]
            for (j in 1..lb) {
                val cost = if (ca == b[j - 1]) 0 else 1
                var value = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
                if (i > 1 && j > 1 && ca == b[j - 2] && a[i - 2] == b[j - 1]) {
                    value = minOf(value, twoBack[j - 2] + 1)
                }
                current[j] = value
                if (value < rowMin) rowMin = value
            }
            if (rowMin > max) return TOO_FAR
            val recycled = twoBack
            twoBack = previous
            previous = current
            current = recycled
        }
        val result = previous[lb]
        return if (result > max) TOO_FAR else result
    }

    /**
     * True when two characters are neighbours on a QWERTY keyboard (same row, one column apart,
     * or the column above/below).
     */
    fun areAdjacentKeys(a: Char, b: Char): Boolean {
        if (a == b) return false
        val key = a.lowercaseChar()
        val neighbours = NEIGHBOURS[key] ?: return false
        return neighbours.indexOf(b.lowercaseChar()) >= 0
    }

    /**
     * True when [typed] and [candidate] have the same length and every difference is a
     * substitution between neighbouring keys — the signature of a "fat finger" mistake.
     */
    fun isTouchTypo(typed: String, candidate: String): Boolean {
        if (typed.length != candidate.length || typed.isEmpty()) return false
        var differences = 0
        for (i in typed.indices) {
            val a = typed[i]
            val b = candidate[i]
            if (a == b) continue
            if (!areAdjacentKeys(a, b)) return false
            differences++
            if (differences > 2) return false
        }
        return differences in 1..2
    }

    private val NEIGHBOURS: Map<Char, String> = buildMap {
        // Three QWERTY letter rows. Columns are approximated: the geometry only has to say
        // "this key is next to that one", which is all a touch-typo heuristic needs.
        val rows = arrayOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        rows.forEachIndexed { rowIndex, row ->
            row.forEachIndexed { column, key ->
                val around = StringBuilder(6)
                if (column > 0) around.append(row[column - 1])
                if (column < row.length - 1) around.append(row[column + 1])
                for (otherIndex in intArrayOf(rowIndex - 1, rowIndex + 1)) {
                    if (otherIndex !in rows.indices) continue
                    val other = rows[otherIndex]
                    for (delta in intArrayOf(0, 1)) {
                        val index = column + delta
                        if (index in other.indices) around.append(other[index])
                    }
                }
                put(key, around.toString())
            }
        }
    }
}
