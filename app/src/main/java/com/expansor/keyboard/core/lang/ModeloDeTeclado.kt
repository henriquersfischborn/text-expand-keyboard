package com.expansor.keyboard.core.lang

/**
 * O modelo de erros de digitação: quanto custa transformar um caractere digitado errado no
 * caractere pretendido.
 *
 * Dois teclados são modelados, porque o pt-BR é digitado sobre o mesmo layout físico do inglês:
 *
 * ```
 *   q w e r t y u i o p
 *    a s d f g h j k l
 *     z x c v b n m
 * ```
 *
 * Os custos estão na mesma escala da distância de edição (1.0 = uma edição "normal"), de modo que
 * um candidato gerado pela busca na trie pode ser pontuado como
 * `custo - PESO_DA_FREQUENCIA * ln(1 + frequencia)`, que é o que faz `qasa` preferir `casa`
 * (uma substituição inteira de distância, mas uma palavra muito comum) a uma palavra mais rara na
 * mesma distância.
 *
 * Tabela de custos:
 *
 * | edição                                   | custo |
 * |------------------------------------------|-------|
 * | caractere idêntico                       | 0,00  |
 * | mesma letra, só o acento difere          | 0,30  |
 * | vizinho horizontal na mesma linha        | 0,40  |
 * | a linha acima/abaixo, mesma coluna       | 0,50  |
 * | vizinho diagonal                         | 0,60  |
 * | transposição de duas letras adjacentes   | 0,55  |
 * | duas linhas de distância (q↔z)           | 0,85  |
 * | qualquer outra coisa (substituição)      | 1,00  |
 * | inserção / remoção                       | 1,00  |
 *
 * A tabela inteira é pré-calculada num array plano na inicialização da classe: a busca chama
 * [custoDeSubstituicao] uma vez por par (caractere da consulta × nó da trie), portanto ela não
 * pode alocar e não pode fazer buscas em hash.
 */
internal object ModeloDeTeclado {

    /** Custo de um caractere inserido (um caractere que o usuário esqueceu de digitar). */
    const val CUSTO_DE_INSERCAO = 1.0f

    /** Custo de um caractere removido (um caractere que o usuário digitou por engano). */
    const val CUSTO_DE_REMOCAO = 1.0f

    /** Custo de trocar dois caracteres adjacentes ("teh" → "the"). */
    const val CUSTO_DE_TRANSPOSICAO = 0.55f

    /** Custo de uma substituição completamente não relacionada. */
    const val CUSTO_DISTANTE = 1.0f

    /** Custo quando só o diacrítico difere ("voce" → "você"). */
    const val CUSTO_DE_ACENTO = 0.30f

    /**
     * Quanto vale um nat de log-frequência no ranking final. 0,30 significa que uma palavra 10×
     * mais frequente é preferida a um candidato por outro lado igual, que é o comportamento que os
     * usuários esperam de um teclado; o modelo de proximidade ainda vence quando a distância difere
     * em mais de ~0,3.
     */
    const val PESO_DA_FREQUENCIA = 0.30f

    /** Maior código de caractere que guardamos na tabela de custos (o suplemento Latin-1 basta). */
    private const val TAMANHO_DA_TABELA = 256

    private val LINHAS = arrayOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

    /** Deslocamento horizontal de cada linha (o layout real é escalonado). */
    private val DESLOCAMENTOS_DE_LINHA = floatArrayOf(0.0f, 0.35f, 0.90f)

    /** Letra base de um caractere acentuado, ou 0 quando o caractere não tem acento a remover. */
    private val SEM_ACENTO = CharArray(TAMANHO_DA_TABELA)

    /** `CUSTOS[a * 256 + b]` = custo de substituição, preenchido apenas para a < b (busca simétrica). */
    private val CUSTOS = FloatArray(TAMANHO_DA_TABELA * TAMANHO_DA_TABELA)

