package com.expansor.keyboard.core.suggest

import kotlin.math.abs

/**
 * Distância de edição e geometria de erro de digitação.
 *
 * Deliberadamente minúsculo e sem alocação (duas linhas de int): isto é chamado algumas poucas
 * vezes por tecla pressionada, sobre palavras de no máximo algumas dezenas de caracteres.
 */
object CalculoDeErros {

    /** Sentinela devolvida quando a distância real é maior do que o limite pedido. */
    const val LONGE_DEMAIS = Int.MAX_VALUE

    /**
     * Distância de alinhamento ótimo de strings (Levenshtein mais transposição de adjacentes),
     * limitada por [limite]: qualquer resultado maior que [limite] volta como [LONGE_DEMAIS].
     */
    fun distancia(a: String, b: String, limite: Int = 2): Int {
        if (a == b) return 0
        val tamanhoA = a.length
        val tamanhoB = b.length
        if (abs(tamanhoA - tamanhoB) > limite) return LONGE_DEMAIS
        if (tamanhoA == 0) return if (tamanhoB <= limite) tamanhoB else LONGE_DEMAIS
        if (tamanhoB == 0) return if (tamanhoA <= limite) tamanhoA else LONGE_DEMAIS

        var duasAtras = IntArray(tamanhoB + 1)
        var anterior = IntArray(tamanhoB + 1) { it }
        var atual = IntArray(tamanhoB + 1)

        for (i in 1..tamanhoA) {
            atual[0] = i
            var minimoDaLinha = atual[0]
            val caractereA = a[i - 1]
            for (j in 1..tamanhoB) {
                val custo = if (caractereA == b[j - 1]) 0 else 1
                var valor = minOf(anterior[j] + 1, atual[j - 1] + 1, anterior[j - 1] + custo)
                if (i > 1 && j > 1 && caractereA == b[j - 2] && a[i - 2] == b[j - 1]) {
                    valor = minOf(valor, duasAtras[j - 2] + 1)
                }
                atual[j] = valor
                if (valor < minimoDaLinha) minimoDaLinha = valor
            }
            if (minimoDaLinha > limite) return LONGE_DEMAIS
            val reciclado = duasAtras
            duasAtras = anterior
            anterior = atual
            atual = reciclado
        }
        val resultado = anterior[tamanhoB]
        return if (resultado > limite) LONGE_DEMAIS else resultado
    }

    /**
     * Verdadeiro quando dois caracteres são vizinhos num teclado QWERTY (mesma linha, uma coluna
     * de distância, ou a coluna de cima/baixo).
     */
    fun saoTeclasVizinhas(a: Char, b: Char): Boolean {
        if (a == b) return false
        val tecla = a.lowercaseChar()
        val vizinhas = VIZINHAS[tecla] ?: return false
        return vizinhas.indexOf(b.lowercaseChar()) >= 0
    }

    /**
     * Verdadeiro quando [digitada] e [candidata] têm o mesmo comprimento e toda diferença é uma
     * substituição entre teclas vizinhas — a assinatura do erro de "dedo gordo".
     */
    fun ehErroDeToque(digitada: String, candidata: String): Boolean {
        if (digitada.length != candidata.length || digitada.isEmpty()) return false
        var diferencas = 0
        for (i in digitada.indices) {
            val a = digitada[i]
            val b = candidata[i]
            if (a == b) continue
            if (!saoTeclasVizinhas(a, b)) return false
            diferencas++
            if (diferencas > 2) return false
        }
        return diferencas in 1..2
    }

    private val VIZINHAS: Map<Char, String> = buildMap {
        // Três linhas de letras do QWERTY. As colunas são aproximadas: a geometria só precisa
        // dizer "esta tecla fica ao lado daquela", que é tudo o que uma heurística de erro de
        // digitação precisa.
        val linhas = arrayOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        linhas.forEachIndexed { indiceDaLinha, linha ->
            linha.forEachIndexed { coluna, tecla ->
                val aoRedor = StringBuilder(6)
                if (coluna > 0) aoRedor.append(linha[coluna - 1])
                if (coluna < linha.length - 1) aoRedor.append(linha[coluna + 1])
                for (indiceVizinho in intArrayOf(indiceDaLinha - 1, indiceDaLinha + 1)) {
                    if (indiceVizinho !in linhas.indices) continue
                    val linhaVizinha = linhas[indiceVizinho]
                    for (deslocamento in intArrayOf(0, 1)) {
                        val indice = coluna + deslocamento
                        if (indice in linhaVizinha.indices) aoRedor.append(linhaVizinha[indice])
                    }
                }
                put(tecla, aoRedor.toString())
            }
        }
    }
}
