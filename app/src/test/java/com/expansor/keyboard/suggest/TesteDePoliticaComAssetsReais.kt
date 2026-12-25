package com.expansor.keyboard.suggest

import com.expansor.keyboard.core.lang.CarregadorDeLexico
import com.expansor.keyboard.core.lang.LexicoDeDicionario
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.model.NivelDeAutocorrecao
import com.expansor.keyboard.core.suggest.MotorDeAutocorrecaoPorPolitica
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A *politica* de autocorrecao contra os assets versionados (nao contra dados de teste).
 *
 * Os testes com dados de teste provam as regras; este prova que os dados deixam as regras disparar.
 * Ele existe porque um dicionario que contem a grafia errada ("nao" ao lado de "não") desliga em
 * silencio a correcao mais comum do idioma — a politica nunca toca numa palavra que o lexico
 * conhece.
 */
class TesteDePoliticaComAssetsReais {

    private fun diretorioDeAssets(): File? {
        val trabalho = File(System.getProperty("user.dir"))
        val raizes = listOfNotNull(trabalho, trabalho.parentFile)
        for (raiz in raizes) {
            for (candidato in listOf(File(raiz, "src/main/assets/lexicon"), File(raiz, "app/src/main/assets/lexicon"))) {
                if (File(candidato, "pt_br.txt").isFile && File(candidato, "en.txt").isFile) return candidato
            }
        }
        return null
    }

    private fun carregar(diretorio: File, idioma: Idioma, base: String): LexicoDeDicionario =
        CarregadorDeLexico.construir(
            idioma,
            File(diretorio, "$base.txt").readLines().asSequence(),
            File(diretorio, "${base}_bigrams.txt").takeIf { it.isFile }?.readLines()?.asSequence()
        )

    @Test
    fun `os assets distribuidos deixam a politica restaurar acentos e corrigir erros`() {
        val diretorio = diretorioDeAssets()
        if (diretorio == null) {
            println("[politica-assets] pulado: assets nao visiveis a partir de ${File(".").absolutePath}")
            return
        }
        val pt = carregar(diretorio, Idioma.PT_BR, "pt_br")
        val en = carregar(diretorio, Idioma.EN, "en")
        val motor = MotorDeAutocorrecaoPorPolitica(lexico = { pt })

        val casos = listOf(
            Triple("nao", "não", NivelDeAutocorrecao.MODERADA),
            Triple("Nao", "Não", NivelDeAutocorrecao.MODERADA),
            Triple("voce", "você", NivelDeAutocorrecao.MODERADA),
            Triple("informacao", "informação", NivelDeAutocorrecao.MODERADA),
            Triple("qasa", "casa", NivelDeAutocorrecao.AGRESSIVA)
        )
        for ((digitada, esperado, nivel) in casos) {
            val decisao = motor.avaliar(digitada, "", Idioma.PT_BR, nivel)
            assertEquals("politica($digitada) deveria dar $esperado", esperado, decisao.substituto)
        }

        // Palavras que apenas *parecem* erradas precisam sobreviver intactas.
        for (palavra in listOf("é", "e", "está", "esta", "pôde", "pode", "não", "você", "casa")) {
            val decisao = motor.avaliar(palavra, "", Idioma.PT_BR, NivelDeAutocorrecao.AGRESSIVA)
            assertEquals("politica($palavra) nao pode mudar uma palavra real", null, decisao.substituto)
        }

        val ingles = MotorDeAutocorrecaoPorPolitica(lexico = { en })
        assertEquals("the", ingles.avaliar("teh", "", Idioma.EN, NivelDeAutocorrecao.MODERADA).substituto)
        assertEquals(null, ingles.avaliar("house", "", Idioma.EN, NivelDeAutocorrecao.AGRESSIVA).substituto)

        // Os dados nao podem carregar a grafia errada ao lado da palavra.
        assertTrue("o lexico nao pode conter 'nao'", !pt.contem("nao", Idioma.PT_BR))
    }
}
