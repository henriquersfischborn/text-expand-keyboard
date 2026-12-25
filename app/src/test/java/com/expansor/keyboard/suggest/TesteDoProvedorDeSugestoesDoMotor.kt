package com.expansor.keyboard.suggest

import com.expansor.keyboard.core.lang.ModeloDeFrasesPessoais
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.suggest.PedidoDeSugestao
import com.expansor.keyboard.core.suggest.PortaoDeIdioma
import com.expansor.keyboard.core.suggest.ProvedorDeSugestoesDoMotor
import com.expansor.keyboard.core.suggest.Sugestao
import com.expansor.keyboard.core.suggest.TipoDeSugestao
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Comportamento da faixa: ordenacao, a chip da palavra digitada, caixa, mescla bilingue, previsao, cache. */
class TesteDoProvedorDeSugestoesDoMotor {

    private val lexico = LexicoFalso.bilingue()

    private fun provedor(
        pessoais: Set<String> = emptySet(),
        portao: PortaoDeIdioma? = null
    ) = ProvedorDeSugestoesDoMotor(lexico = { lexico }, palavrasPessoais = { pessoais }, portaoDeIdioma = portao)

    private fun pedido(
        palavra: String,
        antes: String = "",
        limite: Int = 3,
        configuracoes: Configuracoes = Configuracoes(sugestoesBilingues = false),
        idioma: Idioma = Idioma.PT_BR,
        campoSeguro: Boolean = false,
        anterior: String = ""
    ) = PedidoDeSugestao(
        antes = antes,
        palavraAtual = palavra,
        palavraAnterior = anterior,
        idioma = idioma,
        configuracoes = configuracoes,
        campoSeguro = campoSeguro,
        limite = limite
    )

    private fun ProvedorDeSugestoesDoMotor.textos(pedido: PedidoDeSugestao): List<String> =
        sugerir(pedido).map(Sugestao::texto)

    // ------------------------------------------------------------ palavra atual

    @Test
    fun `a melhor candidata vem primeiro e a palavra digitada e a chip de recusa`() {
        val chips = provedor().sugerir(pedido("cas"))
        assertEquals(listOf("cas", "casa", "caso"), chips.map(Sugestao::texto))
        assertEquals(TipoDeSugestao.PALAVRA_DIGITADA, chips[0].tipo)
        assertEquals(TipoDeSugestao.PALAVRA_ATUAL, chips[1].tipo)
        assertEquals(TipoDeSugestao.PALAVRA_ATUAL, chips[2].tipo)
    }

    @Test
    fun `a candidata com acento e oferecida com a palavra digitada primeiro`() {
        val chips = provedor().sugerir(pedido("voce"))
        assertEquals("voce", chips[0].texto)
        assertEquals(TipoDeSugestao.PALAVRA_DIGITADA, chips[0].tipo)
        assertEquals("você", chips[1].texto)
        assertEquals(TipoDeSugestao.PALAVRA_ATUAL, chips[1].tipo)
    }

    @Test
    fun `uma palavra conhecida aparece como ela mesma e nunca duplicada`() {
        val chips = provedor().sugerir(pedido("casa"))
        assertEquals(TipoDeSugestao.PALAVRA_ATUAL, chips[0].tipo)
        assertEquals("casa", chips[0].texto)
        assertFalse(chips.any { it.tipo == TipoDeSugestao.PALAVRA_DIGITADA })
        val minusculas = chips.map { it.texto.lowercase() }
        assertEquals(minusculas.size, minusculas.toSet().size)
    }

    @Test
    fun `a capitalizacao do usuario e espelhada`() {
        assertEquals("Casa", provedor().sugerir(pedido("Qasa"))[1].texto)
        val maiusculas = provedor().sugerir(pedido("CAS")).map(Sugestao::texto)
        assertEquals(listOf("CAS", "CASA", "CASO"), maiusculas)
    }