    init {
        // --- 1. acentos: á→a, ç→c, ñ→n … (só minúsculas: quem chama converte antes) ---
        val acentuadas = mapOf(
            'á' to 'a', 'à' to 'a', 'â' to 'a', 'ã' to 'a', 'ä' to 'a', 'å' to 'a',
            'é' to 'e', 'è' to 'e', 'ê' to 'e', 'ë' to 'e',
            'í' to 'i', 'ì' to 'i', 'î' to 'i', 'ï' to 'i',
            'ó' to 'o', 'ò' to 'o', 'ô' to 'o', 'õ' to 'o', 'ö' to 'o', 'ø' to 'o',
            'ú' to 'u', 'ù' to 'u', 'û' to 'u', 'ü' to 'u',
            'ç' to 'c', 'ñ' to 'n', 'ý' to 'y', 'ÿ' to 'y', 'ß' to 's'
        )
        for ((de, para) in acentuadas) SEM_ACENTO[de.code] = para

        // --- 2. posições das teclas num layout QWERTY ---
        val coluna = IntArray(TAMANHO_DA_TABELA) { -1 }
        val linha = IntArray(TAMANHO_DA_TABELA) { -1 }
        for (r in LINHAS.indices) {
            val teclas = LINHAS[r]
            for (i in teclas.indices) {
                val codigo = teclas[i].code
                linha[codigo] = r
                coluna[codigo] = i
            }
        }

        for (a in 'a'.code..'z'.code) {
            for (b in 'a'.code..'z'.code) {
                if (b < a) continue
                val custo = when {
                    a == b -> 0.0f
                    linha[a] < 0 || linha[b] < 0 -> CUSTO_DISTANTE
                    linha[a] == linha[b] -> if (kotlin.math.abs(coluna[a] - coluna[b]) == 1) 0.40f else CUSTO_DISTANTE
                    else -> {
                        val dr = kotlin.math.abs(linha[a] - linha[b])
                        val dx = kotlin.math.abs(DESLOCAMENTOS_DE_LINHA[linha[a]] + coluna[a] - DESLOCAMENTOS_DE_LINHA[linha[b]] - coluna[b])
                        when {
                            dr == 1 && dx <= 0.75f -> 0.50f   // mesma coluna, linha seguinte (q↔a)
                            dr == 1 && dx <= 1.40f -> 0.60f   // vizinho diagonal (q↔s)
                            dr == 2 && dx <= 0.90f -> 0.85f   // duas linhas de distância, alinhadas (a↔z; q↔c é mais longe)
                            else -> CUSTO_DISTANTE
                        }
                    }
                }
                definirCusto(a, b, custo)
            }
        }

        // --- 3. tudo o que não é letra ASCII minúscula custa o valor genérico 1.0 ---
        for (a in 0 until TAMANHO_DA_TABELA) {
            for (b in a until TAMANHO_DA_TABELA) {
                if (CUSTOS[a * TAMANHO_DA_TABELA + b] == 0f && a != b) definirCusto(a, b, CUSTO_DISTANTE)
            }
        }
    }

    private fun definirCusto(a: Int, b: Int, custo: Float) {
        CUSTOS[a * TAMANHO_DA_TABELA + b] = custo
        CUSTOS[b * TAMANHO_DA_TABELA + a] = custo
    }

    /** Custo de substituição entre dois caracteres minúsculos. Nunca aloca. */
    fun custoDeSubstituicao(a: Char, b: Char): Float {
        if (a == b) return 0f
        val fa = removerAcento(a)
        val fb = removerAcento(b)
        if (fa == fb && fa != 0.toChar()) return CUSTO_DE_ACENTO
        val ca = if (fa != 0.toChar()) fa else a
        val cb = if (fb != 0.toChar()) fb else b
        if (ca.code >= TAMANHO_DA_TABELA || cb.code >= TAMANHO_DA_TABELA) return CUSTO_DISTANTE
        return CUSTOS[ca.code * TAMANHO_DA_TABELA + cb.code]
    }

    /** Forma sem acento de [c], ou o próprio [c] quando ele não tem acento. Nunca aloca. */
    fun removerAcento(c: Char): Char {
        val codigo = c.code
        if (codigo >= TAMANHO_DA_TABELA) return c
        val semAcento = SEM_ACENTO[codigo]
        return if (semAcento.code == 0) c else semAcento
    }

    /**
     * O orçamento de busca: o quão longe um candidato pode estar da palavra digitada.
     *
     * Uma edição "real" para palavras curtas, duas para palavras longas o bastante para que um
     * segundo erro seja provável (`informacao` → `informação`). O valor está em unidades de custo,
     * não em distância de edição inteira: uma tecla próxima ou um acento faltando custa menos que
     * uma substituição inteira.
     */
    fun orcamentoPara(comprimento: Int): Float = when {
        comprimento <= 2 -> 1.0f
        comprimento <= 6 -> 1.15f
        else -> 2.0f
    }

    /**
     * O orçamento da primeira passada, barata, de [orcamentoPara].
     *
     * Cada tecla pressionada executa esta passada primeiro: ela aceita todo erro único (uma
     * substituição distante custa exatamente 1.0, um acento faltando 0.3), que é o que quase todas
     * as correções reais são. A passada larga de [orcamentoPara] só roda quando a primeira não
     * encontrou nada, porque uma busca que permite duas edições inteiras visita uma ordem de
     * grandeza mais nós da trie.
     */
    fun orcamentoEstreitoPara(comprimento: Int): Float = when {
        comprimento <= 2 -> 1.0f
        else -> 1.15f
    }
}
