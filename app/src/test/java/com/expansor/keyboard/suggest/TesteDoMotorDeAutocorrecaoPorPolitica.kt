package com.expansor.keyboard.suggest

import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.model.NivelDeAutocorrecao
import com.expansor.keyboard.core.suggest.MotorDeAutocorrecaoPorPolitica
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Testes de politica do [MotorDeAutocorrecaoPorPolitica].
 *
 * Duas metades, e a segunda importa mais que a primeira: correcoes que PRECISAM acontecer, e
 * palavras que nunca podem ser tocadas.
 */
class TesteDoMotorDeAutocorrecaoPorPolitica {

    private val lexico = LexicoFalso.bilingue()

    private fun motor(
        pessoais: Set<String> = emptySet(),
        prefixo: String = "/"
    ) = MotorDeAutocorrecaoPorPolitica(
        lexico = { lexico },
        palavrasPessoais = { pessoais },
        prefixoDeComando = { prefixo }
    )

    private fun avaliar(
        palavra: String,
        nivel: NivelDeAutocorrecao = NivelDeAutocorrecao.MODERADA,
        idioma: Idioma = Idioma.PT_BR,
        antes: CharSequence = "",
        pessoais: Set<String> = emptySet(),
        prefixo: String = "/"
    ) = motor(pessoais, prefixo).avaliar(palavra, antes, idioma, nivel)

    // ------------------------------------------------------------ precisa corrigir

    @Test
    fun `restaura acentos faltando`() {
        assertEquals("não", avaliar("nao").substituto)
        assertEquals("você", avaliar("voce").substituto)
        assertEquals("ação", avaliar("acao").substituto)
        assertEquals("coração", avaliar("coracao").substituto)
        assertEquals("inglês", avaliar("ingles").substituto)
    }

    @Test
    fun `as correcoes de acento vem rotuladas`() {
        val decisao = avaliar("nao")
        assertEquals("diacritics", decisao.motivo)
        assertTrue(decisao.confianca > 0.9)
        assertTrue(decisao.ehCorrecao)
    }

    @Test
    fun `corrige erros de uma substituicao`() {
        val qasa = avaliar("qasa")
        assertEquals("casa", qasa.substituto)
        assertEquals("typo-1", qasa.motivo)

        assertEquals("casa", avaliar("csa").substituto)
        assertEquals("typo-1", avaliar("csa").motivo)
    }

    @Test
    fun `corrige abreviacoes quando a margem de frequencia e esmagadora`() {
        val hj = avaliar("hj")
        assertEquals("hoje", hj.substituto)
        assertEquals("frequency", hj.motivo)

        val vc = avaliar("vc")
        assertEquals("você", vc.substituto)
        assertEquals("frequency", vc.motivo)
    }

    @Test
    fun `o nivel agressivo aceita um erro de distancia dois que o moderado recusa`() {
        // "trbalhu" -> "trabalho": duas edicoes, nenhuma outra palavra por perto.
        assertNull(avaliar("trbalhu", NivelDeAutocorrecao.MODERADA).substituto)
        val agressiva = avaliar("trbalhu", NivelDeAutocorrecao.AGRESSIVA)
        assertEquals("trabalho", agressiva.substituto)
        assertEquals("typo-2", agressiva.motivo)
    }

    @Test
    fun `o nivel agressivo tambem pega o atalho de abreviacoes`() {
        val decisao = avaliar("hj", NivelDeAutocorrecao.AGRESSIVA)
        assertEquals("hoje", decisao.substituto)
        assertEquals("typo-2", decisao.motivo)
    }

    // ------------------------------------------------------------ maiusculas

    @Test
    fun `mantem a capitalizacao da palavra digitada`() {
        assertEquals("Casa", avaliar("Qasa").substituto)
        assertEquals("Não", avaliar("Nao").substituto)
        assertEquals("Você", avaliar("Voce").substituto)
    }

    @Test
    fun `palavras todas em maiusculas nunca sao corrigidas`() {
        assertFalse(avaliar("PETROBRAS").ehCorrecao)
        assertFalse(avaliar("CASA").ehCorrecao)
        assertFalse(avaliar("VOCE").ehCorrecao)
    }

    @Test
    fun `palavras em caixa mista nunca sao corrigidas`() {
        assertFalse(avaliar("iPhone").ehCorrecao)
        assertFalse(avaliar("QasaCasa").ehCorrecao)
    }

    // ------------------------------------------------------------ NAO deve corrigir

