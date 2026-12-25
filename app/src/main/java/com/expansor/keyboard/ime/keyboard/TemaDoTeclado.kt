package com.expansor.keyboard.ime.keyboard

import android.graphics.Color
import com.expansor.keyboard.core.model.PaletaDeDestaque
import com.expansor.keyboard.core.model.ModoDeTema

/**
 * Tokens de cor da superfície do teclado e dos seus painéis.
 *
 * A paleta é original do Expansor: uma superfície suave, de croma baixo, para que as letras
 * continuem sendo os elementos de maior contraste na tela, com uma única cor de destaque usada na
 * tecla de ação, no estado pressionado e nos realces de comando.
 */
data class CoresDoTeclado(
    val superficie: Int,
    val fundoDaTecla: Int,
    val teclaPressionada: Int,
    val fundoDaTeclaDeFuncao: Int,
    val teclaDeFuncaoPressionada: Int,
    val fundoDaBarraDeEspaco: Int,
    val barraDeEspacoPressionada: Int,
    val fundoDaTeclaDeAcao: Int,
    val teclaDeAcaoPressionada: Int,
    val rotuloDaTeclaDeAcao: Int,
    val rotulo: Int,
    val rotuloDeFuncao: Int,
    val rotuloDeDica: Int,
    val bordaDaTecla: Int,
    val destaque: Int,
    val sobreDestaque: Int,
    val fundoDaFaixa: Int,
    val textoDaFaixa: Int,
    val textoForteDaFaixa: Int,
    val divisorDaFaixa: Int,
    val fundoDoPopup: Int,
    val rotuloDoPopup: Int,
    val popupSelecionado: Int,
    val fundoDoPainel: Int,
    val textoDoPainel: Int,
    val textoSecundarioDoPainel: Int,
    val ehEscuro: Boolean
) {
    companion object {

        /** Cor de destaque (base) de cada paleta. */
        fun corDeDestaque(paleta: PaletaDeDestaque, escuro: Boolean): Int = when (paleta) {
            PaletaDeDestaque.VIOLETA -> if (escuro) 0xFFA79BF2.toInt() else 0xFF5B4FC4.toInt()
            PaletaDeDestaque.MENTA -> if (escuro) 0xFF5AD3B0.toInt() else 0xFF128C74.toInt()
            PaletaDeDestaque.OCEANO -> if (escuro) 0xFF6FB6F7.toInt() else 0xFF1668B0.toInt()
            PaletaDeDestaque.AMBAR -> if (escuro) 0xFFF0B44C.toInt() else 0xFF9A6100.toInt()
            PaletaDeDestaque.ROSA -> if (escuro) 0xFFF38BAB.toInt() else 0xFFB02D55.toInt()
            PaletaDeDestaque.GRAFITE -> if (escuro) 0xFFB9BEBD.toInt() else 0xFF44494A.toInt()
        }

        fun clara(paleta: PaletaDeDestaque): CoresDoTeclado {
            val destaque = corDeDestaque(paleta, escuro = false)
            return CoresDoTeclado(
                superficie = 0xFFEDECF3.toInt(),
                fundoDaTecla = Color.WHITE,
                teclaPressionada = 0xFFE0DEEC.toInt(),
                fundoDaTeclaDeFuncao = 0xFFD9D6EA.toInt(),
                teclaDeFuncaoPressionada = 0xFFC7C3DD.toInt(),
                fundoDaBarraDeEspaco = Color.WHITE,
                barraDeEspacoPressionada = 0xFFE0DEEC.toInt(),
                fundoDaTeclaDeAcao = 0xFFD9D6EA.toInt(),
                teclaDeAcaoPressionada = 0xFFC7C3DD.toInt(),
                rotuloDaTeclaDeAcao = 0xFF2A2838.toInt(),
                rotulo = 0xFF1A1922.toInt(),
                rotuloDeFuncao = 0xFF2A2838.toInt(),
                rotuloDeDica = 0xFF6E6C7C.toInt(),
                bordaDaTecla = 0x00000000,
                destaque = destaque,
                sobreDestaque = Color.WHITE,
                fundoDaFaixa = 0xFFEDECF3.toInt(),
                textoDaFaixa = 0xFF55536A.toInt(),
                textoForteDaFaixa = 0xFF15141C.toInt(),
                divisorDaFaixa = 0xFFDFDCEA.toInt(),
                fundoDoPopup = Color.WHITE,
                rotuloDoPopup = 0xFF1A1922.toInt(),
                popupSelecionado = destaque,
                fundoDoPainel = 0xFFF6F5FA.toInt(),
                textoDoPainel = 0xFF1A1922.toInt(),
                textoSecundarioDoPainel = 0xFF6E6C7C.toInt(),
                ehEscuro = false
            )
        }

        fun escura(paleta: PaletaDeDestaque): CoresDoTeclado {
            val destaque = corDeDestaque(paleta, escuro = true)
            return CoresDoTeclado(
                superficie = 0xFF1B1B22.toInt(),
                fundoDaTecla = 0xFF2E2E38.toInt(),
                teclaPressionada = 0xFF3E3E4A.toInt(),
                fundoDaTeclaDeFuncao = 0xFF3B3A57.toInt(),
                teclaDeFuncaoPressionada = 0xFF4B4A6C.toInt(),
                fundoDaBarraDeEspaco = 0xFF2E2E38.toInt(),
                barraDeEspacoPressionada = 0xFF3E3E4A.toInt(),
                fundoDaTeclaDeAcao = 0xFF3B3A57.toInt(),
                teclaDeAcaoPressionada = 0xFF4B4A6C.toInt(),
                rotuloDaTeclaDeAcao = 0xFFF2F2F8.toInt(),
                rotulo = 0xFFEAEAF0.toInt(),
                rotuloDeFuncao = 0xFFEDEDF4.toInt(),
                rotuloDeDica = 0xFFA9A9B8.toInt(),
                bordaDaTecla = 0x00000000,
                destaque = destaque,
                sobreDestaque = 0xFF12121A.toInt(),
                fundoDaFaixa = 0xFF1B1B22.toInt(),
                textoDaFaixa = 0xFFB8B8C6.toInt(),
                textoForteDaFaixa = 0xFFF0F0F6.toInt(),
                divisorDaFaixa = 0xFF2E2E38.toInt(),
                fundoDoPopup = 0xFF3A3A48.toInt(),
                rotuloDoPopup = 0xFFF2F2F8.toInt(),
                popupSelecionado = destaque,
                fundoDoPainel = 0xFF181820.toInt(),
                textoDoPainel = 0xFFF2F2F8.toInt(),
                textoSecundarioDoPainel = 0xFF9C9CAC.toInt(),
                ehEscuro = true
            )
        }

        fun paraModo(modo: ModoDeTema, paleta: PaletaDeDestaque, sistemaEscuro: Boolean): CoresDoTeclado {
            val escuro = when (modo) {
                ModoDeTema.ESCURO -> true
                ModoDeTema.CLARO -> false
                ModoDeTema.SISTEMA -> sistemaEscuro
            }
            return if (escuro) escura(paleta) else clara(paleta)
        }

        private fun misturar(base: Int, sobreposicao: Int, proporcao: Float): Int {
            val r = (Color.red(base) * (1 - proporcao) + Color.red(sobreposicao) * proporcao).toInt()
            val g = (Color.green(base) * (1 - proporcao) + Color.green(sobreposicao) * proporcao).toInt()
            val b = (Color.blue(base) * (1 - proporcao) + Color.blue(sobreposicao) * proporcao).toInt()
            return Color.rgb(r, g, b)
        }
    }
}

