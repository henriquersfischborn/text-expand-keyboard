package com.expansor.keyboard.suggest

import com.expansor.keyboard.core.lang.Lexico
import com.expansor.keyboard.core.lang.ModeloDeAmbiguidade
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.suggest.CalculoDeErros
import com.expansor.keyboard.core.suggest.FormaDaPalavra
import java.util.Locale

/**
 * [Lexico] de JVM apoiado em duas pequenas tabelas escritas a mao, para que os testes de sugestao e
 * de autocorrecao rodem sem Android, sem assets e sem o pacote de idioma real.
 *
 * `sugerir` imita um dicionario de verdade: devolve toda entrada a distancia de edicao 2 (acento
 * dobrado) mais toda entrada que contenha as letras digitadas em ordem (`hj` -> `hoje`), a mais
 * proxima e mais frequente primeiro.
 */
class LexicoFalso(
    palavras: Map<Idioma, Map<String, Int>>,
    private val bigramas: Map<String, List<String>> = emptyMap(),
    private val ambiguidades: Map<Idioma, ModeloDeAmbiguidade> = emptyMap()
) : Lexico {

    /**
     * Chaves em minusculas (mas ainda acentuadas), como o contrato real do `Lexico` pede: `contem`
     * ignora a caixa, nao o acento — `não` e uma palavra, `nao` e um erro.
     */
    private val tabelas: Map<Idioma, Map<String, Int>> =
        palavras.mapValues { (_, tabela) -> tabela.mapKeys { (entrada, _) -> entrada.lowercase(Locale.ROOT) } }

    override fun estaCarregado(idioma: Idioma): Boolean = tabelas.containsKey(idioma)

    override fun contem(palavra: String, idioma: Idioma): Boolean =
        frequencia(palavra, idioma) > 0

    override fun frequencia(palavra: String, idioma: Idioma): Int =
        tabelas[idioma]?.get(palavra.lowercase(Locale.ROOT)) ?: 0

    override fun sugerir(palavra: String, idioma: Idioma, limite: Int): List<String> {
        val tabela = tabelas[idioma] ?: return emptyList()
        val chave = FormaDaPalavra.normalizar(palavra)
        val pontuadas = ArrayList<Pair<String, Int>>(tabela.size)
        for ((entrada, frequencia) in tabela) {
            val dobrada = FormaDaPalavra.normalizar(entrada)
            if (dobrada == chave) {
                // A mesma palavra com acentos diferentes e candidata; a palavra identica nao e.
                if (entrada == palavra.lowercase(Locale.ROOT)) continue
                pontuadas.add(entrada to 0)
                continue
            }
            val distancia = CalculoDeErros.distancia(chave, dobrada, 2)
            val abreviacao = FormaDaPalavra.ehSubsequencia(chave, dobrada) && entrada.length <= chave.length + 4
            if (distancia == CalculoDeErros.LONGE_DEMAIS && !abreviacao) continue
            val ordem = if (distancia == CalculoDeErros.LONGE_DEMAIS) 2 else distancia
            pontuadas.add(entrada to ordem)
        }
        pontuadas.sortWith(compareBy({ it.second }, { -tabela.getValue(it.first) }, { it.first }))
        val saida = ArrayList<String>(minOf(limite, pontuadas.size))
        for ((entrada, _) in pontuadas) {
            if (saida.size >= limite) break
            saida.add(entrada)
        }
        return saida
    }

    override fun preverProxima(palavraAnterior: String, idioma: Idioma, limite: Int): List<String> =
        bigramas["${idioma.etiqueta}|${FormaDaPalavra.normalizar(palavraAnterior)}"]?.take(limite) ?: emptyList()

    /** Como a trie real: as palavras que começam com o prefixo, as mais frequentes primeiro. */
    override fun completar(prefixo: String, idioma: Idioma, limite: Int): List<String> {
        if (limite <= 0) return emptyList()
        val tabela = tabelas[idioma] ?: return emptyList()
        val chave = prefixo.lowercase(Locale.ROOT)
        if (chave.isEmpty()) return emptyList()
        return tabela.entries
            .filter { it.key.startsWith(chave) }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(limite)
            .map { it.key }
    }

    override fun contagemDePalavras(): Int = tabelas.values.sumOf { it.size }

    override fun ambiguidade(idioma: Idioma): ModeloDeAmbiguidade? = ambiguidades[idioma]

    /** Este fixture mais o modelo de palavras ambiguas sob teste. */
    fun comAmbiguidades(modelo: ModeloDeAmbiguidade, idioma: Idioma = Idioma.PT_BR): LexicoFalso =
        LexicoFalso(tabelas, bigramas, ambiguidades + (idioma to modelo))

    companion object {

        private val TABELA_PT = mapOf(
            "casa" to 1200, "casas" to 400, "caso" to 900, "casal" to 150, "casar" to 200,
            "não" to 4000, "nada" to 1500, "você" to 3500, "para" to 5000, "hoje" to 2000,
            "ação" to 800, "coração" to 900, "inglês" to 500, "então" to 2500, "são" to 3000,
            "que" to 4500, "com" to 4000, "muito" to 1800, "obrigado" to 700, "tudo" to 900,
            "bem" to 800, "vem" to 1500, "também" to 1600, "onde" to 1400, "porque" to 1900,
            "trabalho" to 1100
        )

        private val TABELA_EN = mapOf(
            "the" to 6000, "hello" to 900, "what" to 3000, "voice" to 700, "house" to 800,
            "cash" to 300, "case" to 500, "and" to 5000, "when" to 2500, "where" to 2000
        )

        private val BIGRAMAS = mapOf(
            "pt_BR|muito" to listOf("obrigado", "bem"),
            "pt_BR|oi" to listOf("tudo"),
            "en_US|thank" to listOf("you")
        )

        /** Dados de teste pt-BR + en_US usados por todos os testes deste pacote. */
        fun bilingue(): LexicoFalso = LexicoFalso(
            mapOf(Idioma.PT_BR to TABELA_PT, Idioma.EN to TABELA_EN),
            BIGRAMAS
        )

        /** Somente portugues: o caminho bilingue nao tem nada para mesclar. */
        fun somentePortugues(): LexicoFalso = LexicoFalso(mapOf(Idioma.PT_BR to TABELA_PT), BIGRAMAS)
    }
}
