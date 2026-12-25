package com.expansor.keyboard.core.lang

import java.util.Locale

/**
 * As sequências de palavras que **este** usuário escreve, aprendidas no aparelho.
 *
 * O modelo de bigramas dos assets descreve a língua em geral; ele não sabe que, depois de `oi`,
 * esta pessoa escreve `bom`, e não `para`. É a diferença entre o corretor de um dicionário e o
 * corretor de um teclado que acompanha o dono — a mesma ideia que o Gboard chama de histórico
 * pessoal.
 *
 * O que é guardado, exatamente: para cada par de palavras vizinhas que o usuário **confirmou**
 * (`oi` seguido de `bom`), uma contagem. Não há frase, ordem de palavras, data, hora, nem de que
 * campo o texto veio. O par é a menor unidade capaz de prever a próxima palavra, e é o que torna
 * possível apagá-lo por inteiro em um toque.
 *
 * Estrutura: um mapa `palavra anterior -> (seguinte, contagem)`, com teto por palavra anterior e
 * teto global. A previsão lê só o balde da palavra anterior, então ela custa o mesmo que uma
 * consulta ao dicionário, por mais que o usuário escreva.
 *
 * Seguro para uso concorrente: o IME lê na thread de digitação a cada tecla, registra na mesma
 * thread ao confirmar uma palavra, e o repositório carrega o arquivo em segundo plano ao iniciar.
 */
