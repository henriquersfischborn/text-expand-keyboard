package com.expansor.keyboard.lang

import com.expansor.keyboard.core.lang.CarregadorDeLexico
import com.expansor.keyboard.core.lang.LexicoDeDicionario
import com.expansor.keyboard.core.model.Idioma
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Verificacao de ponta a ponta dos assets *versionados*: os dados de teste provam o algoritmo, este
 * prova os dados. Ele procura `app/src/main/assets/lexicon` a partir do diretorio de trabalho do
 * teste e e pulado (imprimindo um aviso) quando os assets nao estao acessiveis, para nunca quebrar
 * uma execucao de CI que roda apenas na JVM.
 */
class TesteDeFumacaDosAssetsReais {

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
    fun `os assets distribuidos respondem as correcoes que o teclado promete`() {
        val diretorio = diretorioDeAssets()
        if (diretorio == null) {
            println("[assets-reais] pulado: assets nao visiveis a partir de ${File(".").absolutePath}")
            return
        }
        val pt = carregar(diretorio, Idioma.PT_BR, "pt_br")
        val en = carregar(diretorio, Idioma.EN, "en")

        println(
            "[assets-reais] pt=${pt.contagemDePalavras()} palavras / ${pt.quantidadeDeBigramas} bigramas, " +
                "en=${en.contagemDePalavras()} palavras / ${en.quantidadeDeBigramas} bigramas"
        )
        assertTrue(pt.contagemDePalavras() > 40_000)
        assertTrue(en.contagemDePalavras() > 40_000)

        val esperados = listOf(
            Triple("voce", "você", pt),
            Triple("nao", "não", pt),
            Triple("qasa", "casa", pt),
            Triple("informacao", "informação", pt),
            Triple("hause", "house", en),
            Triple("teh", "the", en)
        )
        for ((erro, esperado, lexico) in esperados) {
            val idioma = if (lexico === pt) Idioma.PT_BR else Idioma.EN
            val sugestoes = lexico.sugerir(erro, idioma, 3)
            println("[assets-reais] sugerir(\"$erro\") = $sugestoes")
            assertEquals("sugerir(\"$erro\") deveria comecar por \"$esperado\"", esperado, sugestoes.firstOrNull())
        }

        // Sanidade do modelo de bigramas sobre dados reais.
        val depoisDeQue = pt.preverProxima("que", Idioma.PT_BR, 3)
        println("[assets-reais] preverProxima(\"que\") = $depoisDeQue")
        assertTrue(depoisDeQue.isNotEmpty())
        val depoisDeThe = en.preverProxima("the", Idioma.EN, 3)
        println("[assets-reais] preverProxima(\"the\") = $depoisDeThe")
        assertTrue(depoisDeThe.isNotEmpty())

        // Toda previsao precisa ser uma palavra que o lexico conhece.
        for (palavra in depoisDeQue) assertTrue("previsao desconhecida $palavra", pt.contem(palavra, Idioma.PT_BR))
        for (palavra in depoisDeThe) assertTrue("previsao desconhecida $palavra", en.contem(palavra, Idioma.EN))

        // Entradas acentuadas e com hifen sobrevivem ao pipeline.
        assertTrue(pt.contem("não", Idioma.PT_BR))
        assertTrue(pt.contem("você", Idioma.PT_BR))
        assertTrue(pt.contem("coração", Idioma.PT_BR))
        assertTrue(en.contem("i", Idioma.EN))
    }
}
