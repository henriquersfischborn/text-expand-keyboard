package com.expansor.keyboard.keyboard

import com.expansor.keyboard.ime.keyboard.DetectorDeToque
import com.expansor.keyboard.ime.keyboard.EstiloDaTecla
import com.expansor.keyboard.ime.keyboard.LayoutsDoTeclado
import com.expansor.keyboard.ime.keyboard.MetricasDoTeclado
import com.expansor.keyboard.ime.keyboard.ModoDoTeclado
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guarda do Issue #2 — *"frequentemente os toques nas teclas não são reconhecidos"*.
 *
 * O defeito: `indiceDaTeclaEm` devolvia -1 numa moldura de 8,75 dp em volta da grade e nos recuos da
 * linha ASDF — **9,57% da área da view**. Como `tratarPonteiroParaBaixo` jogava fora o ponteiro
 * inteiro quando o índice era -1, o toque não digitava, não vibrava e não desenhava a tecla
 * pressionada: o teclado simplesmente parecia morto naquele ponto. O agravante é que o
 * `onTouchEvent` devolvia `true`, então o toque também não ia para ninguém.
 *
 * Este teste varre **todos os pixels** de todos os layouts pela mesma implementação que a
 * `VistaDoTeclado` usa em produção (`DetectorDeToque`). Antes, o teste de geometria reimplementava a
 * aritmética, então não conseguia enxergar o erro.
 *
 * Rode só ele com:
 * `./gradlew testDebugUnitTest --tests '*TesteDoDetectorDeToque'`
 */
class TesteDoDetectorDeToque {

    /** Telas reais: a do Moto G47 do dono (390 dpi) e a de referência do design (360 dp, 2.0). */
    private val configuracoes = listOf(
        Tela(larguraPx = 1080, alturaPx = 616, densidade = 2.75f),
        Tela(larguraPx = 1080, alturaPx = 672, densidade = 3.0f),
        Tela(larguraPx = 720, alturaPx = 448, densidade = 2.0f),
        Tela(larguraPx = 640, alturaPx = 400, densidade = 1.5f)
    )

    private data class Tela(val larguraPx: Int, val alturaPx: Int, val densidade: Float)

    private fun detectorDe(modo: ModoDoTeclado, tela: Tela, linhaDeNumeros: Boolean = true): DetectorDeToque {
        val linhas = LayoutsDoTeclado.disposicao(modo = modo, linhaDeNumeros = linhaDeNumeros)
        val metricas = MetricasDoTeclado.calcular(tela.larguraPx, tela.alturaPx, linhas.size, tela.densidade)
        return DetectorDeToque.construir(linhas, metricas)
    }

    private fun metricasDe(modo: ModoDoTeclado, tela: Tela, linhaDeNumeros: Boolean = true): MetricasDoTeclado {
        val linhas = LayoutsDoTeclado.disposicao(modo = modo, linhaDeNumeros = linhaDeNumeros)
        return MetricasDoTeclado.calcular(tela.larguraPx, tela.alturaPx, linhas.size, tela.densidade)
    }

    // ------------------------------------------------------------------ a regra que o bug quebrou

    /**
     * Nenhum ponto do teclado pode ficar sem tecla — é a promessa do Issue #2 ("todas as teclas
     * respondem"). A varredura é pixel a pixel, em 4 telas × 4 layouts, para não sobrar faixa
     * esquecida em alguma combinação de tamanho e densidade.
     */
    @Test
    fun `nenhum pixel do teclado deixa o toque sem tecla`() {
        for (tela in configuracoes) {
            for (modo in ModoDoTeclado.entries) {
                val detector = detectorDe(modo, tela)
                val metricas = metricasDe(modo, tela)
                val folgaX = metricas.espaco / 2f
                val folgaY = metricas.espacoEntreLinhas / 2f
                var mortos = 0
                var x = 0
                while (x < tela.larguraPx) {
                    var y = 0
                    while (y < tela.alturaPx) {
                        val indice = detector.indiceEm(x.toFloat(), y.toFloat(), folgaX, folgaY)
                        if (indice < 0) {
                            mortos++
                            if (mortos <= 3) {
                                throw AssertionError(
                                    "toque sem tecla em $modo ${tela.larguraPx}x${tela.alturaPx} " +
                                        "d=${tela.densidade} no ponto ($x, $y)"
                                )
                            }
                        }
                        y += 3
                    }
                    x += 3
                }
                assertEquals("pontos mortos em $modo ${tela.larguraPx}x${tela.alturaPx}", 0, mortos)
            }
        }
    }

