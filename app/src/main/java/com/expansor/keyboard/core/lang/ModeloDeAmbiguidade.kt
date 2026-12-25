package com.expansor.keyboard.core.lang

import java.util.Locale

/**
 * Estatística das palavras de um idioma que estão **todas escritas corretamente** e só se
 * distinguem por um acento ou uma letra — `e`/`é`, `esta`/`está`, `pais`/`país`, `tem`/`têm`.
 *
 * Esta é a única parte do corretor que a evidência lexical não consegue decidir: as duas grafias
 * são palavras de verdade, então perguntar "isto está no dicionário?" não responde nada. O único
 * sinal que as separa é a palavra que vem antes, e é isso que este modelo guarda:
 * `contagem(palavra anterior -> cada membro da família)`, mais a frequência de cada membro no
 * léxico (a *base*, que vem do próprio dicionário).
 *
 * Formato do asset (`pt_br_context.txt`), gerado por `tools/build-context.ps1`:
 *
 * ```
 * FAMILY	é|e                    uma família: todo membro é uma palavra que o léxico tem
 * KEEP	e                      um membro que a frequência base não pode tocar (só o contexto pode)
 * ^	é	12044                  `^` = a palavra da família abre uma frase
 * ele	é	88231                  contagem de "ele é"
 * ele	e	12044                  contagem de "ele e"
 * ```
 *
 * A leitura é defensiva: linha malformada é descartada e asset vazio vira [vazio], o que
 * simplesmente desliga toda correção dependente de contexto. As instâncias são imutáveis e
 * seguras para compartilhar.
 */
