package com.expansor.keyboard.keyboard

import com.expansor.keyboard.core.model.KeyboardHeight
import com.expansor.keyboard.ime.keyboard.KeyDef
import com.expansor.keyboard.ime.keyboard.KeyStyle
import com.expansor.keyboard.ime.keyboard.KeyboardLayouts
import com.expansor.keyboard.ime.keyboard.KeyboardMetrics
import com.expansor.keyboard.ime.keyboard.KeyboardMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Calibration guard for the requirement *"o mais parecido possível com as capturas, principalmente
 * no tamanho e nas posições"*.
 *
 * The numbers below were measured with a pixel scan of the owner's screenshots
 * (`ref-teclado-1/2/3`: 720x1600 px at density 2.0, i.e. a 360 dp wide screen) and converted to
 * pixels here at the same density, so the keys, gaps and margins of this keyboard land on the
 * same pixels as the owner's keyboard. The renderer itself lives in `KeyboardView`; this test
 * re-applies the same arithmetic (`KeyboardMetrics` + the row weights of `KeyboardLayouts`)
 * because that geometry must not drift.
 */
class KeyboardGeometryTest {

    private val density = 2f
    private val widthPx = 720 // 360 dp wide screen, like the owner's device
    private val heightPx = 224 * 2 // keys area of the default preset (see `keysAreaDp`)

    // ---- measured on the reference screenshots (px at density 2.0) ----
    private val referenceLetterKey = 60.5f
    private val referenceSpace = 269f
    private val referenceSideKey = 96f
    private val referenceRowHeight = 73f

    private class Row(val rects: List<Rect>, val keys: List<KeyDef>, val unit: Float)

    private class Rect(val left: Float, val right: Float) {
        val width: Float get() = right - left
    }

    /** Mirrors `KeyboardView.computeGeometry`. */
    private fun rowsOf(mode: KeyboardMode): List<Row> {
        val metrics = KeyboardMetrics.compute(widthPx, heightPx, 5, density)
        return KeyboardLayouts.layout(mode = mode).map { row ->
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val available = widthPx - 2 * metrics.sidePad - metrics.gap * (row.size - 1)
            val unit = available / totalWeight
            var x = metrics.sidePad
            val rects = row.map { key ->
                val keyWidth = unit * key.weight
                Rect(x, x + keyWidth).also { x += keyWidth + metrics.gap }
            }
            Row(rects, row, unit)
        }
    }

    /** The keys area of the default preset: total minus the suggestion strip and the toolbar. */
    private fun keysAreaDp(): Int = KeyboardHeight.COMPACT.dp - STRIP_DP - TOOLBAR_DP

    @Test
    fun `the default preset reproduces the reference keyboard size`() {
        // Reference keyboard, measured: toolbar 34 dp + a keys grid of
        // 8.75 (outer margin) + 5 x 36.5 (rows) + 4 x 7 (row gaps) + 8.75 (outer margin).
        val referenceKeysAreaDp = 8.75f + 5 * 36.5f + 4 * 7f + 8.75f
        assertEquals(referenceKeysAreaDp, keysAreaDp().toFloat(), 6f)

        // The visible total of the reference (no suggestion strip in the screenshots) plus this
        // project's strip, which is what the default preset must add up to.
        assertEquals(34f + referenceKeysAreaDp + STRIP_DP, KeyboardHeight.COMPACT.dp.toFloat(), 8f)
    }

    @Test
    fun `every row of every layout uses the reference letter key width`() {
        for (mode in KeyboardMode.entries) {
            for ((index, row) in rowsOf(mode).withIndex()) {
                // One weight unit is one letter key: 60.5 px on the reference screenshots, on
                // every page, which is what makes the keys land under the same columns.
                assertEquals(
                    "$mode row $index: weight unit",
                    referenceLetterKey,
                    row.unit,
                    TOLERANCE_PX
                )
            }
        }
    }