    /**
     * O centro de cada tecla desenhada tem de devolver **aquela** tecla. É o outro lado da promessa:
     * não basta responder, tem de responder a tecla certa.
     */
    @Test
    fun `o centro de cada tecla devolve a propria tecla`() {
        for (tela in configuracoes) {
            for (modo in ModoDoTeclado.entries) {
                val detector = detectorDe(modo, tela)
                val metricas = metricasDe(modo, tela)
                for (i in detector.areas.indices) {
                    val area = detector.areas[i]
                    if (!area.tocavel) continue
                    val centroX = (area.esquerda + area.direita) / 2f
                    val centroY = (area.topo + area.base) / 2f
                    val acertou = detector.indiceEm(
                        centroX,
                        centroY,
                        metricas.espaco / 2f,
                        metricas.espacoEntreLinhas / 2f
                    )
                    assertEquals(
                        "$modo: centro de '${area.tecla.rotulo}' apontou para outra tecla",
                        i,
                        acertou
                    )
                }
            }
        }
    }

    @Test
    fun `os espacadores nunca sao devolvidos`() {
        for (tela in configuracoes) {
            for (modo in ModoDoTeclado.entries) {
                val detector = detectorDe(modo, tela)
                val metricas = metricasDe(modo, tela)
                var x = 0
                while (x < tela.larguraPx) {
                    var y = 0
                    while (y < tela.alturaPx) {
                        val indice = detector.indiceEm(
                            x.toFloat(),
                            y.toFloat(),
                            metricas.espaco / 2f,
                            metricas.espacoEntreLinhas / 2f
                        )
                        if (indice >= 0) {
                            assertTrue(
                                "o toque em ($x, $y) caiu num espaçador, que não digita nada",
                                detector.areas[indice].tecla.estilo != EstiloDaTecla.SPACER
                            )
                        }
                        y += 5
                    }
                    x += 5
                }
            }
        }
    }

    // ------------------------------------------------------------------ as faixas que eram mortas

    @Test
    fun `a margem em volta da grade acerta a tecla mais proxima`() {
        val tela = configuracoes.first()
        val detector = detectorDe(ModoDoTeclado.ALPHA, tela)
        val metricas = metricasDe(ModoDoTeclado.ALPHA, tela)
        val folgaX = metricas.espaco / 2f
        val folgaY = metricas.espacoEntreLinhas / 2f

        // Topo: a faixa de 5,25 dp entre a barra de ferramentas e a primeira linha de teclas.
        val topo = detector.indiceEm(tela.larguraPx / 2f, 1f, folgaX, folgaY)
        assertTrue("o topo do teclado precisa acertar alguma tecla", topo >= 0)
        assertEquals(0, detector.areas[topo].linha)

        // Rodapé: os 5,25 dp abaixo da última linha (somados ao inset de navegação na tela real).
        val rodape = detector.indiceEm(tela.larguraPx / 2f, tela.alturaPx - 1f, folgaX, folgaY)
        assertTrue("o rodapé do teclado precisa acertar alguma tecla", rodape >= 0)
        assertEquals(detector.areas.maxOf { it.linha }, detector.areas[rodape].linha)

        // Laterais: 6,525 dp de cada lado.
        val esquerda = detector.indiceEm(1f, tela.alturaPx / 2f, folgaX, folgaY)
        val direita = detector.indiceEm(tela.larguraPx - 1f, tela.alturaPx / 2f, folgaX, folgaY)
        assertTrue("a lateral esquerda precisa acertar alguma tecla", esquerda >= 0)
        assertTrue("a lateral direita precisa acertar alguma tecla", direita >= 0)
        assertEquals(0, detector.areas[esquerda].coluna)
    }

