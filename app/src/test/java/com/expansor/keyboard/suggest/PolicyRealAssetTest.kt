package com.expansor.keyboard.suggest

import com.expansor.keyboard.core.lang.DictionaryLexicon
import com.expansor.keyboard.core.lang.LexiconLoader
import com.expansor.keyboard.core.model.AutocorrectLevel
import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.suggest.PolicyAutocorrectEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The autocorrect *policy* against the committed assets (not a fixture).
 *
 * The fixture tests prove the rules; this one proves that the data lets the rules fire. It exists
 * because a dictionary that contains the misspelling ("nao" next to "não") silently disables the
 * most common correction of the language — the policy never touches a word the lexicon knows.
 */
class PolicyRealAssetTest {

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
    fun `the shipped assets let the policy restore accents and fix typos`() {
        val directory = assetsDirectory()
        if (directory == null) {
            println("[policy-assets] skipped: assets not visible from ${File(".").absolutePath}")
            return
        }
        val pt = load(directory, Language.PT_BR, "pt_br")
        val en = load(directory, Language.EN, "en")
        val engine = PolicyAutocorrectEngine(lexicon = { pt })

        val cases = listOf(
            Triple("nao", "não", AutocorrectLevel.MODERATE),
            Triple("Nao", "Não", AutocorrectLevel.MODERATE),
            Triple("voce", "você", AutocorrectLevel.MODERATE),
            Triple("informacao", "informação", AutocorrectLevel.MODERATE),
            Triple("qasa", "casa", AutocorrectLevel.AGGRESSIVE)
        )
        for ((typed, expected, level) in cases) {
            val decision = engine.evaluate(typed, "", Language.PT_BR, level)
            assertEquals("policy($typed) should give $expected", expected, decision.replacement)
        }

        // Words that only *look* wrong must survive untouched.
        for (word in listOf("é", "e", "está", "esta", "pôde", "pode", "não", "você", "casa")) {
            val decision = engine.evaluate(word, "", Language.PT_BR, AutocorrectLevel.AGGRESSIVE)
            assertEquals("policy($word) must not change a real word", null, decision.replacement)
        }

        val english = PolicyAutocorrectEngine(lexicon = { en })
        assertEquals("the", english.evaluate("teh", "", Language.EN, AutocorrectLevel.MODERATE).replacement)
        assertEquals(null, english.evaluate("house", "", Language.EN, AutocorrectLevel.AGGRESSIVE).replacement)

        // The data must not carry the misspelling next to the word.
        assertTrue("the lexicon must not contain 'nao'", !pt.contains("nao", Language.PT_BR))
    }
}
