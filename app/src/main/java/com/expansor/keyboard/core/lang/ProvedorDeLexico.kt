package com.expansor.keyboard.core.lang

import android.content.Context
import android.content.res.AssetManager
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.store.RepositorioDeDicionarioPessoal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * De onde vêm os assets de palavras.
 *
 * O IME usa o [AssetManager] através da [OrigemDosLexicosEmAssets]; os testes unitários na JVM
 * injetam uma implementação em memória, o que mantém todo o caminho de carregamento testável sem
 * emulador.
 */
interface OrigemDosLexicos {
    /**
     * Envia as linhas de um asset em fluxo para [bloco]. Devolve null (e nunca lança exceção por
     * arquivo ausente) quando o asset não existe; um asset corrompido é reportado pelo próprio
     * [bloco].
     */
    fun <T> lerLinhas(nome: String, bloco: (Sequence<String>) -> T): T?
}

/** Lê dos assets do APK: `assets/lexicon/pt_br.txt` e companhia. */
class OrigemDosLexicosEmAssets(
    private val gerenciadorDeAssets: AssetManager,
    private val diretorio: String = ProvedorDeLexico.DIRETORIO_DE_ASSETS_PADRAO
) : OrigemDosLexicos {

    override fun <T> lerLinhas(nome: String, bloco: (Sequence<String>) -> T): T? {
        val caminho = if (diretorio.isEmpty()) nome else "$diretorio/$nome"
        return try {
            gerenciadorDeAssets.open(caminho, AssetManager.ACCESS_STREAMING).bufferedReader().use { leitor ->
                bloco(leitor.lineSequence())
            }
        } catch (ausente: IOException) {
            null
        }
    }
}

/**
 * Carrega e é dono das bases de conhecimento de palavras.
 *
 * O contrato com que o IME conta:
 *
 *  * [garantirCarregado] é idempotente e retorna imediatamente: a leitura de fato acontece no
 *    [despachante] (Default por padrão), nunca na thread de quem chama — o IME não pode bloquear
 *    seu primeiro desenho num asset de 600 KB;
 *  * [estado] é um [StateFlow] que o IME pode coletar para atualizar a faixa de sugestões;
 *  * [lexico] é null até o idioma solicitado estar pronto, e continua null para sempre se o asset
 *    estiver ausente ou corrompido — um asset quebrado desliga as sugestões, nunca derruba o
 *    teclado ([estado] passa então a reportar [EstadoDoLexico.Falhou] com o motivo).
 */
