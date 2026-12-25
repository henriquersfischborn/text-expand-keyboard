package com.expansor.keyboard.core.lang

import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.store.RepositorioDeDicionarioPessoal
import java.util.Locale

/**
 * Um idioma, totalmente carregado em memória, apoiado por uma [ArvoreDePalavras] e por um
 * [ModeloDeBigramas] opcional.
 *
 * As instâncias são imutáveis e seguras para uso concorrente; [sugerir] aloca apenas os seus
 * pequenos buffers de resultado, portanto pode ser chamada da thread do IME a cada tecla digitada.
 */
class LexicoDeDicionario internal constructor(
    val idioma: Idioma,
    private val arvore: ArvoreDePalavras,
    private val bigramas: ModeloDeBigramas,
    private val ambiguidades: ModeloDeAmbiguidade = ModeloDeAmbiguidade.vazio()
) : Lexico {

    /** Número de palavras deste idioma. */
    val quantidadeDePalavras: Int get() = arvore.contagemDePalavras

    /** Número de bigramas deste idioma (0 quando os assets não têm modelo de bigramas). */
    val quantidadeDeBigramas: Int get() = bigramas.quantidade

    /** Número de nós da trie, para diagnóstico de memória. */
    internal val quantidadeDeNos: Int get() = arvore.quantidadeDeNos

    override fun estaCarregado(idioma: Idioma): Boolean = idioma == this.idioma

    override fun contem(palavra: String, idioma: Idioma): Boolean {
        if (idioma != this.idioma || palavra.isEmpty()) return false
        return arvore.contem(chaveDeBusca(palavra))
    }

    override fun frequencia(palavra: String, idioma: Idioma): Int {
        if (idioma != this.idioma || palavra.isEmpty()) return 0
        return arvore.frequenciaEm(arvore.indiceDe(chaveDeBusca(palavra)))
    }

    override fun sugerir(palavra: String, idioma: Idioma, limite: Int): List<String> {
        if (idioma != this.idioma || limite <= 0) return emptyList()
        val consulta = chaveDeBusca(palavra.trim())
        if (consulta.isEmpty() || consulta.length > ArvoreDePalavras.COMPRIMENTO_MAXIMO_DE_CONSULTA) return emptyList()

        val teto = if (limite > MAXIMO_DE_RESULTADOS) MAXIMO_DE_RESULTADOS else limite
        val indices = IntArray(teto)
        val pontuacoes = FloatArray(teto)

        // Primeira passada: todo erro único, barata o bastante para rodar a cada tecla. Só quando
        // ela não encontra nada é que pagamos a passada larga, que aceita também duas edições
        // inteiras.
        val orcamentoEstreito = ModeloDeTeclado.orcamentoEstreitoPara(consulta.length)
        var encontradas = arvore.buscar(
            consulta = consulta,
            custoMaximo = orcamentoEstreito,
            maximoDeResultados = teto,
            maximoDeNos = ArvoreDePalavras.MAXIMO_DE_NOS_DE_BUSCA,
            indicesDeResultado = indices,
            pontuacoesDeResultado = pontuacoes
        )
        val orcamentoLargo = ModeloDeTeclado.orcamentoPara(consulta.length)
        if (encontradas == 0 && orcamentoLargo > orcamentoEstreito) {
            encontradas = arvore.buscar(
                consulta = consulta,
                custoMaximo = orcamentoLargo,
                maximoDeResultados = teto,
                maximoDeNos = ArvoreDePalavras.MAXIMO_DE_NOS_DE_BUSCA,
                indicesDeResultado = indices,
                pontuacoesDeResultado = pontuacoes
            )
        }
        if (encontradas == 0) return emptyList()

        val capitalizar = palavra.isNotEmpty() && palavra[0].isUpperCase()
        val resultado = ArrayList<String>(encontradas)
        for (i in 0 until encontradas) {
            val candidata = arvore.palavraEm(indices[i])
            resultado.add(if (capitalizar) capitalizarPrimeira(candidata) else candidata)
        }
        return resultado
    }

    override fun completar(prefixo: String, idioma: Idioma, limite: Int): List<String> {
        if (idioma != this.idioma || limite <= 0) return emptyList()
        val consulta = chaveDeBusca(prefixo.trim())
        if (consulta.isEmpty() || consulta.length > ArvoreDePalavras.COMPRIMENTO_MAXIMO_DE_CONSULTA) return emptyList()

        val teto = if (limite > MAXIMO_DE_RESULTADOS) MAXIMO_DE_RESULTADOS else limite
        val indices = IntArray(teto)
        val encontradas = arvore.completar(consulta, teto, ArvoreDePalavras.MAXIMO_DE_NOS_DE_COMPLETACAO, indices)
        if (encontradas == 0) return emptyList()

        val capitalizar = prefixo.isNotEmpty() && prefixo[0].isUpperCase()
        val resultado = ArrayList<String>(encontradas)
        for (i in 0 until encontradas) {
            val candidata = arvore.palavraEm(indices[i])
            resultado.add(if (capitalizar) capitalizarPrimeira(candidata) else candidata)
        }
        return resultado
    }

    override fun preverProxima(palavraAnterior: String, idioma: Idioma, limite: Int): List<String> {
        if (idioma != this.idioma || limite <= 0 || bigramas.estaVazio()) return emptyList()
        val anterior = palavraAnterior.trim()
        if (anterior.isEmpty()) return emptyList()
        val indice = arvore.indiceDe(chaveDeBusca(anterior))
        if (indice < 0) return emptyList()

        val teto = if (limite > MAXIMO_DE_RESULTADOS) MAXIMO_DE_RESULTADOS else limite
        val buffer = IntArray(teto)
        val contagem = bigramas.seguidoresDe(indice, teto, buffer)
        if (contagem == 0) return emptyList()
        val resultado = ArrayList<String>(contagem)
        for (i in 0 until contagem) resultado.add(arvore.palavraEm(buffer[i]))
        return resultado
    }

    override fun contagemDePalavras(): Int = arvore.contagemDePalavras

    override fun ambiguidade(idioma: Idioma): ModeloDeAmbiguidade? =
        if (idioma == this.idioma && ambiguidades.contagemDeFamilias > 0) ambiguidades else null

    /** Número de famílias de palavras ambíguas carregadas para este idioma (diagnóstico). */
    val familiasAmbiguas: Int get() = ambiguidades.contagemDeFamilias

    /** A palavra como está armazenada, para diagnóstico e testes. */
    internal fun palavraEm(indice: Int): String = arvore.palavraEm(indice)

    private fun chaveDeBusca(palavra: String): String {
        for (i in palavra.indices) {
            if (palavra[i].isUpperCase()) return palavra.lowercase(Locale.ROOT)
        }
        return palavra
    }

    private fun capitalizarPrimeira(palavra: String): String {
        if (palavra.isEmpty()) return palavra
        val primeira = palavra[0]
        if (!primeira.isLowerCase()) return palavra
        return primeira.uppercaseChar() + palavra.substring(1)
    }

    companion object {
        /** Teto rígido de candidatas por chamada, independentemente do que o chamador pedir. */
        const val MAXIMO_DE_RESULTADOS = 16
    }
}

