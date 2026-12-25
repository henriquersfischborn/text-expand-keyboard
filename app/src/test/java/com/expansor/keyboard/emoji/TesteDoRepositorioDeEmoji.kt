package com.expansor.keyboard.emoji

import com.expansor.keyboard.core.emoji.EstadoDeCargaDeEmoji
import com.expansor.keyboard.core.emoji.OrigemDeEmoji
import com.expansor.keyboard.core.emoji.RepositorioDeEmoji
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * Testes do catálogo de emojis contra o asset real embarcado.
 *
 * O JSON é a única fonte da verdade distribuída no APK, então os testes leem o próprio arquivo que
 * `tools/build-emoji.ps1` gera em vez de uma fixture: um asset quebrado faz a build falhar.
 */
class TesteDoRepositorioDeEmoji {

    companion object {
        private lateinit var json: String

        @JvmStatic
        @BeforeClass
        fun carregarAsset() {
            val candidatos = listOf(
                File("src/main/assets/emoji/emojis.json"),
                File("app/src/main/assets/emoji/emojis.json")
            )
            val arquivo = candidatos.firstOrNull { it.isFile }
                ?: error("asset emoji/emojis.json nao encontrado a partir de ${File(".").absolutePath}")
            json = arquivo.readText()
        }

        /** Contagens impressas por `tools/build-emoji.ps1`; uma divergência significa que o asset mudou. */
        private val CONTAGENS_ESPERADAS = linkedMapOf(
            "carinhas" to 116,
            "pessoas" to 157,
            "animais" to 133,
            "comidas" to 116,
            "atividades" to 81,
            "viagem" to 113,
            "objetos" to 125,
            "simbolos" to 177,
            "bandeiras" to 58
        )
        private const val TOTAL_ESPERADO = 1076
    }

    private fun repositorio(): RepositorioDeEmoji {
        val repositorio = RepositorioDeEmoji(
            origem = OrigemDeEmoji { json },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            despachanteDeAnalise = Dispatchers.Unconfined
        )
        runBlocking { repositorio.carregarAgora() }
        return repositorio
    }

    // ------------------------------------------------------------------ asset

    @Test
    fun `o asset e analisado e publica todas as categorias`() {
        val repositorio = repositorio()
        assertTrue("estado deveria estar Pronto", repositorio.estado.value is EstadoDeCargaDeEmoji.Pronto)
        val categorias = repositorio.categorias()
        assertEquals(CONTAGENS_ESPERADAS.keys.toList(), categorias.map { it.identificador })
        for (categoria in categorias) {
            assertEquals(
                "contagem de '${categoria.identificador}'",
                CONTAGENS_ESPERADAS[categoria.identificador],
                categoria.emojis.size
            )
        }
        assertEquals(TOTAL_ESPERADO, repositorio.totalDeEmojis())
        assertEquals(TOTAL_ESPERADO, categorias.sumOf { it.emojis.size })
    }

    @Test
    fun `toda entrada tem nome palavras-chave e um emoji unico`() {
        val vistos = HashSet<String>()
        for (categoria in repositorio().categorias()) {
            for (entrada in categoria.emojis) {
                assertTrue("emoji vazio em '${categoria.identificador}'", entrada.emoji.isNotEmpty())
                assertTrue("nome vazio para '${entrada.emoji}'", entrada.nome.isNotBlank())
                assertTrue(
                    "palavras-chave insuficientes para '${entrada.emoji}'",
                    entrada.palavrasChave.size >= 2
                )
                assertTrue(
                    "palavra-chave vazia para '${entrada.emoji}'",
                    entrada.palavrasChave.none { it.isBlank() }
                )
                assertTrue(
                    "palavra-chave repetida para '${entrada.emoji}'",
                    entrada.palavrasChave.size == entrada.palavrasChave.toSet().size
                )
                assertTrue(
                    "emoji duplicado '${entrada.emoji}' (${categoria.identificador})",
                    vistos.add(entrada.emoji)
                )
            }
        }
    }

