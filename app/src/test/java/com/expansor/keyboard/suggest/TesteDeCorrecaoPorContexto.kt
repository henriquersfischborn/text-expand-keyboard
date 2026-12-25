package com.expansor.keyboard.suggest

import com.expansor.keyboard.core.lang.ModeloDeAmbiguidade
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.model.NivelDeAutocorrecao
import com.expansor.keyboard.core.suggest.MotorDeAutocorrecaoPorPolitica
import com.expansor.keyboard.core.suggest.PedidoDeSugestao
import com.expansor.keyboard.core.suggest.ProvedorDeSugestoesDoMotor
import com.expansor.keyboard.core.suggest.TipoDeSugestao
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A regra de contexto: a única parte da política que pode reescrever uma palavra que **os dois
 * dicionários aceitam** (`e`/`é`, `esta`/`está`, `pais`/`país`).
 *
 * Os números de [LINHAS_DA_FAMILIA] são as razões reais medidas no corpus publicado
 * (`ele é` 3966 × `ele e` 373, `ele está` 4112 × `ele esta` 77 …), então estes testes prendem a
 * política aos dados que de fato a alimentam, e não a números redondos.
 */
class TesteDeCorrecaoPorContexto {

    // ------------------------------------------------------------ bancada

    private val frequencias = mapOf(
        "é" to 8594955, "e" to 7345808,
        "está" to 4183976, "esta" to 474728,
        "ele" to 3369826, "eu" to 7212622, "você" to 7817147, "eles" to 800000,
        "uma" to 3917542, "com" to 3737277, "o" to 12005035, "meus" to 400000,
        "tem" to 1653979, "têm" to 150503,
        "pais" to 93390, "país" to 71279,
        "família" to 192013, "familia" to 3905,
        "polícia" to 136473, "policia" to 7558,
        "séria" to 7121, "seria" to 211006,
        "muito" to 1800000, "bom" to 900000, "cansado" to 200000, "casa" to 120000,
        "a" to 8992538, "as" to 1497099, "às" to 196273
    )

    private fun lexico(): LexicoFalso =
        LexicoFalso(mapOf(Idioma.PT_BR to frequencias)).comAmbiguidades(modelo())

    private fun modelo(): ModeloDeAmbiguidade =
        ModeloDeAmbiguidade.interpretar(LINHAS_DA_FAMILIA.asSequence()) { palavra -> frequencias[palavra] ?: -1 }

    private fun motor(lexico: LexicoFalso = lexico()) = MotorDeAutocorrecaoPorPolitica(
        lexico = { lexico },
        prefixoDeComando = { "/" }
    )

    private fun avaliar(
        palavra: String,
        antes: CharSequence = "",
        nivel: NivelDeAutocorrecao = NivelDeAutocorrecao.MODERADA,
        lexico: LexicoFalso = lexico()
    ) = motor(lexico).avaliar(palavra, antes, Idioma.PT_BR, nivel)

    // ------------------------------------------------------------ e / é

    @Test
    fun `e vira e com acento quando a palavra anterior nao deixa duvida`() {
        // "você é" é 30× mais comum que "você e".
        val decisao = avaliar("e", antes = "você ")
        assertEquals("é", decisao.substituto)
        assertEquals("context", decisao.motivo)
        assertTrue(decisao.confianca > 0.5)
    }

    @Test
    fun `a conjuncao que o corpus sustenta fica como esta`() {
        // "ele e" é uma frase real ("ele e ela"): 10,6× não basta para uma reescrita silenciosa, e
        // "e" é 46% da própria família, então a regra pede o dobro da evidência.
        assertNull(avaliar("e", antes = "ele ").substituto)
        // "eu e a Maria": o corpus prefere a conjunção aqui, então não há nada a fazer.
        assertNull(avaliar("e", antes = "eu ").substituto)
    }

    @Test
    fun `sem palavra anterior conhecida nada e tocado`() {
        assertNull(avaliar("e", antes = "").substituto)
        assertNull(avaliar("e", antes = "xilofone ").substituto)
        assertNull(avaliar("e", antes = "Ontem ").substituto)
    }

