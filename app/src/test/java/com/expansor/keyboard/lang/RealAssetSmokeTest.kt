package com.expansor.keyboard.lang

import com.expansor.keyboard.core.lang.DictionaryLexicon
import com.expansor.keyboard.core.lang.LexiconLoader
import com.expansor.keyboard.core.model.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * End-to-end check of the *committed* assets: the fixture proves the algorithm, this proves the
 * data. It looks for `app/src/main/assets/lexicon` from the test working directory and skips
 * (printing a warning) when the assets are not reachable, so it never breaks a JVM-only CI job.
 */
class RealAssetSmokeTest {

    private fun assetsDirectory(): File? {
        val working = File(System.getProperty("user.dir"))
        val roots = listOfNotNull(working, working.parentFile)
        for (root in roots) {
            for (candidate in listOf(File(root, "src/main/assets/lexicon"), File(root, "app/src/main/assets/lexicon"))) {
                if (File(candidate, "pt_br.txt").isFile && File(candidate, "en.txt").isFile) return candidate
            }
        }
        return null
    }

    private fun load(directory: File, language: Language, base: String): DictionaryLexicon =
        LexiconLoader.build(
            language,
            File(directory, "$base.txt").readLines().asSequence(),
            File(directory, "${base}_bigrams.txt").takeIf { it.isFile }?.readLines()?.asSequence()
        )

    @Test
    fun `the shipped assets answer the corrections the keyboard promises`() {
        val directory = assetsDirectory()
        if (directory == null) {
            println("[real-assets] skipped: assets not visible from ${File(".").absolutePath}")
            return
        }
        val pt = load(directory, Language.PT_BR, "pt_br")
        val en = load(directory, Language.EN, "en")

        println("[real-assets] pt=${pt.wordCount()} words / ${pt.bigramCount} bigrams, en=${en.wordCount()} words / ${en.bigramCount} bigrams")
        assertTrue(pt.wordCount() > 40_000)
        assertTrue(en.wordCount() > 40_000)

        val expectations = listOf(
            Triple("voce", "você", pt),
            Triple("nao", "não", pt),
            Triple("qasa", "casa", pt),
            Triple("informacao", "informação", pt),
            Triple("hause", "house", en),
            Triple("teh", "the", en)
        )
        for ((typo, expected, lexicon) in expectations) {
            val language = if (lexicon === pt) Language.PT_BR else Language.EN
            val suggestions = lexicon.suggest(typo, language, 3)
            println("[real-assets] suggest(\"$typo\") = $suggestions")
            assertEquals("suggest(\"$typo\") should start with \"$expected\"", expected, suggestions.firstOrNull())
        }

        // Sanity of the bigram model on real data.
        val afterQue = pt.predictNext("que", Language.PT_BR, 3)
        println("[real-assets] predictNext(\"que\") = $afterQue")
        assertTrue(afterQue.isNotEmpty())
        val afterThe = en.predictNext("the", Language.EN, 3)
        println("[real-assets] predictNext(\"the\") = $afterThe")
        assertTrue(afterThe.isNotEmpty())

        // Every prediction must be a word the lexicon knows.
        for (word in afterQue) assertTrue("unknown prediction $word", pt.contains(word, Language.PT_BR))
        for (word in afterThe) assertTrue("unknown prediction $word", en.contains(word, Language.EN))

        // Accented and hyphenated entries survive the pipeline.
        assertTrue(pt.contains("não", Language.PT_BR))
        assertTrue(pt.contains("você", Language.PT_BR))
        assertTrue(pt.contains("coração", Language.PT_BR))
        assertTrue(en.contains("i", Language.EN))
    }
}
