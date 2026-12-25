package com.expansor.keyboard.core.lang

import com.expansor.keyboard.core.model.Idioma
import java.util.Locale

/**
 * Estimador barato de "que idioma é este?", usado para direcionar as sugestões num teclado
 * bilíngue.
 *
 * Dois níveis:
 *
 *  * [detectarPalavra] pontua uma única palavra a partir da sua forma (acentos, terminações,
 *    palavras frequentes) e de um acerto no dicionário. Nunca aloca, a menos que a palavra precise
 *    ser convertida para minúsculas, portanto é seguro chamá-lo enquanto o usuário digita.
 *  * [observar] soma essa estimativa a uma pequena janela deslizante e atualiza [atual], que é o
 *    que a faixa de sugestões deve usar: uma palavra ambígua ("no", "a", "e") não pode virar o
 *    teclado, três palavras em português seguidas devem.
 *
 * A pontuação é sempre "afinidade com português menos afinidade com inglês", portanto não depende
 * de qual idioma é o principal; [principal] é apenas o critério de desempate e o valor inicial.
 *
 * O detector tem estado mas não é seguro para uso concorrente de propósito: ele pertence a uma
 * sessão de digitação, comandado pela thread do IME. Os léxicos que ele consulta são seguros para
 * uso concorrente.
 */
class DetectorDeIdioma(
    private val principal: Idioma = Idioma.PT_BR,
    private val secundario: Idioma = Idioma.EN,
    private val tamanhoDaJanela: Int = 6
) {

    init {
        require(principal != secundario) { "the detector needs two different languages" }
    }

    private val votos = IntArray(tamanhoDaJanela.coerceAtLeast(1))
    private var posicao = 0
    private var amostras = 0

    @Volatile
    var atual: Idioma = principal
        private set

    /** Estimativa para a última palavra passada a [observar]. */
    @Volatile
    var ultimaEstimativa: Idioma = principal
        private set

    /** Esquece a janela (novo campo, nova frase, idioma trocado pelo usuário). */
    fun reiniciar() {
        votos.fill(0)
        posicao = 0
        amostras = 0
        atual = principal
        ultimaEstimativa = principal
    }

    /**
     * Afinidade com português menos afinidade com inglês para uma palavra: positivo favorece o
     * pt-BR, negativo favorece o inglês, 0 quando a palavra não diz nada. Exposto para testes e
     * para depuração.
     */
    fun pontuar(palavra: String, lexico: Lexico?): Int {
        if (palavra.isEmpty()) return 0
        val chave = if (temMaiuscula(palavra)) palavra.lowercase(Locale.ROOT) else palavra
        var pontuacao = 0

        // --- 1. caracteres que existem num idioma e não no outro ---
        var indice = 0
        val comprimento = chave.length
        while (indice < comprimento) {
            when (chave[indice]) {
                'ã', 'õ', 'ç', 'á', 'â', 'ê', 'é', 'í', 'ó', 'ô', 'ú', 'à' -> pontuacao += 3
                'k', 'w', 'y' -> pontuacao -= 1
                else -> Unit
            }
            indice++
        }

        // --- 2. terminações ---
        pontuacao += pontuacaoDeTerminacoes(chave)

        // --- 3. acertos no dicionário (sempre na convenção fixa pt-BR / inglês) ---
        if (lexico != null) {
            val emPortugues = lexico.contem(chave, Idioma.PT_BR)
            val emIngles = lexico.contem(chave, Idioma.EN)
            when {
                emPortugues && !emIngles -> pontuacao += 4
                emIngles && !emPortugues -> pontuacao -= 4
            }
        }
        return pontuacao
    }

    /** Estima o idioma de [palavra] sem mexer na janela deslizante. */
    fun detectarPalavra(palavra: String, lexico: Lexico?): Idioma = idiomaPara(pontuar(palavra, lexico))

    /**
     * Alimenta a estimativa deslizante com uma palavra confirmada e a devolve. Devolve a estimativa
     * atual para entrada vazia ou puramente numérica (nada se aprende com "123").
     */
    fun observar(palavra: String, lexico: Lexico?): Idioma {
        if (palavra.isEmpty() || palavra.none { it.isLetter() }) return atual
        val pontuacao = pontuar(palavra, lexico)
        ultimaEstimativa = idiomaPara(pontuacao)
        votos[posicao] = pontuacao
        posicao = (posicao + 1) % votos.size
        if (amostras < votos.size) amostras++

        var total = 0
        for (i in 0 until amostras) total += votos[i]
        if (total != 0) atual = idiomaPara(total)
        return atual
    }

    private fun idiomaPara(pontuacao: Int): Idioma = when {
        pontuacao > 0 -> Idioma.PT_BR
        pontuacao < 0 -> Idioma.EN
        else -> principal
    }

    private fun pontuacaoDeTerminacoes(chave: String): Int {
        var pontuacao = 0
        // Português: -ção / -ções / -mente, dígrafos nh/lh, e o muito frequente "-ão".
        if (chave.endsWith("ção") || chave.endsWith("ções")) pontuacao += 4
        else if (chave.endsWith("mente")) pontuacao += 3
        else if (chave.endsWith("nh") || chave.endsWith("ão")) pontuacao += 2
        // Inglês: -ing / -tion / -ly / -ous.
        if (chave.endsWith("ing")) pontuacao -= 3
        if (chave.endsWith("tion") || chave.endsWith("ly") || chave.endsWith("ous")) pontuacao -= 2
        pontuacao += pontuacaoDePalavraComum(chave)
        return pontuacao
    }

    /**
     * As cinquenta palavras mais frequentes de cada idioma. Um `when` sobre a string inteira é
     * compilado para um switch de hash, portanto isso custa um hash e uma comparação — sem
     * alocação, sem busca em mapa.
     */
    private fun pontuacaoDePalavraComum(chave: String): Int = when (chave) {
        "o", "a", "os", "as", "de", "que", "não", "uma", "para", "com", "você", "mais",
        "como", "mas", "isso", "ele", "ela", "eu", "se", "por", "muito", "aqui", "já",
        "também", "quando", "porque", "agora", "está", "sou", "obrigado", "oi", "tudo",
        "bem", "então", "vamos", "vocês", "eles", "elas", "foi", "tem", "vou", "nós" -> 5
        "the", "and", "to", "of", "is", "you", "that", "it", "in", "was", "for", "on",
        "are", "with", "be", "this", "have", "from", "or", "one", "had", "by",
        "but", "not", "what", "all", "were", "when", "we", "there", "can", "an", "your",
        "which", "their", "said", "if", "do", "will", "each", "about", "how", "up",
        "out", "them", "then", "she", "he", "i" -> -5
        else -> 0
    }

    private fun temMaiuscula(palavra: String): Boolean {
        for (i in palavra.indices) if (palavra[i].isUpperCase()) return true
        return false
    }
}