    @Test
    fun `a chave de contexto funciona com ou sem a palavra ja no texto`() {
        // O IME entrega o texto antes do cursor, que já contém a palavra sendo confirmada; a faixa
        // entrega o mesmo texto sem ela. Os dois precisam achar "ele"/"você".
        assertEquals("é", avaliar("e", antes = "você e").substituto)
        assertEquals("está", avaliar("esta", antes = "ele esta").substituto)
        assertEquals("está", avaliar("esta", antes = "ele ").substituto)
    }

    @Test
    fun `o inicio de frase tem estatistica propria e ela pode dizer nao`() {
        // As contagens de "^" do fixture preferem a conjunção, então a regra tem de se abster em vez
        // de cair nas contagens de outro contexto.
        assertNull(avaliar("e", antes = "Olá. e").substituto)
        assertNull(avaliar("e", antes = "Olá. ").substituto)
    }

    // ------------------------------------------------------------ esta / está

    @Test
    fun `esta vira esta com acento depois de um sujeito`() {
        val decisao = avaliar("esta", antes = "ele ")
        assertEquals("está", decisao.substituto)
        assertEquals("context", decisao.motivo)
    }

    @Test
    fun `o demonstrativo sobrevive quando o corpus prefere ele`() {
        // "com esta casa": o próprio corpus diz que "com esta" é o que as pessoas escrevem depois de
        // "com", então a grafia digitada já é a favorita e não há o que corrigir.
        assertNull(avaliar("esta", antes = "com ").substituto)
    }

    @Test
    fun `a caixa e preservada`() {
        assertEquals("Está", avaliar("Esta", antes = "Ele ").substituto)
    }

    // ------------------------------------------------------------ tem / têm, pais / país

    @Test
    fun `verbo no plural depois de sujeito no plural`() {
        assertEquals("têm", avaliar("tem", antes = "eles ").substituto)
    }

    @Test
    fun `verbo no singular depois de sujeito no singular`() {
        assertEquals("tem", avaliar("têm", antes = "ele ").substituto)
    }

    @Test
    fun `pais e o pais`() {
        assertEquals("país", avaliar("pais", antes = "o ").substituto)
        assertNull(avaliar("pais", antes = "meus ").substituto)
    }

    // ------------------------------------------------------------ só frequência (curadoria)

    @Test
    fun `grafia que nunca aparece certa e corrigida sem contexto`() {
        // "familia" e "policia" não são palavras do português: estão no dicionário só porque o corpus
        // tem muita digitação sem acento.
        assertEquals("família", avaliar("familia").substituto)
        assertEquals("polícia", avaliar("policia").substituto)
        assertEquals("Família", avaliar("Familia").substituto)
    }

    @Test
    fun `palavra de verdade nunca e corrigida so pela frequencia`() {
        // "séria" é palavra legítima e é 30× mais rara que "seria"; a frequência não pode disparar.
        assertNull(avaliar("séria", antes = "").substituto)
        assertNull(avaliar("séria", antes = "xilofone ").substituto)
        // …e quando o corpus tem opinião, ele concorda com a grafia legítima.
        assertNull(avaliar("séria", antes = "uma ").substituto)
    }

    @Test
    fun `a lista de protecao da curadoria e respeitada`() {
        // "às" é 7× mais rara que "as", mas é palavra por direito próprio.
        assertNull(avaliar("às", antes = "").substituto)
        assertNull(avaliar("às", antes = "xilofone ").substituto)
    }

    // ------------------------------------------------------------ interruptores e limites

    @Test
    fun `nivel desligada desliga tambem a regra de contexto`() {
        assertNull(avaliar("esta", antes = "ele ", nivel = NivelDeAutocorrecao.DESLIGADA).substituto)
        assertNull(avaliar("familia", nivel = NivelDeAutocorrecao.DESLIGADA).substituto)
    }

    @Test
    fun `autocorrecao desligada nas configuracoes desliga a regra de contexto`() {
        val decisao = motor().avaliar(
            "esta",
            "ele ",
            Idioma.PT_BR,
            Configuracoes(autocorrecaoAtiva = false)
        )
        assertNull(decisao.substituto)
    }

    @Test
    fun `um modelo que nao sabe nada nao muda nada`() {
        val semModelo = LexicoFalso(mapOf(Idioma.PT_BR to frequencias))
        assertNull(avaliar("esta", antes = "ele ", lexico = semModelo).substituto)
        assertNull(avaliar("familia", lexico = semModelo).substituto)
    }

