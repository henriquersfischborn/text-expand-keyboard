package com.expansor.keyboard.suggest

import com.expansor.keyboard.core.lang.CarregadorDeLexico
import com.expansor.keyboard.core.lang.LexicoDeDicionario
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.model.NivelDeAutocorrecao
import com.expansor.keyboard.core.suggest.MotorDeAutocorrecaoPorPolitica
import com.expansor.keyboard.core.suggest.PedidoDeSugestao
import com.expansor.keyboard.core.suggest.ProvedorDeSugestoesDoMotor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A regra de contexto contra os **assets versionados**, não contra um fixture.
 *
 * Os testes de fixture provam a política; este prova que os dados conseguem alimentá-la. Ele existe
 * pelo mesmo motivo de [TesteDePoliticaComAssetsReais]: uma tabela errada por uma ordem de grandeza,
 * ou uma linha `KEEP` que sumiu, é invisível em teste de unidade e imediatamente audível para quem
 * usa o teclado.
 */
class TesteDeContextoComAssetsReais {

    private fun diretorioDeAssets(): File? {
        val trabalho = File(System.getProperty("user.dir"))
        val raizes = listOfNotNull(trabalho, trabalho.parentFile)
        for (raiz in raizes) {
            for (candidato in listOf(File(raiz, "src/main/assets/lexicon"), File(raiz, "app/src/main/assets/lexicon"))) {
                if (File(candidato, "pt_br.txt").isFile && File(candidato, "pt_br_context.txt").isFile) {
                    return candidato
                }
            }
        }
        return null
    }

    private fun carregar(): LexicoDeDicionario? {
        val diretorio = diretorioDeAssets() ?: return null
        return CarregadorDeLexico.construir(
            Idioma.PT_BR,
            File(diretorio, "pt_br.txt").readLines().asSequence(),
            File(diretorio, "pt_br_bigrams.txt").takeIf { it.isFile }?.readLines()?.asSequence(),
            File(diretorio, "pt_br_context.txt").readLines().asSequence()
        )
    }

    private fun motor(lexico: LexicoDeDicionario) = MotorDeAutocorrecaoPorPolitica(lexico = { lexico })

    private fun avaliar(
        palavra: String,
        antes: CharSequence = "",
        nivel: NivelDeAutocorrecao = NivelDeAutocorrecao.MODERADA,
        lexico: LexicoDeDicionario
    ) = motor(lexico).avaliar(palavra, antes, Idioma.PT_BR, nivel)

    @Test
    fun `o asset de contexto distribuido carrega e conhece as familias ambiguas`() {
        val lexico = carregar() ?: run {
            println("[contexto-assets] pulado: assets nao visiveis a partir de ${File(".").absolutePath}")
            return
        }
        val modelo = lexico.ambiguidade(Idioma.PT_BR)
        assertNotNull("o asset de contexto precisa produzir um modelo", modelo)
        assertTrue("esperava dezenas de familias, veio ${modelo!!.contagemDeFamilias}", modelo.contagemDeFamilias > 100)
        assertTrue("esperava contexto para as familias", modelo.contagemDeEntradas > 1000)

        for (palavra in listOf("é", "e", "está", "esta", "tem", "têm", "pais", "país", "às", "as")) {
            assertTrue("'$palavra' precisa fazer parte de uma familia", modelo.ehAmbigua(palavra))
        }
    }

    @Test
    fun `os exemplos do dono sao corrigidos`() {
        val lexico = carregar() ?: return

        // "ele esta cansado" -> "ele está cansado": o corpus tem 107x mais "ele está".
        assertEquals("está", avaliar("esta", antes = "ele ", lexico = lexico).substituto)
        assertEquals("está", avaliar("esta", antes = "ela ", lexico = lexico).substituto)
        assertEquals("está", avaliar("esta", antes = "você ", lexico = lexico).substituto)

        // "o pais" -> "o país"; "meus pais" fica.
        assertEquals("país", avaliar("pais", antes = "o ", lexico = lexico).substituto)
        assertNull(avaliar("pais", antes = "meus ", lexico = lexico).substituto)
    }

    @Test
    fun `digitar e oferece e na faixa`() {
        val lexico = carregar() ?: return
        val faixa = ProvedorDeSugestoesDoMotor(lexico = { lexico })
        val chips = faixa.sugerir(
            PedidoDeSugestao(
                antes = "ele e",
                palavraAtual = "e",
                idioma = Idioma.PT_BR,
                configuracoes = Configuracoes(),
                limite = 4
            )
        ).map { it.texto }
        assertEquals("a palavra digitada fica em primeiro", "e", chips.first())
        assertTrue("esperava 'é' em $chips", chips.contains("é"))
    }

    @Test
    fun `a conjuncao sobrevive e o verbo e corrigido`() {
        val lexico = carregar() ?: return
        // "ele e ela": o corpus escreve a conjuncao aqui 1 vez em 9, o que e frequente demais para
        // sobrescrever em silencio — a faixa oferece "é" em vez disso (teste acima).
        assertNull(avaliar("e", antes = "ele ", lexico = lexico).substituto)
        assertNull(avaliar("e", antes = "eu ", lexico = lexico).substituto)
        // Onde o corpus nao deixa duvida, o teclado age.
        assertEquals("é", avaliar("e", antes = "isso ", lexico = lexico).substituto)
        assertEquals("é", avaliar("e", antes = "não ", lexico = lexico).substituto)
    }

