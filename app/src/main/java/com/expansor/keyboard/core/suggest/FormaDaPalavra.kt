package com.expansor.keyboard.core.suggest

import com.expansor.keyboard.core.text.RegrasDeTexto
import java.text.Normalizer
import java.util.Locale

/** Como o usuário capitalizou a palavra que está sendo digitada. */
enum class PadraoDeCaixa {
    /** `casa` */
    MINUSCULA,

    /** `Casa` */
    TITULO,

    /** `CASA` — nunca autocorrigida, mas as completações a imitam. */
    MAIUSCULA,

    /** `iPhone`, `McDonald` — grafias deliberadas, nunca tocadas. */
    MISTO
}

/**
 * Auxiliares de caixa, acento e forma da palavra, compartilhados por
 * [ProvedorDeSugestoesDoMotor] e [MotorDeAutocorrecaoPorPolitica].
 *
 * Tudo aqui é função pura sobre uma string curta e aloca pouco: roda dentro do caminho crítico da
 * digitação (cada tecla monta um pedido de sugestão).
 */
object FormaDaPalavra {

    /** Forma em minúsculas e sem acentos usada em todas as comparações de distância. */
    fun normalizar(texto: String): String = removerAcentos(texto.lowercase(Locale.ROOT))

    /**
     * Remove os acentos (`ção` -> `cao`). Strings ASCII voltam como vieram, então o caso comum
     * não aloca nada.
     */
    fun removerAcentos(texto: String): String {
        var ehAscii = true
        for (c in texto) {
            if (c.code >= 0x80) {
                ehAscii = false
                break
            }
        }
        if (ehAscii) return texto
        val decomposto = Normalizer.normalize(texto, Normalizer.Form.NFD)
        val saida = StringBuilder(decomposto.length)
        var i = 0
        while (i < decomposto.length) {
            val c = decomposto[i]
            // Descarta as marcas combinantes, mantém todo o resto.
            if (c.code !in 0x0300..0x036F) saida.append(c)
            i++
        }
        return saida.toString()
    }

    /** Verdadeiro quando o texto traz pelo menos um acento (`ação` -> true, `voce` -> false). */
    fun temAcentos(texto: String): Boolean = removerAcentos(texto) != texto

    /** Padrão de capitalização de uma palavra, ignorando dígitos e pontuação. */
    fun padraoDe(palavra: String): PadraoDeCaixa {
        var viuLetra = false
        var primeiraMaiuscula = false
        var viuMaiuscula = false
        var viuMinuscula = false
        for (c in palavra) {
            if (!c.isLetter()) continue
            if (!viuLetra) {
                primeiraMaiuscula = c.isUpperCase()
                viuLetra = true
            }
            if (c.isUpperCase()) viuMaiuscula = true else if (c.isLowerCase()) viuMinuscula = true
        }
        if (!viuLetra || !viuMaiuscula) return PadraoDeCaixa.MINUSCULA
        if (!viuMinuscula) return PadraoDeCaixa.MAIUSCULA
        return if (primeiraMaiuscula) PadraoDeCaixa.TITULO else PadraoDeCaixa.MISTO
    }

    /** Reaplica a capitalização do usuário a uma candidata do dicionário. */
    fun aplicarEm(candidata: String, padrao: PadraoDeCaixa): String = when (padrao) {
        PadraoDeCaixa.MAIUSCULA -> candidata.uppercase(Locale.ROOT)
        PadraoDeCaixa.TITULO -> if (candidata.isEmpty()) {
            candidata
        } else {
            candidata[0].uppercaseChar().toString() + candidata.substring(1)
        }
        PadraoDeCaixa.MINUSCULA, PadraoDeCaixa.MISTO -> candidata
    }

    /** Número de letras (acentos incluídos) em [texto]. */
    fun contarLetras(texto: String): Int {
        var n = 0
        for (c in texto) if (c.isLetter()) n++
        return n
    }

    /**
     * Verdadeiro quando a string poderia ser uma palavra que o usuário está de fato digitando:
     * pelo menos [minimoDeLetras] letras e apenas letras mais os separadores internos `'` e `-`.
     */
    fun ehPalavraSimples(palavra: String, minimoDeLetras: Int = 2): Boolean {
        var letras = 0
        for (c in palavra) {
            when {
                c.isLetter() -> letras++
                c == '\'' || c == '\u2019' || c == '-' -> Unit
                else -> return false
            }
        }
        return letras >= minimoDeLetras
    }

    /**
     * Verdadeiro quando [abreviacao] pode ser obtida apagando caracteres de [palavra] (`hj` em
     * `hoje`).
     */
    fun ehSubsequencia(abreviacao: String, palavra: String): Boolean {
        if (abreviacao.isEmpty() || abreviacao.length >= palavra.length) return false
        var i = 0
        for (c in palavra) {
            if (i < abreviacao.length && abreviacao[i] == c) i++
            if (i == abreviacao.length) return true
        }
        return false
    }

    /**
     * A palavra que termina imediatamente antes de [antes], pulando separadores à direita.
     *
     * `"Olá mundo "` -> `"mundo"`. Isto complementa [RegrasDeTexto.palavraAntesDaUltima], que devolve
     * null assim que o cursor está depois do espaço que fechou a palavra anterior.
     */
    fun ultimaPalavraAntesDe(antes: CharSequence): String? {
        var fim = antes.length
        while (fim > 0 && !RegrasDeTexto.ehCaractereInternoDePalavra(antes[fim - 1])) fim--
        if (fim == 0) return null
        var inicio = fim
        while (inicio > 0 && RegrasDeTexto.ehCaractereInternoDePalavra(antes[inicio - 1])) inicio--
        if (inicio == fim) return null
        return antes.subSequence(inicio, fim).toString()
    }

    /**
     * Índice onde começa a palavra que [RegrasDeTexto.palavraAntesDaUltima] devolve para [antes], ou 0.
     *
     * O motor de autocorreção enxerga o texto *antes da palavra sendo confirmada*, enquanto a faixa
     * de sugestões enxerga o texto *incluindo a palavra sendo digitada*; os dois precisam saber onde
     * a palavra anterior começa para distinguir início de frase de meio de frase.
     */
    fun inicioDaPalavraAnterior(antes: CharSequence): Int {
        var i = antes.length
        while (i > 0 && RegrasDeTexto.ehCaractereInternoDePalavra(antes[i - 1])) i--
        while (i > 0 && !RegrasDeTexto.ehCaractereInternoDePalavra(antes[i - 1])) i--
        var inicio = i
        while (inicio > 0 && RegrasDeTexto.ehCaractereInternoDePalavra(antes[inicio - 1])) inicio--
        return inicio
    }
}
