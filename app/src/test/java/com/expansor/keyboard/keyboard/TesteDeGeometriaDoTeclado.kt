package com.expansor.keyboard.keyboard

import com.expansor.keyboard.core.model.AlturaDoTeclado
import com.expansor.keyboard.ime.keyboard.AcaoDaTecla
import com.expansor.keyboard.ime.keyboard.DefinicaoDeTecla
import com.expansor.keyboard.ime.keyboard.EstiloDaTecla
import com.expansor.keyboard.ime.keyboard.IconeDeTecla
import com.expansor.keyboard.ime.keyboard.LayoutsDoTeclado
import com.expansor.keyboard.ime.keyboard.MetricasDoTeclado
import com.expansor.keyboard.ime.keyboard.ModoDoTeclado
import com.expansor.keyboard.ime.keyboard.TeclaEspecial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guarda de calibração do requisito *"o mais parecido possível com as capturas, principalmente no
 * tamanho e nas posições"*.
 *
 * Os números abaixo foram medidos com uma varredura de pixels das capturas do dono do projeto
 * (`ref-teclado-1/2/3`: 720x1600 px com densidade 2.0, ou seja, uma tela de 360 dp de largura) e
 * convertidos para pixels aqui na mesma densidade, de modo que as teclas, os vãos e as margens
 * deste teclado caem nos mesmos pixels do teclado do dono. O renderizador em si vive na
 * `VistaDoTeclado`; este teste reaplica a mesma aritmética (`MetricasDoTeclado` + os pesos das
 * linhas de `LayoutsDoTeclado`) porque essa geometria não pode sair do lugar.
 */
class TesteDeGeometriaDoTeclado {

    private val densidade = 2f
    private val larguraPx = 720 // tela de 360 dp de largura, como o aparelho do dono
    private val alturaPx = 224 * 2 // área das teclas do preset padrão (ver `alturaDaAreaDasTeclasDp`)

    // ---- medidos nas capturas de referência (px com densidade 2.0) ----
    private val teclaDeLetraDeReferencia = 60.5f
    private val espacoDeReferencia = 269f
    private val teclaLateralDeReferencia = 96f
    private val alturaDeLinhaDeReferencia = 73f

    private class Linha(val retangulos: List<Retangulo>, val teclas: List<DefinicaoDeTecla>, val unidade: Float)

    private class Retangulo(val esquerda: Float, val direita: Float) {
        val largura: Float get() = direita - esquerda
    }

    /** Espelha `VistaDoTeclado.calcularGeometria`. */
    private fun linhasDe(modo: ModoDoTeclado): List<Linha> {
        val metricas = MetricasDoTeclado.calcular(larguraPx, alturaPx, 5, densidade)
        return LayoutsDoTeclado.disposicao(modo = modo).map { linha ->
            val pesoTotal = linha.sumOf { it.peso.toDouble() }.toFloat()
            val disponivel = larguraPx - 2 * metricas.margemLateral - metricas.espaco * (linha.size - 1)
            val unidade = disponivel / pesoTotal
            var x = metricas.margemLateral
            val retangulos = linha.map { tecla ->
                val larguraDaTecla = unidade * tecla.peso
                Retangulo(x, x + larguraDaTecla).also { x += larguraDaTecla + metricas.espaco }
            }
            Linha(retangulos, linha, unidade)
        }
    }

    /** A área das teclas do preset padrão: o total menos a faixa de sugestões e a barra de ferramentas. */
    private fun alturaDaAreaDasTeclasDp(): Int = AlturaDoTeclado.COMPACTO.alturaDp - FAIXA_DP - BARRA_DP

    @Test
    fun `o preset padrao reproduz o tamanho do teclado de referencia`() {
        // Teclado de referência, medido: barra de ferramentas 34 dp + uma grade de teclas de
        // 8.75 (margem externa) + 5 x 36.5 (linhas) + 4 x 7 (vãos entre linhas) + 8.75 (margem externa).
        val areaDasTeclasDeReferenciaDp = 8.75f + 5 * 36.5f + 4 * 7f + 8.75f
        assertEquals(areaDasTeclasDeReferenciaDp, alturaDaAreaDasTeclasDp().toFloat(), 6f)

        // O total visível da referência (sem faixa de sugestões nas capturas) mais a faixa deste
        // projeto, que é o que o preset padrão precisa somar.
        assertEquals(34f + areaDasTeclasDeReferenciaDp + FAIXA_DP, AlturaDoTeclado.COMPACTO.alturaDp.toFloat(), 8f)
    }

