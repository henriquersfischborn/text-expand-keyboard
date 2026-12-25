package com.expansor.keyboard.core.suggest

import com.expansor.keyboard.core.lang.Lexico
import com.expansor.keyboard.core.model.Idioma

/**
 * Uma palavra que o léxico (ou o dicionário pessoal) oferece para o que o usuário digitou, junto
 * com os dois sinais pelos quais tanto a faixa de sugestões quanto a política de autocorreção
 * classificam.
 *
 * * [distancia] — distância de edição entre as formas sem acento, então `nao`/`não` dá 0.
 * * [frequencia] — frequência no corpus; 0 significa "o léxico não a conhece como palavra".
 */
internal data class Candidata(
    val texto: String,
    val distancia: Int,
    val frequencia: Int,
    /** Verdadeiro quando a candidata é uma abreviação preenchida da palavra digitada (`hj` -> `hoje`). */
    val abreviacao: Boolean = false
) {
    companion object {
        /**
         * Mais próxima primeiro, depois a mais frequente, depois ordem alfabética (saída
         * determinística: a faixa não pode embaralhar entre duas chamadas idênticas).
         */
        val ORDEM: Comparator<Candidata> = Comparator { a, b ->
            var r = a.distancia.compareTo(b.distancia)
            if (r != 0) return@Comparator r
            r = b.frequencia.compareTo(a.frequencia)
            if (r != 0) return@Comparator r
            a.texto.compareTo(b.texto)
        }
    }
}

/**
 * Transforma a saída crua de [`Lexico.sugerir`] em [Candidata]s comparáveis.
 *
 * Compartilhado por [ProvedorDeSugestoesDoMotor] e [MotorDeAutocorrecaoPorPolitica] para que a
 * faixa e a política nunca discordem sobre o que o léxico ofereceu nem sobre o quão perto está.
 */
internal object ColetorDeCandidatas {

    fun coletar(
        lexico: Lexico,
        digitada: String,
        normalizada: String,
        idioma: Idioma,
        limite: Int,
        distanciaMaxima: Int = 3
    ): ArrayList<Candidata> {
        val brutas = try {
            lexico.sugerir(normalizada, idioma, limite)
        } catch (_: Throwable) {
            return ArrayList(0)
        }
        val saida = ArrayList<Candidata>(brutas.size)
        for (palavra in brutas) {
            val texto = palavra.trim()
            if (texto.length < 2) continue
            // A própria palavra do usuário não é candidata; sua forma acentuada ou completada é.
            if (texto.equals(digitada, ignoreCase = true)) continue
            val chave = FormaDaPalavra.normalizar(texto)
            val distancia = CalculoDeErros.distancia(normalizada, chave, distanciaMaxima)
            if (distancia == CalculoDeErros.LONGE_DEMAIS) continue
            val frequencia = try {
                lexico.frequencia(texto, idioma)
            } catch (_: Throwable) {
                0
            }
            saida.add(
                Candidata(
                    texto = texto,
                    distancia = distancia,
                    frequencia = frequencia,
                    abreviacao = FormaDaPalavra.ehSubsequencia(normalizada, chave)
                )
            )
        }
        return saida
    }
}