    @Test
    fun `todo emoji e uma sequencia de pontos de codigo unica e bem formada`() {
        var comTom = 0
        for (categoria in repositorio().categorias()) {
            for (entrada in categoria.emojis) {
                val emoji = entrada.emoji
                // 1. UTF-16 está bem formado: nenhum surrogate solto em lugar nenhum.
                var i = 0
                while (i < emoji.length) {
                    val ch = emoji[i]
                    if (Character.isHighSurrogate(ch)) {
                        assertTrue(
                            "'$emoji' tem surrogate alto sem par",
                            i + 1 < emoji.length && Character.isLowSurrogate(emoji[i + 1])
                        )
                        i += 2
                    } else {
                        assertFalse("'$emoji' tem surrogate baixo solto", Character.isLowSurrogate(ch))
                        i += 1
                    }
                }
                // 2. Começa com um caractere base, nunca com modificador/joiner/seletor.
                val primeiro = emoji.codePointAt(0)
                assertFalse("'$emoji' comeca com modificador de tom", primeiro in 0x1F3FB..0x1F3FF)
                assertFalse("'$emoji' comeca com ZWJ", primeiro == 0x200D)
                assertFalse("'$emoji' comeca com seletor de variacao", primeiro == 0xFE0F)
                // 3. Um limite superior razoável para um agrupamento de grafema (as sequências de
                //    família chegam a 7 pontos de código).
                val pontosDeCodigo = emoji.codePointCount(0, emoji.length)
                assertTrue("'$emoji' tem $pontosDeCodigo code points", pontosDeCodigo in 1..11)
                // 4. O catálogo nunca embarca emoji já com tom; os tons são aplicados pelo painel.
                assertTrue(
                    "'$emoji' ja tem modificador de tom no asset",
                    (0x1F3FB..0x1F3FF).none { emoji.indexOfCodePoint(it) >= 0 }
                )
                if (entrada.aceitaTomDePele) comTom++
            }
        }
        assertTrue("poucos emojis com tom de pele: $comTom", comTom >= 100)
    }

    @Test
    fun `a flag de tom de pele marca os emojis que aceitam um modificador`() {
        val repositorio = repositorio()
        assertTrue(repositorio.aceitaTomDePele("👍"))
        assertTrue(repositorio.aceitaTomDePele("🙏"))
        assertTrue(repositorio.aceitaTomDePele("💪"))
        assertFalse(repositorio.aceitaTomDePele("🍕"))
        assertFalse(repositorio.aceitaTomDePele("❤️"))
    }

    // ------------------------------------------------------------------ busca

    @Test
    fun `a busca encontra emoji pelo nome e pela palavra-chave em pt-br`() {
        val repositorio = repositorio()
        assertTrue("❤️ nao veio em 'coração'", repositorio.buscar("coração").contains("❤️"))
        assertTrue("💖 nao veio em 'coração'", repositorio.buscar("coração").contains("💖"))
        assertTrue("🐶 nao veio em 'cachorro'", repositorio.buscar("cachorro").contains("🐶"))
        assertTrue("🔥 nao veio em 'fogo'", repositorio.buscar("fogo").contains("🔥"))
        assertTrue("🍕 nao veio em 'pizza'", repositorio.buscar("pizza").contains("🍕"))
        assertTrue("🇧🇷 nao veio em 'brasil'", repositorio.buscar("brasil").contains("🇧🇷"))
        assertTrue("😂 nao veio em 'risada'", repositorio.buscar("risada").contains("😂"))
    }

    @Test
    fun `a busca encontra emoji pela palavra-chave em ingles`() {
        val repositorio = repositorio()
        assertTrue(repositorio.buscar("dog").contains("🐶"))
        assertTrue(repositorio.buscar("fire").contains("🔥"))
        assertTrue(repositorio.buscar("pizza").contains("🍕"))
        assertTrue(repositorio.buscar("heart").contains("❤️"))
    }