    @Test
    fun `a concordancia de plural e corrigida depois de um sujeito no plural`() {
        val lexico = carregar() ?: return
        // "eles têm" e 11x mais comum que "eles tem": suficiente para o nivel moderado.
        assertEquals("têm", avaliar("tem", antes = "eles ", lexico = lexico).substituto)
        // "vocês tem" e so 5x mais comum — o corpus escreve assim com frequencia suficiente para o
        // nivel moderado ficar de fora, e so o agressivo agir.
        assertNull(avaliar("tem", antes = "vocês ", lexico = lexico).substituto)
        assertEquals(
            "têm",
            avaliar("tem", antes = "vocês ", nivel = NivelDeAutocorrecao.AGRESSIVA, lexico = lexico).substituto
        )
        // …e o singular depois de um sujeito no singular fica.
        assertNull(avaliar("tem", antes = "ele ", lexico = lexico).substituto)
    }

    @Test
    fun `as entradas ruidosas do dicionario viram portugues correto`() {
        val lexico = carregar() ?: return
        // Palavras que existem no dicionario so porque o corpus e cheio de digitacao sem acento.
        for ((digitada, esperada) in listOf(
            "familia" to "família",
            "policia" to "polícia",
            "historia" to "história",
            "voçê" to "você",
            "nâo" to "não",
            "atras" to "atrás",
            "alguem" to "alguém",
            "voce" to "você"
        )) {
            assertEquals("'$digitada' deveria virar '$esperada'", esperada, avaliar(digitada, lexico = lexico).substituto)
        }
    }

    @Test
    fun `palavras de verdade nao sao reescritas so pela frequencia`() {
        val lexico = carregar() ?: return
        // Todas sao portugues correto; varias sao muito mais raras que a gemea sem acento.
        for (palavra in listOf(
            "incômoda", "romã", "sedã", "saíam", "série", "seria", "esta", "às", "têm", "tem",
            "avô", "avó", "pôde", "pode", "faca", "faça", "bonés", "acontecera"
        )) {
            assertNull(
                "'$palavra' precisa sobreviver sozinha",
                avaliar(palavra, antes = "xilofone ", lexico = lexico).substituto
            )
        }
    }

    @Test
    fun `inicio de campo nao e licenca para reescrever uma palavra`() {
        val lexico = carregar() ?: return
        // No inicio do campo o teclado nao sabe nada da frase: a unica coisa que ele pode fazer e
        // consertar uma grafia que nao e portugues.
        assertNull(avaliar("esta", antes = "", lexico = lexico).substituto)
        assertNull(avaliar("e", antes = "", lexico = lexico).substituto)
        assertEquals("família", avaliar("familia", antes = "", lexico = lexico).substituto)
    }

    @Test
    fun `o nivel e o interruptor continuam controlando tudo`() {
        val lexico = carregar() ?: return
        assertNull(
            avaliar("esta", "ele ", NivelDeAutocorrecao.DESLIGADA, lexico).substituto
        )
        val desligada = motor(lexico).avaliar("esta", "ele ", Idioma.PT_BR, Configuracoes(autocorrecaoAtiva = false))
        assertNull(desligada.substituto)
        val semContexto = MotorDeAutocorrecaoPorPolitica(lexico = { lexico }, contextoAtivo = { false })
        assertNull(semContexto.avaliar("esta", "ele ", Idioma.PT_BR, NivelDeAutocorrecao.MODERADA).substituto)
        // …mas uma grafia que nao e palavra continua sendo corrigida com a regra de contexto desligada.
        assertEquals(
            "família",
            semContexto.avaliar("familia", "", Idioma.PT_BR, NivelDeAutocorrecao.MODERADA).substituto
        )
    }

    @Test
    fun `todo membro de familia e uma palavra que o dicionario tem`() {
        val lexico = carregar() ?: return
        val modelo = lexico.ambiguidade(Idioma.PT_BR) ?: return
        var conferidas = 0
        for (palavra in listOf("é", "e", "ê", "está", "esta", "pais", "país", "seria", "séria")) {
            val familia = modelo.familiaDe(palavra) ?: continue
            for (variante in familia.variantes) {
                assertTrue("'$variante' precisa estar no lexico", lexico.contem(variante, Idioma.PT_BR))
                conferidas++
            }
        }
        assertTrue(conferidas >= 10)
    }

    @Test
    fun `nenhuma familia propoe uma palavra que o dicionario nao tem`() {
        val lexico = carregar() ?: return
        val modelo = lexico.ambiguidade(Idioma.PT_BR) ?: return
        // Uma fatia do alfabeto: as familias das letras ambiguas mais comuns.
        for (sonda in "aeiouáàãâéêíóôõú") {
            val familia = modelo.familiaDe(sonda.toString()) ?: continue
            for (variante in familia.variantes) {
                assertFalse(
                    "a familia de '$sonda' propoe a palavra desconhecida '$variante'",
                    !lexico.contem(variante, Idioma.PT_BR)
                )
            }
        }
    }
}
