package com.expansor.keyboard.core.suggest

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.model.Idioma
import java.util.Locale

/**
 * Acesso assíncrono ao corretor ortográfico que vem com o Android
 * (`TextServicesManager.newSpellCheckerSession`).
 *
 * O que isto é: seja qual for o serviço de correção ortográfica que o *aparelho* tem selecionado
 * no momento — muitas vezes o `SpellCheckerService` do AOSP, às vezes o instalado por um teclado
 * ou por um pacote de idioma. É uma consulta de dicionário simples que devolve um punhado de
 * palavras candidatas.
 *
 * O que isto **não** é: o motor de sugestões do Gboard. Ele não sabe nada do histórico de digitação
 * do usuário, não tem aprendizado pessoal, não tem previsão da próxima palavra e não tem orçamento
 * de latência ajustado para um teclado. Por isso ele é um *suplemento* ao
 * [ProvedorDeSugestoesDoMotor] — nunca um substituto, nunca no caminho crítico e nunca usado
 * quando fosse atrasar uma tecla.
 *
 * Garantias:
 * * toda chamada entrega **exatamente um** retorno de resultado;
 * * os resultados chegam na thread que atende a sessão (um handler de background/serviço), nunca
 *   de forma síncrona dentro da chamada;
 * * um tempo limite rígido (250 ms por padrão) responde com uma lista vazia e cancela o pedido;
 * * um pedido mais novo resolve o anterior com uma lista vazia, e uma resposta atrasada do serviço
 *   para uma geração vencida é descartada;
 * * serviço indisponível, campos seguros, `configuracoes.corretorDoSistema = false`, exceções —
 *   tudo degrada silenciosamente para "nenhuma sugestão".
 *
 * A dependência do Android fica atrás de [ServicoDeCorrecao] e [AgendadorDeTempoLimite] para que a
 * lógica de geração, tempo limite e cancelamento seja testada unitariamente na JVM com falsos.
 */