    @Test
    fun `toda linha de todo layout usa a largura de tecla de letra da referencia`() {
        for (modo in ModoDoTeclado.entries) {
            for ((indice, linha) in linhasDe(modo).withIndex()) {
                // Uma unidade de peso é uma tecla de letra: 60,5 px nas capturas de referência, em
                // todas as páginas, e é isso que faz as teclas caírem nas mesmas colunas.
                assertEquals(
                    "$modo linha $indice: unidade de peso",
                    teclaDeLetraDeReferencia,
                    linha.unidade,
                    TOLERANCIA_PX
                )
            }
        }
    }

    @Test
    fun `a linha QWERTY comeca na margem de referencia e usa o vao de referencia`() {
        val metricas = MetricasDoTeclado.calcular(larguraPx, alturaPx, 5, densidade)
        assertEquals(17.5f, metricas.margemLateral, 0.5f)
        assertEquals(8.9f, metricas.espaco, 0.5f)
        assertEquals(14f, metricas.espacoEntreLinhas, 0.5f)
        val qwerty = linhasDe(ModoDoTeclado.ALPHA)[1]
        assertEquals(17.5f, qwerty.retangulos.first().esquerda, TOLERANCIA_PX)
        assertEquals(702.5f, qwerty.retangulos.last().direita, TOLERANCIA_PX)
    }

    @Test
    fun `a linha ASDF e centralizada em meia tecla, como na referencia`() {
        val asdf = linhasDe(ModoDoTeclado.ALPHA)[2]
        val letras = asdf.teclas.indices.filter { asdf.teclas[it].estilo == EstiloDaTecla.CHARACTER }
        assertEquals(9, letras.size)
        // Referência: a primeira tecla de letra em x=52 px, a última terminando em x=667 px.
        assertEquals(52f, asdf.retangulos[letras.first()].esquerda, TOLERANCIA_PX)
        assertEquals(667f, asdf.retangulos[letras.last()].direita, TOLERANCIA_PX)
    }

    @Test
    fun `a barra de espaco mantem a proporcao de largura da referencia`() {
        val inferior = linhasDe(ModoDoTeclado.ALPHA).last()
        val indiceDoEspaco = inferior.teclas.indexOfFirst { it.estilo == EstiloDaTecla.SPACE }
        val espaco = inferior.retangulos[indiceDoEspaco].largura
        assertEquals(espacoDeReferencia, espaco, TOLERANCIA_PX)
        // ~37 % da largura do teclado na tela de referência.
        assertEquals(0.374f, espaco / larguraPx, 0.01f)
    }

    @Test
    fun `as teclas laterais mantem a largura da referencia em todas as paginas`() {
        for (modo in ModoDoTeclado.entries) {
            val linhas = linhasDe(modo)
            // Toda linha cuja primeira tecla é uma tecla de função (shift, ?123, ABC, =\<) precisa casar.
            for (linha in linhas) {
                val primeira = linha.teclas.first()
                if (primeira.estilo != EstiloDaTecla.FUNCTION && primeira.estilo != EstiloDaTecla.ACTION) continue
                assertEquals("$modo tecla lateral", teclaLateralDeReferencia, linha.retangulos.first().largura, 2.5f)
            }
        }
    }

    @Test
    fun `a altura da linha e a altura de linha da referencia no preset padrao`() {
        val metricas = MetricasDoTeclado.calcular(larguraPx, alturaPx, 5, densidade)
        // 35,7 px em 448 px de área das teclas; a linha de referência tem 73 px porque a barra de
        // ferramentas dela não tem faixa de sugestões acima. Dois por cento mais baixo mantém o
        // teclado do mesmo tamanho.
        assertEquals(alturaDeLinhaDeReferencia, metricas.alturaDaLinha, 3f)
        // Letras: ~22 dp na referência (32 px de altura de maiúscula com densidade 2).
        assertTrue("rótulo ${metricas.tamanhoDoRotulo}", metricas.tamanhoDoRotulo in 40f..50f)
    }

    @Test
    fun `nenhuma tecla fica mais estreita que o minimo de acessibilidade depois da calibracao`() {
        // A tecla mais estreita do layout de referência é uma vírgula/ponto: uma tecla de letra.
        val inferior = linhasDe(ModoDoTeclado.ALPHA).last()
        val maisEstreita = inferior.retangulos.minOf { it.largura }
        assertTrue("tecla mais estreita $maisEstreita px", maisEstreita >= MINIMO_DE_ALVO_DP * densidade)
    }