    @Test
    fun `o limite e respeitado exatamente`() {
        val uma = provedor().sugerir(pedido("cas", limite = 1))
        assertEquals(1, uma.size)
        val duas = provedor().sugerir(pedido("cas", limite = 2))
        assertEquals(2, duas.size)
        assertTrue(duas.size <= 2)
    }

    @Test
    fun `nunca ha chips duplicadas`() {
        for (palavra in listOf("cas", "casa", "voce", "nao", "hj")) {
            val textos = provedor().textos(pedido(palavra, limite = 6)).map { it.lowercase() }
            assertEquals("chips duplicadas para '$palavra'", textos.size, textos.toSet().size)
        }
    }

    @Test
    fun `palavras pessoais sao reconhecidas e mantidas`() {
        val chips = provedor(pessoais = setOf("expanzor")).sugerir(pedido("Expanzor"))
        assertEquals("Expanzor", chips.first().texto)
        assertEquals(TipoDeSugestao.PALAVRA_ATUAL, chips.first().tipo)
    }

    @Test
    fun `palavra desconhecida sem candidatas nao devolve nada`() {
        assertTrue(provedor().sugerir(pedido("xqzwv")).isEmpty())
    }

    // ------------------------------------------------------------ nunca sugerir

    @Test
    fun `campos seguros nao produzem nada`() {
        assertTrue(provedor().sugerir(pedido("cas", campoSeguro = true)).isEmpty())
        assertTrue(provedor().sugerir(pedido("", antes = "muito ", campoSeguro = true)).isEmpty())
    }

    @Test
    fun `sugestoes desligadas nao produzem nada`() {
        assertTrue(provedor().sugerir(pedido("cas", configuracoes = Configuracoes(sugestoesAtivas = false))).isEmpty())
    }

    @Test
    fun `numeros, pontuacao de URL e camel case ficam intocados`() {
        assertTrue(provedor().sugerir(pedido("mp3")).isEmpty())
        assertTrue(provedor().sugerir(pedido("site.com")).isEmpty())
        assertTrue(provedor().sugerir(pedido("iPhone")).isEmpty())
    }

    @Test
    fun `contexto de URL e email suprime a faixa`() {
        assertTrue(provedor().sugerir(pedido("com", antes = "a@b.com")).isEmpty())
        assertTrue(provedor().sugerir(pedido("com", antes = "www.site.com")).isEmpty())
    }

    @Test
    fun `tokens de comando nao recebem chips de palavra`() {
        assertTrue(provedor().sugerir(pedido("/bom")).isEmpty())
        val personalizado = Configuracoes(sugestoesBilingues = false, prefixoDeComando = "!")
        assertTrue(provedor().sugerir(pedido("!bom", configuracoes = personalizado)).isEmpty())
    }

    @Test
    fun `um lexico nao carregado nao produz nada`() {
        val vazio = ProvedorDeSugestoesDoMotor(lexico = { null })
        assertTrue(vazio.sugerir(pedido("cas")).isEmpty())
    }

    // ------------------------------------------------------------ palavra anterior

    @Test
    fun `a palavra que o cursor fecha recebe correcoes`() {
        val chips = provedor().sugerir(pedido("", antes = "qasa", anterior = "qasa"))
        assertEquals("casa", chips.first().texto)
        assertTrue(chips.all { it.tipo == TipoDeSugestao.PALAVRA_ANTERIOR })
    }

    @Test
    fun `a correcao da palavra anterior nunca oferece a propria palavra como recusa`() {
        // Na palavra em digitação a chip de recusa tem função (recusar a autocorreção). Em texto já
        // escrito não: um toque nela não mudaria nada.
        val chips = provedor().sugerir(pedido("", antes = "qasa", anterior = "qasa", limite = 6))
        assertFalse(chips.any { it.texto.equals("qasa", ignoreCase = true) })
        assertFalse(chips.any { it.tipo == TipoDeSugestao.PALAVRA_DIGITADA })
    }

