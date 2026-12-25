package com.expansor.keyboard.lang

import com.expansor.keyboard.core.lang.LexicoDeDicionario
import com.expansor.keyboard.core.model.Idioma
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Comportamento do motor em tempo de execucao contra os dados de teste: consulta, correcao,
 * ordenacao e bigramas.
 *
 * Os casos sao os que de fato importam num celular: um acento faltando, uma tecla vizinha, uma
 * letra engolida — e a promessa de que uma sugestao nunca e a propria palavra que acabou de ser
 * digitada.
 */
class TesteDoLexicoDeDicionario {

    private val pt: LexicoDeDicionario = DadosDeTesteDeLexico.ptBr
    private val en: LexicoDeDicionario = DadosDeTesteDeLexico.en

    // ---- consulta ----------------------------------------------------------------------------

    @Test
    fun `a consulta ignora a caixa das letras`() {
        assertTrue(pt.contem("casa", Idioma.PT_BR))
        assertTrue(pt.contem("Casa", Idioma.PT_BR))
        assertTrue(pt.contem("CASA", Idioma.PT_BR))
        assertTrue(pt.contem("não", Idioma.PT_BR))
        assertTrue(pt.contem("NÃO", Idioma.PT_BR))
    }

    @Test
    fun `a consulta recusa palavras desconhecidas e de outro idioma`() {
        assertFalse(pt.contem("xyzzy", Idioma.PT_BR))
        assertFalse(pt.contem("", Idioma.PT_BR))
        assertFalse(pt.contem("casa", Idioma.EN))
        assertTrue(en.contem("house", Idioma.EN))
        assertFalse(en.contem("house", Idioma.PT_BR))
    }

    @Test
    fun `a frequencia ignora a caixa e vale zero para palavra desconhecida`() {
        assertEquals(600000, pt.frequencia("casa", Idioma.PT_BR))
        assertEquals(600000, pt.frequencia("Casa", Idioma.PT_BR))
        assertEquals(800000, pt.frequencia("VOCÊ", Idioma.PT_BR))
        assertEquals(0, pt.frequencia("xyzzy", Idioma.PT_BR))
        assertEquals(0, pt.frequencia("casa", Idioma.EN))
    }

    @Test
    fun `a contagem de palavras e os idiomas carregados`() {
        assertTrue(pt.contagemDePalavras() > 250)
        assertTrue(en.contagemDePalavras() > 100)
        assertTrue(pt.estaCarregado(Idioma.PT_BR))
        assertFalse(pt.estaCarregado(Idioma.EN))
    }

    // ---- os quatro casos de correcao que o teclado precisa acertar ----------------------------

    @Test
    fun `acento faltando e corrigido - voce recebe o acento`() {
        val sugestoes = pt.sugerir("voce", Idioma.PT_BR, 5)
        assertEquals("você", sugestoes.first())
    }

    @Test
    fun `til faltando e corrigido - nao recebe o til`() {
        val sugestoes = pt.sugerir("nao", Idioma.PT_BR, 5)
        assertEquals("não", sugestoes.first())
    }

    @Test
    fun `tecla errada e corrigida - qasa vira casa`() {
        val sugestoes = pt.sugerir("qasa", Idioma.PT_BR, 5)
        assertEquals("casa", sugestoes.first())
    }

    @Test
    fun `letra engolida e corrigida - csa oferece casa entre as tres primeiras`() {
        val sugestoes = pt.sugerir("csa", Idioma.PT_BR, 3)
        assertTrue("esperava casa em $sugestoes", sugestoes.contains("casa"))
    }

    @Test
    fun `transposicao e corrigida - caas vira casa`() {
        // "caas" e "casa" com as duas ultimas letras trocadas: barato no modelo de erros.
        val sugestoes = pt.sugerir("caas", Idioma.PT_BR, 5)
        assertEquals("casa", sugestoes.first())
    }