/**
 * O objeto que o IME mantém: quaisquer idiomas carregados, mais o dicionário pessoal do usuário
 * sobreposto por cima, tudo atrás de um único [Lexico].
 *
 * As palavras pessoais são sempre aceitas ([contem] é verdadeiro, [frequencia] devolve
 * [FREQUENCIA_PESSOAL]) e nunca são corrigidas: [sugerir] devolve uma lista vazia para uma palavra
 * que o usuário ensinou, de modo que o teclado nunca consegue "corrigir" um nome ou uma marca para
 * uma palavra de dicionário.
 */
class LexicoComposto internal constructor(
    private val dicionarioPessoal: RepositorioDeDicionarioPessoal?
) : Lexico {

    @Volatile
    private var dicionarios: Map<Idioma, LexicoDeDicionario> = emptyMap()

    /** Substitui o conjunto carregado; chamado por [ProvedorDeLexico] quando um idioma termina de carregar. */
    internal fun inserir(dicionario: LexicoDeDicionario) {
        dicionarios = dicionarios + (dicionario.idioma to dicionario)
    }

    internal fun remover(idioma: Idioma) {
        dicionarios = dicionarios - idioma
    }

    /** O léxico carregado de [idioma], ou null. */
    fun lexicoDe(idioma: Idioma): LexicoDeDicionario? = dicionarios[idioma]

    fun idiomasCarregados(): Set<Idioma> = dicionarios.keys

    /** Verdadeiro quando algum idioma já está carregado. Leitura sem alocar um `Set`. */
    internal fun temAlgumIdioma(): Boolean = dicionarios.isNotEmpty()

    override fun estaCarregado(idioma: Idioma): Boolean = dicionarios.containsKey(idioma)

    override fun contem(palavra: String, idioma: Idioma): Boolean {
        if (palavra.isEmpty()) return false
        dicionarios[idioma]?.let { if (it.contem(palavra, idioma)) return true }
        return dicionarioPessoal?.contem(palavra) == true
    }

    override fun frequencia(palavra: String, idioma: Idioma): Int {
        if (palavra.isEmpty()) return 0
        val corpus = dicionarios[idioma]?.frequencia(palavra, idioma) ?: 0
        if (corpus > 0) return corpus
        return if (dicionarioPessoal?.contem(palavra) == true) FREQUENCIA_PESSOAL else 0
    }

    override fun sugerir(palavra: String, idioma: Idioma, limite: Int): List<String> {
        // Uma palavra que o usuário ensinou nunca está "errada": não proponha trocá-la.
        if (dicionarioPessoal?.contem(palavra) == true) return emptyList()
        return dicionarios[idioma]?.sugerir(palavra, idioma, limite) ?: emptyList()
    }

    override fun completar(prefixo: String, idioma: Idioma, limite: Int): List<String> =
        dicionarios[idioma]?.completar(prefixo, idioma, limite) ?: emptyList()

    override fun preverProxima(palavraAnterior: String, idioma: Idioma, limite: Int): List<String> {
        return dicionarios[idioma]?.preverProxima(palavraAnterior, idioma, limite) ?: emptyList()
    }

    override fun ambiguidade(idioma: Idioma): ModeloDeAmbiguidade? = dicionarios[idioma]?.ambiguidade(idioma)

    override fun contagemDePalavras(): Int = dicionarios.values.sumOf { it.contagemDePalavras() }

    companion object {
        /** Frequência informada para uma palavra que existe apenas no dicionário pessoal. */
        const val FREQUENCIA_PESSOAL = 1
    }
}