    @Test
    fun `a busca ignora acentos dos dois lados`() {
        val repositorio = repositorio()
        assertEquals(repositorio.buscar("coração"), repositorio.buscar("coracao"))
        assertEquals(repositorio.buscar("CORAÇÃO"), repositorio.buscar("coracao"))
        assertTrue(repositorio.buscar("coracao").contains("❤️"))
        assertTrue(repositorio.buscar("pao").isNotEmpty())
        assertTrue(repositorio.buscar("limao").contains("🍋"))
    }

    @Test
    fun `consulta vazia nao devolve nada e os resultados sao limitados`() {
        val repositorio = repositorio()
        assertTrue(repositorio.buscar("").isEmpty())
        assertTrue(repositorio.buscar("   ").isEmpty())
        assertEquals(60, repositorio.buscar("a", limite = 60).size)
        assertEquals(5, repositorio.buscar("a", limite = 5).size)
        assertTrue(repositorio.buscar("a", limite = 0).isEmpty())
        assertTrue(repositorio.buscar("zzzzzznadaaqui").isEmpty())
    }

    @Test
    fun `correspondencias por prefixo do nome vem primeiro`() {
        val repositorio = repositorio()
        val resultados = repositorio.buscar("pizza")
        assertEquals("🍕", resultados.first())
    }

    // ------------------------------------------------------------------ tons de pele

    @Test
    fun `o tom de pele usa os pontos de codigo corretos`() {
        val repositorio = repositorio()
        assertEquals("👍🏽", repositorio.aplicarTomDePele("👍", 3))
        assertEquals(listOf(0x1F44D, 0x1F3FD), repositorio.aplicarTomDePele("👍", 3).listaDePontosDeCodigo())
        assertEquals("👍🏻", repositorio.aplicarTomDePele("👍", 1))
        assertEquals("👍🏿", repositorio.aplicarTomDePele("👍", 5))
        // Um emoji com tom pode receber outro tom: o modificador antigo é substituído, nunca empilhado.
        assertEquals("👍🏾", repositorio.aplicarTomDePele("👍🏽", 4))
        assertEquals(2, repositorio.aplicarTomDePele("👍🏽", 4).codePointCount(0, repositorio.aplicarTomDePele("👍🏽", 4).length))
    }

    @Test
    fun `o tom de pele mantem as sequencias zwj validas`() {
        val repositorio = repositorio()
        val comTom = repositorio.aplicarTomDePele("🧑‍💻", 3)
        assertEquals(listOf(0x1F9D1, 0x1F3FD, 0x200D, 0x1F4BB), comTom.listaDePontosDeCodigo())
    }

    @Test
    fun `o tom de pele e recusado para emojis que nao o suportam`() {
        val repositorio = repositorio()
        assertEquals("🍕", repositorio.aplicarTomDePele("🍕", 3))
        assertEquals("❤️", repositorio.aplicarTomDePele("❤️", 3))
        // tom 0 / fora da faixa significa "sem tom"
        assertEquals("👍", repositorio.aplicarTomDePele("👍", 0))
        assertEquals("👍", repositorio.aplicarTomDePele("👍", 7))
        assertEquals("👍", repositorio.removerTomDePele("👍🏽"))
    }