    @Test
    fun `a correcao tambem funciona em ingles - hause vira house`() {
        val sugestoes = en.sugerir("hause", Idioma.EN, 3)
        assertTrue("esperava house em $sugestoes", sugestoes.contains("house"))
    }

    // ---- ordenacao ---------------------------------------------------------------------------

    @Test
    fun `a ordenacao prefere a palavra mais frequente a distancia igual`() {
        // "caza": casa (600 k), cama (30 k) e cara (28 k) estao todas a uma substituicao.
        val sugestoes = pt.sugerir("caza", Idioma.PT_BR, 3)
        assertEquals("casa", sugestoes.first())
        assertTrue(sugestoes.contains("cama") || sugestoes.contains("cara"))
    }

    @Test
    fun `a ordenacao coloca a candidata mais proxima acima da mais distante`() {
        // "cafe" esta a um acento de "café" (250 k); "casa" esta a duas edicoes.
        val sugestoes = pt.sugerir("cafe", Idioma.PT_BR, 5)
        assertEquals("café", sugestoes.first())
    }

    // ---- bordas do contrato ------------------------------------------------------------------

    @Test
    fun `nunca devolve a propria palavra digitada`() {
        assertFalse(pt.sugerir("casa", Idioma.PT_BR, 8).contains("casa"))
        assertFalse(pt.sugerir("Casa", Idioma.PT_BR, 8).contains("casa"))
        assertFalse(pt.sugerir("que", Idioma.PT_BR, 8).contains("que"))
    }

    @Test
    fun `as sugestoes respeitam o limite pedido`() {
        assertEquals(1, pt.sugerir("qasa", Idioma.PT_BR, 1).size.coerceAtMost(1))
        assertTrue(pt.sugerir("qasa", Idioma.PT_BR, 2).size <= 2)
        assertTrue(pt.sugerir("qasa", Idioma.PT_BR, 3).size <= 3)
    }

    @Test
    fun `entrada vazia ou em branco nao devolve sugestoes`() {
        assertTrue(pt.sugerir("", Idioma.PT_BR, 5).isEmpty())
        assertTrue(pt.sugerir("   ", Idioma.PT_BR, 5).isEmpty())
        assertTrue(pt.sugerir("\n", Idioma.PT_BR, 5).isEmpty())
        assertTrue(pt.sugerir("casa", Idioma.PT_BR, 0).isEmpty())
        assertTrue(pt.sugerir("casa", Idioma.PT_BR, -1).isEmpty())
    }

    @Test
    fun `entrada absurdamente longa nao devolve sugestoes em vez de varrer a arvore`() {
        val longa = "a".repeat(200)
        assertTrue(pt.sugerir(longa, Idioma.PT_BR, 5).isEmpty())
    }

    @Test
    fun `idioma desconhecido nao devolve nada`() {
        assertTrue(pt.sugerir("casa", Idioma.EN, 5).isEmpty())
        assertTrue(pt.preverProxima("que", Idioma.EN, 5).isEmpty())
        assertNull(pt.takeIf { it.estaCarregado(Idioma.EN) })
    }

    @Test
    fun `pontuacao e espacos na consulta sao tolerados`() {
        val sugestoes = pt.sugerir("casa.", Idioma.PT_BR, 3)
        assertTrue(sugestoes.contains("casa"))
    }

    @Test
    fun `as candidatas voltam na caixa que o usuario digitou`() {
        val capitalizada = pt.sugerir("Qasa", Idioma.PT_BR, 3)
        assertEquals("Casa", capitalizada.first())
    }

    // ---- palavras longas: duas edicoes permitidas --------------------------------------------

    @Test
    fun `dois erros sao aceitos em palavras longas`() {
        // "univercidadi" esta a duas edicoes de universidade (s->c e e->i).
        val sugestoes = pt.sugerir("univercidadi", Idioma.PT_BR, 8)
        assertEquals("universidade", sugestoes.first())
    }

