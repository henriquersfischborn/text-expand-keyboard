package com.expansor.keyboard.lang

import com.expansor.keyboard.core.lang.ArvoreDePalavras
import com.expansor.keyboard.core.lang.CarregadorDeLexico
import com.expansor.keyboard.core.lang.ExcecaoDeFormatoDeLexico
import com.expansor.keyboard.core.model.Idioma
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** O interpretador e a unica parte do motor que toca bytes nao confiaveis (o asset dentro do APK). */
class TesteDoCarregadorDeLexico {

    private fun montar(vararg linhas: String, bigramas: List<String> = emptyList()) =
        CarregadorDeLexico.construir(Idioma.PT_BR, linhas.asSequence(), bigramas.asSequence())

    @Test
    fun `le entradas separadas por tabulacao e por espaco`() {
        val lexico = montar("casa\t600000", "café 250000", "  não\t900000  ")
        assertEquals(3, lexico.contagemDePalavras())
        assertEquals(600000, lexico.frequencia("casa", Idioma.PT_BR))
        assertEquals(250000, lexico.frequencia("café", Idioma.PT_BR))
        assertEquals(900000, lexico.frequencia("não", Idioma.PT_BR))
    }

    @Test
    fun `ignora comentarios, linhas em branco e lixo`() {
        val lexico = montar(
            "# arquivo gerado",
            "",
            "   ",
            "casa\t600000",
            "sem-tabulacao-e-sem-espaco",
            "casa\t",
            "\t600000",
            "c1asa\t10",
            "http://example.com\t10",
            "casa.casa\t10",
            ("supercalifragilisticoespialidosisimo\t10")
        )
        assertEquals(1, lexico.contagemDePalavras())
        assertTrue(lexico.contem("casa", Idioma.PT_BR))
    }

    @Test
    fun `converte as palavras para minusculas`() {
        val lexico = montar("Casa\t100", "BRASIL\t50")
        assertTrue(lexico.contem("casa", Idioma.PT_BR))
        assertTrue(lexico.contem("brasil", Idioma.PT_BR))
        assertEquals(100, lexico.frequencia("CASA", Idioma.PT_BR))
    }

    @Test
    fun `preserva apostrofos e hifens internos`() {
        val lexico = montar("d'água\t100", "guarda-roupa\t50", "'quoted\t10", "trailing-\t10")
        assertTrue(lexico.contem("d'água", Idioma.PT_BR))
        assertTrue(lexico.contem("guarda-roupa", Idioma.PT_BR))
        assertEquals(2, lexico.contagemDePalavras())
    }

    @Test
    fun `elimina duplicatas mantendo a primeira frequencia`() {
        val lexico = montar("casa\t600000", "casa\t100", "Casa\t5")
        assertEquals(1, lexico.contagemDePalavras())
        assertEquals(600000, lexico.frequencia("casa", Idioma.PT_BR))
    }

    @Test
    fun `limita frequencias sem sentido`() {
        val lexico = montar("casa\t999999999999", "café\t-5", "não\tabc")
        assertEquals(CarregadorDeLexico.FREQUENCIA_MAXIMA, lexico.frequencia("casa", Idioma.PT_BR))
        assertEquals(0, lexico.frequencia("café", Idioma.PT_BR))
        assertEquals(0, lexico.frequencia("não", Idioma.PT_BR))
        assertEquals(3, lexico.contagemDePalavras())
    }

    @Test
    fun `entrada vazia e falha de formato`() {
        try {
            CarregadorDeLexico.construir(Idioma.PT_BR, emptySequence(), null)
            fail("esperava ExcecaoDeFormatoDeLexico")
        } catch (esperada: ExcecaoDeFormatoDeLexico) {
            assertTrue(esperada.message!!.isNotEmpty())
        }
    }

    @Test
    fun `lixo binario e falha de formato, nao uma queda`() {
        val lixo = (0 until 500).map { indice -> "\u0000\u0001\u0002 lixo $indice \u00FF" }
        try {
            CarregadorDeLexico.construir(Idioma.PT_BR, lixo.asSequence(), null)
            fail("esperava ExcecaoDeFormatoDeLexico")
        } catch (esperada: ExcecaoDeFormatoDeLexico) {
            assertTrue(esperada.message!!.isNotEmpty())
        }
    }

    @Test
    fun `os bigramas sao validados contra o vocabulario`() {
        val lexico = montar(
            "de\t100", "que\t90", "não\t80", "casa\t70",
            bigramas = listOf(
                "de que\t50",
                "de não\t40",
                "de xyz\t999",     // seguidor desconhecido
                "xyz de\t999",     // palavra anterior desconhecida
                "malformado",
                "de\t10"
            )
        )
        assertEquals(listOf("que", "não"), lexico.preverProxima("de", Idioma.PT_BR, 5))
        assertTrue(lexico.preverProxima("xyz", Idioma.PT_BR, 5).isEmpty())
    }

    @Test
    fun `os bigramas sao ordenados por frequencia`() {
        val lexico = montar(
            "de\t100", "que\t90", "não\t80", "casa\t70",
            bigramas = listOf("de não\t10", "de que\t99", "de casa\t50")
        )
        assertEquals(listOf("que", "casa", "não"), lexico.preverProxima("de", Idioma.PT_BR, 3))
    }

    @Test
    fun `a ausencia do asset de bigramas deixa a previsao vazia mas o lexico utilizavel`() {
        val lexico = montar("casa\t600000", "que\t900000")
        assertEquals(0, lexico.quantidadeDeBigramas)
        assertTrue(lexico.preverProxima("que", Idioma.PT_BR, 3).isEmpty())
        assertTrue(lexico.contem("casa", Idioma.PT_BR))
    }

    @Test
    fun `interpretarPalavra fica exposto e valida como o asset`() {
        assertEquals("casa", CarregadorDeLexico.interpretarPalavra("Casa\t100"))
        assertEquals("não", CarregadorDeLexico.interpretarPalavra("não 10"))
        assertNull(CarregadorDeLexico.interpretarPalavra("123\t10"))
        assertNull(CarregadorDeLexico.interpretarPalavra(""))
        assertNull(CarregadorDeLexico.interpretarPalavra("# comentario"))
        assertNull(
            CarregadorDeLexico.interpretarPalavra(
                "a".repeat(ArvoreDePalavras.COMPRIMENTO_MAXIMO_DE_PALAVRA + 1) + "\t10"
            )
        )
    }

    @Test
    fun `as sugestoes nunca quebram num lexico de uma palavra`() {
        val lexico = montar("a\t10")
        assertEquals(1, lexico.contagemDePalavras())
        assertTrue(lexico.sugerir("a", Idioma.PT_BR, 3).isEmpty())
        assertFalse(lexico.sugerir("b", Idioma.PT_BR, 3).contains("a").not())
    }
}