class ModeloDeAmbiguidade private constructor(
    private val familias: Array<Familia>,
    private val porVariante: HashMap<String, Int>
) {

    /** Quantidade de famílias de palavras no modelo (diagnóstico). */
    val contagemDeFamilias: Int get() = familias.size

    /** Total de entradas de antecessor, para diagnóstico de memória. */
    val contagemDeEntradas: Int get() = familias.sumOf { it.contagemDeEntradas }

    /** A família a que [palavra] pertence, ou null quando a palavra não é ambígua. */
    fun familiaDe(palavra: String): Familia? {
        if (palavra.isEmpty()) return null
        val empacotado = porVariante[palavra.lowercase(Locale.ROOT)] ?: return null
        return familias[empacotado ushr BITS_DA_VARIANTE]
    }

    /** Verdadeiro quando [palavra] é uma das palavras que o contexto consegue distinguir. */
    fun ehAmbigua(palavra: String): Boolean = familiaDe(palavra) != null

    /**
     * Um conjunto de palavras que são todas grafias válidas de alguma coisa.
     *
     * [contagensDepoisDe] devolve a contagem de corpus de cada variante depois de um dado
     * antecessor; quando o antecessor nunca foi visto com esta família, quem chamou ainda pode
     * recorrer às frequências base — mas só para os membros que a curadoria **não** marcou como
     * palavras de verdade ([ehProtegida]).
     */
    class Familia internal constructor(
        /** Todos os membros da família, em minúsculas, do mais frequente para o menos. */
        val variantes: Array<String>,
        /** Frequência de cada variante no léxico, na ordem do corpus. */
        private val frequenciasBase: IntArray,
        /** Verdadeiro para os membros que a curadoria declarou palavras legítimas. */
        private val membrosProtegidos: BooleanArray,
        /** Chave do antecessor (`"ele"`, `"^"` para início de frase) -> contagem por variante. */
        private val porAntecessor: Map<String, IntArray>
    ) {

        val tamanho: Int get() = variantes.size

        internal val contagemDeEntradas: Int get() = porAntecessor.size

        /** Posição de [palavra] em [variantes], ou -1. */
        fun indiceDe(palavra: String): Int {
            val chave = palavra.lowercase(Locale.ROOT)
            for (i in variantes.indices) if (variantes[i] == chave) return i
            return -1
        }

        /** Contagens por variante depois de [antecessor], ou null quando esse contexto nunca apareceu. */
        fun contagensDepoisDe(antecessor: String): IntArray? = porAntecessor[antecessor]

        /** Frequência de corpus da variante [indice], ignorando o contexto. */
        fun frequenciaBaseEm(indice: Int): Int =
            if (indice in frequenciasBase.indices) frequenciasBase[indice] else 0

        /** Frequência total da família no corpus. */
        fun frequenciaBaseTotal(): Int {
            var total = 0
            for (f in frequenciasBase) total += f
            return total
        }

        /**
         * Verdadeiro quando a curadoria diz que este membro é uma palavra legítima (`esta`,
         * `séria`, `têm`). Um membro protegido só é reescrito com evidência de contexto, nunca só
         * pela frequência — é o que mantém `esta casa` e `uma séria dúvida` intactas.
         */
        fun ehProtegida(indice: Int): Boolean =
            indice in membrosProtegidos.indices && membrosProtegidos[indice]

        /** Índice do membro mais frequente. */
        fun maisFrequente(): Int {
            var melhor = 0
            for (i in frequenciasBase.indices) if (frequenciasBase[i] > frequenciasBase[melhor]) melhor = i
            return melhor
        }
    }

    companion object {
        /** Bits do índice empacotado usados para a posição da variante dentro da família. */
        private const val BITS_DA_VARIANTE = 4
        private const val MAXIMO_DE_VARIANTES = 1 shl BITS_DA_VARIANTE

        /** Chave usada para "não há palavra anterior": a palavra da família abre uma frase. */
        const val INICIO_DE_FRASE: String = "^"

        private val VAZIO = ModeloDeAmbiguidade(emptyArray(), HashMap(0))

        /** Um modelo que não sabe nada; toda consulta se abstém. */
        fun vazio(): ModeloDeAmbiguidade = VAZIO

        /**
         * Interpreta o asset de contexto. Nunca lança: linhas inutilizáveis são puladas e um
         * arquivo sem nenhuma família utilizável devolve [vazio].
         *
         * @param frequenciaDaVariante a consulta ao léxico: devolve a frequência de corpus de uma
         *   palavra, ou um número negativo quando o léxico não a tem. Além de fornecer as
         *   frequências base, ela é o filtro que garante que uma família nunca proponha uma
         *   palavra inexistente.
         */
        fun interpretar(
            linhas: Sequence<String>,
            frequenciaDaVariante: (String) -> Int = { 1 }
        ): ModeloDeAmbiguidade {
            // Duas passagens sobre uma cópia limitada: uma família e as contagens dela não precisam
            // ser adjacentes no asset, então uma linha que cita uma variante sempre acha a família.
            val todas = linhas.toList()
            val familias = ArrayList<FamiliaMutavel>()
            val palavrasProtegidas = HashSet<String>()
            val familiaDaVariante = HashMap<String, FamiliaMutavel>()

            for (linha in todas) {
                val aparada = linha.trim()
                if (aparada.isEmpty() || aparada[0] == '#') continue
                val primeiroTab = aparada.indexOf('\t')
                val cabecalho = if (primeiroTab < 0) aparada else aparada.substring(0, primeiroTab)
                when {
                    cabecalho.equals("FAMILY", ignoreCase = true) -> {
                        val familia = novaFamilia(
                            if (primeiroTab < 0) "" else aparada.substring(primeiroTab + 1),
                            frequenciaDaVariante
                        ) ?: continue
                        familias.add(familia)
                        for (variante in familia.variantes) familiaDaVariante[variante] = familia
                    }
                    cabecalho.equals("KEEP", ignoreCase = true) -> {
                        if (primeiroTab >= 0) {
                            palavrasProtegidas.add(
                                aparada.substring(primeiroTab + 1).trim().lowercase(Locale.ROOT)
                            )
                        }
                    }
                }
            }
            if (familias.isEmpty()) return vazio()

            // Uma `String` por antecessor distinto, compartilhada por todas as famílias: o asset
            // repete as mesmas 3 mil palavras em 370 famílias, e as chaves são a maior parte do
            // consumo de heap do modelo.
            val canonicas = HashMap<String, String>(4096)
            for (linha in todas) {
                val aparada = linha.trim()
                if (aparada.isEmpty() || aparada[0] == '#') continue
                val campos = aparada.split('\t')
                if (campos.size != 3) continue
                val antecessorBruto = campos[0].trim().lowercase(Locale.ROOT)
                if (antecessorBruto.isEmpty()) continue
                val variante = campos[1].trim().lowercase(Locale.ROOT)
                val contagem = campos[2].trim().toIntOrNull() ?: continue
                if (contagem <= 0) continue
                val familia = familiaDaVariante[variante] ?: continue
                val indice = familia.indiceDe(variante)
                if (indice < 0) continue
                val antecessor = canonicas.getOrPut(antecessorBruto) { antecessorBruto }
                val contagens = familia.contagens.getOrPut(antecessor) { IntArray(familia.variantes.size) }
                contagens[indice] += contagem
            }

            val porVariante = HashMap<String, Int>(familias.size * 4)
            val congeladas = ArrayList<Familia>(familias.size)
            for (mutavel in familias) {
                val membrosProtegidos = BooleanArray(mutavel.variantes.size) {
                    palavrasProtegidas.contains(mutavel.variantes[it])
                }
                val familia = Familia(mutavel.variantes, mutavel.frequenciasBase, membrosProtegidos, mutavel.contagens)
                val indiceDaFamilia = congeladas.size
                congeladas.add(familia)
                familia.variantes.forEachIndexed { indiceDaVariante, variante ->
                    porVariante[variante] = (indiceDaFamilia shl BITS_DA_VARIANTE) or indiceDaVariante
                }
            }
            return ModeloDeAmbiguidade(congeladas.toTypedArray(), porVariante)
        }

        /**
         * Monta uma família a partir de uma especificação separada por `|`, descartando os membros
         * que o léxico não tem e os que são vazios ou absurdamente longos. Devolve null quando
         * sobram menos de dois membros — uma "família" de um não tem o que decidir.
         */
        private fun novaFamilia(especificacao: String, frequenciaDaVariante: (String) -> Int): FamiliaMutavel? {
            if (especificacao.isEmpty()) return null
            val vistos = LinkedHashSet<String>()
            for (bruto in especificacao.split('|', ';')) {
                val variante = bruto.trim().lowercase(Locale.ROOT)
                if (variante.isEmpty() || variante.length > 32) continue
                if (frequenciaDaVariante(variante) < 0) continue
                vistos.add(variante)
            }
            if (vistos.size < 2 || vistos.size > MAXIMO_DE_VARIANTES) return null
            val variantes = vistos.toTypedArray()
            val frequenciasBase = IntArray(variantes.size) { frequenciaDaVariante(variantes[it]).coerceAtLeast(0) }
            return FamiliaMutavel(variantes, frequenciasBase)
        }

        private class FamiliaMutavel(val variantes: Array<String>, val frequenciasBase: IntArray) {
            val contagens = LinkedHashMap<String, IntArray>()

            fun indiceDe(palavra: String): Int {
                for (i in variantes.indices) if (variantes[i] == palavra) return i
                return -1
            }
        }
    }
}