class ProvedorDeCorretorDoSistema internal constructor(
    private val servico: ServicoDeCorrecao,
    private val agendador: AgendadorDeTempoLimite,
    private val ehDonoDoServico: Boolean,
    private val tempoLimitePadraoMs: Long
) {

    constructor(context: Context) : this(
        servico = ServicoDeCorrecaoAndroid(context.applicationContext),
        agendador = AgendadorDeTempoLimiteComHandler(),
        ehDonoDoServico = true,
        tempoLimitePadraoMs = TEMPO_LIMITE_PADRAO_MS
    )

    private var geracao = 0L
    private var pendente: Pendente? = null
    private var fechado = false

    private class Pendente(
        val geracao: Long,
        val aoReceberResultado: (List<String>) -> Unit,
        val cancelarTempoLimite: () -> Unit
    )

    /**
     * Verdadeiro quando existe um corretor ortográfico do sistema e ele está habilitado. Barato;
     * seguro de chamar com frequência.
     */
    fun estaDisponivel(): Boolean {
        if (fechado) return false
        return try {
            servico.estaDisponivel()
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Pede ao corretor ortográfico do sistema candidatas para [palavra].
     *
     * [aoReceberResultado] é sempre invocado, exatamente uma vez, com uma lista vazia quando o
     * serviço está indisponível, chega atrasado ou falha.
     */
    fun solicitarSugestoes(
        palavra: String,
        localidade: Locale,
        tempoLimiteMs: Long = tempoLimitePadraoMs,
        aoReceberResultado: (List<String>) -> Unit
    ) {
        if (fechado || palavra.isEmpty() || !estaDisponivel()) {
            entregar(aoReceberResultado, SEM_PALAVRAS)
            return
        }
        // O que estava em voo é respondido agora; a resposta do novo pedido é a que vale.
        resolverPendente(SEM_PALAVRAS)

        val atual = ++geracao
        val cancelarTempoLimite = agendador.agendarApos(tempoLimiteMs) { aoExpirarTempoLimite(atual) }
        pendente = Pendente(atual, aoReceberResultado, cancelarTempoLimite)
        try {
            servico.solicitar(palavra, localidade, LIMITE_DE_SUGESTOES, atual) { geracaoDoResultado, palavras ->
                aoReceberResultadoDoServico(geracaoDoResultado, palavras)
            }
        } catch (_: Throwable) {
            // Um corretor quebrado jamais pode quebrar a digitação.
            if (pendente?.geracao == atual) resolverPendente(SEM_PALAVRAS)
        }
    }

    /**
     * O mesmo que [solicitarSugestoes], mas respeitando as guardas do próprio pedido: nada de campos
     * seguros e nenhuma chamada quando o usuário desligou o corretor ortográfico do sistema.
     */
    fun solicitarPara(pedido: PedidoDeSugestao, aoReceberResultado: (List<String>) -> Unit) {
        val configuracoes: Configuracoes = pedido.configuracoes
        if (pedido.campoSeguro || !configuracoes.corretorDoSistema) {
            entregar(aoReceberResultado, SEM_PALAVRAS)
            return
        }
        solicitarSugestoes(
            pedido.palavraAtual,
            localidadeDe(pedido.idioma),
            tempoLimitePadraoMs,
            aoReceberResultado
        )
    }

    /** Cancela o que estiver em voo e libera a sessão. Seguro chamar duas vezes. */
    fun fechar() {
        if (fechado) return
        fechado = true
        resolverPendente(SEM_PALAVRAS)
        if (ehDonoDoServico) {
            try {
                servico.encerrar()
            } catch (_: Throwable) {
                // Nada mais a fazer: o processo está terminando.
            }
        }
    }

    // --------------------------------------------------------------- interno

    private fun aoReceberResultadoDoServico(geracaoDoResultado: Long, palavras: List<String>) {
        val emVoo = pendente ?: return
        if (emVoo.geracao != geracaoDoResultado) return // resposta vencida: descarta
        resolverPendente(palavras)
    }

    private fun aoExpirarTempoLimite(geracaoExpirada: Long) {
        val emVoo = pendente ?: return
        if (emVoo.geracao != geracaoExpirada) return
        try {
            servico.cancelarPendente()
        } catch (_: Throwable) {
            // Ignora: a resposta do tempo limite é a mesma de qualquer jeito.
        }
        resolverPendente(SEM_PALAVRAS)
    }

    private fun resolverPendente(resultado: List<String>) {
        val emVoo = pendente ?: return
        pendente = null
        try {
            emVoo.cancelarTempoLimite()
        } catch (_: Throwable) {
            // Ignora.
        }
        entregar(emVoo.aoReceberResultado, resultado)
    }

    private fun entregar(retorno: (List<String>) -> Unit, resultado: List<String>) {
        try {
            retorno(resultado)
        } catch (_: Throwable) {
            // Um retorno de UI que lança exceção não pode derrubar a sessão de digitação.
        }
    }

    private fun localidadeDe(idioma: Idioma): Locale =
        Locale.forLanguageTag(idioma.etiqueta.replace('_', '-'))

    companion object {
        const val TEMPO_LIMITE_PADRAO_MS = 250L
        const val LIMITE_DE_SUGESTOES = 3

        private val SEM_PALAVRAS: List<String> = emptyList()

        /** Constrói um provedor sobre costuras explícitas; usado pelos testes unitários. */
        fun comCosturas(
            servico: ServicoDeCorrecao,
            agendador: AgendadorDeTempoLimite,
            tempoLimiteMs: Long = TEMPO_LIMITE_PADRAO_MS
        ): ProvedorDeCorretorDoSistema =
            ProvedorDeCorretorDoSistema(
                servico,
                agendador,
                ehDonoDoServico = true,
                tempoLimitePadraoMs = tempoLimiteMs
            )
    }
}

/**
 * Costura mínima sobre `SpellCheckerSession`.
 *
 * A implementação real mora no fim deste arquivo; os testes usam um falso que responde quando
 * quiserem, inclusive "nunca".
 */
interface ServicoDeCorrecao {

    /** Se uma sessão pode ser criada de alguma forma. */
    fun estaDisponivel(): Boolean

    /**
     * Inicia um pedido. O serviço invoca [aoReceberResultado] no máximo uma vez, possivelmente
     * muito depois de [solicitar] retornar, devolvendo a [geracao] que recebeu.
     */
    fun solicitar(
        palavra: String,
        localidade: Locale,
        limite: Int,
        geracao: Long,
        aoReceberResultado: (Long, List<String>) -> Unit
    )

    /** Cancelamento de melhor esforço do pedido em voo. */
    fun cancelarPendente()

    fun encerrar()
}

/** Costura de temporizador para que a lógica de tempo limite possa ser conduzida à mão nos testes. */
interface AgendadorDeTempoLimite {
    /** Executa [acao] depois de [atrasoMs]; a função devolvida a cancela. */
    fun agendarApos(atrasoMs: Long, acao: () -> Unit): () -> Unit
}

/** [AgendadorDeTempoLimite] real: um handler no looper principal (nenhuma thread é criada). */
internal class AgendadorDeTempoLimiteComHandler(
    private val handler: Handler = Handler(Looper.getMainLooper())
) : AgendadorDeTempoLimite {
    override fun agendarApos(atrasoMs: Long, acao: () -> Unit): () -> Unit {
        val runnable = Runnable { acao() }
        handler.postDelayed(runnable, atrasoMs)
        return { handler.removeCallbacks(runnable) }
    }
}

/**
 * [ServicoDeCorrecao] real: uma `SpellCheckerSession` por localidade, criada sob demanda, com todos
 * os retornos entregues na thread que criou a sessão.
 */
internal class ServicoDeCorrecaoAndroid(private val context: Context) : ServicoDeCorrecao {

    private val gerenciador: TextServicesManager? =
        context.getSystemService(Context.TEXT_SERVICES_MANAGER_SERVICE) as? TextServicesManager

    private val sessoes = HashMap<Locale, SpellCheckerSession?>(2)
    private var ouvinte: ((Long, List<String>) -> Unit)? = null
    private var geracaoEmAndamento = SEM_GERACAO

    override fun estaDisponivel(): Boolean {
        val gerenciadorDeServicos = gerenciador ?: return false
        return try {
            gerenciadorDeServicos.isSpellCheckerEnabled
        } catch (_: Throwable) {
            true
        }
    }

    override fun solicitar(
        palavra: String,
        localidade: Locale,
        limite: Int,
        geracao: Long,
        aoReceberResultado: (Long, List<String>) -> Unit
    ) {
        val sessao = sessaoPara(localidade) ?: run {
            aoReceberResultado(geracao, emptyList())
            return
        }
        ouvinte = aoReceberResultado
        geracaoEmAndamento = geracao
        try {
            sessao.getSentenceSuggestions(arrayOf(TextInfo(palavra)), limite)
        } catch (_: Throwable) {
            ouvinte = null
            geracaoEmAndamento = SEM_GERACAO
            aoReceberResultado(geracao, emptyList())
        }
    }

    override fun cancelarPendente() {
        ouvinte = null
        geracaoEmAndamento = SEM_GERACAO
        for (sessao in sessoes.values) {
            try {
                sessao?.cancel()
            } catch (_: Throwable) {
                // Ignora: a resposta é descartada de qualquer jeito.
            }
        }
    }

    override fun encerrar() {
        ouvinte = null
        for (sessao in sessoes.values) {
            try {
                sessao?.close()
            } catch (_: Throwable) {
                // Ignora.
            }
        }
        sessoes.clear()
    }

    private fun sessaoPara(localidade: Locale): SpellCheckerSession? {
        sessoes[localidade]?.let { existente ->
            if (existente.isSessionDisconnected) {
                sessoes.remove(localidade)
            } else {
                return existente
            }
        }
        val gerenciadorDeServicos = gerenciador ?: return null
        val retorno = object : SpellCheckerSession.SpellCheckerSessionListener {
            override fun onGetSuggestions(results: Array<out SuggestionsInfo>?) {
                entregar(results?.firstOrNull()?.let(::palavrasDe) ?: emptyList())
            }

            override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo>?) {
                val primeiro = results?.firstOrNull()
                val info = if (primeiro != null && primeiro.suggestionsCount > 0) {
                    primeiro.getSuggestionsInfoAt(0)
                } else {
                    null
                }
                entregar(info?.let(::palavrasDe) ?: emptyList())
            }
        }
        val criada = try {
            gerenciadorDeServicos.newSpellCheckerSession(null, localidade, retorno, true)
        } catch (_: Throwable) {
            null
        }
        sessoes[localidade] = criada
        return criada
    }

    private fun palavrasDe(info: SuggestionsInfo): List<String> {
        val quantidade = info.suggestionsCount
        if (quantidade <= 0) return emptyList()
        val saida = ArrayList<String>(quantidade)
        val atributos = info.suggestionsAttributes
        // Alguns serviços respondem "esta palavra está correta" com a própria palavra e nenhuma
        // sugestão.
        if (atributos and SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY != 0 && quantidade == 1) {
            return emptyList()
        }
        for (i in 0 until quantidade) {
            val palavra = info.getSuggestionAt(i) ?: continue
            val limpa = palavra.trim()
            if (limpa.isEmpty() || limpa.startsWith("+")) continue
            saida.add(limpa)
        }
        return saida
    }

    private fun entregar(palavras: List<String>) {
        val retorno = ouvinte ?: return
        val geracao = geracaoEmAndamento
        ouvinte = null
        geracaoEmAndamento = SEM_GERACAO
        if (geracao == SEM_GERACAO) return
        retorno(geracao, palavras)
    }

    private companion object {
        const val SEM_GERACAO = -1L
    }
}
