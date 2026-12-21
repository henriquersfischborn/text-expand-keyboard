package com.expansor.keyboard.ime.keyboard

import android.graphics.Color
import com.expansor.keyboard.core.model.AccentPalette
import com.expansor.keyboard.core.model.ThemeMode

/**
 * Colour tokens of the keyboard surface and of its panels.
 *
 * The palette is original to Expansor: a soft, low-chroma surface so the letters stay the
 * highest-contrast elements on screen, with a single accent colour used for the action key,
 * the pressed state and the command highlights.
 */
data class KeyboardColors(
    val surface: Int,
    val keyBackground: Int,
    val keyPressed: Int,
    val functionKeyBackground: Int,
    val functionKeyPressed: Int,
    val spaceKeyBackground: Int,
    val spaceKeyPressed: Int,
    val actionKeyBackground: Int,
    val actionKeyPressed: Int,
    val actionKeyLabel: Int,
    val label: Int,
    val functionLabel: Int,
    val hintLabel: Int,
    val keyBorder: Int,
    val accent: Int,
    val onAccent: Int,
    val stripBackground: Int,
    val stripText: Int,
    val stripTextStrong: Int,
    val stripDivider: Int,
    val popupBackground: Int,
    val popupLabel: Int,
    val popupSelected: Int,
    val panelBackground: Int,
    val panelText: Int,
    val panelSecondary: Int,
    val isDark: Boolean
) {
    companion object {

        /** Accent colour (base) per palette. */
        fun accentColor(palette: AccentPalette, dark: Boolean): Int = when (palette) {
            AccentPalette.VIOLET -> if (dark) 0xFFA79BF2.toInt() else 0xFF5B4FC4.toInt()
            AccentPalette.MINT -> if (dark) 0xFF5AD3B0.toInt() else 0xFF128C74.toInt()
            AccentPalette.OCEAN -> if (dark) 0xFF6FB6F7.toInt() else 0xFF1668B0.toInt()
            AccentPalette.AMBER -> if (dark) 0xFFF0B44C.toInt() else 0xFF9A6100.toInt()
            AccentPalette.ROSE -> if (dark) 0xFFF38BAB.toInt() else 0xFFB02D55.toInt()
            AccentPalette.GRAPHITE -> if (dark) 0xFFB9BEBD.toInt() else 0xFF44494A.toInt()
        }

        fun light(palette: AccentPalette): KeyboardColors {
            val accent = accentColor(palette, dark = false)
            return KeyboardColors(
                surface = 0xFFEDECF3.toInt(),
                keyBackground = Color.WHITE,
                keyPressed = 0xFFE0DEEC.toInt(),
                functionKeyBackground = 0xFFD9D6EA.toInt(),
                functionKeyPressed = 0xFFC7C3DD.toInt(),
                spaceKeyBackground = Color.WHITE,
                spaceKeyPressed = 0xFFE0DEEC.toInt(),
                actionKeyBackground = 0xFFD9D6EA.toInt(),
                actionKeyPressed = 0xFFC7C3DD.toInt(),
                actionKeyLabel = 0xFF2A2838.toInt(),
                label = 0xFF1A1922.toInt(),
                functionLabel = 0xFF2A2838.toInt(),
                hintLabel = 0xFF6E6C7C.toInt(),
                keyBorder = 0x00000000,
                accent = accent,
                onAccent = Color.WHITE,
                stripBackground = 0xFFEDECF3.toInt(),
                stripText = 0xFF55536A.toInt(),
                stripTextStrong = 0xFF15141C.toInt(),
                stripDivider = 0xFFDFDCEA.toInt(),
                popupBackground = Color.WHITE,
                popupLabel = 0xFF1A1922.toInt(),
                popupSelected = accent,
                panelBackground = 0xFFF6F5FA.toInt(),
                panelText = 0xFF1A1922.toInt(),
                panelSecondary = 0xFF6E6C7C.toInt(),
                isDark = false
            )
        }

        fun dark(palette: AccentPalette): KeyboardColors {
            val accent = accentColor(palette, dark = true)
            return KeyboardColors(
                surface = 0xFF1B1B22.toInt(),
                keyBackground = 0xFF2E2E38.toInt(),
                keyPressed = 0xFF3E3E4A.toInt(),
                functionKeyBackground = 0xFF3B3A57.toInt(),
                functionKeyPressed = 0xFF4B4A6C.toInt(),
                spaceKeyBackground = 0xFF2E2E38.toInt(),
                spaceKeyPressed = 0xFF3E3E4A.toInt(),
                actionKeyBackground = 0xFF3B3A57.toInt(),
                actionKeyPressed = 0xFF4B4A6C.toInt(),
                actionKeyLabel = 0xFFF2F2F8.toInt(),
                label = 0xFFEAEAF0.toInt(),
                functionLabel = 0xFFEDEDF4.toInt(),
                hintLabel = 0xFFA9A9B8.toInt(),
                keyBorder = 0x00000000,
                accent = accent,
                onAccent = 0xFF12121A.toInt(),
                stripBackground = 0xFF1B1B22.toInt(),
                stripText = 0xFFB8B8C6.toInt(),
                stripTextStrong = 0xFFF0F0F6.toInt(),
                stripDivider = 0xFF2E2E38.toInt(),
                popupBackground = 0xFF3A3A48.toInt(),
                popupLabel = 0xFFF2F2F8.toInt(),
                popupSelected = accent,
                panelBackground = 0xFF181820.toInt(),
                panelText = 0xFFF2F2F8.toInt(),
                panelSecondary = 0xFF9C9CAC.toInt(),
                isDark = true
            )
        }

        fun forMode(mode: ThemeMode, palette: AccentPalette, systemDark: Boolean): KeyboardColors {
            val dark = when (mode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemDark
            }
            return if (dark) dark(palette) else light(palette)
        }

        private fun blend(base: Int, overlay: Int, ratio: Float): Int {
            val r = (Color.red(base) * (1 - ratio) + Color.red(overlay) * ratio).toInt()
            val g = (Color.green(base) * (1 - ratio) + Color.green(overlay) * ratio).toInt()
            val b = (Color.blue(base) * (1 - ratio) + Color.blue(overlay) * ratio).toInt()
            return Color.rgb(r, g, b)
        }
    }
}

