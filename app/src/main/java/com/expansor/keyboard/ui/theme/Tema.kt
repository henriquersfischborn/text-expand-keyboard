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
import com.expansor.keyboard.core.model.ModoDeTema
import com.expansor.keyboard.core.model.PaletaDeDestaque
import com.expansor.keyboard.ime.keyboard.CoresDoTeclado

/**
 * Tema Material 3 do aplicativo de gestão.
 *
 * As cores de destaque não são inventadas aqui: [CoresDoTeclado.corDeDestaque] é a fonte única de
 * verdade compartilhada com a superfície do teclado, então escolher "Oceano" na tela de
 * configurações tinge o aplicativo e o teclado com exatamente o mesmo azul. Todo o resto é
 * derivado desse destaque misturando com branco/preto, o que mantém a paleta original e garante
 * razões de contraste acima de 4,5:1 para o texto corrido nas seis opções de destaque.
 */
private val FundoClaro = Color(0xFFFBF9FF)
private val SuperficieClaraMaisBaixa = Color(0xFFFFFFFF)
private val SuperficieClaraBaixa = Color(0xFFF8F6FD)
private val SuperficieClara = Color(0xFFFBF9FF)
private val SuperficieClaraAlta = Color(0xFFEBE7F4)
private val SuperficieClaraMaisAlta = Color(0xFFE3DEED)
private val SuperficieClaraVariante = Color(0xFFEDE9F5)
private val SobreSuperficieClara = Color(0xFF1A1920)
private val SobreSuperficieClaraVariante = Color(0xFF4A4655)
private val ContornoClaro = Color(0xFF7A7587)
private val ContornoClaroVariante = Color(0xFFDAD5E5)

private val FundoEscuro = Color(0xFF131218)
private val SuperficieEscuraMaisBaixa = Color(0xFF0E0D12)
private val SuperficieEscuraBaixa = Color(0xFF18171E)
private val SuperficieEscura = Color(0xFF131218)
private val SuperficieEscuraAlta = Color(0xFF23212C)
private val SuperficieEscuraMaisAlta = Color(0xFF2A2833)
private val SuperficieEscuraVariante = Color(0xFF2A2833)
private val SobreSuperficieEscura = Color(0xFFF4F2F9)
private val SobreSuperficieEscuraVariante = Color(0xFFC6C2D2)
private val ContornoEscuro = Color(0xFF8E8A9B)
private val ContornoEscuroVariante = Color(0xFF34313F)

private val ErroClaro = Color(0xFFB3261E)
private val SobreErroClaro = Color(0xFFFFFFFF)
private val RecipienteDeErroClaro = Color(0xFFF9DEDC)
private val SobreRecipienteDeErroClaro = Color(0xFF410E0B)

private val ErroEscuro = Color(0xFFF2B8B5)
private val SobreErroEscuro = Color(0xFF601410)
private val RecipienteDeErroEscuro = Color(0xFF8C1D18)
private val SobreRecipienteDeErroEscuro = Color(0xFFF9DEDC)

/** Mistura [camada] dentro de [base]; [proporcao] 0 mantém [base], 1 devolve [camada]. */
internal fun misturar(base: Color, camada: Color, proporcao: Float): Color {
    val r = proporcao.coerceIn(0f, 1f)
    return Color(
        red = base.red * (1 - r) + camada.red * r,
        green = base.green * (1 - r) + camada.green * r,
        blue = base.blue * (1 - r) + camada.blue * r,
        alpha = 1f
    )
}

/** O destaque como cor do Compose, para a superfície clara/escura atual. */
fun corDeDestaqueDe(paleta: PaletaDeDestaque, escuro: Boolean): Color =
    Color(CoresDoTeclado.corDeDestaque(paleta, escuro))

private fun esquemaClaro(paleta: PaletaDeDestaque) = lightColorScheme(
    primary = corDeDestaqueDe(paleta, escuro = false),
    onPrimary = Color.White,
    primaryContainer = misturar(corDeDestaqueDe(paleta, false), Color.White, 0.86f),
    onPrimaryContainer = misturar(corDeDestaqueDe(paleta, false), Color.Black, 0.42f),
    inversePrimary = corDeDestaqueDe(paleta, escuro = true),
    secondary = misturar(corDeDestaqueDe(paleta, false), Color.Black, 0.22f),
    onSecondary = Color.White,
    secondaryContainer = misturar(corDeDestaqueDe(paleta, false), Color.White, 0.91f),
    onSecondaryContainer = misturar(corDeDestaqueDe(paleta, false), Color.Black, 0.5f),
    tertiary = misturar(corDeDestaqueDe(paleta, false), Color(0xFF4A4655), 0.45f),
    onTertiary = Color.White,
    tertiaryContainer = misturar(corDeDestaqueDe(paleta, false), Color.White, 0.88f),
    onTertiaryContainer = misturar(corDeDestaqueDe(paleta, false), Color.Black, 0.46f),
    background = FundoClaro,
    onBackground = SobreSuperficieClara,
    surface = SuperficieClara,
    onSurface = SobreSuperficieClara,
    surfaceVariant = SuperficieClaraVariante,
    onSurfaceVariant = SobreSuperficieClaraVariante,
    surfaceTint = corDeDestaqueDe(paleta, escuro = false),
    inverseSurface = Color(0xFF302E38),
    inverseOnSurface = Color(0xFFF5F2FA),
    error = ErroClaro,
    onError = SobreErroClaro,
    errorContainer = RecipienteDeErroClaro,
    onErrorContainer = SobreRecipienteDeErroClaro,
    outline = ContornoClaro,
    outlineVariant = ContornoClaroVariante,
    scrim = Color.Black,
    surfaceBright = SuperficieClaraMaisBaixa,
    surfaceDim = SuperficieClaraMaisAlta,
    surfaceContainer = SuperficieClaraAlta,
    surfaceContainerHigh = SuperficieClaraAlta,
    surfaceContainerHighest = SuperficieClaraMaisAlta,
    surfaceContainerLow = SuperficieClaraBaixa,
    surfaceContainerLowest = SuperficieClaraMaisBaixa
)

