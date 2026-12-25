package com.expansor.keyboard.ime.keyboard

/**
 * A cadência do apagar quando o dedo fica parado na tecla: começa apagando letra por letra e, depois
 * de um tempo segurando, passa a apagar **palavra por palavra**.
 *
 * É o gesto do Gboard, e a razão de existir é a distância entre as duas intenções: quem segurou meio
 * segundo quer corrigir uma letra; quem continua segurando quer sumir com a frase, e continuar
 * corroendo letra por letra a 55 ms cada obrigaria a esperar dezenas de segundos por um parágrafo.
 *
 * Kotlin puro de propósito, sem nenhum `android.*`: a view não roda na JVM, então uma regra de tempo
 * escondida dentro dela não teria teste nenhum. Aqui a mesma aritmética que a `VistaDoTeclado` usa em
 * produção é varrida por `TesteDaCadenciaDeApagamento` em milissegundos, sem emulador.
 *
 * A unidade de cada tique depende só do **número** do tique, não do relógio: um `postDelayed` perdido
 * (fila do sistema ocupada, aparelho lento) atrasa o relógio, mas não muda a fase. Contar tempo
 * dentro do laço faria a troca para palavra depender da carga da máquina.
 */
class CadenciaDeApagamento {

    /** O que um tique da repetição apaga. */
    enum class Unidade { CARACTERE, PALAVRA }

    /** Um tique da repetição: o que apagar agora e quanto esperar até o próximo. */
    data class Passo(val unidade: Unidade, val esperaAteOProximoMs: Long)

    /**
     * O passo de número [repeticao] (1 = o primeiro tique, já depois do
     * [ATRASO_INICIAL_MS]), ou `null` quando a repetição deve parar.
     *
     * O limite existe para que um `UP`/`CANCEL` perdido — teclado escondido no meio do gesto,
     * processo do app de destino morto — nunca vire uma exclusão sem fim.
     */
    fun passoDe(repeticao: Int): Passo? {
        if (repeticao <= 0 || repeticao > MAXIMO_DE_REPETICOES) return null
        return if (repeticao <= REPETICOES_POR_CARACTERE) {
            Passo(Unidade.CARACTERE, INTERVALO_DO_CARACTERE_MS)
        } else {
            Passo(Unidade.PALAVRA, INTERVALO_DA_PALAVRA_MS)
        }
    }

    companion object {
        /** Tempo com o dedo parado antes do primeiro tique: abaixo disto o toque é um toque só. */
        const val ATRASO_INICIAL_MS = 420L

        /** Cadência da fase de caractere — 55 ms é rápido o bastante para parecer contínuo. */
        const val INTERVALO_DO_CARACTERE_MS = 55L

        /**
         * Cadência da fase de palavra. Mais lenta de propósito: cada tique custa uma leitura do
         * campo para achar a palavra anterior e uma exclusão, e disparar isso a 55 ms inundaria a
         * `InputConnection` — que é um IPC — sem apagar mais rápido do que o olho acompanha.
         */
        const val INTERVALO_DA_PALAVRA_MS = 180L

        /**
         * Tiques de caractere antes de trocar para palavra: 10 × 55 ms ≈ 550 ms, então a troca
         * acontece em torno de **1 s** de dedo parado (420 ms do atraso inicial + 550 ms).
         */
        const val REPETICOES_POR_CARACTERE = 10

        /** Teto de tiques, caractere e palavra somados (≈ 35 s de dedo parado). */
        const val MAXIMO_DE_REPETICOES = 200
    }
}
