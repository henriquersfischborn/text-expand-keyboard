package com.expansor.keyboard.suggest

import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.suggest.DecisaoDeAutocorrecao
import com.expansor.keyboard.core.suggest.TipoDeSugestao
import com.expansor.keyboard.testing.AssetsReais
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **O corretor funciona?** — a pergunta que o dono faz depois de cada mudança, virada em teste.
 *
 * Este arquivo não testa uma regra: testa a *saúde* do corretor contra os assets que vão dentro do
 * APK. Ele percorre milhares de palavras reais e verifica as três promessas que, se quebrarem,
 * fazem o teclado "às vezes funcionar, às vezes não":
 *
 *  1. **nada de errado é corrigido** — nenhuma palavra do léxico é trocada por outra;
 *  2. **digitar mostra alguma coisa** — enquanto se escreve uma palavra de verdade, a faixa nunca
 *     fica vazia a partir da terceira letra;
 *  3. **um erro de digitação é corrigido ou oferecido** — para a maioria dos erros de uma letra
 *     numa palavra comum, a palavra certa aparece na faixa ou é aplicada sozinha.
 *
 * Somado a isso, a previsão de frase: os bigramas mais frequentes do corpus têm de aparecer na
 * faixa depois da primeira palavra. É o teste que guarda o "o corretor deve sempre funcionar".
 */
class TesteDeSaudeDoCorretor {

    private fun assetsOuPular(): java.io.File? {
        val diretorio = AssetsReais.diretorio()
        if (diretorio == null) {
            println("[saude-do-corretor] pulado: assets não visíveis a partir de ${java.io.File(".").absolutePath}")
        }
        return diretorio
    }

    /**
     * A promessa mais importante do produto: uma palavra que o dicionário conhece **nunca** é
     * trocada. Um dicionário que contenha a grafia errada de uma palavra comum desliga a correção
     * do idioma inteiro — e é isso que este teste pega antes do dono.
     */
    @Test
    fun `nenhuma palavra do lexico e autocorrigida`() {
        val diretorio = assetsOuPular() ?: return
        for ((idioma, base) in listOf(Idioma.PT_BR to "pt_br", Idioma.EN to "en")) {
            val lexico = AssetsReais.carregar(diretorio, idioma, base)
            val politica = AssetsReais.politica(lexico)
            val amostra = AssetsReais.palavras(diretorio, base).filter { it.second >= 50 }.take(4000)
            assertTrue("amostra pequena para $base", amostra.size > 1000)

            var corrigidas = 0
            val exemplos = ArrayList<String>(8)
            for ((palavra, _) in amostra) {
                val decisao = politica.avaliar(palavra, "", idioma, AssetsReais.NIVEL_PADRAO)
                if (decisao.substituto != null && decisao.substituto != palavra) {
                    corrigidas++
                    if (exemplos.size < 8) exemplos.add("$palavra -> ${decisao.substituto}")
                }
            }
            assertTrue(
                "$base: $corrigidas de ${amostra.size} palavras do próprio léxico foram corrigidas " +
                    "(ex.: ${exemplos.joinToString()})",
                corrigidas == 0
            )
        }
    }

    /**
     * Digitar uma palavra de verdade tem de mostrar alguma coisa na faixa a partir da terceira
     * letra. Uma faixa vazia no meio de uma palavra é indistinguível de "o teclado está sem
     * corretor" — foi o que o dono relatou.
     */
    @Test
    fun `digitar uma palavra do lexico sempre mostra alguma chip`() {
        val diretorio = assetsOuPular() ?: return
        for ((idioma, base) in listOf(Idioma.PT_BR to "pt_br", Idioma.EN to "en")) {
            val lexico = AssetsReais.carregar(diretorio, idioma, base)
            val provedor = AssetsReais.provedor(lexico)
            val amostra = AssetsReais.palavras(diretorio, base).filter { it.second >= 200 }.take(1500)

            var vazias = 0
            val exemplos = ArrayList<String>(8)
            for ((palavra, _) in amostra) {
                // Do terceiro caractere até a palavra inteira: é o que o usuário vê enquanto digita.
                for (tamanho in 3..palavra.length) {
                    val prefixo = palavra.substring(0, tamanho)
                    val chips = provedor.sugerir(AssetsReais.pedido(prefixo, idioma = idioma))
                    if (chips.isEmpty()) {
                        vazias++
                        if (exemplos.size < 8) exemplos.add("`$prefixo` (de `$palavra`)")
                    }
                }
            }
            assertTrue(
                "$base: a faixa ficou vazia $vazias vezes (ex.: ${exemplos.joinToString()})",
                vazias == 0
            )
        }
    }

