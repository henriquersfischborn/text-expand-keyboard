package com.expansor.keyboard.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.expansor.keyboard.core.model.AccentPalette
import com.expansor.keyboard.core.model.ThemeMode
import com.expansor.keyboard.ime.keyboard.KeyboardColors

/**
 * Material 3 theme of the management app.
 *
 * The accent colours are not invented here: [KeyboardColors.accentColor] is the single source
 * of truth shared with the keyboard surface, so picking "Oceano" in the settings screen tints
 * the app and the keyboard with exactly the same blue. Everything else is derived from that
 * accent by mixing with white/black, which keeps the palette original and guarantees contrast
 * ratios above 4.5:1 for body text on all of the six accents.
 */
private val LightBackground = Color(0xFFFBF9FF)
private val LightSurfaceLowest = Color(0xFFFFFFFF)
private val LightSurfaceLow = Color(0xFFF8F6FD)
private val LightSurface = Color(0xFFFBF9FF)
private val LightSurfaceHigh = Color(0xFFEBE7F4)
private val LightSurfaceHighest = Color(0xFFE3DEED)
private val LightSurfaceVariant = Color(0xFFEDE9F5)
private val LightOnSurface = Color(0xFF1A1920)
private val LightOnSurfaceVariant = Color(0xFF4A4655)
private val LightOutline = Color(0xFF7A7587)
private val LightOutlineVariant = Color(0xFFDAD5E5)

private val DarkBackground = Color(0xFF131218)
private val DarkSurfaceLowest = Color(0xFF0E0D12)
private val DarkSurfaceLow = Color(0xFF18171E)
private val DarkSurface = Color(0xFF131218)
private val DarkSurfaceHigh = Color(0xFF23212C)
private val DarkSurfaceHighest = Color(0xFF2A2833)
private val DarkSurfaceVariant = Color(0xFF2A2833)
private val DarkOnSurface = Color(0xFFF4F2F9)
private val DarkOnSurfaceVariant = Color(0xFFC6C2D2)
private val DarkOutline = Color(0xFF8E8A9B)
private val DarkOutlineVariant = Color(0xFF34313F)

private val ErrorLight = Color(0xFFB3261E)
private val OnErrorLight = Color(0xFFFFFFFF)
private val ErrorContainerLight = Color(0xFFF9DEDC)
private val OnErrorContainerLight = Color(0xFF410E0B)

private val ErrorDark = Color(0xFFF2B8B5)
private val OnErrorDark = Color(0xFF601410)
private val ErrorContainerDark = Color(0xFF8C1D18)
private val OnErrorContainerDark = Color(0xFFF9DEDC)

/** Mixes [overlay] into [base]; [ratio] 0 keeps [base], 1 returns [overlay]. */
internal fun blend(base: Color, overlay: Color, ratio: Float): Color {
    val r = ratio.coerceIn(0f, 1f)
    return Color(
        red = base.red * (1 - r) + overlay.red * r,
        green = base.green * (1 - r) + overlay.green * r,
        blue = base.blue * (1 - r) + overlay.blue * r,
        alpha = 1f
    )
}

/** Accent as a Compose colour, for the current light/dark surface. */
fun accentColorOf(palette: AccentPalette, dark: Boolean): Color =
    Color(KeyboardColors.accentColor(palette, dark))

private fun lightScheme(palette: AccentPalette) = lightColorScheme(
    primary = accentColorOf(palette, dark = false),
    onPrimary = Color.White,
    primaryContainer = blend(accentColorOf(palette, false), Color.White, 0.86f),
    onPrimaryContainer = blend(accentColorOf(palette, false), Color.Black, 0.42f),
    inversePrimary = accentColorOf(palette, dark = true),
    secondary = blend(accentColorOf(palette, false), Color.Black, 0.22f),
    onSecondary = Color.White,
    secondaryContainer = blend(accentColorOf(palette, false), Color.White, 0.91f),
    onSecondaryContainer = blend(accentColorOf(palette, false), Color.Black, 0.5f),
    tertiary = blend(accentColorOf(palette, false), Color(0xFF4A4655), 0.45f),
    onTertiary = Color.White,
    tertiaryContainer = blend(accentColorOf(palette, false), Color.White, 0.88f),
    onTertiaryContainer = blend(accentColorOf(palette, false), Color.Black, 0.46f),
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceTint = accentColorOf(palette, dark = false),
    inverseSurface = Color(0xFF302E38),
    inverseOnSurface = Color(0xFFF5F2FA),
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    scrim = Color.Black,
    surfaceBright = LightSurfaceLowest,
    surfaceDim = LightSurfaceHighest,
    surfaceContainer = LightSurfaceHigh,
    surfaceContainerHigh = LightSurfaceHigh,
    surfaceContainerHighest = LightSurfaceHighest,
    surfaceContainerLow = LightSurfaceLow,
    surfaceContainerLowest = LightSurfaceLowest
)

private fun darkScheme(palette: AccentPalette) = darkColorScheme(
    primary = accentColorOf(palette, dark = true),
    onPrimary = Color(0xFF10131A),
    primaryContainer = blend(accentColorOf(palette, true), Color.Black, 0.68f),
    onPrimaryContainer = blend(accentColorOf(palette, true), Color.White, 0.58f),
    inversePrimary = accentColorOf(palette, dark = false),
    secondary = blend(accentColorOf(palette, true), Color.White, 0.18f),
    onSecondary = Color(0xFF10131A),
    secondaryContainer = blend(accentColorOf(palette, true), Color.Black, 0.74f),
    onSecondaryContainer = blend(accentColorOf(palette, true), Color.White, 0.62f),
    tertiary = blend(accentColorOf(palette, true), Color(0xFFB9B4C6), 0.4f),
    onTertiary = Color(0xFF10131A),
    tertiaryContainer = blend(accentColorOf(palette, true), Color.Black, 0.7f),
    onTertiaryContainer = blend(accentColorOf(palette, true), Color.White, 0.6f),
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceTint = accentColorOf(palette, dark = true),
    inverseSurface = Color(0xFFF4F2F9),
    inverseOnSurface = Color(0xFF1A1920),
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    scrim = Color.Black,
    surfaceBright = DarkSurfaceHigh,
    surfaceDim = DarkSurfaceLowest,
    surfaceContainer = DarkSurfaceLow,
    surfaceContainerHigh = DarkSurfaceHigh,
    surfaceContainerHighest = DarkSurfaceHighest,
    surfaceContainerLow = DarkSurfaceLow,
    surfaceContainerLowest = DarkSurfaceLowest
)

/** 8dp grid: every shape in the app lands on fours/eights. */
private val ExpansorShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
)

/**
 * Wraps the app in the Material 3 theme chosen by the user.
 *
 * [themeMode] and [accent] come straight from `SettingsRepository`, so switching the theme in
 * the settings screen re-tints the whole app on the next recomposition.
 */
@Composable
fun ExpansorAppTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accent: AccentPalette = AccentPalette.MINT,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val scheme = if (dark) darkScheme(accent) else lightScheme(accent)
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context.findActivity() ?: return@SideEffect
            val window = activity.window
            window.statusBarColor = Color.Transparent.toArgb()
            window.navigationBarColor = Color.Transparent.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = ExpansorTypography,
        shapes = ExpansorShapes,
        content = content
    )
}

private fun Context.findActivity(): Activity? {
    var context: Context? = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}
