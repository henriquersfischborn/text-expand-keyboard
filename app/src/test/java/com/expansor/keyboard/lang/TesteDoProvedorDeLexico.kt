package com.expansor.keyboard.lang

import com.expansor.keyboard.core.lang.EstadoDoLexico
import com.expansor.keyboard.core.lang.OrigemDosLexicos
import com.expansor.keyboard.core.lang.ProvedorDeLexico
import com.expansor.keyboard.core.model.Idioma
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O provedor e a parte que precisa sobreviver a um APK ruim: um asset ausente ou corrompido tem de
 * deixar o teclado utilizavel, com [EstadoDoLexico.Falhou] como unico rastro.
 *
 * Os assets sao injetados por [OrigemDosLexicos], entao o caminho inteiro — despacho em segundo
 * plano, interpretacao, transicoes de estado — roda na JVM sem emulador.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TesteDoProvedorDeLexico {

    private class OrigemEmMemoria(private val arquivos: Map<String, String>) : OrigemDosLexicos {
        val abertos = mutableListOf<String>()

        override fun <T> lerLinhas(nome: String, bloco: (Sequence<String>) -> T): T? {
            abertos += nome
            val conteudo = arquivos[nome] ?: return null
            return bloco(conteudo.lineSequence())
        }
    }

    private val palavras = "casa\t600000\nque\t900000\nnão\t800000\n"
    private val bigramas = "que casa\t10\n"

    @Test
    fun `o carregamento acontece fora da thread de quem chama e termina em Pronto`() = runTest {
        val origem = OrigemEmMemoria(mapOf("pt_br.txt" to palavras, "pt_br_bigrams.txt" to bigramas))
        val despachante = StandardTestDispatcher(testScheduler)
        val provedor = ProvedorDeLexico(origem, this, null, despachante)

        assertEquals(EstadoDoLexico.Ocioso, provedor.estado.value)
        assertNull(provedor.lexico())

        provedor.garantirCarregado(Idioma.PT_BR)

        // A chamada voltou sem fazer o trabalho: e isto que mantem o primeiro quadro do teclado rapido.
        assertNull(provedor.lexico())
        assertEquals(EstadoDoLexico.Carregando(Idioma.PT_BR), provedor.estado.value)
        assertTrue(origem.abertos.isEmpty())

        advanceUntilIdle()

        assertEquals(EstadoDoLexico.Pronto(3), provedor.estado.value)
        assertNotNull(provedor.lexico())
        assertEquals(3, provedor.contagemDePalavras())
        assertEquals(3, provedor.lexico()!!.contagemDePalavras())
        assertEquals(listOf("casa"), provedor.lexico()!!.preverProxima("que", Idioma.PT_BR, 3))
        assertEquals(listOf("casa"), provedor.lexicoDe(Idioma.PT_BR)!!.sugerir("csa", Idioma.PT_BR, 1))
    }

    @Test
    fun `garantirCarregado e idempotente`() = runTest {
        val origem = OrigemEmMemoria(mapOf("pt_br.txt" to palavras, "pt_br_bigrams.txt" to bigramas))
        val provedor = ProvedorDeLexico(origem, this, null, StandardTestDispatcher(testScheduler))

        provedor.garantirCarregado(Idioma.PT_BR)
        provedor.garantirCarregado(Idioma.PT_BR)
        advanceUntilIdle()
        provedor.garantirCarregado(Idioma.PT_BR)
        advanceUntilIdle()

        // a sonda do asset de contexto, o asset de palavras e o de bigramas, uma vez cada
        assertEquals(
            listOf("pt_br_context.txt", "pt_br.txt", "pt_br_bigrams.txt"),
            origem.abertos
        )
        assertEquals(EstadoDoLexico.Pronto(3), provedor.estado.value)
    }

    @Test
    fun `asset ausente desliga as sugestoes em vez de quebrar`() = runTest {
        val provedor = ProvedorDeLexico(OrigemEmMemoria(emptyMap()), this, null, StandardTestDispatcher(testScheduler))

        provedor.garantirCarregado(Idioma.PT_BR)
        advanceUntilIdle()

        val estado = provedor.estado.value
        assertTrue("esperava Falhou, mas foi $estado", estado is EstadoDoLexico.Falhou)
        assertNull(provedor.lexico())
        assertFalse(provedor.contemComSeguranca("casa")) // sem lexico, sem queda
    }

    @Test
    fun `asset corrompido desliga as sugestoes em vez de quebrar`() = runTest {
        val origem = OrigemEmMemoria(mapOf("pt_br.txt" to "\u0000\u0001 nao e um lexico \uFFFD"))
        val provedor = ProvedorDeLexico(origem, this, null, StandardTestDispatcher(testScheduler))

        provedor.garantirCarregado(Idioma.PT_BR)
        advanceUntilIdle()

        assertTrue(provedor.estado.value is EstadoDoLexico.Falhou)
        assertNull(provedor.lexico())
    }

    @Test
    fun `a ausencia do asset de bigramas ainda carrega as palavras`() = runTest {
        val origem = OrigemEmMemoria(mapOf("pt_br.txt" to palavras))
        val provedor = ProvedorDeLexico(origem, this, null, StandardTestDispatcher(testScheduler))

        provedor.garantirCarregado(Idioma.PT_BR)
        advanceUntilIdle()

        assertEquals(EstadoDoLexico.Pronto(3), provedor.estado.value)
        assertTrue(provedor.lexico()!!.preverProxima("que", Idioma.PT_BR, 3).isEmpty())
        assertTrue(provedor.lexico()!!.contem("casa", Idioma.PT_BR))
    }

    @Test
    fun `os dois idiomas podem ser carregados e sao contados juntos`() = runTest {
        val origem = OrigemEmMemoria(
            mapOf(
                "pt_br.txt" to "casa\t10\n",
                "en.txt" to "house\t10\nthe\t20\n"
            )
        )
        val provedor = ProvedorDeLexico(origem, this, null, StandardTestDispatcher(testScheduler))

        provedor.garantirCarregado(Idioma.PT_BR)
        advanceUntilIdle()
        provedor.garantirCarregado(Idioma.EN)
        advanceUntilIdle()

        assertEquals(EstadoDoLexico.Pronto(3), provedor.estado.value)
        assertEquals(setOf(Idioma.PT_BR, Idioma.EN), provedor.idiomasCarregados())
        assertTrue(provedor.lexicoDe(Idioma.EN)!!.contem("house", Idioma.EN))
        assertEquals(Idioma.EN, provedor.lexico()?.let { if (it.contem("house", Idioma.EN)) Idioma.EN else null })
    }

    /**
     * O corretor inteiro ficava desligado enquanto o **segundo** idioma carregava.
     *
     * `lexico()` devolvia o composto só se o *último* idioma pedido estivesse pronto, e o IME pede o
     * principal e depois o outro (`onStartInput`). Com sugestões bilíngues ligadas — o padrão — o
     * português esperava o inglês; e se o asset do inglês faltasse, o português ficava sem corretor
     * para sempre, sem nenhum sinal no teclado.
     */
    @Test
    fun `pedir o segundo idioma nao desliga o lexico do primeiro`() = runTest {
        val origem = OrigemEmMemoria(
            mapOf("pt_br.txt" to "casa\t10\n", "en.txt" to "house\t10\n")
        )
        val provedor = ProvedorDeLexico(origem, this, null, StandardTestDispatcher(testScheduler))

        provedor.garantirCarregado(Idioma.PT_BR)
        advanceUntilIdle()
        assertNotNull(provedor.lexico())

        // O campo começa a digitar e o IME pede o outro idioma; a leitura nem começou.
        provedor.garantirCarregado(Idioma.EN)

        val lexico = provedor.lexico()
        assertNotNull("o inglês ainda está carregando e o português já estava pronto", lexico)
        assertTrue(lexico!!.contem("casa", Idioma.PT_BR))
        assertFalse("o inglês não pode estar pronto", lexico.estaCarregado(Idioma.EN))
    }

    @Test
    fun `um asset do segundo idioma ausente nao derruba o corretor do primeiro`() = runTest {
        // Só o português está no APK (o caso de um asset perdido na montagem).
        val origem = OrigemEmMemoria(mapOf("pt_br.txt" to "casa\t10\n"))
        val provedor = ProvedorDeLexico(origem, this, null, StandardTestDispatcher(testScheduler))

        provedor.garantirCarregado(Idioma.PT_BR)
        advanceUntilIdle()
        provedor.garantirCarregado(Idioma.EN)
        advanceUntilIdle()

        val lexico = provedor.lexico()
        assertNotNull("o português carregou; o inglês faltar não pode apagar isso", lexico)
        assertTrue(lexico!!.contem("casa", Idioma.PT_BR))
        assertFalse(lexico.estaCarregado(Idioma.EN))
    }

    @Test
    fun `reiniciar volta ao estado Ocioso`() = runTest {
        val origem = OrigemEmMemoria(mapOf("pt_br.txt" to palavras))
        val provedor = ProvedorDeLexico(origem, this, null, StandardTestDispatcher(testScheduler))

        provedor.garantirCarregado(Idioma.PT_BR)
        advanceUntilIdle()
        provedor.reiniciar()

        assertEquals(EstadoDoLexico.Ocioso, provedor.estado.value)
        assertNull(provedor.lexico())
        assertTrue(provedor.idiomasCarregados().isEmpty())
    }

    private fun ProvedorDeLexico.contemComSeguranca(palavra: String): Boolean =
        lexico()?.contem(palavra, Idioma.PT_BR) ?: false
}
