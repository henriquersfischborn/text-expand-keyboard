package com.expansor.keyboard.core.lang

import kotlin.math.ln
import kotlin.math.min

/**
 * A base de conhecimento de palavras: uma trie compacta sobre todo o vocabulário mais um
 * reservatório de caracteres.
 *
 * Por que uma trie e não um mapa hash + índice de deleções do SymSpell (o outro desenho que
 * alcança a mesma latência)? Porque a trie responde *às duas* perguntas que o teclado faz com a
 * mesma estrutura:
 *
 *  * "isto é uma palavra, e quão frequente é" é uma caminhada de `comprimento` nós — no máximo
 *    ~10 comparações entre irmãos por caractere, sem hashing de uma `String`, sem alocação;
 *  * "quais palavras estão a k erros deste prefixo" é uma caminhada em profundidade que poda uma
 *    subárvore inteira assim que a célula mais barata da linha de distância de edição ultrapassa
 *    o orçamento.
 *
 * Um índice SymSpell do mesmo vocabulário precisa de ~320 mil entradas de deleção com chave de
 * string para distância 1 e ~1,4 milhão para distância 2 (dezenas de megabytes de sobrecarga de
 * `HashMap` num celular); a trie precisa de um nó por caractere (~14 bytes), isto é, ~5 MB para
 * um idioma de 46 mil palavras, e fornece distâncias *exatas* para todo o modelo ponderado em vez
 * de um superconjunto de candidatos que precisaria ser verificado depois. Veja
 * docs/research/D-LEX-notes.md para as medições.
 *
 * Layout:
 *  * `reservatorio` + `deslocamentos` + `comprimentos` guardam cada palavra uma única vez, em
 *    ordem de frequência (o índice 0 é a palavra mais frequente do idioma);
 *  * `frequencias[i]` é a frequência de corpus da palavra `i`;
 *  * a trie é armazenada em arrays paralelos (`caractereDoNo`, `primeiroFilho`, `proximoIrmao`,
 *    `palavraDoNo`): o nó 0 é a raiz, os filhos são uma lista simplesmente encadeada e
 *    `palavraDoNo` mapeia um nó terminal de volta para o seu índice no reservatório (-1 para nós
 *    internos).
 *
 * Todo método pode ser chamado concorrentemente: a estrutura é imutável depois de
 * [Construtor.construir].
 */