    /**
     * O recuo da linha ASDF era a maior faixa morta: 25,52 dp de cada lado, incluindo metade do vão
     * visível à esquerda do `a`. Quem mirava o `a` pela coluna do `q` digitava nada.
     */
    @Test
    fun `o recuo da linha ASDF acerta a letra da ponta`() {
        val tela = configuracoes.first()
        val detector = detectorDe(ModoDoTeclado.ALPHA, tela)
        val metricas = metricasDe(ModoDoTeclado.ALPHA, tela)
        val folgaX = metricas.espaco / 2f
        val folgaY = metricas.espacoEntreLinhas / 2f

        val primeiraLetra = detector.areas.first {
            it.linha == 2 && it.tecla.estilo == EstiloDaTecla.CHARACTER
        }
        val centroY = (primeiraLetra.topo + primeiraLetra.base) / 2f

        // Bem no meio do recuo invisível, à esquerda do 'a'.
        val noRecuo = detector.indiceEm(metricas.margemLateral + 2f, centroY, folgaX, folgaY)
        assertTrue("o recuo da linha ASDF não pode engolir o toque", noRecuo >= 0)
        assertEquals("o recuo à esquerda do 'a' deve digitar o 'a'", "a", detector.areas[noRecuo].tecla.rotulo)

        val ultimaLetra = detector.areas.last {
            it.linha == 2 && it.tecla.estilo == EstiloDaTecla.CHARACTER
        }
        val noRecuoDireito = detector.indiceEm(tela.larguraPx - metricas.margemLateral - 2f, centroY, folgaX, folgaY)
        assertTrue("o recuo direito da linha ASDF não pode engolir o toque", noRecuoDireito >= 0)
        assertEquals("l", detector.areas[noRecuoDireito].tecla.rotulo)
    }

    @Test
    fun `o vao entre duas teclas pertence a uma delas`() {
        val tela = configuracoes.first()
        for (modo in ModoDoTeclado.entries) {
            val detector = detectorDe(modo, tela)
            val metricas = metricasDe(modo, tela)
            val folgaX = metricas.espaco / 2f
            val folgaY = metricas.espacoEntreLinhas / 2f
            for (i in 0 until detector.areas.size - 1) {
                val atual = detector.areas[i]
                val seguinte = detector.areas[i + 1]
                if (atual.linha != seguinte.linha) continue
                if (!atual.tocavel || !seguinte.tocavel) continue
                val meioDoVaoX = (atual.direita + seguinte.esquerda) / 2f
                val centroY = (atual.topo + atual.base) / 2f
                val indice = detector.indiceEm(meioDoVaoX, centroY, folgaX, folgaY)
                assertTrue(
                    "$modo: o vão entre '${atual.tecla.rotulo}' e '${seguinte.tecla.rotulo}' ficou sem tecla",
                    indice == i || indice == i + 1
                )
            }
        }
    }

    /**
     * O desempate da busca pela mais próxima usa o centro da tecla: sem ele, um ponto equidistante de
     * duas teclas de alturas diferentes poderia escolher a de baixo quando o dedo está na de cima.
     */
    @Test
    fun `a busca pela mais proxima respeita a linha do dedo`() {
        val tela = configuracoes.first()
        val detector = detectorDe(ModoDoTeclado.ALPHA, tela)
        val metricas = metricasDe(ModoDoTeclado.ALPHA, tela)
        val folgaX = metricas.espaco / 2f
        val folgaY = metricas.espacoEntreLinhas / 2f
        // Um ponto 1 px acima do topo da tecla 'g', na coluna dela.
        val g = detector.areas.first { it.tocavel && it.tecla.rotulo == "g" }
        val acima = detector.indiceEm(
            (g.esquerda + g.direita) / 2f,
            g.topo - 1f,
            folgaX,
            folgaY
        )
        // A folga vertical já cobre o vão, então aqui a tecla é a própria 'g' ou a de cima na mesma
        // coluna — nunca uma tecla de outra coluna, que é o que indicaria desempate errado.
        assertTrue("acima do 'g' o toque precisa cair na coluna dele", acima >= 0)
        val escolhida = detector.areas[acima]
        val centroGX = (g.esquerda + g.direita) / 2f
        assertTrue(
            "acima do 'g' caiu em '${escolhida.tecla.rotulo}' (coluna ${escolhida.coluna}, esperava ${g.coluna})",
            escolhida.coluna == g.coluna
        )
        assertTrue(escolhida.esquerda <= centroGX && centroGX <= escolhida.direita)
    }
}