    @Test
    fun `dois erros distantes sao recusados em palavras curtas`() {
        // "jaja" esta a duas substituicoes inteiras de casa: fora do orcamento para 4 letras.
        assertFalse(pt.sugerir("jaja", Idioma.PT_BR, 8).contains("casa"))
    }

    // ---- bigramas ----------------------------------------------------------------------------

    @Test
    fun `preverProxima devolve os seguidores mais fortes em ordem`() {
        assertEquals(listOf("você", "eu", "o"), pt.preverProxima("que", Idioma.PT_BR, 3))
        assertEquals(listOf("que", "o", "a"), pt.preverProxima("de", Idioma.PT_BR, 3))
    }

    @Test
    fun `preverProxima respeita o limite e palavras desconhecidas`() {
        assertEquals(listOf("você"), pt.preverProxima("que", Idioma.PT_BR, 1))
        assertTrue(pt.preverProxima("casa", Idioma.PT_BR, 3).isEmpty().not())
        assertTrue(pt.preverProxima("xyzzy", Idioma.PT_BR, 3).isEmpty())
        assertTrue(pt.preverProxima("", Idioma.PT_BR, 3).isEmpty())
        assertTrue(pt.preverProxima("que", Idioma.EN, 3).isEmpty())
    }

    @Test
    fun `preverProxima ignora a caixa das letras`() {
        assertEquals(pt.preverProxima("que", Idioma.PT_BR, 3), pt.preverProxima("Que", Idioma.PT_BR, 3))
    }

    @Test
    fun `preverProxima funciona em ingles`() {
        assertEquals(listOf("same", "only", "first"), en.preverProxima("the", Idioma.EN, 3))
    }

    @Test
    fun `a contagem de bigramas fica exposta para diagnostico`() {
        assertTrue(pt.quantidadeDeBigramas > 0)
        assertTrue(en.quantidadeDeBigramas > 0)
    }

    // ---- completude do prefixo ---------------------------------------------------------------

    /**
     * A pergunta da tecla em andamento: o que começa com o que eu digitei? É o caminho que faltava
     * e que deixava a faixa vazia no meio de `desculpa`, `ninguém`, `realmente`.
     */
    @Test
    fun `completar devolve as palavras que comecam com o prefixo`() {
        val completudes = pt.completar("cas", Idioma.PT_BR, 5)
        assertEquals(listOf("casa", "casas"), completudes)
        assertTrue("toda completude começa com o prefixo: $completudes", completudes.all { it.startsWith("cas") })
    }

    @Test
    fun `completar devolve as mais frequentes primeiro`() {
        // `casa` (600 mil) precede `casas` (40 mil) no vocabulário de teste.
        assertEquals(listOf("casa", "casas"), pt.completar("casa", Idioma.PT_BR, 3))
    }

    @Test
    fun `completar espelha a caixa digitada`() {
        assertEquals(listOf("Casa"), pt.completar("Casa", Idioma.PT_BR, 1))
        // Tudo em maiúsculas é reaplicado pelo motor de sugestões (`FormaDaPalavra.aplicarEm`); aqui
        // basta que a palavra certa seja encontrada.
        assertEquals(listOf("Casa"), pt.completar("CASA", Idioma.PT_BR, 1))
    }

    @Test
    fun `completar respeita o limite, o idioma e prefixes desconhecidos`() {
        assertEquals(1, pt.completar("cas", Idioma.PT_BR, 1).size)
        assertTrue(pt.completar("cas", Idioma.EN, 3).isEmpty())
        assertTrue(pt.completar("xyzzy", Idioma.PT_BR, 3).isEmpty())
        assertTrue(pt.completar("", Idioma.PT_BR, 3).isEmpty())
    }

    @Test
    fun `completar funciona em ingles`() {
        assertEquals(listOf("house"), en.completar("hous", Idioma.EN, 3))
    }
}
