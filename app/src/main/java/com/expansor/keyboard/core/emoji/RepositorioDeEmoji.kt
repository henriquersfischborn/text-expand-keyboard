package com.expansor.keyboard.core.emoji

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.Normalizer

/** Um emoji do catálogo. */
data class EntradaDeEmoji(
    /** A sequência UTF-8 completa, pronta para ser inserida no editor. */
    val emoji: String,
    /** Nome humano em pt-BR, exibido pelos serviços de acessibilidade e usado pela busca. */
    val nome: String,
    /** Palavras-chave de busca, em minúsculas, misturando pt-BR e inglês de propósito. */
    val palavrasChave: List<String>,
    /** Verdadeiro quando o emoji aceita um modificador de tom de pele (U+1F3FB..U+1F3FF). */
    val aceitaTomDePele: Boolean
)

/** Uma seção do painel: uma entrada por aba. */
data class CategoriaDeEmoji(
    /** Identificador estável, usado pelo arquivo JSON e pelo painel para escolher o rótulo. */
    val identificador: String,
    /** Rótulo em pt-BR embutido no arquivo; o painel prefere o próprio recurso de texto. */
    val rotulo: String,
    val emojis: List<EntradaDeEmoji>
)

/** O que o repositório sabe sobre o arquivo neste momento. */
sealed interface EstadoDeCargaDeEmoji {
    /** Nada foi pedido ainda. */
    data object Ocioso : EstadoDeCargaDeEmoji

    /** O arquivo está sendo lido/analisado em uma thread de segundo plano. */
    data object Carregando : EstadoDeCargaDeEmoji

    /** Pronto para servir. [total] é o número de emojis no arquivo. */
    data class Pronto(val categorias: List<CategoriaDeEmoji>, val total: Int) : EstadoDeCargaDeEmoji

    /** O arquivo está ausente ou corrompido; o painel mostra um estado vazio em vez de quebrar. */
    data class Falhou(val mensagem: String) : EstadoDeCargaDeEmoji
}

/** De onde vem o JSON cru — um asset em produção, uma string ou um arquivo nos testes. */
fun interface OrigemDeEmoji {
    suspend fun ler(): String

    companion object {
        /** Lê `assets/emoji/emojis.json` fora da thread principal. */
        fun aPartirDosAssets(contexto: Context, caminho: String = CAMINHO_DO_ARQUIVO): OrigemDeEmoji {
            val assets = contexto.applicationContext.assets
            return OrigemDeEmoji { withContext(Dispatchers.IO) { assets.open(caminho).bufferedReader().use { it.readText() } } }
        }

        const val CAMINHO_DO_ARQUIVO = "emoji/emojis.json"
    }
}

/**
 * O catálogo de emojis: categorias, busca e a lista "Recentes" em memória.
 *
 * O arquivo (~120 KB de JSON, ~1.100 emojis) é analisado **uma vez**, em [despachanteDeAnalise],
 * na primeira vez que o painel o pede — nunca na thread principal do IME e nunca de novo depois
 * disso. Todo o resto (busca, recentes, tons de pele) é uma chamada comum em memória e deve ser
 * usado a partir da thread principal.
 *
 * Privacidade: a lista "Recentes" vive só na RAM e morre com o processo. Tocar em um emoji não
 * grava nada em disco, então o teclado não guarda nenhum rastro do que o usuário enviou.
 */