    @Test
    fun `a capitalizacao da palavra anterior e espelhada`() {
        val chips = provedor().sugerir(pedido("", antes = "Qasa", anterior = "Qasa"))
        assertEquals("Casa", chips.first().texto)
    }

    @Test
    fun `uma palavra conhecida nao e corrigida e a faixa volta para a previsao`() {
        // `muito` está no léxico: nada a corrigir, então a faixa continua sendo da próxima palavra.
        val chips = provedor().sugerir(pedido("", antes = "muito", anterior = "muito"))
        assertEquals(listOf("obrigado", "bem"), chips.map(Sugestao::texto))
        assertTrue(chips.all { it.tipo == TipoDeSugestao.PROXIMA_PALAVRA })
    }

    @Test
    fun `palavra pessoal, protegida ou de sintaxe nao recebe correcao na palavra anterior`() {
        val pessoais = provedor(pessoais = setOf("expanzor"))
        assertTrue(pessoais.sugerir(pedido("", antes = "Expanzor", anterior = "Expanzor")).isEmpty())
        for (intocavel in listOf("mp3", "site.com", "iPhone", "/bom")) {
            val chips = provedor().sugerir(pedido("", antes = intocavel, anterior = intocavel))
            assertFalse(
                "a palavra '$intocavel' não pode receber correção de texto já escrito",
                chips.any { it.tipo == TipoDeSugestao.PALAVRA_ANTERIOR }
            )
        }
    }

    @Test
    fun `a correcao da palavra anterior nao mistura o segundo idioma`() {
        // Em texto já escrito, trocar `pai` por uma palavra inglesa é a correção que ninguém pediu.
        val comIngles = Configuracoes(sugestoesBilingues = true)
        val chips = provedor().sugerir(pedido("", antes = "wha", anterior = "wha", configuracoes = comIngles))
        assertFalse(chips.any { it.texto.equals("what", ignoreCase = true) })
    }

    @Test
    fun `as correcoes da palavra anterior nao usam o cache da palavra digitada`() {
        // A mesma string é outra pergunta: digitar `casa` mostra `casa` como primeira chip; com o
        // cursor apenas fechando `casa` não há nada a oferecer. Um cache compartilhado pintaria a
        // faixa com a resposta da outra pergunta.
        val alvo = provedor()
        assertEquals("casa", alvo.sugerir(pedido("casa")).first().texto)
        val comCursor = alvo.sugerir(pedido("", antes = "casa", anterior = "casa"))
        assertFalse(comCursor.any { it.tipo == TipoDeSugestao.PALAVRA_ATUAL })
    }

    // ------------------------------------------------------------ previsao

    @Test
    fun `preve a proxima palavra a partir do modelo de bigramas`() {
        val chips = provedor().sugerir(pedido("", antes = "muito "))
        assertEquals(listOf("obrigado", "bem"), chips.map(Sugestao::texto))
        assertTrue(chips.all { it.tipo == TipoDeSugestao.PROXIMA_PALAVRA })
    }

    @Test
    fun `a previsao depois do fim de uma frase vem capitalizada`() {
        val chips = provedor().sugerir(pedido("", antes = "Oi. "))
        assertEquals(listOf("Tudo"), chips.map(Sugestao::texto))
    }

    @Test
    fun `sem previsao quando a palavra anterior e desconhecida`() {
        assertTrue(provedor().sugerir(pedido("", antes = "zzz ")).isEmpty())
    }

    @Test
    fun `sem previsao quando o recurso esta desligado`() {
        val configuracoes = Configuracoes(previsaoDeProximaPalavra = false)
        assertTrue(provedor().sugerir(pedido("", antes = "muito ", configuracoes = configuracoes)).isEmpty())
    }

    // ------------------------------------------------------------ bilingue