    @Test
    fun `palavras conhecidas sao aceitas como digitadas`() {
        for (palavra in listOf("casa", "para", "não", "hoje", "você", "que", "coração")) {
            assertFalse("nao deveria tocar em '$palavra'", avaliar(palavra).ehCorrecao)
        }
    }

    @Test
    fun `palavras com digitos ou pontuacao de URL nao sao palavras`() {
        assertFalse(avaliar("mp3").ehCorrecao)
        assertFalse(avaliar("site.com.br").ehCorrecao)
        assertFalse(avaliar("a@b.com").ehCorrecao)
    }

    @Test
    fun `tokens de comando nunca sao corrigidos`() {
        assertFalse(avaliar("/bomdia", prefixo = "/").ehCorrecao)
        assertFalse(avaliar("!bomdia", prefixo = "!").ehCorrecao)
    }

    @Test
    fun `palavras dentro de uma URL ou de um email nunca sao corrigidas`() {
        assertFalse(avaliar("nao", antes = "https://exemplo.com/nao").ehCorrecao)
        assertFalse(avaliar("nao", antes = "www.nao").ehCorrecao)
        assertFalse(avaliar("nao", antes = "joao@nao").ehCorrecao)
        // ...mas a mesma palavra fora desses contextos continua sendo corrigida.
        assertEquals("não", avaliar("nao", antes = "hoje nao").substituto)
    }

    @Test
    fun `palavras do dicionario pessoal sao aceitas`() {
        val decisao = avaliar("Expanzor", pessoais = setOf("expanzor"))
        assertFalse(decisao.ehCorrecao)
    }

    @Test
    fun `caracteres isolados nunca sao corrigidos`() {
        assertFalse(avaliar("a").ehCorrecao)
        assertFalse(avaliar("e").ehCorrecao)
    }

    @Test
    fun `palavras desconhecidas sem candidata proxima ficam em paz`() {
        assertFalse(avaliar("xqzwv").ehCorrecao)
    }

    @Test
    fun `palavras conhecidas pelo outro idioma ficam em paz`() {
        // "house" e "hello" so existem na metade inglesa dos dados de teste: sao palavras reais, nao erros.
        assertFalse(avaliar("house").ehCorrecao)
        assertFalse(avaliar("hello").ehCorrecao)
        assertFalse(avaliar("zzzq").ehCorrecao)
    }

    // ------------------------------------------------------------ chaves

    @Test
    fun `o nivel desligado desativa toda correcao`() {
        val desligado = motor()
        for (palavra in listOf("nao", "voce", "qasa", "hj")) {
            val decisao = desligado.avaliar(palavra, "", Idioma.PT_BR, NivelDeAutocorrecao.DESLIGADA)
            assertFalse("'$palavra' precisa sobreviver ao nivel DESLIGADA", decisao.ehCorrecao)
        }
    }

    @Test
    fun `a configuracao de autocorrecao desligada desativa tudo`() {
        val desativada = motor().avaliar(
            "nao",
            "",
            Idioma.PT_BR,
            Configuracoes(autocorrecaoAtiva = false)
        )
        assertFalse(desativada.ehCorrecao)

        val ativada = motor().avaliar(
            "nao",
            "",
            Idioma.PT_BR,
            Configuracoes(autocorrecaoAtiva = true, nivelDeAutocorrecao = NivelDeAutocorrecao.MODERADA)
        )
        assertEquals("não", ativada.substituto)
    }

    @Test
    fun `a sobrecarga com configuracoes respeita o prefixo de comando configurado`() {
        val personalizado = motor().avaliar(
            "!nao",
            "",
            Idioma.PT_BR,
            Configuracoes(prefixoDeComando = "!")
        )
        assertFalse(personalizado.ehCorrecao)
    }

    @Test
    fun `um lexico nao carregado faz o motor se abster`() {
        val nenhum = MotorDeAutocorrecaoPorPolitica(lexico = { null })
        assertFalse(nenhum.avaliar("nao", "", Idioma.PT_BR, NivelDeAutocorrecao.AGRESSIVA).ehCorrecao)

        // O ingles nunca foi carregado: o motor nao pode adivinhar num idioma que ele nao tem.
        val somentePortugues = LexicoFalso.somentePortugues()
        val naoCarregado = MotorDeAutocorrecaoPorPolitica(lexico = { somentePortugues })
        assertFalse(
            naoCarregado.avaliar("nao", "", Idioma.EN, NivelDeAutocorrecao.AGRESSIVA).ehCorrecao
        )
    }
}