class RepositorioDeEmoji(
    private val origem: OrigemDeEmoji,
    private val escopo: CoroutineScope,
    private val despachanteDeAnalise: CoroutineDispatcher = Dispatchers.Default,
    private val json: Json = JSON_PADRAO
) {
    private val _estado = MutableStateFlow<EstadoDeCargaDeEmoji>(EstadoDeCargaDeEmoji.Ocioso)

    /** Estado de carga observável; o painel o coleta para renderizar assim que o arquivo está pronto. */
    val estado: StateFlow<EstadoDeCargaDeEmoji> = _estado.asStateFlow()

    private val travaDeCarga = Mutex()

    @Volatile
    private var categoriasCarregadas: List<CategoriaDeEmoji> = emptyList()

    @Volatile
    private var indice: List<EntradaIndexada> = emptyList()

    @Volatile
    private var porBase: Map<String, EntradaDeEmoji> = emptyMap()

    private val listaDeRecentes = ArrayList<String>()

    /** Quantos emojis a lista "Recentes" guarda. Corresponde a `Configuracoes.limiteDeEmojisRecentes`. */
    var limiteDeRecentes: Int = LIMITE_PADRAO_DE_RECENTES
        set(valor) {
            field = valor.coerceIn(0, LIMITE_MAXIMO_DE_RECENTES)
            apararRecentes()
        }

    /** Verdadeiro quando o arquivo já foi analisado com sucesso. */
    val estaPronto: Boolean
        get() = _estado.value is EstadoDeCargaDeEmoji.Pronto

    /** Inicia a carga em segundo plano, a menos que ela já tenha rodado ou esteja rodando. Barato a cada abertura. */
    fun preCarregar() {
        if (_estado.value is EstadoDeCargaDeEmoji.Pronto) return
        if (_estado.value is EstadoDeCargaDeEmoji.Carregando) return
        escopo.launch { carregarAgora() }
    }

    /**
     * Carrega o arquivo na corrotina chamadora e retorna verdadeiro quando deu certo.
     * Idempotente: uma segunda chamada enquanto já está pronto retorna imediatamente.
     */
    suspend fun carregarAgora(): Boolean {
        if (_estado.value is EstadoDeCargaDeEmoji.Pronto) return true
        return travaDeCarga.withLock {
            if (_estado.value is EstadoDeCargaDeEmoji.Pronto) return@withLock true
            _estado.value = EstadoDeCargaDeEmoji.Carregando
            try {
                val bruto = origem.ler()
                val analisado = withContext(despachanteDeAnalise) { analisar(bruto) }
                categoriasCarregadas = analisado.categorias
                indice = analisado.indice
                porBase = analisado.porBase
                _estado.value = EstadoDeCargaDeEmoji.Pronto(analisado.categorias, analisado.indice.size)
                true
            } catch (erro: Throwable) {
                // Um arquivo quebrado nunca pode derrubar o teclado: o painel degrada para vazio.
                categoriasCarregadas = emptyList()
                indice = emptyList()
                porBase = emptyMap()
                _estado.value = EstadoDeCargaDeEmoji.Falhou(erro.message ?: erro.javaClass.simpleName)
                false
            }
        }
    }

    /** Categorias na ordem de exibição. Vazio até [preCarregar] terminar. */
    fun categorias(): List<CategoriaDeEmoji> = categoriasCarregadas

    /** Número total de emojis carregados (0 antes de o arquivo ser analisado). */
    fun totalDeEmojis(): Int = indice.size

    /** A entrada do catálogo por trás de [emoji] (modificadores de tom de pele são removidos antes da busca). */
    fun entradaDe(emoji: String): EntradaDeEmoji? {
        val base = removerTomDePele(emoji)
        return porBase[base] ?: if (base.indexOf(CARACTERE_SELETOR_DE_VARIACAO_16) >= 0) {
            porBase[base.replace(CARACTERE_SELETOR_DE_VARIACAO_16.toString(), "")]
        } else {
            null
        }
    }

    /** Verdadeiro quando [emoji] aceita oficialmente um modificador de tom de pele. */
    fun aceitaTomDePele(emoji: String): Boolean = entradaDe(emoji)?.aceitaTomDePele == true

    /**
     * Busca em nomes e palavras-chave, sem diferenciar acentos, em uma única passada pelo catálogo.
     *
     * Ordenação: correspondências por prefixo no nome vêm primeiro, depois correspondências por
     * prefixo em uma palavra-chave, depois correspondências por trecho no nome e, por último,
     * correspondências por trecho em uma palavra-chave; empates mantêm a ordem do arquivo. Uma
     * consulta vazia/em branco retorna uma lista vazia — o painel mostra a categoria em vez disso.
     *
     * O painel agrupa as teclas digitadas (debounce), então isto roda no máximo uma vez por
     * rajada de digitação.
     */
    fun buscar(consulta: String, limite: Int = LIMITE_PADRAO_DE_BUSCA): List<String> {
        if (limite <= 0) return emptyList()
        val procurado = TextoDeEmoji.normalizar(consulta)
        if (procurado.isEmpty()) return emptyList()
        val entradas = indice
        if (entradas.isEmpty()) return emptyList()

        // Quatro grupos em vez de uma ordenação: nenhuma alocação de comparador e os resultados já
        // saem ordenados.
        val porPrefixoDeNome = ArrayList<String>(8)
        val porPrefixoDePalavraChave = ArrayList<String>(8)
        val porTrechoDeNome = ArrayList<String>(16)
        val porTrechoDePalavraChave = ArrayList<String>(16)

        for (i in entradas.indices) {
            val item = entradas[i]
            val chaveDoNome = item.chaveDoNome
            val prefixoNoNome = chaveDoNome.startsWith(procurado)
            var prefixoEmPalavraChave = false
            var trechoEmPalavraChave = false
            if (!prefixoNoNome) {
                val palavrasChave = item.chavesDePalavrasChave
                for (k in palavrasChave.indices) {
                    val palavraChave = palavrasChave[k]
                    if (!prefixoEmPalavraChave && palavraChave.startsWith(procurado)) prefixoEmPalavraChave = true
                    else if (!trechoEmPalavraChave && palavraChave.contains(procurado)) trechoEmPalavraChave = true
                    if (prefixoEmPalavraChave) break
                }
            }
            val trechoNoNome = !prefixoNoNome && chaveDoNome.contains(procurado)
            when {
                prefixoNoNome -> porPrefixoDeNome.add(item.entrada.emoji)
                prefixoEmPalavraChave -> porPrefixoDePalavraChave.add(item.entrada.emoji)
                trechoNoNome -> porTrechoDeNome.add(item.entrada.emoji)
                trechoEmPalavraChave -> porTrechoDePalavraChave.add(item.entrada.emoji)
            }
        }

        val saida = ArrayList<String>(minOf(limite, 64))
        for (grupo in arrayOf(porPrefixoDeNome, porPrefixoDePalavraChave, porTrechoDeNome, porTrechoDePalavraChave)) {
            for (i in grupo.indices) {
                saida.add(grupo[i])
                if (saida.size >= limite) return saida
            }
        }
        return saida
    }

    /** Registra [emoji] como o mais recente, sem duplicatas e respeitando [limiteDeRecentes]. */
    @Synchronized
    fun registrarRecente(emoji: String) {
        if (emoji.isEmpty()) return
        listaDeRecentes.remove(emoji)
        listaDeRecentes.add(0, emoji)
        apararRecentes()
    }

    /** Mais recentes primeiro, no máximo [limiteDeRecentes] itens. Só em memória — nunca persistido. */
    @Synchronized
    fun recentes(): List<String> = if (listaDeRecentes.isEmpty()) emptyList() else ArrayList(listaDeRecentes)

    @Synchronized
    fun limparRecentes() {
        listaDeRecentes.clear()
    }

    /**
     * Aplica o tom de pele [tom] (1 = mais claro .. 5 = mais escuro, qualquer outro valor = sem
     * tom) a [base].
     *
     * O modificador entra logo depois do ponto de código base, que é o que o Unicode espera mesmo
     * em sequências ZWJ (`🧑‍💻` com tom médio vira `🧑🏽‍💻`). Um seletor de variação perdido que
     * seguia a base é descartado, porque o tom o substitui na forma qualificada.
     */
    fun aplicarTomDePele(base: String, tom: Int): String {
        val limpa = removerTomDePele(base)
        if (limpa.isEmpty() || tom !in 1..5) return limpa
        // Nunca forjamos uma sequência que o Unicode não define: o catálogo diz quem aceita um tom.
        val conhecida = entradaDe(limpa)
        if (conhecida != null && !conhecida.aceitaTomDePele) return limpa
        val primeiro = limpa.codePointAt(0)
        val comprimentoDoPrimeiro = if (Character.isSupplementaryCodePoint(primeiro)) 2 else 1
        var seguinte = comprimentoDoPrimeiro
        if (seguinte < limpa.length && limpa.codePointAt(seguinte) == SELETOR_DE_VARIACAO_16) seguinte += 1
        return buildString(limpa.length + 2) {
            append(limpa, 0, comprimentoDoPrimeiro)
            append(TONS_DE_PELE[tom - 1])
            append(limpa, seguinte, limpa.length)
        }
    }

    /** Remove qualquer modificador de tom de pele de [emoji]. */
    fun removerTomDePele(emoji: String): String {
        if (emoji.isEmpty()) return emoji
        var limpo = emoji
        for (tom in TONS_DE_PELE) {
            if (limpo.contains(tom)) limpo = limpo.replace(tom, "")
        }
        return limpo
    }

    private fun apararRecentes() {
        val limite = limiteDeRecentes
        while (listaDeRecentes.size > limite) listaDeRecentes.removeAt(listaDeRecentes.size - 1)
    }

    // ---------------------------------------------------------------- análise

    private class EntradaIndexada(val entrada: EntradaDeEmoji, val chaveDoNome: String, val chavesDePalavrasChave: List<String>)

    private class Analisado(
        val categorias: List<CategoriaDeEmoji>,
        val indice: List<EntradaIndexada>,
        val porBase: Map<String, EntradaDeEmoji>
    )

    private fun analisar(bruto: String): Analisado {
        val arquivo = json.decodeFromString<EmojiDoArquivo>(bruto)
        val categorias = ArrayList<CategoriaDeEmoji>(arquivo.categorias.size)
        val indice = ArrayList<EntradaIndexada>(arquivo.categorias.size * 120)
        val porBase = HashMap<String, EntradaDeEmoji>(arquivo.categorias.size * 120)

        for (categoriaDoArquivo in arquivo.categorias) {
            val entradas = ArrayList<EntradaDeEmoji>(categoriaDoArquivo.emojis.size)
            for (entradaDoArquivo in categoriaDoArquivo.emojis) {
                val emoji = entradaDoArquivo.emoji
                if (emoji.isEmpty()) continue
                val palavrasChave = if (entradaDoArquivo.palavrasChave.isEmpty()) emptyList() else ArrayList(entradaDoArquivo.palavrasChave)
                val entrada = EntradaDeEmoji(
                    emoji = emoji,
                    nome = entradaDoArquivo.nome,
                    palavrasChave = palavrasChave,
                    aceitaTomDePele = entradaDoArquivo.aceitaTomDePele
                )
                entradas.add(entrada)
                indice.add(
                    EntradaIndexada(
                        entrada = entrada,
                        chaveDoNome = TextoDeEmoji.normalizar(entrada.nome),
                        chavesDePalavrasChave = if (palavrasChave.isEmpty()) emptyList() else {
                            val chaves = ArrayList<String>(palavrasChave.size)
                            for (palavraChave in palavrasChave) chaves.add(TextoDeEmoji.normalizar(palavraChave))
                            chaves
                        }
                    )
                )
                porBase.putIfAbsent(emoji, entrada)
                // Indexamos também a forma sem o seletor de variação, porque aplicar um tom de pele
                // em "☝️" produz "☝🏽", cuja base ("☝") já não tem seletor.
                if (emoji.indexOf(CARACTERE_SELETOR_DE_VARIACAO_16) >= 0) {
                    porBase.putIfAbsent(emoji.replace(CARACTERE_SELETOR_DE_VARIACAO_16.toString(), ""), entrada)
                }
            }
            categorias.add(CategoriaDeEmoji(identificador = categoriaDoArquivo.identificador, rotulo = categoriaDoArquivo.rotulo, emojis = entradas))
        }
        return Analisado(categorias, indice, porBase)
    }

    companion object {
        const val LIMITE_PADRAO_DE_BUSCA = 60
        const val LIMITE_PADRAO_DE_RECENTES = 40
        const val LIMITE_MAXIMO_DE_RECENTES = 200

        /** U+1F3FB..U+1F3FF, do mais claro ao mais escuro. */
        val TONS_DE_PELE: List<String> = listOf(
            "\uD83C\uDFFB",
            "\uD83C\uDFFC",
            "\uD83C\uDFFD",
            "\uD83C\uDFFE",
            "\uD83C\uDFFF"
        )

        private const val SELETOR_DE_VARIACAO_16 = 0xFE0F
        private const val CARACTERE_SELETOR_DE_VARIACAO_16 = '\uFE0F'

        private val JSON_PADRAO = Json { ignoreUnknownKeys = true }

        /** Fábrica de produção: lê o arquivo embutido no app. */
        fun aPartirDosAssets(contexto: Context, escopo: CoroutineScope): RepositorioDeEmoji =
            RepositorioDeEmoji(OrigemDeEmoji.aPartirDosAssets(contexto), escopo)

        /** Fábrica de teste/avançada: qualquer origem suspensa do mesmo JSON. */
        fun aPartirDoJson(escopo: CoroutineScope, despachanteDeAnalise: CoroutineDispatcher, origem: OrigemDeEmoji): RepositorioDeEmoji =
            RepositorioDeEmoji(origem, escopo, despachanteDeAnalise)
    }
}