class ModeloDeFrasesPessoais(
    /** Teto global de pares guardados; ao encher, o modelo decai (ver [podar]). */
    private val limiteDePares: Int = LIMITE_DE_PARES,
    /** Teto de seguidores guardados por palavra anterior. */
    private val limiteDeSeguidores: Int = LIMITE_DE_SEGUIDORES,
    /** Teto de uma contagem: passado isso, todas são reduzidas pela metade. */
    private val limiteDeContagem: Int = LIMITE_DE_CONTAGEM
) {

    private val trava = Any()

    /** palavra anterior -> (palavra seguinte -> quantas vezes ela veio depois). */
    private var baldes: HashMap<String, LinkedHashMap<String, Int>> = HashMap()

    @Volatile
    private var paresGuardados = 0

    /**
     * Muda a cada alteração do modelo. É o sinal que o cache da faixa usa para saber que uma
     * resposta calculada antes não vale mais: aprender uma palavra nova muda a previsão para a
     * mesma consulta.
     */
    @Volatile
    var versao: Long = 0
        private set

    /** Quantidade de pares distintos guardados (diagnóstico e limite de memória). */
    val tamanho: Int get() = paresGuardados

    /**
     * Registra que [seguinte] foi escrito logo depois de [anterior].
     *
     * Devolve falso quando algum dos dois não é uma palavra que valha aprender (vazia, com dígito,
     * com pontuação, de uma letra só) — o modelo nunca guarda pontuação, números, emoji ou trechos
     * de endereço.
     */
    fun registrar(anterior: String?, seguinte: String?): Boolean {
        val chaveAnterior = chave(anterior) ?: return false
        val chaveSeguinte = chave(seguinte) ?: return false
        if (chaveAnterior == chaveSeguinte) return false
        synchronized(trava) {
            val balde = baldes.getOrPut(chaveAnterior) { LinkedHashMap() }
            val atual = balde[chaveSeguinte]
            if (atual == null) {
                if (balde.size >= limiteDeSeguidores && !abrirEspacoNoBalde(balde)) return false
                balde[chaveSeguinte] = 1
                paresGuardados++
                if (paresGuardados > limiteDePares) podar()
            } else if (atual < limiteDeContagem) {
                balde[chaveSeguinte] = atual + 1
            } else {
                reduzirContagens()
            }
            versao++
            return true
        }
    }

    /**
     * As palavras que costumam vir depois de [anterior], as mais frequentes primeiro.
     *
     * Devolve no máximo [limite]; vazio quando o usuário nunca escreveu essa sequência.
     */
    fun preverDepois(anterior: String?, limite: Int): List<String> {
        if (limite <= 0) return emptyList()
        val chaveAnterior = chave(anterior) ?: return emptyList()
        val copia: List<Pair<String, Int>> = synchronized(trava) {
            val balde = baldes[chaveAnterior] ?: return emptyList()
            if (balde.isEmpty()) return emptyList()
            balde.entries.map { it.key to it.value }
        }
        if (copia.isEmpty()) return emptyList()
        return copia
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
            .asSequence()
            .take(limite)
            .map { it.first }
            .toList()
    }

    /** Quantas vezes [seguinte] veio depois de [anterior] (0 quando nunca veio). Para testes e diagnóstico. */
    fun contagem(anterior: String?, seguinte: String?): Int {
        val chaveAnterior = chave(anterior) ?: return 0
        val chaveSeguinte = chave(seguinte) ?: return 0
        synchronized(trava) { return baldes[chaveAnterior]?.get(chaveSeguinte) ?: 0 }
    }

    /** Todos os pares, em ordem estável, para gravação em disco. */
    fun pares(): List<ParDePalavras> {
        synchronized(trava) {
            val saida = ArrayList<ParDePalavras>(paresGuardados)
            for ((anterior, balde) in baldes) {
                for ((seguinte, contagem) in balde) {
                    saida.add(ParDePalavras(anterior, seguinte, contagem))
                }
            }
            return saida.sortedWith(compareBy({ it.anterior }, { it.seguinte }))
        }
    }

    /** Substitui todo o conteúdo (carregamento do disco). Ignora pares que não são palavras válidas. */
    fun substituir(pares: List<ParDePalavras>) {
        val novos = HashMap<String, LinkedHashMap<String, Int>>()
        var total = 0
        for (par in pares) {
            val anterior = chave(par.anterior) ?: continue
            val seguinte = chave(par.seguinte) ?: continue
            if (anterior == seguinte || par.contagem <= 0) continue
            if (total >= limiteDePares) break
            val balde = novos.getOrPut(anterior) { LinkedHashMap() }
            if (balde.size >= limiteDeSeguidores) continue
            balde[seguinte] = par.contagem.coerceAtMost(limiteDeContagem)
            total++
        }
        synchronized(trava) {
            baldes = novos
            paresGuardados = total
            versao++
        }
    }

    fun limpar() = substituir(emptyList())

    /** O modelo inteiro como texto `anterior<TAB>seguinte<TAB>contagem`, uma linha por par. */
    fun paraTexto(): String {
        val construtor = StringBuilder()
        for (par in pares()) {
            construtor.append(par.anterior).append('\t').append(par.seguinte).append('\t').append(par.contagem).append('\n')
        }
        return construtor.toString()
    }

    /**
     * Aprendizado recente vale mais que o antigo: quando o modelo enche, todas as contagens caem
     * pela metade e os pares que chegam a zero saem. É o mesmo remédio que um dicionário pessoal
     * grande precisa, e evita que uma frase de dois anos atrás domine a faixa para sempre.
     */
    private fun podar() {
        reduzirContagens()
        if (paresGuardados <= limiteDePares) return
        // Ainda cheio: descarta os pares menos frequentes até caber.
        val todos = ArrayList<ParDePalavras>(paresGuardados)
        for ((anterior, balde) in baldes) {
            for ((seguinte, contagem) in balde) todos.add(ParDePalavras(anterior, seguinte, contagem))
        }
        val metade = todos.size / 2
        if (metade <= 0) return
        val mantidos = todos
            .sortedWith(compareByDescending<ParDePalavras> { it.contagem })
            .take(todos.size - metade)
        substituir(mantidos)
    }

    private fun reduzirContagens() {
        paresGuardados = 0
        val vazios = ArrayList<String>()
        for ((anterior, balde) in baldes) {
            val iterador = balde.entries.iterator()
            while (iterador.hasNext()) {
                val entrada = iterador.next()
                val nova = entrada.value / 2
                if (nova <= 0) iterador.remove() else entrada.setValue(nova)
            }
            if (balde.isEmpty()) vazios.add(anterior) else paresGuardados += balde.size
        }
        for (anterior in vazios) baldes.remove(anterior)
    }

    /** Abre espaço num balde cheio descartando o seguidor menos frequente; falso se nada saiu. */
    private fun abrirEspacoNoBalde(balde: LinkedHashMap<String, Int>): Boolean {
        var piorChave: String? = null
        var piorContagem = Int.MAX_VALUE
        for ((chave, contagem) in balde) {
            if (contagem < piorContagem) {
                piorContagem = contagem
                piorChave = chave
            }
        }
        val alvo = piorChave ?: return false
        if (piorContagem > 1) return false // nada descartável: todos já foram reforçados
        balde.remove(alvo)
        paresGuardados--
        return true
    }

    /**
     * A chave de uma palavra aprendível: minúsculas, só letras e os separadores internos de uma
     * palavra (`'`, `-`), entre 2 e [COMPRIMENTO_MAXIMO_DE_PALAVRA] caracteres.
     *
     * Tudo o mais devolve null e nunca entra no modelo: números, pontuação, emoji, endereços.
     */
    private fun chave(bruta: String?): String? {
        if (bruta == null) return null
        val palavra = bruta.trim()
        if (palavra.length < 2 || palavra.length > COMPRIMENTO_MAXIMO_DE_PALAVRA) return null
        var letras = 0
        for (c in palavra) {
            if (c.isLetter()) {
                letras++
            } else if (c != '\'' && c != '\u2019' && c != '-') {
                return null
            }
        }
        if (letras < 2) return null
        return palavra.lowercase(Locale.ROOT)
    }

    /** Um par `anterior -> seguinte` com a contagem observada. */
    data class ParDePalavras(val anterior: String, val seguinte: String, val contagem: Int)

    companion object {
        /**
         * Interpreta o texto gravado por [paraTexto], tolerante a lixo: linha malformada é
         * descartada uma a uma. O arquivo fica no armazenamento do aparelho e pode chegar truncado
         * de uma queda de energia — um par perdido custa uma previsão, uma exceção custaria o
         * teclado.
         */
        fun deTexto(texto: String, limiteDeLinhas: Int = LIMITE_DE_LINHAS_LIDAS): List<ParDePalavras> {
            val pares = ArrayList<ParDePalavras>()
            for (linha in texto.lineSequence()) {
                if (pares.size >= limiteDeLinhas) break
                val partes = linha.split('\t')
                if (partes.size != 3) continue
                val contagem = partes[2].trim().toIntOrNull() ?: continue
                if (contagem <= 0) continue
                pares.add(ParDePalavras(partes[0], partes[1], contagem))
            }
            return pares
        }

        private const val LIMITE_DE_LINHAS_LIDAS = 20_000

        private const val LIMITE_DE_PARES = 4000
        private const val LIMITE_DE_SEGUIDORES = 8
        private const val LIMITE_DE_CONTAGEM = 60

        /** Mesmo teto do léxico; palavra maior que isto não é palavra para o teclado. */
        const val COMPRIMENTO_MAXIMO_DE_PALAVRA = ArvoreDePalavras.COMPRIMENTO_MAXIMO_DE_PALAVRA
    }
}
