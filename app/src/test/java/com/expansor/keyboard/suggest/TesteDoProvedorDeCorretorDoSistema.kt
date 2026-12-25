package com.expansor.keyboard.suggest

import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.suggest.AgendadorDeTempoLimite
import com.expansor.keyboard.core.suggest.PedidoDeSugestao
import com.expansor.keyboard.core.suggest.ProvedorDeCorretorDoSistema
import com.expansor.keyboard.core.suggest.ServicoDeCorrecao
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Logica de geracao, tempo limite e cancelamento do [ProvedorDeCorretorDoSistema], conduzida por um
 * servico de correcao falso e por um relogio falso. Nenhum framework Android envolvido.
 */
class TesteDoProvedorDeCorretorDoSistema {

    private class ServicoDeCorrecaoFalso(var disponivel: Boolean = true) : ServicoDeCorrecao {
        val geracoesSolicitadas = mutableListOf<Long>()
        var ultimaPalavra: String? = null
        var ultimaLocalidade: Locale? = null
        var resposta: ((Long, List<String>) -> Unit)? = null
        var cancelamentos = 0
        var encerramentos = 0

        override fun estaDisponivel(): Boolean = disponivel

        override fun solicitar(
            palavra: String,
            localidade: Locale,
            limite: Int,
            geracao: Long,
            aoReceberResultado: (Long, List<String>) -> Unit
        ) {
            geracoesSolicitadas += geracao
            ultimaPalavra = palavra
            ultimaLocalidade = localidade
            resposta = aoReceberResultado
        }

        override fun cancelarPendente() {
            cancelamentos++
        }

        override fun encerrar() {
            encerramentos++
        }

        fun responder(palavras: List<String>, geracao: Long = geracoesSolicitadas.last()) {
            resposta?.invoke(geracao, palavras)
        }
    }

    private class AgendadorFalso : AgendadorDeTempoLimite {
        private val tarefas = mutableListOf<Pair<Long, () -> Unit>>()

        override fun agendarApos(atrasoMs: Long, acao: () -> Unit): () -> Unit {
            val entrada = atrasoMs to acao
            tarefas += entrada
            return { tarefas.remove(entrada) }
        }

        val pendentes: Int get() = tarefas.size

        fun dispararTempoLimite() {
            val instantaneo = tarefas.toList()
            tarefas.clear()
            for ((_, acao) in instantaneo) acao()
        }
    }

    private class Bancada(disponivel: Boolean = true) {
        val servico = ServicoDeCorrecaoFalso(disponivel)
        val agendador = AgendadorFalso()
        val provedor = ProvedorDeCorretorDoSistema.comCosturas(servico, agendador)
    }

    @Test
    fun `os resultados sao entregues uma vez e o tempo limite e cancelado`() {
        val bancada = Bancada()
        val resultados = mutableListOf<List<String>>()
        bancada.provedor.solicitarSugestoes("nao", Locale("pt", "BR")) { resultados += it }

        assertEquals(1, bancada.servico.geracoesSolicitadas.size)
        bancada.servico.responder(listOf("não", "no"))

        assertEquals(listOf(listOf("não", "no")), resultados)
        assertEquals(0, bancada.agendador.pendentes)

        // Um retorno duplicado do servico nao pode chegar duas vezes a quem chamou.
        bancada.servico.responder(listOf("outra"))
        assertEquals(1, resultados.size)
    }

    @Test
    fun `um pedido mais novo resolve o anterior com uma lista vazia`() {
        val bancada = Bancada()
        val primeiro = mutableListOf<List<String>>()
        val segundo = mutableListOf<List<String>>()
        bancada.provedor.solicitarSugestoes("nao", Locale("pt", "BR")) { primeiro += it }
        val geracaoDoPrimeiro = bancada.servico.geracoesSolicitadas.last()
        bancada.provedor.solicitarSugestoes("voce", Locale("pt", "BR")) { segundo += it }
        val geracaoDoSegundo = bancada.servico.geracoesSolicitadas.last()

        assertEquals(listOf(emptyList<String>()), primeiro)
        assertTrue(segundo.isEmpty())
        assertEquals(1, bancada.agendador.pendentes)

        // A resposta atrasada do pedido superado e descartada pelo contador de geracao.
        bancada.servico.responder(listOf("não"), geracaoDoPrimeiro)
        assertTrue(segundo.isEmpty())

        bancada.servico.responder(listOf("você"), geracaoDoSegundo)
        assertEquals(listOf(listOf("você")), segundo)
    }