/**
 * Geometria da grade de teclas, em pixels, derivada do tamanho da view a cada passagem de layout.
 *
 * A fórmula é a especificada no documento de design:
 * `keyWidth = (width - 2*sidePad - (keysInRow-1)*gap) / sumOfWeights`.
 */
data class MetricasDoTeclado(
    val largura: Int,
    val altura: Int,
    val margemLateral: Float,
    val espaco: Float,
    val espacoEntreLinhas: Float,
    val margemSuperior: Float,
    val margemInferior: Float,
    val alturaDaLinha: Float,
    val raioDoCanto: Float,
    val tamanhoDoRotulo: Float,
    val tamanhoDoRotuloDeFuncao: Float,
    val tamanhoDaDica: Float
) {
    companion object {
        // Medidos a partir das capturas de tela de referência (`ref-teclado-*`, 720x1600 px com
        // densidade 2.0, ou seja, uma tela de 360 dp de largura) e convertidos para dp:
        //
        //   margem em volta da grade ..... 17,5 px = 8,75 dp
        //   vão entre teclas (mesma linha)  8,9 px = 4,45 dp
        //   vão entre linhas ............ 14,0 px = 7,0 dp
        //   altura da tecla (5 linhas) ... 73,0 px = 36,5 dp
        //   raio do canto ................  8,0 px = 4,0 dp
        //   altura da maiúscula ......... 32,0 px = 16,0 dp  (fonte de ~22 dp)
        //
        // A fórmula abaixo não mudou; apenas estes valores medidos foram atualizados.
        const val MARGEM_LATERAL_DP = 8.75f
        const val ESPACO_DP = 4.45f
        const val ESPACO_ENTRE_LINHAS_DP = 7f
        const val MARGEM_SUPERIOR_DP = 8.75f
        const val MARGEM_INFERIOR_DP = 8.75f
        const val RAIO_DO_CANTO_DP = 4f

        /** Os rótulos de letra da referência têm ~22 dp em teclas de 36,5 dp; a altura da maiúscula é ~0,73 do tamanho. */
        private const val PROPORCAO_DO_ROTULO = 0.60f

        fun calcular(largura: Int, altura: Int, linhas: Int, densidade: Float): MetricasDoTeclado {
            val margemLateral = MARGEM_LATERAL_DP * densidade
            val espaco = ESPACO_DP * densidade
            val espacoEntreLinhas = ESPACO_ENTRE_LINHAS_DP * densidade
            val margemSuperior = MARGEM_SUPERIOR_DP * densidade
            val margemInferior = MARGEM_INFERIOR_DP * densidade
            val alturaUtil = altura - margemSuperior - margemInferior - espacoEntreLinhas * (linhas - 1)
            val alturaDaLinha = (alturaUtil / linhas.coerceAtLeast(1)).coerceAtLeast(1f)
            val rotulo = (alturaDaLinha * PROPORCAO_DO_ROTULO).coerceIn(13f * densidade, 28f * densidade)
            return MetricasDoTeclado(
                largura = largura,
                altura = altura,
                margemLateral = margemLateral,
                espaco = espaco,
                espacoEntreLinhas = espacoEntreLinhas,
                margemSuperior = margemSuperior,
                margemInferior = margemInferior,
                alturaDaLinha = alturaDaLinha,
                raioDoCanto = RAIO_DO_CANTO_DP * densidade,
                tamanhoDoRotulo = rotulo,
                tamanhoDoRotuloDeFuncao = rotulo * 0.72f,
                tamanhoDaDica = rotulo * 0.47f
            )
        }
    }
}