class ProvedorDeLexico(
    private val origem: OrigemDosLexicos,
    private val escopo: CoroutineScope,
    private val dicionarioPessoal: RepositorioDeDicionarioPessoal? = null,
    private val despachante: CoroutineDispatcher = Dispatchers.Default
) {

    /** Construtor de conveniência para o app: lê os assets de léxico de [contexto]. */
    constructor(
        contexto: Context,
        escopo: CoroutineScope,
        dicionarioPessoal: RepositorioDeDicionarioPessoal,
        despachante: CoroutineDispatcher = Dispatchers.Default,
        diretorioDeAssets: String = DIRETORIO_DE_ASSETS_PADRAO
    ) : this(
        OrigemDosLexicosEmAssets(contexto.applicationContext.assets, diretorioDeAssets),
        escopo,
        dicionarioPessoal,
        despachante
    )

    private val composto = LexicoComposto(dicionarioPessoal)
    private val trava = Any()
    private val tarefas = HashMap<Idioma, Job>()
    private val resultados = HashMap<Idioma, EstadoDoLexico>()

    private val _estado = MutableStateFlow<EstadoDoLexico>(EstadoDoLexico.Ocioso)

    /** Estado agregado de todos os idiomas solicitados até agora. */
    val estado: StateFlow<EstadoDoLexico> = _estado.asStateFlow()

    /**
     * Começa a carregar [idioma] em segundo plano se ele já não estiver carregado ou carregando.
     * Seguro para chamar a cada tecla e de qualquer thread.
     */
    fun garantirCarregado(idioma: Idioma) {
        val iniciar: Boolean
        synchronized(trava) {
            if (tarefas.containsKey(idioma) || resultados[idioma] is EstadoDoLexico.Pronto) return
            resultados[idioma] = EstadoDoLexico.Carregando(idioma)
            tarefas[idioma] = escopo.launch(despachante) { carregar(idioma) }
            iniciar = true
        }
        if (iniciar) publicar()
    }

    /**
     * O conhecimento carregado até agora, ou null enquanto nenhum idioma estiver pronto.
     *
     * Deliberadamente não depende de qual idioma foi pedido por último: quem pergunta por idioma é
     * `Lexico.estaCarregado(idioma)`. Amarrar o objeto ao último pedido deixava o corretor inteiro
     * desligado enquanto o *outro* idioma carregava — e para sempre, se o asset dele faltasse.
     */
    fun lexico(): Lexico? = if (composto.temAlgumIdioma()) composto else null

    /** O léxico carregado de um idioma, ou null. */
    fun lexicoDe(idioma: Idioma): LexicoDeDicionario? = composto.lexicoDe(idioma)

    /** Verdadeiro quando sugestões podem ser servidas para [idioma] agora. */
    fun estaPronto(idioma: Idioma): Boolean = composto.estaCarregado(idioma)

    /** Número total de palavras carregadas entre idiomas (0 enquanto nada estiver pronto). */
    fun contagemDePalavras(): Int = composto.contagemDePalavras()

    /** Idiomas que terminaram de carregar. */
    fun idiomasCarregados(): Set<Idioma> = composto.idiomasCarregados()

    /** Cancela carregamentos em andamento e esquece tudo (testes, e troca de idioma nas configurações). */
    fun reiniciar() {
        val pendentes: List<Job>
        synchronized(trava) {
            pendentes = tarefas.values.toList()
            tarefas.clear()
            resultados.clear()
        }
        pendentes.forEach { it.cancel() }
        composto.idiomasCarregados().forEach { composto.remover(it) }
        _estado.value = EstadoDoLexico.Ocioso
    }

    private suspend fun carregar(idioma: Idioma) {
        val estadoLocal = try {
            val lexico = ler(idioma)
            if (lexico == null) {
                EstadoDoLexico.Falhou("asset ${nomeBaseDoAsset(idioma)}.txt not found")
            } else {
                composto.inserir(lexico)
                EstadoDoLexico.Pronto(lexico.quantidadeDePalavras)
            }
        } catch (cancelada: CancellationException) {
            throw cancelada
        } catch (falha: Throwable) {
            // Um asset quebrado deve degradar o teclado, nunca derrubá-lo.
            EstadoDoLexico.Falhou(falha.message ?: falha.javaClass.simpleName)
        }

        synchronized(trava) {
            resultados[idioma] = estadoLocal
            tarefas.remove(idioma)
        }
        publicar()
    }

    private fun ler(idioma: Idioma): LexicoDeDicionario? {
        val nomeBase = nomeBaseDoAsset(idioma)
        // O asset de contexto é pequeno (~64 KB) e os membros filtrados dele precisam ser
        // conferidos contra a lista de palavras de qualquer jeito; materializá-lo mantém o caminho
        // de streaming com um único nível de aninhamento.
        val contexto = origem.lerLinhas("${nomeBase}_context.txt") { it.toList() }
        return origem.lerLinhas("$nomeBase.txt") { linhasDePalavras ->
            origem.lerLinhas("${nomeBase}_bigrams.txt") { linhasDeBigramas ->
                CarregadorDeLexico.construir(idioma, linhasDePalavras, linhasDeBigramas, contexto?.asSequence())
            } ?: CarregadorDeLexico.construir(idioma, linhasDePalavras, null, contexto?.asSequence())
        }
    }

    private fun publicar() {
        _estado.value = synchronized(trava) {
            if (resultados.isEmpty()) {
                EstadoDoLexico.Ocioso
            } else {
                val falha = resultados.values.filterIsInstance<EstadoDoLexico.Falhou>().firstOrNull()
                val carregando = resultados.values.filterIsInstance<EstadoDoLexico.Carregando>().firstOrNull()
                when {
                    falha != null -> falha
                    carregando != null -> carregando
                    else -> EstadoDoLexico.Pronto(composto.contagemDePalavras())
                }
            }
        }
    }

    companion object {
        /** Pasta de assets, relativa à raiz do APK. */
        const val DIRETORIO_DE_ASSETS_PADRAO = "lexicon"

        /** Nome base do asset para [idioma]: `pt_br` ou `en`. */
        fun nomeBaseDoAsset(idioma: Idioma): String = when (idioma) {
            Idioma.PT_BR -> "pt_br"
            Idioma.EN -> "en"
        }
    }
}
