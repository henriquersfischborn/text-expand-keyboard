package com.expansor.keyboard.keyboard

import com.expansor.keyboard.ime.keyboard.CadenciaDeApagamento
import com.expansor.keyboard.ime.keyboard.CadenciaDeApagamento.Unidade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guarda do Issue #5 — *"segurar no backspace por um tempo e apagar palavra por palavra"*.
 *
 * A regra que este arquivo protege é só uma, mas ela tem duas metades que se estragam em silêncio: a
 * **troca** de unidade (caractere → palavra) e a **cadência** de cada fase. Se a troca nunca
 * acontecer, o recurso simplesmente não existe e nada quebra; se ela acontecer cedo demais, quem só
 * queria corrigir uma letra apaga uma palavra inteira sem ter pedido.
 *
 * Rode só ele com:
 * `./gradlew testDebugUnitTest --tests '*TesteDaCadenciaDeApagamento'`
 */
class TesteDaCadenciaDeApagamento {

    private val cadencia = CadenciaDeApagamento()

    // ------------------------------------------------------------------ a fase de caractere

    /**
     * O começo do gesto continua sendo o de sempre: um caractere por tique. Esta é a metade que não
     * podia mudar — é o que o teclado faz hoje e o que o usuário espera de um toque segurado curto.
     */
    @Test
    fun `os primeiros tiques apagam um caractere por vez`() {
        for (repeticao in 1..CadenciaDeApagamento.REPETICOES_POR_CARACTERE) {
            val passo = cadencia.passoDe(repeticao) ?: throw AssertionError(
                "a repetição parou no tique $repeticao, antes da fase de palavra"
            )
            assertEquals(
                "o tique $repeticao deveria apagar um caractere (fase de caractere)",
                Unidade.CARACTERE,
                passo.unidade
            )
            assertEquals(
                CadenciaDeApagamento.INTERVALO_DO_CARACTERE_MS,
                passo.esperaAteOProximoMs
            )
        }
    }

    /** O primeiro tique só pode chegar depois do atraso inicial: antes disso o toque é um toque. */
    @Test
    fun `a repeticao so comeca depois do atraso inicial`() {
        assertTrue(
            "o atraso inicial precisa ser maior que zero, senão um toque normal apaga duas vezes",
            CadenciaDeApagamento.ATRASO_INICIAL_MS > 0
        )
        assertEquals(
            "o primeiro tique (1) precisa existir, senão o backspace segurado nunca repete",
            Unidade.CARACTERE,
            cadencia.passoDe(1)?.unidade
        )
    }

    // ------------------------------------------------------------------ a troca

    /**
     * A outra metade — o pedido do Issue #5. Um tique depois do último da fase de caractere tem de
     * ser palavra: é o que separa "segurei meio segundo para corrigir uma letra" de "segurei para
     * sumir com a frase".
     */
    @Test
    fun `depois da fase de caractere a repeticao passa a apagar palavra por palavra`() {
        val primeiroDePalavra = CadenciaDeApagamento.REPETICOES_POR_CARACTERE + 1
        val passo = cadencia.passoDe(primeiroDePalavra)
            ?: throw AssertionError("a repetição parou exatamente no tique da troca ($primeiroDePalavra)")
        assertEquals(
            "o tique $primeiroDePalavra deveria apagar uma palavra (fase de palavra)",
            Unidade.PALAVRA,
            passo.unidade
        )
        assertEquals(CadenciaDeApagamento.INTERVALO_DA_PALAVRA_MS, passo.esperaAteOProximoMs)
    }

    /** A troca não volta atrás: uma vez em palavra, todos os tiques seguintes continuam em palavra. */
    @Test
    fun `a fase de palavra nunca volta para caractere`() {
        val primeiroDePalavra = CadenciaDeApagamento.REPETICOES_POR_CARACTERE + 1
        for (repeticao in primeiroDePalavra..CadenciaDeApagamento.MAXIMO_DE_REPETICOES) {
            assertEquals(
                "o tique $repeticao voltou a apagar caractere no meio da fase de palavra",
                Unidade.PALAVRA,
                cadencia.passoDe(repeticao)?.unidade
            )
        }
    }

    /**
     * O momento da troca, em tempo de dedo parado, é o que o dono percebe. Segurar por ~1 s é o
     * ponto em que a fase de palavra começa: menos que isso é cedo demais para quem só errou uma
     * letra, mais que 2 s é tarde demais para quem quer apagar um parágrafo.
     */
    @Test
    fun `a troca acontece em torno de um segundo de dedo parado`() {
        val ateAPrimeiraPalavra = CadenciaDeApagamento.ATRASO_INICIAL_MS +
            CadenciaDeApagamento.REPETICOES_POR_CARACTERE * CadenciaDeApagamento.INTERVALO_DO_CARACTERE_MS
        assertTrue(
            "a fase de palavra começou em $ateAPrimeiraPalavra ms; deveria ficar entre 800 e 1300 ms",
            ateAPrimeiraPalavra in 800..1300
        )
    }

    /** A palavra tem de ser mais rápida que o caractere em *texto apagado por segundo*. */
    @Test
    fun `apagar palavra cobre mais texto por segundo que apagar caractere`() {
        // A cadência de palavra é mais lenta (cada tique custa uma leitura do campo), mas cada tique
        // leva uma palavra inteira — a média de caracteres por segundo só cai se alguém inverter a
        // relação. Uma palavra conservadora de 5 caracteres já vence a de caractere.
        val caracteresPorSegundoDeCaractere = 1000.0 / CadenciaDeApagamento.INTERVALO_DO_CARACTERE_MS
        val caracteresPorSegundoDePalavra =
            5 * 1000.0 / CadenciaDeApagamento.INTERVALO_DA_PALAVRA_MS
        assertTrue(
            "a fase de palavra ($caracteresPorSegundoDePalavra car/s) precisa ser mais rápida que " +
                "a de caractere ($caracteresPorSegundoDeCaractere car/s)",
            caracteresPorSegundoDePalavra > caracteresPorSegundoDeCaractere
        )
        assertNotEquals(
            CadenciaDeApagamento.INTERVALO_DO_CARACTERE_MS,
            CadenciaDeApagamento.INTERVALO_DA_PALAVRA_MS
        )
    }

    // ------------------------------------------------------------------ o teto

    /**
     * Um `UP`/`CANCEL` perdido (teclado escondido no meio do gesto, app de destino morto) não pode
     * virar uma exclusão sem fim — é o mesmo limite que já existia antes da fase de palavra.
     */
    @Test
    fun `a repeticao para no teto`() {
        assertTrue(
            "o último tique permitido precisa existir",
            cadencia.passoDe(CadenciaDeApagamento.MAXIMO_DE_REPETICOES) != null
        )
        assertNull(
            "passar do teto precisa parar a repetição, não voltar para o começo",
            cadencia.passoDe(CadenciaDeApagamento.MAXIMO_DE_REPETICOES + 1)
        )
    }

    @Test
    fun `tiques invalidos nao apagam nada`() {
        assertNull("o tique 0 não existe", cadencia.passoDe(0))
        assertNull("tique negativo não existe", cadencia.passoDe(-1))
    }
}
