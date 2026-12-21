package com.expansor.keyboard.suggest

import com.expansor.keyboard.core.lang.Lexicon
import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.suggest.TypoMath
import com.expansor.keyboard.core.suggest.WordShape
import java.util.Locale

/**
 * JVM [Lexicon] backed by two small hand-written tables, so the suggestion and autocorrect tests
 * run without Android, without assets and without the real language package.
 *
 * `suggest` mimics a real dictionary: it returns every entry within edit distance 2 (accent
 * folded) plus every entry that contains the typed letters in order (`hj` -> `hoje`), closest and
 * most frequent first.
 */
class FakeLexicon(
    words: Map<Language, Map<String, Int>>,
    private val bigrams: Map<String, List<String>> = emptyMap()
) : Lexicon {

    /**
     * Lowercased (but still accented) keys, as the real `Lexicon` contract asks: `contains` is
     * case-insensitive, not accent-insensitive — `não` is a word, `nao` is a typo.
     */
    private val tables: Map<Language, Map<String, Int>> =
        words.mapValues { (_, table) -> table.mapKeys { (entry, _) -> entry.lowercase(Locale.ROOT) } }

    override fun isLoaded(language: Language): Boolean = tables.containsKey(language)

    override fun contains(word: String, language: Language): Boolean =
        frequency(word, language) > 0

    override fun frequency(word: String, language: Language): Int =
        tables[language]?.get(word.lowercase(Locale.ROOT)) ?: 0

    override fun suggest(word: String, language: Language, max: Int): List<String> {
        val table = tables[language] ?: return emptyList()
        val key = WordShape.fold(word)
        val scored = ArrayList<Pair<String, Int>>(table.size)
        for ((entry, frequency) in table) {
            val folded = WordShape.fold(entry)
            if (folded == key) {
                // The same word with different accents is a candidate; the identical word is not.
                if (entry == word.lowercase(Locale.ROOT)) continue
                scored.add(entry to 0)
                continue
            }
            val distance = TypoMath.distance(key, folded, 2)
            val abbreviation = WordShape.isSubsequence(key, folded) && entry.length <= key.length + 4
            if (distance == TypoMath.TOO_FAR && !abbreviation) continue
            val rank = if (distance == TypoMath.TOO_FAR) 2 else distance
            scored.add(entry to rank)
        }
        scored.sortWith(compareBy({ it.second }, { -table.getValue(it.first) }, { it.first }))
        val out = ArrayList<String>(minOf(max, scored.size))
        for ((entry, _) in scored) {
            if (out.size >= max) break
            out.add(entry)
        }
        return out
    }

    override fun predictNext(previousWord: String, language: Language, max: Int): List<String> =
        bigrams["${language.tag}|${WordShape.fold(previousWord)}"]?.take(max) ?: emptyList()

    override fun wordCount(): Int = tables.values.sumOf { it.size }

    companion object {

        private val PT = mapOf(
            "casa" to 1200, "casas" to 400, "caso" to 900, "casal" to 150, "casar" to 200,
            "não" to 4000, "nada" to 1500, "você" to 3500, "para" to 5000, "hoje" to 2000,
            "ação" to 800, "coração" to 900, "inglês" to 500, "então" to 2500, "são" to 3000,
            "que" to 4500, "com" to 4000, "muito" to 1800, "obrigado" to 700, "tudo" to 900,
            "bem" to 800, "vem" to 1500, "também" to 1600, "onde" to 1400, "porque" to 1900,
            "trabalho" to 1100
        )

        private val EN = mapOf(
            "the" to 6000, "hello" to 900, "what" to 3000, "voice" to 700, "house" to 800,
            "cash" to 300, "case" to 500, "and" to 5000, "when" to 2500, "where" to 2000
        )

        private val BIGRAMS = mapOf(
            "pt_BR|muito" to listOf("obrigado", "bem"),
            "pt_BR|oi" to listOf("tudo"),
            "en_US|thank" to listOf("you")
        )

        /** pt-BR + en_US fixture used by every test in this package. */
        fun bilingual(): FakeLexicon = FakeLexicon(
            mapOf(Language.PT_BR to PT, Language.EN to EN),
            BIGRAMS
        )

        /** Portuguese only: the bilingual path has nothing to merge. */
        fun portugueseOnly(): FakeLexicon = FakeLexicon(mapOf(Language.PT_BR to PT), BIGRAMS)
    }
}