/**
 * Geometry of the key grid, in pixels, derived from the view size on every layout pass.
 *
 * The formula is the one specified in the design document:
 * `keyWidth = (width - 2*sidePad - (keysInRow-1)*gap) / sumOfWeights`.
 */
data class KeyboardMetrics(
    val width: Int,
    val height: Int,
    val sidePad: Float,
    val gap: Float,
    val rowGap: Float,
    val topPad: Float,
    val bottomPad: Float,
    val rowHeight: Float,
    val cornerRadius: Float,
    val labelTextSize: Float,
    val functionLabelTextSize: Float,
    val hintTextSize: Float
) {
    companion object {
        // Measured from the reference screenshots (`ref-teclado-*`, 720x1600 px at density 2.0,
        // i.e. a 360 dp wide screen) and converted to dp:
        //
        //   margin around the grid ....... 17.5 px = 8.75 dp
        //   gap between keys (same row) ..  8.9 px = 4.45 dp
        //   gap between rows ............. 14.0 px = 7.0 dp
        //   key height (5 rows) .......... 73.0 px = 36.5 dp
        //   corner radius ................  8.0 px = 4.0 dp
        //   letter cap height ............ 32.0 px = 16.0 dp  (~22 dp font)
        //
        // The formula below is unchanged; only these measured values moved.
        const val SIDE_PAD_DP = 8.75f
        const val GAP_DP = 4.45f
        const val ROW_GAP_DP = 7f
        const val TOP_PAD_DP = 8.75f
        const val BOTTOM_PAD_DP = 8.75f
        const val CORNER_DP = 4f

        /** Reference letter labels are ~22 dp in 36.5 dp keys; the cap height is ~0.73 of the size. */
        private const val LABEL_RATIO = 0.60f

        fun compute(width: Int, height: Int, rows: Int, density: Float): KeyboardMetrics {
            val sidePad = SIDE_PAD_DP * density
            val gap = GAP_DP * density
            val rowGap = ROW_GAP_DP * density
            val topPad = TOP_PAD_DP * density
            val bottomPad = BOTTOM_PAD_DP * density
            val usableHeight = height - topPad - bottomPad - rowGap * (rows - 1)
            val rowHeight = (usableHeight / rows.coerceAtLeast(1)).coerceAtLeast(1f)
            val label = (rowHeight * LABEL_RATIO).coerceIn(13f * density, 28f * density)
            return KeyboardMetrics(
                width = width,
                height = height,
                sidePad = sidePad,
                gap = gap,
                rowGap = rowGap,
                topPad = topPad,
                bottomPad = bottomPad,
                rowHeight = rowHeight,
                cornerRadius = CORNER_DP * density,
                labelTextSize = label,
                functionLabelTextSize = label * 0.72f,
                hintTextSize = label * 0.47f
            )
        }
    }
}
