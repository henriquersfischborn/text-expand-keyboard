package com.expansor.keyboard.lang

import com.expansor.keyboard.core.lang.DictionaryLexicon
import com.expansor.keyboard.core.lang.LexiconLoader
import com.expansor.keyboard.core.model.Language
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random

/**
 * Real measurements, taken with [System.nanoTime] on the build machine.
 *
 * The numbers are printed, not asserted (except for one very generous latency ceiling), so that
 * `docs/research/D-LEX-notes.md` records what actually happened instead of an estimate. When the
 * generated assets are not reachable from the test working directory the benchmark falls back to
 * a deterministic synthetic vocabulary, so the test still says something on CI.
 */
class LexiconBenchmarkTest {

    @Test
    fun `measure load, memory, suggest latency and contains throughput`() {
        val assets = locateAssets()
        System.gc()
        Thread.sleep(150)
        val heapBefore = usedHeapBytes()

        val loadStart = System.nanoTime()
        val pair = if (assets != null) {
            println("[lexbench] source: real assets in ${assets.absolutePath}")
            loadReal(assets)
        } else {
            println("[lexbench] source: synthetic vocabulary (assets not visible from ${File(".").absolutePath})")
            loadSynthetic()
        }
        val loadMillis = (System.nanoTime() - loadStart) / 1_000_000
        val pt = pair.first
        val en = pair.second

        System.gc()
        Thread.sleep(150)
        val heapAfter = usedHeapBytes()

        println("[lexbench] cold load pt+en: $loadMillis ms")
        println("[lexbench] words: pt=${pt.wordCount()} en=${en.wordCount()}, nodes: pt=${pt.nodeCount} en=${en.nodeCount}")
        println("[lexbench] bigrams: pt=${pt.bigramCount} en=${en.bigramCount}")
        println("[lexbench] heap delta after GC: ${formatMegabytes(heapAfter - heapBefore)}")
        println("[lexbench] structural estimate: ${formatMegabytes(estimateBytes(pt, en))}")
        assertTrue("expected a real vocabulary, got ${pt.wordCount() + en.wordCount()} words", pt.wordCount() > 10_000)

        // ---- suggest latency over 2000 realistic queries ----
        val queries = buildQueries(pt, 2000)
        // Warm the JIT to a steady state: 3000 calls is enough for C2 to compile the search loop.
        repeat(3000) { index -> pt.suggest(queries[index % queries.size], Language.PT_BR, 8) }

        val averageRealistic = measureSuggest(pt, queries, 3)
        val averageWide = measureSuggest(pt, queries, 8)

        // ---- contains throughput ----
        val containsQueries = buildQueries(pt, 2000)
        val containsStart = System.nanoTime()
        var hits = 0
        repeat(100) {
            for (word in containsQueries) if (pt.contains(word, Language.PT_BR)) hits++
        }
        val containsNanos = System.nanoTime() - containsStart
        val lookups = containsQueries.size * 100
        println("[lexbench] contains: $lookups lookups in ${containsNanos / 1_000_000} ms = ${lookups * 1_000_000_000L / containsNanos} lookups/s ($hits hits)")

        // ---- predictNext latency (bigram model) ----
        val predictionStart = System.nanoTime()
        var predicted = 0
        repeat(20) {
            for (word in containsQueries) if (pt.predictNext(word, Language.PT_BR, 3).isNotEmpty()) predicted++
        }
        val predictionNanos = System.nanoTime() - predictionStart
        val predictions = containsQueries.size * 20
        println("[lexbench] predictNext: $predictions calls in ${predictionNanos / 1_000_000} ms = ${round2(predictionNanos / 1000.0 / predictions)} us/call, $predicted non-empty")

        assertTrue(
            "suggest averaged ${round2(averageRealistic)} us, expected well below 20 ms",
            averageRealistic < 20_000.0 && averageWide < 20_000.0
        )
    }

    // ---- helpers -----------------------------------------------------------------------------

    /** Times [lexicon].suggest over [queries] and returns the average in microseconds. */
    private fun measureSuggest(lexicon: DictionaryLexicon, queries: List<String>, max: Int): Double {
        var total = 0L
        var worst = 0L
        var withResults = 0
        for (query in queries) {
            val start = System.nanoTime()
            val result = lexicon.suggest(query, Language.PT_BR, max)
            val elapsed = System.nanoTime() - start
            total += elapsed
            if (elapsed > worst) worst = elapsed
            if (result.isNotEmpty()) withResults++
        }
        val average = total / 1000.0 / queries.size
        println(
            "[lexbench] suggest(max=$max): ${queries.size} queries, avg ${round2(average)} us, " +
                "worst ${round2(worst / 1000.0)} us, ${withResults * 100 / queries.size}% non-empty"
        )
        return average
    }