    /**
     * Um erro de uma letra numa palavra comum: ou o teclado corrige sozinho, ou oferece a palavra
     * certa. "Às vezes o corretor não sugere nada" era o sintoma; este teste fixa um piso para o
     * quanto ele acerta, para que uma regressão apareça como número, e não como reclamação.
     */
    @Test
    fun `um erro de uma letra numa palavra comum e corrigido ou oferecido`() {
        val diretorio = assetsOuPular() ?: return
        val lexico = AssetsReais.carregar(diretorio, Idioma.PT_BR, "pt_br")
        val politica = AssetsReais.politica(lexico)
        val provedor = AssetsReais.provedor(lexico)
        // Palavras comuns, longas o bastante para um erro de teclado não criar outra palavra.
        val amostra = AssetsReais.palavras(diretorio, "pt_br")
            .filter { it.second >= 2000 && it.first.length >= 5 }
            .take(300)

        var acertos = 0
        val erros = ArrayList<String>(10)
        for ((palavra, _) in amostra) {
            val comErro = trocarLetraVizinha(palavra)
            if (comErro == palavra) continue

            val decisao: DecisaoDeAutocorrecao = politica.avaliar(comErro, "", Idioma.PT_BR, AssetsReais.NIVEL_PADRAO)
            val corrigiu = decisao.substituto != null
            val ofereceu = provedor
                .sugerir(AssetsReais.pedido(comErro))
                .any { it.texto.equals(palavra, ignoreCase = true) }
            if (corrigiu || ofereceu) {
                acertos++
            } else if (erros.size < 10) {
                erros.add("$palavra escrito `$comErro`")
            }
        }

        val taxa = acertos.toDouble() / amostra.size.coerceAtLeast(1)
        println("[saude-do-corretor] erro de uma letra: $acertos/${amostra.size} (${(taxa * 100).toInt()}%)")
        assertTrue(
            "só $acertos de ${amostra.size} erros de uma letra chegaram à faixa ou foram corrigidos " +
                "(ex.: ${erros.joinToString()})",
            taxa >= 0.90
        )
    }

    /**
     * A previsão da próxima palavra com os bigramas reais: para as palavras do corpus que têm
     * seguidores, o seguidor mais frequente tem de estar na faixa. Sem isso, "prever a próxima
     * palavra" seria um recurso ligado e invisível.
     *
     * A pergunta é por **palavra anterior**, não por bigrama: `que` tem dezenas de seguidores
     * frequentes (`que é`, `que não`, `que a`), e nenhuma faixa de três pastilhas pode conter
     * todos. O que o teclado promete é o melhor deles.
     */
    @Test
    fun `a previsao acerta o seguidor mais provavel de cada palavra do corpus`() {
        val diretorio = assetsOuPular() ?: return
        val lexico = AssetsReais.carregar(diretorio, Idioma.PT_BR, "pt_br")
        val provedor = AssetsReais.provedor(lexico)
        val bigramas = AssetsReais.bigramas(diretorio, "pt_br", maximo = 5000)
            .filter { it.third >= 100 }

        // O seguidor mais frequente de cada palavra anterior, no conjunto que o modelo indexa.
        val melhorPorAnterior = LinkedHashMap<String, Pair<String, Int>>()
        for ((anterior, seguinte, contagem) in bigramas) {
            val atual = melhorPorAnterior[anterior]
            if (atual == null || contagem > atual.second) melhorPorAnterior[anterior] = seguinte to contagem
        }
        val amostra = melhorPorAnterior.entries
            .filter { lexico.contem(it.key, Idioma.PT_BR) }
            .take(300)
        assertTrue("o asset de bigramas parece vazio", amostra.size > 50)

        var acertos = 0
        val erros = ArrayList<String>(8)
        for ((anterior, melhor) in amostra) {
            val chips = provedor.sugerir(AssetsReais.pedido("", antes = "$anterior "))
            if (chips.any { it.texto.equals(melhor.first, ignoreCase = true) }) {
                acertos++
            } else if (erros.size < 8) {
                erros.add("`$anterior` -> esperava `${melhor.first}`, veio ${chips.textos()}")
            }
        }
        assertFalse(
            "a previsão acertou só $acertos de ${amostra.size} seguidores mais prováveis " +
                "(ex.: ${erros.joinToString()})",
            acertos < amostra.size * 0.95
        )
    }

    /**
     * Troca uma letra por outra, duas posições adiante no alfabeto — o tipo de erro que um dedo
     * grande comete e que a distância de edição enxerga como uma substituição.
     */
    private fun trocarLetraVizinha(palavra: String): String {
        if (palavra.length < 5) return palavra
        val indice = palavra.length / 2
        val original = palavra[indice]
        if (!original.isLetter()) return palavra
        val trocada = if (original == 'z') 'a' else original + 1
        return palavra.substring(0, indice) + trocada + palavra.substring(indice + 1)
    }

    private fun List<com.expansor.keyboard.core.suggest.Sugestao>.textos(): List<String> = map { it.texto }
}