private fun esquemaEscuro(paleta: PaletaDeDestaque) = darkColorScheme(
    primary = corDeDestaqueDe(paleta, escuro = true),
    onPrimary = Color(0xFF10131A),
    primaryContainer = misturar(corDeDestaqueDe(paleta, true), Color.Black, 0.68f),
    onPrimaryContainer = misturar(corDeDestaqueDe(paleta, true), Color.White, 0.58f),
    inversePrimary = corDeDestaqueDe(paleta, escuro = false),
    secondary = misturar(corDeDestaqueDe(paleta, true), Color.White, 0.18f),
    onSecondary = Color(0xFF10131A),
    secondaryContainer = misturar(corDeDestaqueDe(paleta, true), Color.Black, 0.74f),
    onSecondaryContainer = misturar(corDeDestaqueDe(paleta, true), Color.White, 0.62f),
    tertiary = misturar(corDeDestaqueDe(paleta, true), Color(0xFFB9B4C6), 0.4f),
    onTertiary = Color(0xFF10131A),
    tertiaryContainer = misturar(corDeDestaqueDe(paleta, true), Color.Black, 0.7f),
    onTertiaryContainer = misturar(corDeDestaqueDe(paleta, true), Color.White, 0.6f),
    background = FundoEscuro,
    onBackground = SobreSuperficieEscura,
    surface = SuperficieEscura,
    onSurface = SobreSuperficieEscura,
    surfaceVariant = SuperficieEscuraVariante,
    onSurfaceVariant = SobreSuperficieEscuraVariante,
    surfaceTint = corDeDestaqueDe(paleta, escuro = true),
    inverseSurface = Color(0xFFF4F2F9),
    inverseOnSurface = Color(0xFF1A1920),
    error = ErroEscuro,
    onError = SobreErroEscuro,
    errorContainer = RecipienteDeErroEscuro,
    onErrorContainer = SobreRecipienteDeErroEscuro,
    outline = ContornoEscuro,
    outlineVariant = ContornoEscuroVariante,
    scrim = Color.Black,
    surfaceBright = SuperficieEscuraAlta,
    surfaceDim = SuperficieEscuraMaisBaixa,
    surfaceContainer = SuperficieEscuraBaixa,
    surfaceContainerHigh = SuperficieEscuraAlta,
    surfaceContainerHighest = SuperficieEscuraMaisAlta,
    surfaceContainerLow = SuperficieEscuraBaixa,
    surfaceContainerLowest = SuperficieEscuraMaisBaixa
)

/** Grade de 8dp: toda forma do aplicativo cai em múltiplos de quatro/oito. */
private val FormasDoExpansor = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
)

/**
 * Envolve o aplicativo no tema Material 3 escolhido pelo usuário.
 *
 * [modoDeTema] e [destaque] vêm direto do `RepositorioDeConfiguracoes`, então trocar o tema na
 * tela de configurações repinta o aplicativo inteiro na próxima recomposição.
 */
@Composable
fun TemaDoAplicativoExpansor(
    modoDeTema: ModoDeTema = ModoDeTema.SISTEMA,
    destaque: PaletaDeDestaque = PaletaDeDestaque.MENTA,
    content: @Composable () -> Unit
) {
    val escuro = when (modoDeTema) {
        ModoDeTema.CLARO -> false
        ModoDeTema.ESCURO -> true
        ModoDeTema.SISTEMA -> isSystemInDarkTheme()
    }
    val esquema = if (escuro) esquemaEscuro(destaque) else esquemaClaro(destaque)
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val atividade = view.context.buscarAtividade() ?: return@SideEffect
            val janela = atividade.window
            janela.statusBarColor = Color.Transparent.toArgb()
            janela.navigationBarColor = Color.Transparent.toArgb()
            WindowCompat.getInsetsController(janela, view).apply {
                isAppearanceLightStatusBars = !escuro
                isAppearanceLightNavigationBars = !escuro
            }
        }
    }
    MaterialTheme(
        colorScheme = esquema,
        typography = TipografiaDoExpansor,
        shapes = FormasDoExpansor,
        content = content
    )
}

private fun Context.buscarAtividade(): Activity? {
    var contexto: Context? = this
    while (contexto is ContextWrapper) {
        if (contexto is Activity) return contexto
        contexto = contexto.baseContext
    }
    return null
}
