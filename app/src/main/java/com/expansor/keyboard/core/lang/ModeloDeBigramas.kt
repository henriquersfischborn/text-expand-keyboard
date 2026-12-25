package com.expansor.keyboard.core.lang

/**
 * Modelo "o que vem depois desta palavra", armazenado como dois arrays planos.
 *
 * O asset é `palavra1 palavra2<TAB>frequencia`. No carregamento, cada palavra é resolvida para o
 * seu índice no reservatório da trie e os pares são ordenados por (palavra anterior, frequência
 * DESC), de modo que os seguidores de uma palavra são um trecho contíguo de [seguidores]:
 * `inicios[i] until inicios[i + 1]`. Isso dá 8 bytes por bigrama em vez de um
 * `HashMap<String, IntArray>` (~150 bytes por entrada), e [preverProxima] é uma consulta à trie
 * mais uma cópia de array — nenhuma alocação além da lista devolvida.
 *
 * Uma palavra sem seguidores tem um trecho vazio; o modelo pode estar vazio quando os assets foram
 * gerados com `-SkipBigrams`.
 */
internal class ModeloDeBigramas private constructor(
    private val inicios: IntArray,
    private val seguidores: IntArray,
    private val contagens: IntArray
) {

    /** Quantidade de bigramas indexados (diagnóstico). */
    val quantidade: Int get() = seguidores.size

    fun estaVazio(): Boolean = seguidores.isEmpty()

    /** Seguidores da palavra [indiceDaPalavra] do reservatório, os melhores primeiro, no máximo [limite] deles. */
    fun seguidoresDe(indiceDaPalavra: Int, limite: Int, saida: IntArray): Int {
        if (indiceDaPalavra < 0 || indiceDaPalavra >= inicios.size - 1 || limite <= 0) return 0
        val de = inicios[indiceDaPalavra]
        val ate = inicios[indiceDaPalavra + 1]
        val contagem = minOf(ate - de, limite, saida.size)
        var i = 0
        while (i < contagem) {
            saida[i] = seguidores[de + i]
            i++
        }
        return contagem
    }

    /** Contagem bruta do bigrama, para diagnóstico e testes. */
    fun contagemPara(indiceDaPalavra: Int, seguidor: Int): Int {
        if (indiceDaPalavra < 0 || indiceDaPalavra >= inicios.size - 1) return 0
        var i = inicios[indiceDaPalavra]
        val ate = inicios[indiceDaPalavra + 1]
        while (i < ate) {
            if (seguidores[i] == seguidor) return contagens[i]
            i++
        }
        return 0
    }

    /** Uma entrada `anterior → seguinte`, como lida do asset. */
    internal data class Par(val anterior: Int, val seguinte: Int, val contagem: Int)

    companion object {
        private val VAZIO = ModeloDeBigramas(IntArray(1), IntArray(0), IntArray(0))

        fun vazio(): ModeloDeBigramas = VAZIO

        /**
         * Constrói o modelo a partir de [pares] para um vocabulário de [quantidadeDePalavras]
         * palavras. As entradas cujas palavras são desconhecidas (`anterior`/`seguinte` < 0) são
         * ignoradas.
         */
        fun construir(quantidadeDePalavras: Int, pares: List<Par>): ModeloDeBigramas {
            if (pares.isEmpty() || quantidadeDePalavras <= 0) return vazio()
            val validos = pares.filter {
                it.anterior in 0 until quantidadeDePalavras && it.seguinte in 0 until quantidadeDePalavras && it.contagem > 0
            }
            if (validos.isEmpty()) return vazio()

            val ordenados = validos.sortedWith(
                compareBy<Par> { it.anterior }.thenByDescending { it.contagem }.thenBy { it.seguinte }
            )
            val inicios = IntArray(quantidadeDePalavras + 1)
            val seguidores = IntArray(ordenados.size)
            val contagens = IntArray(ordenados.size)
            var posicao = 0
            for (i in 0 until quantidadeDePalavras) {
                inicios[i] = posicao
                while (posicao < ordenados.size && ordenados[posicao].anterior == i) {
                    seguidores[posicao] = ordenados[posicao].seguinte
                    contagens[posicao] = ordenados[posicao].contagem
                    posicao++
                }
            }
            inicios[quantidadeDePalavras] = posicao
            return ModeloDeBigramas(inicios, seguidores, contagens)
        }
    }
}