    /** The generated assets, if the test can see them from its working directory. */
    private fun locateAssets(): File? {
        val workingDirectory = File(System.getProperty("user.dir"))
        val roots = listOfNotNull(workingDirectory, workingDirectory.parentFile)
        for (root in roots) {
            val direct = File(root, "src/main/assets/lexicon")
            if (File(direct, "pt_br.txt").isFile && File(direct, "en.txt").isFile) return direct
            val nested = File(root, "app/src/main/assets/lexicon")
            if (File(nested, "pt_br.txt").isFile && File(nested, "en.txt").isFile) return nested
        }
        return null
    }

    private fun loadReal(directory: File): Pair<DictionaryLexicon, DictionaryLexicon> {
        val pt = LexiconLoader.build(
            Language.PT_BR,
            File(directory, "pt_br.txt").readLines().asSequence(),
            File(directory, "pt_br_bigrams.txt").takeIf { it.isFile }?.readLines()?.asSequence()
        )
        val en = LexiconLoader.build(
            Language.EN,
            File(directory, "en.txt").readLines().asSequence(),
            File(directory, "en_bigrams.txt").takeIf { it.isFile }?.readLines()?.asSequence()
        )
        return pt to en
    }

    private fun loadSynthetic(): Pair<DictionaryLexicon, DictionaryLexicon> {
        val random = Random(20_260_101L)
        fun lines(): Sequence<String> = sequence {
            val seen = HashSet<String>()
            var frequency = 9_000_000
            while (seen.size < 46_000) {
                val length = 4 + random.nextInt(9)
                val word = buildString { repeat(length) { append('a' + random.nextInt(26)) } }
                if (!seen.add(word)) continue
                yield("$word\t$frequency")
                frequency = (frequency * 98) / 100
                if (frequency < 100) frequency = 100
            }
        }
        return LexiconLoader.build(Language.PT_BR, lines()) to LexiconLoader.build(Language.EN, lines())
    }

    /**
     * Queries that look like real typing: a dictionary word with exactly one typo (substitution,
     * insertion, deletion or transposition), which is the hardest realistic case for the search
     * because it lands right at the budget boundary.
     */
    private fun buildQueries(lexicon: DictionaryLexicon, count: Int): List<String> {
        val random = Random(42)
        val result = ArrayList<String>(count)
        var attempts = 0
        while (result.size < count && attempts < count * 50) {
            attempts++
            val index = random.nextInt(lexicon.wordCount())
            val word = lexicon.wordAt(index)
            if (word.length < 3) continue
            val kind = random.nextInt(4)
            val position = random.nextInt(word.length)
            val typo = when (kind) {
                0 -> word.substring(0, position) + ('a' + random.nextInt(26)) + word.substring(position + 1)
                1 -> word.substring(0, position) + ('a' + random.nextInt(26)) + word.substring(position)
                2 -> word.removeRange(position, position + 1)
                else -> {
                    if (position == word.length - 1) continue
                    word.substring(0, position) + word[position + 1] + word[position] + word.substring(position + 2)
                }
            }
            if (typo.isNotEmpty()) result.add(typo)
        }
        while (result.size < count) result.add("zzzz")
        return result
    }

    private fun usedHeapBytes(): Long {
        val runtime = Runtime.getRuntime()
        return runtime.totalMemory() - runtime.freeMemory()
    }

    /**
     * What the structure costs by construction: characters (2 bytes each), the per-word index
     * arrays (offset + length + frequency = 12 bytes), one trie node per distinct prefix
     * (char + first child + next sibling + word slot = 14 bytes) and 8 bytes per bigram.
     */
    private fun estimateBytes(pt: DictionaryLexicon, en: DictionaryLexicon): Long {
        var bytes = 0L
        for (lexicon in listOf(pt, en)) {
            var characters = 0L
            for (index in 0 until lexicon.wordCount()) {
                characters += lexicon.wordAt(index).length
            }
            bytes += characters * 2 + lexicon.wordCount() * 12L + lexicon.nodeCount * 14L + lexicon.bigramCount * 8L
        }
        return bytes
    }

    private fun formatMegabytes(bytes: Long): String = "${round2(bytes / 1_048_576.0)} MB"

    private fun round2(value: Double): Double = Math.round(value * 100.0) / 100.0
}