/** Forma em minúsculas, sem acento e sem pontuação, usada pela busca nos dois lados da comparação. */
internal object TextoDeEmoji {
    fun normalizar(valor: String): String {
        if (valor.isEmpty()) return ""
        val decomposto = Normalizer.normalize(valor, Normalizer.Form.NFD)
        val saida = StringBuilder(decomposto.length)
        for (ch in decomposto) {
            when {
                ch.isLetterOrDigit() -> saida.append(ch.lowercaseChar())
                ch == ' ' || ch == '-' || ch == '_' || ch == '\'' || ch.isWhitespace() -> {
                    if (saida.isNotEmpty() && saida[saida.length - 1] != ' ') saida.append(' ')
                }
                else -> Unit // marcas combinantes depois do NFD e qualquer outro símbolo são descartados
            }
        }
        var fim = saida.length
        while (fim > 0 && saida[fim - 1] == ' ') fim--
        return if (fim == saida.length) saida.toString() else saida.substring(0, fim)
    }
}

// -------------------------------------------------------------------- DTOs do arquivo

@Serializable
internal data class EmojiDoArquivo(
    @SerialName("version") val versao: Int = 1,
    @SerialName("categories") val categorias: List<CategoriaDoArquivo> = emptyList()
)

@Serializable
internal data class CategoriaDoArquivo(
    @SerialName("id") val identificador: String = "",
    @SerialName("label") val rotulo: String = "",
    @SerialName("emojis") val emojis: List<EntradaDoArquivo> = emptyList()
)

@Serializable
internal data class EntradaDoArquivo(
    @SerialName("emoji") val emoji: String = "",
    @SerialName("name") val nome: String = "",
    @SerialName("keywords") val palavrasChave: List<String> = emptyList(),
    @SerialName("skinTones") val aceitaTomDePele: Boolean = false
)