    @Test
    fun `desligar o emoji remove a tecla e entrega a largura dela a barra de espaco`() {
        val comEmoji = LayoutsDoTeclado.disposicao(ModoDoTeclado.ALPHA, teclaDeEmoji = true).last()
        val semEmoji = LayoutsDoTeclado.disposicao(ModoDoTeclado.ALPHA, teclaDeEmoji = false).last()
        assertEquals(comEmoji.size, semEmoji.size + 1)
        assertTrue(semEmoji.none { it.rotulo.isEmpty() && it.icone == IconeDeTecla.EMOJI })
        val espacoCom = comEmoji.first { it.estilo == EstiloDaTecla.SPACE }
        val espacoSem = semEmoji.first { it.estilo == EstiloDaTecla.SPACE }
        assertTrue(espacoSem.peso > espacoCom.peso)
    }

    /**
     * BUG-054 — a tecla de letra manda sempre a **letra base**, mesmo desenhada em maiúscula.
     *
     * Quem decide a caixa é o motor de digitação, pelo estado dele. Quando a ação carregava a caixa
     * do rótulo, qualquer divergência entre o que a view desenhava e o que o motor acreditava
     * (um redesenho atrasado basta) mandava maiúsculas que o motor não tinha como rebaixar — e a
     * frase inteira saía em maiúscula.
     */
    @Test
    fun `a tecla de letra sempre carrega a letra base em minuscula`() {
        val semShift = LayoutsDoTeclado.disposicao(ModoDoTeclado.ALPHA, comShift = false)
        val comShift = LayoutsDoTeclado.disposicao(ModoDoTeclado.ALPHA, comShift = true)
        val letrasComShift = comShift.flatten().filter { it.estilo == EstiloDaTecla.CHARACTER && it.rotulo.length == 1 && it.rotulo[0].isUpperCase() }
        assertTrue("o layout com shift precisa desenhar letras maiúsculas", letrasComShift.isNotEmpty())
        assertEquals(
            "o layout com shift tem de ter a mesma grade do layout sem shift",
            semShift.flatten().size,
            comShift.flatten().size
        )
        for (tecla in letrasComShift) {
            assertEquals(
                "a tecla desenhada '${tecla.rotulo}' precisa mandar a letra base minúscula",
                tecla.rotulo.lowercase(),
                (tecla.acao as AcaoDaTecla.Texto).value
            )
        }
    }

    /**
     * O rótulo da tecla que abre o teclado numérico é desenhado em **duas linhas** (`12` sobre
     * `34`).
     *
     * Numa tecla de uma coluna só — 60,5 px de largura na referência, ~30 dp — os quatro dígitos
     * numa linha única não cabiam: o texto atravessava as bordas da tecla e aparecia por cima da
     * vizinha, que é o defeito que o dono relatou no aparelho dele. Duas linhas de dois dígitos
     * cabem com folga. A largura do dígito aqui é uma estimativa (0,57 em da fonte), porque medir
     * texto de verdade exige `Paint` e um emulador; serve para travar a ordem de grandeza.
     */
    @Test
    fun `a tecla do teclado numerico desenha 12 sobre 34 em duas linhas`() {
        val inferior = linhasDe(ModoDoTeclado.SYMBOLS_1).last()
        val indice = inferior.teclas.indexOfFirst {
            it.acao == AcaoDaTecla.Especial(TeclaEspecial.NUMERIC_PAD)
        }
        assertTrue("a página 1 de símbolos precisa ter a tecla do teclado numérico", indice >= 0)
        val linhas = inferior.teclas[indice].rotulo.split('\n')
        assertEquals("a tecla numérica é desenhada em duas linhas", listOf("12", "34"), linhas)

        val metricas = MetricasDoTeclado.calcular(larguraPx, alturaPx, 5, densidade)
        val larguraDoDigito = metricas.tamanhoDoRotuloDeFuncao * LARGURA_DO_DIGITO_EM
        val larguraDaTecla = inferior.retangulos[indice].largura
        for (linha in linhas) {
            assertTrue(
                "'$linha' não cabe em $larguraDaTecla px: ${linha.length * larguraDoDigito} px",
                linha.length * larguraDoDigito <= larguraDaTecla
            )
        }
        assertTrue(
            "quatro dígitos numa linha única é justamente o que não cabia na tecla",
            4 * larguraDoDigito > larguraDaTecla
        )
    }

    private companion object {
        /** Alturas da faixa de sugestões e da barra de ferramentas do `TecladoExpansor`. */
        const val FAIXA_DP = 40
        const val BARRA_DP = 34

        /** Meio dp na densidade de referência. */
        const val TOLERANCIA_PX = 2f

        /** Largura média de um dígito em `sans-serif-medium`, como fração do tamanho da fonte. */
        const val LARGURA_DO_DIGITO_EM = 0.57f

        /** Largura mínima de toque recomendada pelo Android para teclas (48 dp é para botões isolados). */
        const val MINIMO_DE_ALVO_DP = 28f
    }
}