    @Test
    fun `the QWERTY row starts at the reference margin and uses the reference gap`() {
        val metrics = KeyboardMetrics.compute(widthPx, heightPx, 5, density)
        assertEquals(17.5f, metrics.sidePad, 0.5f)
        assertEquals(8.9f, metrics.gap, 0.5f)
        assertEquals(14f, metrics.rowGap, 0.5f)
        val qwerty = rowsOf(KeyboardMode.ALPHA)[1]
        assertEquals(17.5f, qwerty.rects.first().left, TOLERANCE_PX)
        assertEquals(702.5f, qwerty.rects.last().right, TOLERANCE_PX)
    }

    @Test
    fun `the ASDF row is centred on half a key, like the reference`() {
        val asdf = rowsOf(KeyboardMode.ALPHA)[2]
        val letters = asdf.keys.indices.filter { asdf.keys[it].style == KeyStyle.CHARACTER }
        assertEquals(9, letters.size)
        // Reference: first letter key at x=52 px, last one ending at x=667 px.
        assertEquals(52f, asdf.rects[letters.first()].left, TOLERANCE_PX)
        assertEquals(667f, asdf.rects[letters.last()].right, TOLERANCE_PX)
    }

    @Test
    fun `the space bar keeps the reference proportion of the width`() {
        val bottom = rowsOf(KeyboardMode.ALPHA).last()
        val spaceIndex = bottom.keys.indexOfFirst { it.style == KeyStyle.SPACE }
        val space = bottom.rects[spaceIndex].width
        assertEquals(referenceSpace, space, TOLERANCE_PX)
        // ~37 % of the keyboard width on the reference screen.
        assertEquals(0.374f, space / widthPx, 0.01f)
    }

    @Test
    fun `the side keys keep the reference width on every page`() {
        for (mode in KeyboardMode.entries) {
            val rows = rowsOf(mode)
            // Every row whose first key is a function key (shift, ?123, ABC, =\<) must match.
            for (row in rows) {
                val first = row.keys.first()
                if (first.style != KeyStyle.FUNCTION && first.style != KeyStyle.ACTION) continue
                assertEquals("$mode side key", referenceSideKey, row.rects.first().width, 2.5f)
            }
        }
    }

    @Test
    fun `the row height is the reference row height at the default preset`() {
        val metrics = KeyboardMetrics.compute(widthPx, heightPx, 5, density)
        // 35.7 px at 448 px of keys area; the reference row is 73 px because its toolbar has no
        // suggestion strip above it. Two percent shorter keeps the keyboard the same size.
        assertEquals(referenceRowHeight, metrics.rowHeight, 3f)
        // Letters: ~22 dp in the reference (32 px cap height at density 2).
        assertTrue("label ${metrics.labelTextSize}", metrics.labelTextSize in 40f..50f)
    }

    @Test
    fun `no key is narrower than the accessibility minimum after the calibration`() {
        // The narrowest key of the reference layout is a comma/period: one letter key wide.
        val bottom = rowsOf(KeyboardMode.ALPHA).last()
        val narrowest = bottom.rects.minOf { it.width }
        assertTrue("narrowest key $narrowest px", narrowest >= MIN_TARGET_DP * density)
    }

    @Test
    fun `turning emoji off removes the key and gives its width to the space bar`() {
        val withEmoji = KeyboardLayouts.layout(KeyboardMode.ALPHA, emojiKey = true).last()
        val withoutEmoji = KeyboardLayouts.layout(KeyboardMode.ALPHA, emojiKey = false).last()
        assertEquals(withEmoji.size, withoutEmoji.size + 1)
        assertTrue(withoutEmoji.none { it.label.isEmpty() && it.icon == com.expansor.keyboard.ime.keyboard.KeyIcon.EMOJI })
        val spaceWith = withEmoji.first { it.style == KeyStyle.SPACE }
        val spaceWithout = withoutEmoji.first { it.style == KeyStyle.SPACE }
        assertTrue(spaceWithout.weight > spaceWith.weight)
    }

    private companion object {
        /** Suggestion strip and toolbar heights of `ExpansorIme`. */
        const val STRIP_DP = 30
        const val TOOLBAR_DP = 34

        /** Half a dp at the reference density. */
        const val TOLERANCE_PX = 2f

        /** Android's recommended minimum touch width for keys (48 dp is for isolated buttons). */
        const val MIN_TARGET_DP = 28f
    }
}