    @Test
    fun `o dicionario pessoal continua vencendo a regra de contexto`() {
        val proprio = MotorDeAutocorrecaoPorPolitica(
            lexico = { lexico() },
            palavrasPessoais = { setOf("familia") }
        )
        assertNull(proprio.avaliar("familia", "", Idioma.PT_BR, NivelDeAutocorrecao.MODERADA).substituto)
    }

    @Test
    fun `token de comando e url continuam fora de alcance`() {
        assertNull(avaliar("esta", antes = "ele https://exemplo.com/").substituto)
    }

    // ------------------------------------------------------------ faixa de sugestões

    @Test
    fun `a faixa oferece a grafia acentuada enquanto a palavra ainda esta sendo digitada`() {
        val faixa = ProvedorDeSugestoesDoMotor(lexico = { lexico() })
        val chips = faixa.sugerir(
            PedidoDeSugestao(
                antes = "ele e",
                palavraAtual = "e",
                idioma = Idioma.PT_BR,
                configuracoes = Configuracoes(),
                limite = 4
            )
        )
        assertTrue("a palavra digitada fica em primeiro", chips.first().texto == "e")
        assertTrue(
            "a faixa precisa oferecer 'é' depois de 'ele', veio ${chips.map { it.texto }}",
            chips.any { it.texto == "é" }
        )
        assertTrue(chips.all { it.tipo == TipoDeSugestao.PALAVRA_ATUAL })
    }

    @Test
    fun `a faixa depende do contexto e nao e cacheada entre contextos`() {
        val faixa = ProvedorDeSugestoesDoMotor(lexico = { lexico() })
        fun chips(antes: String) = faixa.sugerir(
            PedidoDeSugestao(
                antes = antes,
                palavraAtual = "e",
                idioma = Idioma.PT_BR,
                configuracoes = Configuracoes(),
                limite = 4
            )
        ).map { it.texto }

        assertTrue(chips("ele e").contains("é"))
        assertFalse("'é' não faz sentido depois de 'eu'", chips("eu e").contains("é"))
    }

    @Test
    fun `a faixa oferece a grafia acentuada de uma entrada ruidosa do dicionario`() {
        val faixa = ProvedorDeSugestoesDoMotor(lexico = { lexico() })
        val chips = faixa.sugerir(
            PedidoDeSugestao(
                antes = "uma familia",
                palavraAtual = "familia",
                idioma = Idioma.PT_BR,
                configuracoes = Configuracoes(),
                limite = 4
            )
        ).map { it.texto }
        assertTrue("esperava 'família' em $chips", chips.contains("família"))
    }

    companion object {
        /**
         * O formato do asset `pt_br_context.txt`, com as contagens do corpus publicado.
         */
        private val LINHAS_DA_FAMILIA = listOf(
            "FAMILY\té|e",
            "KEEP\té",
            "KEEP\te",
            "^\té\t1200",
            "^\te\t4000",
            "ele\té\t3966",
            "ele\te\t373",
            "você\té\t2655",
            "você\te\t90",
            "eu\té\t480",
            "eu\te\t2600",
            "FAMILY\testá|esta",
            "KEEP\testá",
            "KEEP\testa",
            "ele\testá\t4112",
            "ele\testa\t77",
            "com\testa\t800",
            "com\testá\t30",
            "FAMILY\ttêm|tem",
            "eles\ttêm\t900",
            "eles\ttem\t30",
            "ele\ttem\t1767",
            "ele\ttêm\t5",
            "FAMILY\tpaís|pais",
            "KEEP\tpaís",
            "KEEP\tpais",
            "meus\tpais\t500",
            "meus\tpaís\t5",
            "o\tpaís\t2000",
            "o\tpais\t60",
            "FAMILY\tfamília|familia",
            "FAMILY\tpolícia|policia",
            "FAMILY\tséria|seria",
            "KEEP\tséria",
            "KEEP\tseria",
            "uma\tséria\t300",
            "uma\tseria\t20",
            "FAMILY\tàs|as",
            "KEEP\tàs",
            "KEEP\tas"
        )
    }
}