internal class ArvoreDePalavras(
    private val reservatorio: CharArray,
    private val deslocamentos: IntArray,
    private val comprimentos: IntArray,
    val frequencias: IntArray,
    private val caractereDoNo: CharArray,
    private val primeiroFilho: IntArray,
    private val proximoIrmao: IntArray,
    private val palavraDoNo: IntArray
) {

    val contagemDePalavras: Int get() = frequencias.size

    /** Quantidade de nós da trie (um por prefixo distinto), para diagnóstico de memória. */
    val quantidadeDeNos: Int get() = caractereDoNo.size

    /** A palavra mais longa do vocabulário. */
    val comprimentoMaximoDePalavra: Int = comprimentos.maxOrNull() ?: 0

    fun palavraEm(indice: Int): String = String(reservatorio, deslocamentos[indice], comprimentos[indice])

    fun frequenciaEm(indice: Int): Int = if (indice < 0 || indice >= frequencias.size) 0 else frequencias[indice]

    /**
     * Índice no reservatório de [palavra] (já em minúsculas), ou -1. Sem alocação: caminha a trie
     * diretamente sobre os caracteres do chamador.
     */
    fun indiceDe(palavra: CharSequence): Int {
        var no = 0
        var i = 0
        val n = palavra.length
        while (i < n) {
            val c = palavra[i]
            var filho = primeiroFilho[no]
            while (filho != -1 && caractereDoNo[filho] != c) filho = proximoIrmao[filho]
            if (filho == -1) return -1
            no = filho
            i++
        }
        return palavraDoNo[no]
    }

    fun contem(palavra: CharSequence): Boolean = indiceDe(palavra) >= 0

    /**
     * Caminhada de Damerau-Levenshtein ponderada sobre a trie.
     *
     * Escreve os melhores [maximoDeResultados] índices do reservatório em [indicesDeResultado] e
     * suas pontuações em [pontuacoesDeResultado] (menor é melhor), devolvendo quantos foram
     * escritos. Quem chama fornece os buffers para que uma tecla pressionada não aloque uma `List`
     * por candidato.
     *
     * @param consulta palavra em minúsculas sendo digitada, comprimento de 1 a
     *   [COMPRIMENTO_MAXIMO_DE_CONSULTA]
     * @param custoMaximo orçamento de custo; veja [ModeloDeTeclado.orcamentoPara]
     * @param maximoDeNos teto rígido de nós visitados, para que uma consulta patológica não trave
     *   o IME
     */
    fun buscar(
        consulta: CharSequence,
        custoMaximo: Float,
        maximoDeResultados: Int,
        maximoDeNos: Int,
        indicesDeResultado: IntArray,
        pontuacoesDeResultado: FloatArray
    ): Int {
        val n = consulta.length
        if (n == 0 || maximoDeResultados <= 0) return 0

        val limiteDeProfundidade = min(n + 1 + custoMaximo.toInt(), comprimentoMaximoDePalavra + 1)
        val passo = n + 1
        val linhas = FloatArray((limiteDeProfundidade + 2) * passo)

        // Linha 0: o prefixo vazio da trie contra todo prefixo da consulta.
        for (j in 0..n) linhas[j] = j.toFloat()

        val pilhaDeNos = IntArray(limiteDeProfundidade + 1)
        val pilhaDeCursores = IntArray(limiteDeProfundidade + 1)
        var encontrados = 0
        var visitas = 0

        pilhaDeNos[0] = 0
        pilhaDeCursores[0] = primeiroFilho[0]
        var profundidade = 0

        while (profundidade >= 0) {
            val cursor = pilhaDeCursores[profundidade]
            if (cursor == -1) {
                profundidade--
                continue
            }
            pilhaDeCursores[profundidade] = proximoIrmao[cursor]
            if (++visitas > maximoDeNos) break

            val caractereDoPai = caractereDoNo[pilhaDeNos[profundidade]]
            val caractere = caractereDoNo[cursor]
            val profundidadeDoFilho = profundidade + 1
            val baseAnterior = profundidade * passo
            val baseAtual = profundidadeDoFilho * passo
            val baseAnteriorAnterior = baseAnterior - passo

            linhas[baseAtual] = profundidadeDoFilho.toFloat() // profundidadeDoFilho remoções
            var minimo = linhas[baseAtual]
            for (j in 1..n) {
                var melhor = min(
                    linhas[baseAnterior + j] + ModeloDeTeclado.CUSTO_DE_REMOCAO,
                    linhas[baseAtual + j - 1] + ModeloDeTeclado.CUSTO_DE_INSERCAO
                )
                melhor = min(melhor, linhas[baseAnterior + j - 1] + ModeloDeTeclado.custoDeSubstituicao(consulta[j - 1], caractere))
                // Transposição: o caractere do pai e o atual são os próximos dois caracteres da
                // consulta, na ordem trocada.
                if (profundidade >= 1 && j >= 2 && consulta[j - 1] == caractereDoPai && consulta[j - 2] == caractere) {
                    melhor = min(melhor, linhas[baseAnteriorAnterior + j - 2] + ModeloDeTeclado.CUSTO_DE_TRANSPOSICAO)
                }
                linhas[baseAtual + j] = melhor
                if (melhor < minimo) minimo = melhor
            }

            if (minimo > custoMaximo) continue // nenhuma palavra sob este nó pode servir

            val indiceDaPalavra = palavraDoNo[cursor]
            if (indiceDaPalavra >= 0) {
                val custo = linhas[baseAtual + n]
                if (custo <= custoMaximo && !ehIgualAConsulta(indiceDaPalavra, consulta)) {
                    encontrados = oferecer(
                        indiceDaPalavra,
                        custo,
                        encontrados,
                        maximoDeResultados,
                        indicesDeResultado,
                        pontuacoesDeResultado
                    )
                }
            }

            if (profundidadeDoFilho < limiteDeProfundidade && primeiroFilho[cursor] != -1) {
                profundidade = profundidadeDoFilho
                pilhaDeNos[profundidade] = cursor
                pilhaDeCursores[profundidade] = primeiroFilho[cursor]
            }
        }
        return encontrados
    }

    /**
     * As palavras que **começam** com [prefixo], as mais frequentes primeiro.
     *
     * A busca por distância de edição não serve para isto: enquanto o usuário digita `ningu`, as
     * letras que faltam de `ninguém` são inserções (1,0 cada) e ficam fora do orçamento da busca —
     * a faixa ficava vazia no meio de uma palavra real. Completar o prefixo é outra pergunta, e é
     * a mais barata de todas: nenhuma edição, só descer a trie e listar os terminais dali para
     * baixo.
     *
     * Escreve até [maximoDeResultados] índices em [indicesDeResultado] e devolve quantos escreveu.
     * [maximoDeNos] limita a varredura do subtree: um prefixo de duas letras tem milhares de nós, e
     * esta chamada roda a cada tecla.
     */
    fun completar(
        prefixo: CharSequence,
        maximoDeResultados: Int,
        maximoDeNos: Int,
        indicesDeResultado: IntArray
    ): Int {
        if (prefixo.isEmpty() || maximoDeResultados <= 0) return 0
        var no = 0
        for (i in prefixo.indices) {
            val c = prefixo[i]
            var filho = primeiroFilho[no]
            while (filho != -1 && caractereDoNo[filho] != c) filho = proximoIrmao[filho]
            if (filho == -1) return 0
            no = filho
        }

        var encontrados = 0
        var visitas = 0
        val pilha = IntArray(comprimentoMaximoDePalavra + 1)
        var profundidade = 0
        pilha[0] = no
        while (profundidade >= 0) {
            val atual = pilha[profundidade]
            profundidade--
            val indiceDaPalavra = palavraDoNo[atual]
            if (indiceDaPalavra >= 0) {
                encontrados = oferecerPorFrequencia(indiceDaPalavra, encontrados, maximoDeResultados, indicesDeResultado)
            }
            var filho = primeiroFilho[atual]
            while (filho != -1) {
                if (++visitas > maximoDeNos) return encontrados
                if (profundidade + 1 < pilha.size) pilha[++profundidade] = filho
                filho = proximoIrmao[filho]
            }
        }
        return encontrados
    }

    /** Inserção no ranking top-N por frequência decrescente (empate: índice menor, que é a ordem do corpus). */
    private fun oferecerPorFrequencia(
        indice: Int,
        encontrados: Int,
        maximoDeResultados: Int,
        indices: IntArray
    ): Int {
        val frequencia = frequencias[indice]
        var posicao = if (encontrados < maximoDeResultados) encontrados else maximoDeResultados - 1
        if (encontrados == maximoDeResultados && frequencia <= frequencias[indices[posicao]]) return encontrados
        while (posicao > 0 && frequencias[indices[posicao - 1]] < frequencia) {
            indices[posicao] = indices[posicao - 1]
            posicao--
        }
        indices[posicao] = indice
        return if (encontrados < maximoDeResultados) encontrados + 1 else encontrados
    }

    /** Verdadeiro quando a palavra do reservatório em [indice] é exatamente [consulta] (a caixa já está normalizada). */
    private fun ehIgualAConsulta(indice: Int, consulta: CharSequence): Boolean {
        val comprimento = comprimentos[indice]
        if (comprimento != consulta.length) return false
        val deslocamento = deslocamentos[indice]
        for (i in 0 until comprimento) {
            if (reservatorio[deslocamento + i] != consulta[i]) return false
        }
        return true
    }

    /**
     * Inserção no ranking top-N de tamanho fixo (N ≤ 32, portanto uma inserção linear é mais
     * barata que qualquer heap e produz uma ordem estável).
     */
    private fun oferecer(
        indice: Int,
        custo: Float,
        encontrados: Int,
        maximoDeResultados: Int,
        indices: IntArray,
        pontuacoes: FloatArray
    ): Int {
        val pontuacao = custo - ModeloDeTeclado.PESO_DA_FREQUENCIA * ln(1f + frequencias[indice])
        var posicao = min(encontrados, maximoDeResultados)
        if (posicao == maximoDeResultados && pontuacao >= pontuacoes[maximoDeResultados - 1]) return encontrados
        if (posicao == maximoDeResultados) posicao--
        while (posicao > 0 && pontuacoes[posicao - 1] > pontuacao) {
            indices[posicao] = indices[posicao - 1]
            pontuacoes[posicao] = pontuacoes[posicao - 1]
            posicao--
        }
        indices[posicao] = indice
        pontuacoes[posicao] = pontuacao
        return if (encontrados < maximoDeResultados) encontrados + 1 else encontrados
    }

    // -----------------------------------------------------------------------------------------
    // Construtor
    // -----------------------------------------------------------------------------------------

    /**
     * Constrói uma [ArvoreDePalavras] em uma única passada. As palavras devem ser adicionadas da
     * mais frequente para a menos frequente; essa ordem é o índice no reservatório e é usada pelo
     * modelo de bigramas e pelos critérios de desempate do ranking.
     */
    class Construtor(private val palavrasEsperadas: Int = 4096) {

        private var reservatorio = CharArray(palavrasEsperadas * 8)
        private var tamanhoDoReservatorio = 0
        private var deslocamentos = IntArray(palavrasEsperadas)
        private var comprimentos = IntArray(palavrasEsperadas)
        private var frequencias = IntArray(palavrasEsperadas)
        private var quantidadeDePalavras = 0

        private var capacidadeDeNos = palavrasEsperadas * 8 + 1
        private var caractereDoNo = CharArray(capacidadeDeNos)
        private var primeiroFilho = IntArray(capacidadeDeNos) { -1 }
        private var proximoIrmao = IntArray(capacidadeDeNos) { -1 }
        private var palavraDoNo = IntArray(capacidadeDeNos) { -1 }
        private var quantidadeDeNos = 1 // o nó 0 é a raiz

        /** Adiciona [palavra] (em minúsculas, já validada) e devolve seu índice no reservatório, ou -1. */
        fun adicionar(palavra: String, frequencia: Int): Int {
            if (palavra.isEmpty() || palavra.length > COMPRIMENTO_MAXIMO_DE_PALAVRA) return -1
            if (quantidadeDePalavras == deslocamentos.size) crescerPalavras()
            val indice = quantidadeDePalavras
            deslocamentos[indice] = tamanhoDoReservatorio
            comprimentos[indice] = palavra.length
            frequencias[indice] = if (frequencia < 0) 0 else frequencia
            if (tamanhoDoReservatorio + palavra.length > reservatorio.size) {
                reservatorio = reservatorio.copyOf(maior(reservatorio.size * 2, tamanhoDoReservatorio + palavra.length))
            }
            palavra.toCharArray(reservatorio, tamanhoDoReservatorio)
            tamanhoDoReservatorio += palavra.length
            quantidadeDePalavras++

            var no = 0
            for (i in palavra.indices) {
                val c = palavra[i]
                var filho = primeiroFilho[no]
                while (filho != -1 && caractereDoNo[filho] != c) filho = proximoIrmao[filho]
                if (filho == -1) {
                    if (quantidadeDeNos == capacidadeDeNos) crescerNos()
                    filho = quantidadeDeNos++
                    caractereDoNo[filho] = c
                    proximoIrmao[filho] = primeiroFilho[no]
                    primeiroFilho[no] = filho
                }
                no = filho
            }
            palavraDoNo[no] = indice
            return indice
        }

        /**
         * Verdadeiro quando [palavra] já foi adicionada. Usado pelo carregador para eliminar
         * duplicatas de um asset sem manter uma segunda cópia de cada palavra num `HashSet`.
         */
        fun contemPalavra(palavra: String): Boolean {
            var no = 0
            for (i in palavra.indices) {
                var filho = primeiroFilho[no]
                while (filho != -1 && caractereDoNo[filho] != palavra[i]) filho = proximoIrmao[filho]
                if (filho == -1) return false
                no = filho
            }
            return palavraDoNo[no] >= 0
        }

        private fun crescerPalavras() {
            val capacidade = deslocamentos.size * 2
            deslocamentos = deslocamentos.copyOf(capacidade)
            comprimentos = comprimentos.copyOf(capacidade)
            frequencias = frequencias.copyOf(capacidade)
        }

        private fun crescerNos() {
            val capacidade = capacidadeDeNos * 2
            caractereDoNo = caractereDoNo.copyOf(capacidade)
            primeiroFilho = primeiroFilho.copyOf(capacidade)
            proximoIrmao = proximoIrmao.copyOf(capacidade)
            palavraDoNo = palavraDoNo.copyOf(capacidade)
            capacidadeDeNos = capacidade
        }

        fun construir(): ArvoreDePalavras {
            return ArvoreDePalavras(
                reservatorio = reservatorio.copyOf(tamanhoDoReservatorio),
                deslocamentos = deslocamentos.copyOf(quantidadeDePalavras),
                comprimentos = comprimentos.copyOf(quantidadeDePalavras),
                frequencias = frequencias.copyOf(quantidadeDePalavras),
                caractereDoNo = caractereDoNo.copyOf(quantidadeDeNos),
                primeiroFilho = primeiroFilho.copyOf(quantidadeDeNos),
                proximoIrmao = proximoIrmao.copyOf(quantidadeDeNos),
                palavraDoNo = palavraDoNo.copyOf(quantidadeDeNos)
            )
        }

        private fun maior(a: Int, b: Int) = if (a > b) a else b
    }

    companion object {
        /** Palavra mais longa que o motor guarda (igual a tools/build-lexicon.ps1). */
        const val COMPRIMENTO_MAXIMO_DE_PALAVRA = 32

        /** Consulta mais longa que [buscar] aceita; o IME não deve enviar palavras maiores. */
        const val COMPRIMENTO_MAXIMO_DE_CONSULTA = 40

        /** Teto de nós da trie visitados por consulta, para manter o IME responsivo. */
        const val MAXIMO_DE_NOS_DE_BUSCA = 120_000

        /**
         * Teto de nós visitados ao completar um prefixo. É bem menor que o da busca por edição
         * porque a completação roda **toda tecla** e não precisa do subtree inteiro: os doze
         * resultados mais frequentes de um prefixo de duas letras aparecem nos primeiros milhares
         * de nós.
         */
        const val MAXIMO_DE_NOS_DE_COMPLETACAO = 6_000
    }
}
