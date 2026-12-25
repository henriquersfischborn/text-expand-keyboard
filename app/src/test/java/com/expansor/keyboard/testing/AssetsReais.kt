package com.expansor.keyboard.testing

import com.expansor.keyboard.core.lang.CarregadorDeLexico
import com.expansor.keyboard.core.lang.LexicoDeDicionario
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.model.NivelDeAutocorrecao
import com.expansor.keyboard.core.suggest.MotorDeAutocorrecaoPorPolitica
import com.expansor.keyboard.core.suggest.PedidoDeSugestao
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.suggest.ProvedorDeSugestoesDoMotor
import com.expansor.keyboard.core.suggest.Sugestao
import java.io.File

/**
 * Os assets de léxico *versionados*, carregados como o APK os carrega.
 *
 * Os testes com dados escritos à mão provam o algoritmo; estes provam os **dados**. Existem porque
 * um asset pode estar correto sintaticamente e ainda assim deixar o corretor inútil (uma palavra
 * comum ausente, um bigrama apontando para fora do vocabulário).
 *
 * Quando os assets não estão visíveis a partir do diretório de trabalho (uma execução só de JVM,
 * fora do projeto), o teste que chamou imprime um aviso e é pulado — nunca falha por ambiente.
 */
object AssetsReais {

    fun diretorio(): File? {
        val trabalho = File(System.getProperty("user.dir"))
        val raizes = listOfNotNull(trabalho, trabalho.parentFile)
        for (raiz in raizes) {
            for (candidato in listOf(
                File(raiz, "src/main/assets/lexicon"),
                File(raiz, "app/src/main/assets/lexicon")
            )) {
                if (File(candidato, "pt_br.txt").isFile && File(candidato, "en.txt").isFile) return candidato
            }
        }
        return null
    }

    fun carregar(diretorio: File, idioma: Idioma, base: String): LexicoDeDicionario =
        CarregadorDeLexico.construir(
            idioma,
            File(diretorio, "$base.txt").readLines().asSequence(),
            File(diretorio, "${base}_bigrams.txt").takeIf { it.isFile }?.readLines()?.asSequence()
        )

    /** As palavras do asset, na ordem de frequência, com a frequência de corpus. */
    fun palavras(diretorio: File, base: String): List<Pair<String, Int>> =
        File(diretorio, "$base.txt").readLines().mapNotNull { linha ->
            val partes = linha.trim().split('\t')
            if (partes.size != 2) return@mapNotNull null
            val frequencia = partes[1].trim().toIntOrNull() ?: return@mapNotNull null
            partes[0].trim() to frequencia
        }

    /** Os pares `anterior seguinte<TAB>contagem` do asset de bigramas. */
    fun bigramas(diretorio: File, base: String, maximo: Int = Int.MAX_VALUE): List<Triple<String, String, Int>> {
        val arquivo = File(diretorio, "${base}_bigrams.txt")
        if (!arquivo.isFile) return emptyList()
        return arquivo.readLines().asSequence().mapNotNull { linha ->
            val tabulacao = linha.trim().lastIndexOf('\t')
            if (tabulacao <= 0) return@mapNotNull null
            val contagem = linha.trim().substring(tabulacao + 1).trim().toIntOrNull() ?: return@mapNotNull null
            val par = linha.trim().substring(0, tabulacao).split(' ')
            if (par.size != 2) return@mapNotNull null
            Triple(par[0].lowercase(), par[1].lowercase(), contagem)
        }.take(maximo).toList()
    }

    /** Um provedor de sugestões + política montados como o teclado os monta. */
    fun provedor(lexico: LexicoDeDicionario): ProvedorDeSugestoesDoMotor =
        ProvedorDeSugestoesDoMotor(lexico = { lexico })

    fun politica(lexico: LexicoDeDicionario): MotorDeAutocorrecaoPorPolitica =
        MotorDeAutocorrecaoPorPolitica(lexico = { lexico })

    fun pedido(
        palavra: String,
        antes: String = "",
        idioma: Idioma = Idioma.PT_BR,
        limite: Int = 3
    ) = PedidoDeSugestao(
        antes = antes,
        palavraAtual = palavra,
        idioma = idioma,
        configuracoes = Configuracoes(sugestoesBilingues = false),
        limite = limite
    )

    fun List<Sugestao>.textos(): List<String> = map(Sugestao::texto)

    /** O nível de autocorreção com que o teclado sai de fábrica. */
    val NIVEL_PADRAO: NivelDeAutocorrecao = NivelDeAutocorrecao.MODERADA
}