    @Test
    fun `a mescla bilingue acrescenta o outro idioma quando o principal ficou aquem`() {
        val comIngles = Configuracoes(sugestoesBilingues = true)
        val chips = provedor().sugerir(pedido("wha", configuracoes = comIngles))
        assertEquals("what", chips.first().texto)
        assertTrue(chips.all { it.tipo == TipoDeSugestao.PALAVRA_ATUAL })
        // Nada da tabela de portugues vaza para a mescla.
        assertFalse(chips.any { it.texto.lowercase() in setOf("casa", "hoje", "para") })
    }

    @Test
    fun `a mescla bilingue fica desligada quando a configuracao esta desligada`() {
        assertTrue(provedor().sugerir(pedido("wha")).isEmpty())
    }

    @Test
    fun `uma palavra portuguesa conhecida nunca recebe sugestao em ingles`() {
        val comIngles = Configuracoes(sugestoesBilingues = true)
        val textos = provedor().textos(pedido("casa", limite = 6, configuracoes = comIngles))
        assertFalse(textos.any { it.equals("cash", ignoreCase = true) })
        assertFalse(textos.any { it.equals("case", ignoreCase = true) })
        assertEquals("casa", textos.first())
    }

    @Test
    fun `o portao de idioma pode vetar a mescla`() {
        val comIngles = Configuracoes(sugestoesBilingues = true)
        val vetado = provedor(portao = PortaoDeIdioma { _, _ -> false })
        assertTrue(vetado.sugerir(pedido("wha", configuracoes = comIngles)).isEmpty())
    }

    @Test
    fun `o portao de idioma pode vir de um detector real`() {
        val comIngles = Configuracoes(sugestoesBilingues = true)
        val sempreIngles = provedor(portao = PortaoDeIdioma { _, idioma -> idioma == Idioma.EN })
        assertEquals("what", sempreIngles.sugerir(pedido("wha", configuracoes = comIngles)).first().texto)
    }

    // ------------------------------------------------------------ completude

    /**
     * O caso mais frequente de todos enquanto se digita: a palavra ainda está pela metade. As letras
     * que faltam não são erros, então a busca por distância não as enxerga — a faixa ficava vazia no
     * meio de `desculpa`, `ninguém`, `realmente`.
     */
    @Test
    fun `o comeco de uma palavra e completado com a palavra inteira`() {
        val chips = provedor().textos(pedido("cas"))
        assertTrue("a faixa não completou `cas`: $chips", chips.contains("casa"))

        val comeco = provedor().textos(pedido("obri"))
        assertEquals("obrigado", comeco.first())
    }

    @Test
    fun `a completude espelha a caixa digitada`() {
        val chips = provedor().textos(pedido("Cas"))
        assertTrue("a faixa não espelhou a caixa: $chips", chips.contains("Casa"))
    }

    @Test
    fun `uma palavra conhecida nao recebe completude de outra`() {
        // `casa` é palavra: a faixa mostra ela mesma, e não `casas`/`casal` como se fossem melhores.
        val chips = provedor().sugerir(pedido("casa"))
        assertEquals(listOf("casa"), chips.map(Sugestao::texto))
    }

    // ------------------------------------------------------------ frases pessoais

    private fun provedorComFrases(modelo: ModeloDeFrasesPessoais) = ProvedorDeSugestoesDoMotor(
        lexico = { lexico },
        palavrasPessoais = { emptySet() },
        frasesPessoais = { modelo }
    )

    /**
     * O pedido do dono, no exemplo que ele deu: depois de `oi`, o teclado tem de sugerir `bom`
     * porque é assim que *ele* escreve — mesmo quando o corpus da língua prefere outra palavra.
     */
    @Test
    fun `a frase que o usuario escreve vence o corpus na previsao`() {
        val modelo = ModeloDeFrasesPessoais()
        repeat(3) { modelo.registrar("oi", "bom") }

        val chips = provedorComFrases(modelo).textos(pedido("", antes = "oi "))

        // O corpus do fixture prefere `tudo`; o que o usuário escreve vem antes.
        assertEquals(listOf("bom", "tudo"), chips)
    }

