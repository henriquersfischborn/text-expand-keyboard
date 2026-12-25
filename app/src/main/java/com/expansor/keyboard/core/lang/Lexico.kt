package com.expansor.keyboard.core.lang

import com.expansor.keyboard.core.model.Idioma

/**
 * Base de conhecimento de palavras somente-leitura.
 *
 * As implementações precisam ser seguras para chamada na thread do IME e rápidas: espera-se que
 * [contem] e [frequencia] rodem em poucos microssegundos, e [sugerir] bem abaixo de 5 ms para a
 * primeira página de candidatas.
 *
 * O contrato esconde de propósito o formato de armazenamento (asset comprimido, trie, sobreposições
 * do dicionário pessoal) para que o teclado não precise saber se um dado idioma foi carregado de um
 * asset, da rede (nunca) ou do dicionário pessoal do usuário.
 */
interface Lexico {

    fun estaCarregado(idioma: Idioma): Boolean

    /** Verdadeiro quando [palavra] é uma palavra conhecida de [idioma] (sem diferenciar caixa). */
    fun contem(palavra: String, idioma: Idioma): Boolean

    /** Frequência de corpus de [palavra] (0 quando desconhecida). Quanto maior, mais comum. */
    fun frequencia(palavra: String, idioma: Idioma): Int

    /**
     * Candidatas no estilo corretor ortográfico para [palavra], as melhores primeiro. As
     * implementações podem usar um índice de distância de edição, uma caminhada na trie ou ambos.
     * Nunca deve devolver a própria [palavra], a menos que seja uma normalização válida (de outra
     * caixa).
     */
    fun sugerir(palavra: String, idioma: Idioma, limite: Int): List<String>

    /**
     * Palavras que **começam** com [prefixo], as mais frequentes primeiro.
     *
     * É a pergunta da tecla em andamento: enquanto o usuário escreve `descul`, o que ele quer ver é
     * `desculpa`, e não uma correção ortográfica — as letras que faltam seriam tratadas como erros
     * pela distância de edição. Devolve lista vazia quando nada começa assim (ou quando a
     * implementação não sabe completar).
     */
    fun completar(prefixo: String, idioma: Idioma, limite: Int): List<String> = emptyList()

    /**
     * Palavras que comumente seguem [palavraAnterior] (modelo de bigramas). Vazio quando nenhum
     * modelo está carregado.
     */
    fun preverProxima(palavraAnterior: String, idioma: Idioma, limite: Int): List<String>

    /**
     * Estatística de contexto das palavras de [idioma] que estão todas escritas corretamente e só
     * se distinguem por um acento ou uma letra (`e`/`é`, `esta`/`está`), ou null quando o idioma
     * não tem esse modelo carregado.
     *
     * É o único conhecimento do motor que não é lexical: o corretor precisa dele para decidir entre
     * duas palavras que o dicionário aceita. Um modelo nulo simplesmente desliga essa classe de
     * correção ([com.expansor.keyboard.core.suggest.MotorDeAutocorrecaoPorPolitica] então se comporta
     * como antes).
     */
    fun ambiguidade(idioma: Idioma): ModeloDeAmbiguidade? = null

    /** Número total de palavras carregadas, para diagnóstico. */
    fun contagemDePalavras(): Int
}