    @Test
    fun `todo emoji que aceita tom produz cinco variantes distintas e validas`() {
        val repositorio = repositorio()
        for (categoria in repositorio.categorias()) {
            for (entrada in categoria.emojis) {
                if (!entrada.aceitaTomDePele) continue
                val variantes = (1..5).map { repositorio.aplicarTomDePele(entrada.emoji, it) }
                assertEquals("tone de '${entrada.emoji}'", 5, variantes.toSet().size)
                for (variante in variantes) {
                    assertTrue("tom nao aplicado em '${entrada.emoji}'", variante != entrada.emoji)
                    assertEquals(
                        "'$variante' deveria manter o code point base",
                        entrada.emoji.codePointAt(0),
                        variante.codePointAt(0)
                    )
                    assertEquals(
                        "entradaDe('$variante') deveria resolver para '${entrada.emoji}'",
                        entrada.emoji,
                        repositorio.entradaDe(variante)?.emoji
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------ recentes

    @Test
    fun `os recentes vem do mais recente para o mais antigo e sem duplicatas`() {
        val repositorio = repositorio()
        repositorio.registrarRecente("😀")
        repositorio.registrarRecente("🐶")
        repositorio.registrarRecente("🍕")
        assertEquals(listOf("🍕", "🐶", "😀"), repositorio.recentes())

        repositorio.registrarRecente("😀") // tocar em um antigo o move para a frente, sem duplicar
        assertEquals(listOf("😀", "🍕", "🐶"), repositorio.recentes())
        assertEquals(3, repositorio.recentes().size)
    }

    @Test
    fun `os recentes respeitam o limite`() {
        val repositorio = repositorio()
        repositorio.limiteDeRecentes = 3
        for (emoji in listOf("😀", "🐶", "🍕", "🔥", "❤️")) repositorio.registrarRecente(emoji)
        assertEquals(listOf("❤️", "🔥", "🍕"), repositorio.recentes())

        repositorio.limiteDeRecentes = 1
        assertEquals(listOf("❤️"), repositorio.recentes())

        repositorio.limiteDeRecentes = 0
        assertTrue(repositorio.recentes().isEmpty())

        repositorio.limiteDeRecentes = 40
        repositorio.registrarRecente("😀")
        assertEquals(listOf("😀"), repositorio.recentes())
    }

    @Test
    fun `o limite padrao de recentes e quarenta`() {
        val repositorio = repositorio()
        assertEquals(40, repositorio.limiteDeRecentes)
        for (indice in 0 until 60) repositorio.registrarRecente("emoji-$indice")
        assertEquals(40, repositorio.recentes().size)
        assertEquals("emoji-59", repositorio.recentes().first())
    }

    @Test
    fun `os recentes ignoram entrada vazia`() {
        val repositorio = repositorio()
        repositorio.registrarRecente("")
        assertTrue(repositorio.recentes().isEmpty())
        repositorio.registrarRecente("😀")
        repositorio.limparRecentes()
        assertTrue(repositorio.recentes().isEmpty())
    }

    // ------------------------------------------------------------------ estado de carga

    @Test
    fun `um asset quebrado falha sem quebrar o painel`() {
        val repositorio = RepositorioDeEmoji(
            origem = OrigemDeEmoji { "{ not json" },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            despachanteDeAnalise = Dispatchers.Unconfined
        )
        runBlocking { assertFalse(repositorio.carregarAgora()) }
        assertTrue(repositorio.estado.value is EstadoDeCargaDeEmoji.Falhou)
        assertTrue(repositorio.categorias().isEmpty())
        assertTrue(repositorio.buscar("pizza").isEmpty())
        assertNotNull(repositorio.estado.value)
    }

    @Test
    fun `carregar duas vezes reaproveita o catalogo ja analisado`() = runBlocking {
        var leituras = 0
        val repositorio = RepositorioDeEmoji(
            origem = OrigemDeEmoji { leituras++; json },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            despachanteDeAnalise = Dispatchers.Unconfined
        )
        assertTrue(repositorio.carregarAgora())
        assertTrue(repositorio.carregarAgora())
        assertEquals(1, leituras)
        assertEquals(TOTAL_ESPERADO, repositorio.totalDeEmojis())
    }

    // ------------------------------------------------------------------ auxiliares

    /** Não `codePoints()`: esse nome é um membro real de [CharSequence] e venceria a chamada. */
    private fun String.listaDePontosDeCodigo(): List<Int> {
        val saida = ArrayList<Int>(length)
        var i = 0
        while (i < length) {
            val pontoDeCodigo = codePointAt(i)
            saida.add(pontoDeCodigo)
            i += Character.charCount(pontoDeCodigo)
        }
        return saida
    }

    private fun String.indexOfCodePoint(codePoint: Int): Int {
        var i = 0
        while (i < length) {
            val atual = codePointAt(i)
            if (atual == codePoint) return i
            i += Character.charCount(atual)
        }
        return -1
    }
}
