package com.expansor.keyboard.lang

import com.expansor.keyboard.core.lang.ModeloDeFrasesPessoais
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O modelo de frases pessoais: o que ele aprende, o que ele recusa aprender e como ele decai.
 *
 * É o dado mais sensível que o teclado guarda (duas palavras vizinhas que o usuário escreveu), então
 * os testes também guardam o **contrato de privacidade**: números, pontuação, endereços e emoji
 * nunca entram, e o que entra é só o par — não a frase.
 */
class TesteDoModeloDeFrasesPessoais {

    @Test
    fun `a palavra que segue uma frase aprendida vem primeiro`() {
        val modelo = ModeloDeFrasesPessoais()
        repeat(3) { modelo.registrar("oi", "bom") }
        modelo.registrar("oi", "para")

        assertEquals(listOf("bom", "para"), modelo.preverDepois("oi", 3))
    }

    @Test
    fun `a contagem e por par e decide a ordem`() {
        val modelo = ModeloDeFrasesPessoais()
        modelo.registrar("bom", "dia")
        repeat(4) { modelo.registrar("bom", "trabalho") }

        assertEquals(1, modelo.contagem("bom", "dia"))
        assertEquals(4, modelo.contagem("bom", "trabalho"))
        assertEquals(listOf("trabalho", "dia"), modelo.preverDepois("bom", 5))
    }

    @Test
    fun `a caixa nao separa pares`() {
        val modelo = ModeloDeFrasesPessoais()
        modelo.registrar("Oi", "Bom")
        modelo.registrar("oi", "bom")

        assertEquals(2, modelo.contagem("OI", "BOM"))
        assertEquals(listOf("bom"), modelo.preverDepois("oi", 3))
    }

    @Test
    fun `o limite de seguidores por palavra anterior e respeitado`() {
        val modelo = ModeloDeFrasesPessoais(limiteDeSeguidores = 3)
        for (palavra in listOf("um", "dois", "tres", "quatro", "cinco")) {
            modelo.registrar("numero", palavra)
        }
        // O balde não cresce sem limite: o seguidor mais fraco cede o lugar ao novo.
        assertTrue(modelo.preverDepois("numero", 10).size <= 3)
    }

    @Test
    fun `numeros, pontuacao e enderecos nunca sao aprendidos`() {
        val modelo = ModeloDeFrasesPessoais()
        for (ruim in listOf("123", "3.5", "casa,", "@", "a", "", "  ", "e-mail!", "joao@site")) {
            assertFalse("não deveria aprender \"$ruim\"", modelo.registrar("oi", ruim))
        }
        assertFalse(modelo.registrar("", "bom"))
        assertEquals(0, modelo.tamanho)
    }

    @Test
    fun `a mesma palavra duas vezes seguidas nao ensina nada`() {
        val modelo = ModeloDeFrasesPessoais()
        assertFalse(modelo.registrar("não", "não"))
        assertEquals(0, modelo.tamanho)
    }

    @Test
    fun `o modelo cheio decai e os pares fracos saem primeiro`() {
        val modelo = ModeloDeFrasesPessoais(limiteDePares = 4, limiteDeContagem = 8)
        // Um par que o usuário escreve sempre…
        repeat(4) { modelo.registrar("bom", "dia") }
        // …e pares que apareceram uma vez só, até estourar o teto.
        for (i in 0 until 4) modelo.registrar("palavra$i", "vizinho$i")

        assertTrue("o modelo guardou ${modelo.tamanho} pares", modelo.tamanho <= 4)
        assertTrue("o par frequente sobrevive ao decaimento", modelo.contagem("bom", "dia") > 0)
    }

    @Test
    fun `o texto gravado volta igual e a leitura ignora linha corrompida`() {
        val modelo = ModeloDeFrasesPessoais()
        modelo.registrar("oi", "bom")
        modelo.registrar("oi", "bom")
        modelo.registrar("bom", "dia")

        val texto = modelo.paraTexto()
        val lido = ModeloDeFrasesPessoais()

        // Uma linha truncada no meio da gravação não pode derrubar a leitura.
        lido.substituir(ModeloDeFrasesPessoais.deTexto(texto + "linha\tcorrompida"))
        assertEquals(2, lido.contagem("oi", "bom"))
        assertEquals(1, lido.contagem("bom", "dia"))
        assertEquals(modelo.pares(), lido.pares())
    }

    @Test
    fun `a versao muda a cada alteracao e e o sinal do cache`() {
        val modelo = ModeloDeFrasesPessoais()
        val inicial = modelo.versao
        modelo.registrar("oi", "bom")
        assertTrue(modelo.versao > inicial)
        val depoisDeAprender = modelo.versao
        modelo.limpar()
        assertTrue(modelo.versao > depoisDeAprender)
    }

    @Test
    fun `limpar esquece tudo`() {
        val modelo = ModeloDeFrasesPessoais()
        modelo.registrar("oi", "bom")
        modelo.limpar()

        assertEquals(0, modelo.tamanho)
        assertTrue(modelo.preverDepois("oi", 3).isEmpty())
        assertEquals("", modelo.paraTexto())
    }
}