    @Test
    fun `sem frases aprendidas a previsao e a do corpus`() {
        assertEquals(listOf("tudo"), provedorComFrases(ModeloDeFrasesPessoais()).textos(pedido("", antes = "oi ")))
    }

    /**
     * As primeiras letras bastam para reconhecer a frase: `oi b` -> `bom`. É a continuação de frase
     * que o Gboard faz e que o dicionário sozinho nunca faria (`bom` não está no léxico do fixture,
     * então nenhuma correção ortográfica poderia produzi-lo).
     */
    @Test
    fun `as primeiras letras completam a proxima palavra da frase aprendida`() {
        val modelo = ModeloDeFrasesPessoais()
        repeat(2) { modelo.registrar("oi", "bom") }

        val chips = provedorComFrases(modelo).sugerir(pedido("bo", antes = "oi bo"))

        val bom = chips.firstOrNull { it.texto == "bom" }
        assertNotNull("a faixa não completou a frase aprendida: ${chips.map(Sugestao::texto)}", bom)
        assertEquals(TipoDeSugestao.PALAVRA_ATUAL, bom?.tipo)
    }

    @Test
    fun `sem o modelo de frases a faixa nao completa a frase`() {
        val chips = provedorComFrases(ModeloDeFrasesPessoais()).textos(pedido("bo", antes = "oi bo"))
        assertFalse(chips.any { it == "bom" })
    }

    @Test
    fun `a continuacao de frase respeita o interruptor da previsao`() {
        val modelo = ModeloDeFrasesPessoais()
        repeat(2) { modelo.registrar("oi", "bom") }
        val desligada = Configuracoes(previsaoDeProximaPalavra = false, sugestoesBilingues = false)

        val chips = provedorComFrases(modelo).textos(pedido("bo", antes = "oi bo", configuracoes = desligada))

        assertFalse(chips.any { it == "bom" })
    }

    /**
     * A continuação depende da palavra anterior, então ela precisa estar na chave do cache. Sem
     * isso, digitar `bo` depois de `oi` e digitar `bo` depois de `casa` devolvia a mesma resposta —
     * e a frase de um contexto aparecia no outro.
     */
    @Test
    fun `a mesma palavra em outro contexto nao reaproveita a frase anterior`() {
        val modelo = ModeloDeFrasesPessoais()
        modelo.registrar("oi", "bom")
        val alvo = provedorComFrases(modelo)

        val depoisDeOi = alvo.textos(pedido("bo", antes = "oi bo"))
        val depoisDeCasa = alvo.textos(pedido("bo", antes = "casa bo"))

        assertTrue("a frase aprendida devia aparecer no contexto dela: $depoisDeOi", depoisDeOi.contains("bom"))
        assertFalse("a frase de outro contexto não pode reaparecer: $depoisDeCasa", depoisDeCasa.contains("bom"))
    }

    /** Aprender uma palavra nova muda a resposta da mesma consulta; o cache tem de saber disso. */
    @Test
    fun `aprender uma frase nova invalida o cache`() {
        val modelo = ModeloDeFrasesPessoais()
        val alvo = provedorComFrases(modelo)
        val antes = alvo.textos(pedido("", antes = "oi "))

        modelo.registrar("oi", "bom")
        val depois = alvo.textos(pedido("", antes = "oi "))

        assertFalse(antes.contains("bom"))
        assertTrue(depois.contains("bom"))
    }

    // ------------------------------------------------------------ cache

    @Test
    fun `consultas identicas sao servidas pelo cache`() {
        val alvo = provedor()
        val consulta = pedido("cas")
        val primeira = alvo.sugerir(consulta)
        val segunda = alvo.sugerir(consulta)
        assertSame(primeira, segunda)
    }

    @Test
    fun `invalidar descarta o cache`() {
        val alvo = provedor()
        val consulta = pedido("cas")
        val primeira = alvo.sugerir(consulta)
        alvo.invalidar()
        val segunda = alvo.sugerir(consulta)
        assertEquals(primeira, segunda)
        assertFalse(primeira === segunda)
    }
}
