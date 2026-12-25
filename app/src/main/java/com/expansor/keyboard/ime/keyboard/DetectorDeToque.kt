package com.expansor.keyboard.ime.keyboard

import kotlin.math.max

/**
 * Decide qual tecla o dedo acertou — e garante que **alguma** tecla seja sempre acertada.
 *
 * Kotlin puro de propósito, sem nenhum `android.*`: o mesmo código que a `VistaDoTeclado` usa em
 * produção é varrido pixel a pixel pelos testes de JVM (`TesteDoDetectorDeToque`), sem emulador. O
 * teste de geometria que existia antes *reimplementava* esta aritmética, então um erro aqui não
 * aparecia nele — foi assim que a moldura morta de 9,57% da área passou despercebida.
 *
 * Duas regras, nesta ordem:
 *
 * 1. Um ponto dentro do retângulo da tecla, crescido em meio vão, acerta essa tecla. A folga é o que
 *    faz o vão entre duas teclas pertencer a uma delas (as bordas crescidas se encostam exatamente,
 *    então a primeira encontrada vence e o vão fica dividido ao meio).
 * 2. Se nenhuma tecla contém o ponto, vence a **mais próxima**. É o que impede o toque de ser
 *    descartado em silêncio nas margens da view (8,75 dp em volta, mais o recuo lateral da linha
 *    ASDF) — antes, `indiceDaTeclaEm` devolvia -1, `tratarPonteiroParaBaixo` jogava o ponteiro
 *    inteiro fora e o usuário via um teclado que simplesmente não responde, sem destaque e sem som.
 */
class DetectorDeToque(val areas: List<AreaDaTecla>) {

    /**
     * Uma tecla posicionada na grade, em pixels da própria view.
     *
     * Guarda a [tecla] e não só a posição: o estado de um dedo precisa sobreviver a um re-layout no
     * meio do gesto (a faixa de sugestões pode mudar de altura entre o DOWN e o UP), e um índice
     * posicional apontaria para outra tecla depois da reconstrução.
     */
    class AreaDaTecla(
        val esquerda: Float,
        val topo: Float,
        val direita: Float,
        val base: Float,
        val tecla: DefinicaoDeTecla,
        val linha: Int,
        val coluna: Int
    ) {
        /**
         * O espaçador é o recuo invisível da linha ASDF. Ele não digita, mas também não pode engolir
         * o toque: quem mira a coluna de `q` e cai no recuo espera digitar `a`.
         */
        val tocavel: Boolean get() = tecla.estilo != EstiloDaTecla.SPACER
    }

    /**
     * Índice da tecla sob (x, y), ou -1 quando não existe nenhuma tecla tocável (view ainda sem
     * tamanho). Linear sobre ~45 teclas: nanossegundos.
     *
     * [folgaHorizontal] e [folgaVertical] são meio vão entre teclas: o retângulo desenhado é o que o
     * olho vê, e o retângulo de toque o cresce exatamente até o meio do vão vizinho.
     */
    fun indiceEm(
        x: Float,
        y: Float,
        folgaHorizontal: Float = 0f,
        folgaVertical: Float = 0f
    ): Int {
        var melhor = -1
        var menorDistancia = Float.MAX_VALUE
        var menorDistanciaAoCentro = Float.MAX_VALUE
        for (i in areas.indices) {
            val area = areas[i]
            if (!area.tocavel) continue
            val folgaX = max(max(area.esquerda - x, x - area.direita), 0f)
            val folgaY = max(max(area.topo - y, y - area.base), 0f)

            // Regra 1: dentro da tecla crescida. A primeira vence, o que mantém o vão dividido ao
            // meio entre as duas vizinhas (a borda crescida de uma encosta na da outra).
            if (folgaX <= folgaHorizontal && folgaY <= folgaVertical) return i

            // Regra 2: a mais próxima, desempatada pela mais central. Sem isto, a moldura em volta
            // da grade e o recuo da linha ASDF devolveriam -1 e o toque morreria em silêncio.
            val distancia = folgaX * folgaX + folgaY * folgaY
            val aoCentro = distanciaAoCentro(area, x, y)
            if (distancia < menorDistancia || (distancia == menorDistancia && aoCentro < menorDistanciaAoCentro)) {
                menorDistancia = distancia
                menorDistanciaAoCentro = aoCentro
                melhor = i
            }
        }
        return melhor
    }

    private fun distanciaAoCentro(area: AreaDaTecla, x: Float, y: Float): Float {
        val dx = (area.esquerda + area.direita) / 2f - x
        val dy = (area.topo + area.base) / 2f - y
        return dx * dx + dy * dy
    }

    companion object {

        /**
         * Posiciona a grade. É a única implementação da fórmula do design
         * (`keyWidth = (width - 2*pad - (keys-1)*gap) / sumOfWeights`), usada tanto pela view quanto
         * pelos testes — duplicá-la no teste foi o que deixou o bug das margens passar.
         */
        fun construir(
            teclasPorLinha: List<List<DefinicaoDeTecla>>,
            metricas: MetricasDoTeclado
        ): DetectorDeToque {
            val areas = ArrayList<AreaDaTecla>(64)
            for (indiceDaLinha in teclasPorLinha.indices) {
                val linha = teclasPorLinha[indiceDaLinha]
                val pesoTotal = linha.sumOf { it.peso.toDouble() }.toFloat().coerceAtLeast(0.0001f)
                val disponivel = metricas.largura - 2 * metricas.margemLateral -
                    metricas.espaco * (linha.size - 1)
                if (disponivel <= 0f) continue
                val unidade = disponivel / pesoTotal
                var x = metricas.margemLateral
                val topo = metricas.margemSuperior +
                    indiceDaLinha * (metricas.alturaDaLinha + metricas.espacoEntreLinhas)
                for ((coluna, tecla) in linha.withIndex()) {
                    val larguraDaTecla = unidade * tecla.peso
                    areas.add(
                        AreaDaTecla(
                            esquerda = x,
                            topo = topo,
                            direita = x + larguraDaTecla,
                            base = topo + metricas.alturaDaLinha,
                            tecla = tecla,
                            linha = indiceDaLinha,
                            coluna = coluna
                        )
                    )
                    x += larguraDaTecla + metricas.espaco
                }
            }
            return DetectorDeToque(areas)
        }
    }
}