    @Test
    fun `um servico lento estoura o tempo limite, responde vazio e e cancelado`() {
        val bancada = Bancada()
        val resultados = mutableListOf<List<String>>()
        bancada.provedor.solicitarSugestoes("nao", Locale("pt", "BR"), tempoLimiteMs = 250) { resultados += it }

        bancada.agendador.dispararTempoLimite()

        assertEquals(listOf(emptyList<String>()), resultados)
        assertEquals(1, bancada.servico.cancelamentos)
        assertEquals(0, bancada.agendador.pendentes)

        bancada.servico.responder(listOf("não"))
        assertEquals(1, resultados.size)
    }

    @Test
    fun `um servico indisponivel responde na hora sem pedido`() {
        val bancada = Bancada(disponivel = false)
        var chamadas = 0
        bancada.provedor.solicitarSugestoes("nao", Locale("pt", "BR")) { chamadas++ }

        assertEquals(1, chamadas)
        assertTrue(bancada.servico.geracoesSolicitadas.isEmpty())
        assertFalse(bancada.provedor.estaDisponivel())
    }

    @Test
    fun `campos seguros e a configuracao desviam do servico`() {
        val bancada = Bancada()
        var chamadas = 0

        bancada.provedor.solicitarPara(
            PedidoDeSugestao(
                antes = "senha",
                palavraAtual = "senha",
                idioma = Idioma.PT_BR,
                configuracoes = Configuracoes(),
                campoSeguro = true
            )
        ) { chamadas++ }
        bancada.provedor.solicitarPara(
            PedidoDeSugestao(
                antes = "senha",
                palavraAtual = "senha",
                idioma = Idioma.PT_BR,
                configuracoes = Configuracoes(corretorDoSistema = false)
            )
        ) { chamadas++ }

        assertEquals(2, chamadas)
        assertTrue(bancada.servico.geracoesSolicitadas.isEmpty())
    }

    @Test
    fun `solicitarPara converte o idioma do teclado numa localidade`() {
        val bancada = Bancada()
        bancada.provedor.solicitarPara(
            PedidoDeSugestao(
                antes = "nao",
                palavraAtual = "nao",
                idioma = Idioma.PT_BR,
                configuracoes = Configuracoes()
            )
        ) { }
        assertEquals("nao", bancada.servico.ultimaPalavra)
        assertEquals(Locale.forLanguageTag("pt-BR"), bancada.servico.ultimaLocalidade)
    }

    @Test
    fun `fechar encerra o servico e silencia os pedidos seguintes`() {
        val bancada = Bancada()
        val resultados = mutableListOf<List<String>>()
        bancada.provedor.solicitarSugestoes("nao", Locale("pt", "BR")) { resultados += it }

        bancada.provedor.fechar()

        assertEquals(1, bancada.servico.encerramentos)
        assertEquals(listOf(emptyList<String>()), resultados)

        var depoisDeFechar = -1
        bancada.provedor.solicitarSugestoes("voce", Locale("pt", "BR")) { depoisDeFechar = it.size }
        assertEquals(0, depoisDeFechar)
        assertEquals(1, bancada.servico.geracoesSolicitadas.size)
        assertFalse(bancada.provedor.estaDisponivel())
    }

    @Test
    fun `uma palavra vazia nunca chega ao servico`() {
        val bancada = Bancada()
        var chamadas = 0
        bancada.provedor.solicitarSugestoes("", Locale("pt", "BR")) { chamadas++ }
        assertEquals(1, chamadas)
        assertTrue(bancada.servico.geracoesSolicitadas.isEmpty())
    }
}
