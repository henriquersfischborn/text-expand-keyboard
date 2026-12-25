package com.expansor.keyboard.core.typing

import com.expansor.keyboard.core.expansion.IndiceDeComandos
import com.expansor.keyboard.core.input.PerfilDoCampo
import com.expansor.keyboard.core.model.Comando
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.suggest.DecisaoDeAutocorrecao
import com.expansor.keyboard.core.suggest.MotorDeAutocorrecao
import com.expansor.keyboard.core.suggest.PedidoDeSugestao
import com.expansor.keyboard.core.suggest.ProvedorDeSugestoes
import com.expansor.keyboard.core.suggest.Sugestao
import com.expansor.keyboard.core.suggest.TipoDeSugestao
import com.expansor.keyboard.testing.SessaoDeEntradaFalsa
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Testes comportamentais da máquina de estados da digitação, rodando na JVM contra a
 * [SessaoDeEntradaFalsa].
 *
 * São estes os testes que protegem a promessa mais importante do teclado: o que o usuário digita é
 * o que chega ao campo, a autocorreção só dispara quando deve, e um comando só é substituído quando
 * ainda está exatamente onde o usuário o digitou.
 */
class TesteDoMotorDeDigitacao {

    // ------------------------------------------------------------------ bancada

    private class OuvinteGravador : MotorDeDigitacao.Ouvinte {
        var sugestoes: List<Sugestao> = emptyList()
        var comando: Comando? = null
        var trechoDigitado: String = ""
        var maiusculasAtivas = false
        var travamentoAtivo = false
        var momentaneaAtiva = false
        var correcoes = mutableListOf<Pair<String, String>>()
        var identificadorDeAcao: Int = 0

        /** Pares (palavra anterior, palavra confirmada) que o motor avisou — a matéria-prima das frases pessoais. */
        val palavrasConfirmadas = mutableListOf<Pair<String, String>>()

        override fun palavraConfirmada(anterior: String, palavra: String) {
            palavrasConfirmadas += anterior to palavra
        }

        override fun sugestoesAtualizadas(itens: List<Sugestao>) {
            sugestoes = itens
        }

        override fun pastilhaDeComandoAtualizada(comando: Comando?, trechoDigitado: String) {
            this.comando = comando
            this.trechoDigitado = trechoDigitado
        }

        override fun estadoDeMaiusculasAlterado(
            maiusculaAtiva: Boolean,
            travamentoAtivo: Boolean,
            momentaneaAtiva: Boolean
        ) {
            maiusculasAtivas = maiusculaAtiva
            this.travamentoAtivo = travamentoAtivo
            this.momentaneaAtiva = momentaneaAtiva
        }

        override fun correcaoAplicada(original: String, corrigida: String) {
            correcoes += original to corrigida
        }

        override fun acaoDoEditorAlterada(identificadorDeAcao: Int) {
            this.identificadorDeAcao = identificadorDeAcao
        }
    }

    private class Bancada(
        textoInicial: String = "",
        configuracoes: Configuracoes = Configuracoes(capitalizacaoAutomatica = false, autocorrecaoAtiva = true),
        perfil: PerfilDoCampo = PerfilDoCampo.PADRAO,
        comandos: List<Comando> = emptyList()
    ) {
        val sessao = SessaoDeEntradaFalsa(textoInicial)
        val fluxoDeConfiguracoes = MutableStateFlow(configuracoes)
        val ouvinte = OuvinteGravador()

        /** Relógio do ciclo do shift: os testes do toque duplo avançam este valor em vez de dormir. */
        var relogioFalso = 1_000L
        val autocorrecao: MotorDeAutocorrecao = object : MotorDeAutocorrecao {
            override fun avaliar(
                palavra: String,
                contextoAntes: CharSequence,
                idioma: Idioma,
                nivel: com.expansor.keyboard.core.model.NivelDeAutocorrecao
            ): DecisaoDeAutocorrecao = when (palavra) {
                "nao" -> DecisaoDeAutocorrecao("não", 0.9, "diacritics")
                "voce" -> DecisaoDeAutocorrecao("você", 0.9, "diacritics")
                "qasa" -> DecisaoDeAutocorrecao("casa", 0.8, "typo-1")
                else -> DecisaoDeAutocorrecao.NENHUMA
            }
        }
        val sugestoes: ProvedorDeSugestoes = object : ProvedorDeSugestoes {
            override fun sugerir(pedido: PedidoDeSugestao): List<Sugestao> = when {
                pedido.palavraAtual.isNotEmpty() ->
                    listOf(
                        Sugestao(pedido.palavraAtual.uppercase() + "-sug", TipoDeSugestao.PALAVRA_ATUAL)
                    )
                // A palavra já confirmada ganha uma "correção" reconhecível: invertida e marcada.
                pedido.palavraAnterior.isNotEmpty() ->
                    listOf(
                        Sugestao(pedido.palavraAnterior.reversed(), TipoDeSugestao.PALAVRA_ANTERIOR)
                    )
                else -> listOf(Sugestao("próxima", TipoDeSugestao.PROXIMA_PALAVRA))
            }
        }
        val motor = MotorDeDigitacao(
            sessao = sessao,
            configuracoes = { fluxoDeConfiguracoes.value },
            idioma = { fluxoDeConfiguracoes.value.idiomaPrincipal },
            indiceDeComandos = { IndiceDeComandos(comandos, fluxoDeConfiguracoes.value.prefixoDeComando) },
            autocorrecao = autocorrecao,
            sugestoes = sugestoes,
            ouvinte = ouvinte,
            relogio = { relogioFalso }
        )

        init {
            motor.iniciarEntrada(perfil)
        }

        fun digitar(texto: String) {
            for (c in texto) {
                if (c.isLetter()) motor.digitarCaractere(c) else motor.pontuacaoDigitada(c)
            }
        }
    }

    private fun comando(gatilho: String, corpo: String, identificador: String = gatilho) = Comando(
        identificador = identificador,
        gatilho = gatilho,
        nome = gatilho,
        corpo = corpo
    )

    // ------------------------------------------------------------------ digitação básica

    @Test
    fun `digitar letras as coloca no campo`() {
        val b = Bancada()
        b.digitar("casa")
        assertEquals("casa", b.sessao.texto())
    }

    @Test
    fun `capitalizacao automatica no inicio do campo`() {
        val b = Bancada(configuracoes = Configuracoes(capitalizacaoAutomatica = true))
        b.digitar("bom dia")
        assertTrue("buffer era ${b.sessao.texto()}", b.sessao.texto().startsWith("B"))
    }

    /**
     * Regressão: no aparelho o cursor é desconhecido (`-1`) até o editor informá-lo, e o framework
     * informa a nova seleção logo depois da nossa primeira edição. Esse informe costumava ser
     * confundido com "o usuário moveu o cursor", a palavra em composição era descartada, e a *tecla
     * seguinte* substituía a primeira letra em vez de acrescentar a ela — digitar "bom" produzia
     * "om". (Encontrado pelo TesteDePontaAPontaDoTeclado no emulador.)
     */
    @Test
    fun `a primeira tecla sobrevive ao primeiro informe de selecao`() {
        val b = Bancada()
        b.sessao.relatarSelecaoDesconhecida = true
        b.motor.digitarCaractere('b')
        b.motor.selecaoAlterada(inicioDaNovaSelecao = 1, inicioDaComposicao = 0, fimDaComposicao = 1)
        b.sessao.relatarSelecaoDesconhecida = false
        b.digitar("om")
        assertEquals("bom", b.sessao.texto())
    }

    /**
     * BUG-008 — a palavra em composição é do campo, não do nosso booleano.
     *
     * O framework entrega `onUpdateSelection` com um atraso natural em relação às nossas edições;
     * quando a posição informada divergia da prevista, o motor descartava o buffer **sem** encerrar
     * a região de composição. A tecla seguinte escrevia o buffer novo por cima da região que o
     * editor ainda considerava nossa, e as letras já digitadas sumiam — `ca` + `s` chegava ao campo
     * como `s`. Antes da correção este teste produzia `s` em vez de `cas`.
     */
    @Test
    fun `um informe de selecao atrasado nao engole a palavra em composicao`() {
        val b = Bancada()
        b.digitar("ca")

        // O editor informa a posição de um estado anterior (depois do "c"), mas o texto do campo
        // continua sendo "ca": é eco, não movimento de cursor.
        b.motor.selecaoAlterada(inicioDaNovaSelecao = 1, inicioDaComposicao = 0, fimDaComposicao = 1)
        b.digitar("s")

        assertEquals("cas", b.sessao.texto())
    }

    /**
     * O mesmo defeito na faixa de sugestões: com o buffer zerado pelo eco, a consulta ia para "a
     * palavra anterior" ou para a previsão da próxima palavra, e a palavra sendo digitada ficava
     * sem sugestão nenhuma — o "às vezes o corretor está ligado, às vezes não" no aparelho.
     */
    @Test
    fun `depois de um eco a faixa continua sendo da palavra sendo digitada`() {
        val b = Bancada()
        b.digitar("ca")
        b.motor.selecaoAlterada(inicioDaNovaSelecao = 1, inicioDaComposicao = 0, fimDaComposicao = 1)

        assertEquals(listOf("CA-sug"), b.ouvinte.sugestoes.map { it.texto })
    }

    /**
     * Um movimento de cursor de verdade continua descartando a composição — e agora **encerra** a
     * região, para que o editor não fique com uma composição órfã que a próxima letra sobrescreveria.
     */
    @Test
    fun `um movimento real de cursor encerra a regiao de composicao`() {
        val b = Bancada("bom ")
        b.digitar("ca")
        b.sessao.moverCursorPara(0)
        b.motor.selecaoAlterada(inicioDaNovaSelecao = 0, inicioDaComposicao = -1, fimDaComposicao = -1)
        b.digitar("x")

        assertEquals("xbom ca", b.sessao.texto())
        // A região de composição que sobrou é só a da letra nova, encostada no cursor: a palavra
        // anterior deixou de ser nossa.
        assertEquals(0, b.sessao.inicioDaComposicao)
        assertEquals(1, b.sessao.fimDaComposicao)
    }

    /**
     * O editor que confirma a palavra por conta própria (WebView, alguns campos Compose) deixa de
     * reconhecer a região de composição. Escrever o buffer ali **insere** em vez de substituir, e a
     * palavra aparecia duas vezes (`casacasa`). O motor reancora a região antes da letra seguinte.
     */
    @Test
    fun `um editor que confirma a composicao sozinho nao duplica a palavra`() {
        val b = Bancada()
        b.digitar("ca")
        // O editor commitou a palavra (a região de composição sumiu) sem mover o cursor.
        b.sessao.encerrarComposicao()
        b.digitar("s")

        assertEquals("cas", b.sessao.texto())
    }

    /**
     * O motor avisa, a cada palavra confirmada, qual veio antes dela. É a matéria-prima do modelo de
     * frases pessoais (`oi` -> `bom`) e o único caminho pelo qual o teclado aprende a forma de
     * escrever do dono. A primeira palavra da frase não tem par e é avisada com anterior vazio.
     */
    @Test
    fun `confirmar uma palavra avisa qual veio antes dela`() {
        val b = Bancada()
        b.digitar("oi")
        b.motor.espacoPressionado()
        b.digitar("bom")
        b.motor.espacoPressionado()
        b.digitar("dia")
        b.motor.pontuacaoDigitada('.')

        assertEquals(
            listOf("" to "oi", "oi" to "bom", "bom" to "dia"),
            b.ouvinte.palavrasConfirmadas
        )
    }

    @Test
    fun `aceitar uma previsao tambem ensina a frase`() {
        val b = Bancada("oi ")
        b.motor.aplicarSugestao(
            Sugestao("bom", TipoDeSugestao.PROXIMA_PALAVRA)
        )

        assertEquals(listOf("oi" to "bom"), b.ouvinte.palavrasConfirmadas)
    }

    /**
     * BUG-066 — reiniciar a entrada (o que a plataforma faz depois de girar o aparelho, mudar o
     * tamanho da fonte ou quando o app chama `restartInput`) esquecia o buffer local **sem**
     * encerrar a região de composição: a primeira letra da palavra nova a substituía, e `ab` + `c`
     * chegava ao campo como `c`.
     */
    @Test
    fun `reiniciar a entrada nao deixa a composicao antiga viva`() {
        val b = Bancada()
        b.digitar("ab")

        b.motor.iniciarEntrada(PerfilDoCampo.PADRAO)
        b.digitar("c")

        assertEquals("abc", b.sessao.texto())
    }

    @Test
    fun `capitalizacao automatica depois de uma frase`() {
        val b = Bancada("Oi. ", configuracoes = Configuracoes(capitalizacaoAutomatica = true))
        b.digitar("tudo")
        assertEquals("Oi. Tudo", b.sessao.texto())
    }

    @Test
    fun `o shift afeta apenas um caractere`() {
        val b = Bancada()
        b.motor.shiftTocado()
        b.digitar("a")
        b.digitar("b")
        assertEquals("Ab", b.sessao.texto())
    }

    @Test
    fun `shift duplo liga o travamento de maiusculas para varios caracteres`() {
        val b = Bancada()
        b.motor.shiftTocado()
        b.motor.shiftTocado()
        b.digitar("abc")
        assertEquals("ABC", b.sessao.texto())
        assertTrue(b.motor.travamentoDeMaiusculasAtivo)
    }

    /**
     * BUG-054 — *"o capslock de uma letra só não funciona: ele faz como se fosse caps lock ativado"*.
     *
     * O ciclo do shift travava em **qualquer** segundo toque, sem prazo. Quem tocasse de novo por
     * não ter visto nada mudar — no início da frase a capitalização automática já desenha as teclas
     * em maiúscula, então o primeiro toque não muda nada na tela — caía na trava e a palavra inteira
     * saía em maiúscula.
     */
    @Test
    fun `o segundo toque no shift fora do prazo desarma em vez de travar`() {
        val b = Bancada()
        b.motor.shiftTocado()
        b.relogioFalso += MotorDeDigitacao.JANELA_DO_TOQUE_DUPLO_MS + 150
        b.motor.shiftTocado()
        assertFalse(
            "um segundo toque depois de ${MotorDeDigitacao.JANELA_DO_TOQUE_DUPLO_MS} ms é um toque " +
                "novo, e não pode ligar a trava de maiúsculas",
            b.motor.travamentoDeMaiusculasAtivo
        )
        b.digitar("ab")
        assertEquals("ab", b.sessao.texto())
    }

    @Test
    fun `dois toques rapidos no shift ainda ligam a trava`() {
        val b = Bancada()
        b.motor.shiftTocado()
        b.relogioFalso += 120
        b.motor.shiftTocado()
        assertTrue("dois toques dentro da janela ligam a trava", b.motor.travamentoDeMaiusculasAtivo)
        b.digitar("abc")
        assertEquals("ABC", b.sessao.texto())
    }

    /**
     * O shift de um caractere é anunciado **separado** da capitalização automática: é o que permite
     * a tecla mostrar três estados distintos. Sem essa separação, o toque do usuário era invisível
     * numa frase que já começava em maiúscula — e aí ele toca de novo, e trava (BUG-054).
     */
    @Test
    fun `o shift de um caractere e anunciado separado da capitalizacao automatica`() {
        val b = Bancada(configuracoes = Configuracoes(capitalizacaoAutomatica = true))
        assertTrue("campo vazio já capitaliza pela regra automática", b.ouvinte.maiusculasAtivas)
        assertFalse("mas isso não é o shift do usuário", b.ouvinte.momentaneaAtiva)

        b.motor.shiftTocado()
        assertFalse("o toque do usuário precisa ser visível: aqui ele apaga a automática", b.ouvinte.maiusculasAtivas)
        assertFalse("e ainda não é o shift de uma letra", b.ouvinte.momentaneaAtiva)
        assertFalse(b.ouvinte.travamentoAtivo)

        b.relogioFalso += MotorDeDigitacao.JANELA_DO_TOQUE_DUPLO_MS + 150
        b.motor.shiftTocado()
        assertTrue("um toque separado do outro é que arma uma letra maiúscula", b.ouvinte.momentaneaAtiva)
        assertFalse(b.ouvinte.travamentoAtivo)

        b.digitar("a")
        assertFalse("o shift de um caractere se apaga depois da letra", b.ouvinte.momentaneaAtiva)
    }

    /**
     * O pedido do dono: *"se eu quiser começar o texto com letra minúscula eu não consigo"*.
     *
     * A capitalização automática pintava as teclas no início do campo e `shiftTocado()` só sabia
     * acrescentar shift manual — tocar no shift não mudava nada na tela, e a letra saía maiúscula de
     * qualquer jeito. O toque agora desfaz a automática naquele ponto.
     */
    @Test
    fun `no inicio do campo o toque no shift comeca o texto em minuscula`() {
        val b = Bancada(configuracoes = Configuracoes(capitalizacaoAutomatica = true))
        b.motor.shiftTocado()
        b.digitar("bom dia")
        assertEquals("bom dia", b.sessao.texto())
    }

    @Test
    fun `depois de um ponto final o toque no shift comeca a frase em minuscula`() {
        val b = Bancada("Oi. ", configuracoes = Configuracoes(capitalizacaoAutomatica = true))
        b.motor.shiftTocado()
        b.digitar("tudo")
        assertEquals("Oi. tudo", b.sessao.texto())
    }

    /**
     * A automática volta na frase seguinte: o pedido de minúscula vale para o ponto onde o shift foi
     * tocado, não para o resto do texto.
     */
    @Test
    fun `a capitalizacao automatica volta na frase seguinte ao pedido de minuscula`() {
        val b = Bancada(configuracoes = Configuracoes(capitalizacaoAutomatica = true))
        b.motor.shiftTocado()
        // A pontuação inteligente já põe o espaço depois do ponto.
        b.digitar("bom.")
        b.digitar("dia")
        assertEquals("bom. Dia", b.sessao.texto())
    }

    @Test
    fun `dois toques rapidos no inicio da frase ligam a trava`() {
        val b = Bancada(configuracoes = Configuracoes(capitalizacaoAutomatica = true))
        b.motor.shiftTocado()
        b.relogioFalso += 120
        b.motor.shiftTocado()
        assertTrue(
            "o primeiro toque apaga a automática; o segundo, rápido, precisa travar as maiúsculas",
            b.motor.travamentoDeMaiusculasAtivo
        )
        b.digitar("abc")
        assertEquals("ABC", b.sessao.texto())
    }

    /**
     * O pedido de minúscula não pode sobreviver à letra digitada: um toque no shift, uma letra e um
     * toque de novo (tudo dentro da janela de 400 ms) não podem virar caps lock.
     */
    @Test
    fun `digitar uma letra entre dois toques no shift nao liga a trava`() {
        val b = Bancada(configuracoes = Configuracoes(capitalizacaoAutomatica = true))
        b.motor.shiftTocado()
        b.digitar("a")
        b.relogioFalso += 120
        b.motor.shiftTocado()
        assertFalse(
            "a letra digitada no meio desfaz o toque anterior; o novo toque arma uma letra só",
            b.motor.travamentoDeMaiusculasAtivo
        )
        b.digitar("b")
        assertEquals("aB", b.sessao.texto())
    }

    @Test
    fun `trocar de modo redefine o pedido de minuscula`() {
        val b = Bancada(configuracoes = Configuracoes(capitalizacaoAutomatica = true))
        b.motor.shiftTocado()
        b.motor.redefinirShift()
        assertTrue("voltar para as letras devolve a decisão à regra automática", b.ouvinte.maiusculasAtivas)
    }

    @Test
    fun `o espaco confirma a palavra e acrescenta um espaco`() {
        val b = Bancada()
        b.digitar("oi")
        b.motor.espacoPressionado()
        assertEquals("oi ", b.sessao.texto())
    }

    @Test
    fun `apagar remove um caractere por vez`() {
        val b = Bancada()
        b.digitar("abc")
        b.motor.apagarPressionado()
        assertEquals("ab", b.sessao.texto())
        b.motor.apagarPressionado()
        assertEquals("a", b.sessao.texto())
    }

    @Test
    fun `apagar palavra remove a palavra anterior inteira`() {
        val b = Bancada("bom dia ")
        b.motor.apagarPalavra()
        assertEquals("bom ", b.sessao.texto())
    }

    /**
     * O cache de contexto envelhece entre a última notificação de seleção e o toque. A guarda contra
     * apagar duas vezes (BUG-061) comparava o campo com esse cache e, quando o editor também não
     * suporta o apagamento por ponto de código, a comparação dava "já apagou" — e a tecla não
     * apagava nada. Era um caminho real para "o apagar às vezes não clica".
     */
    @Test
    fun `apagar apaga mesmo quando o contexto em cache esta velho`() {
        val b = Bancada("abc")
        // O campo muda por fora do motor (outro app, um eco atrasado) sem notificar seleção: o cache
        // continua terminando em "c" enquanto o campo termina em "d".
        b.sessao.buffer.setLength(0)
        b.sessao.buffer.append("abd")
        b.sessao.cursor = 3
        b.sessao.fimDaSelecao = 3
        b.sessao.pontosDeCodigoSuportados = false

        b.motor.apagarPressionado()

        assertEquals("ab", b.sessao.buffer.toString())
    }

    /**
     * O editor que recusa `deleteSurroundingText` **e** `deleteSurroundingTextInCodePoints` sem
     * apagar nada (WebView, alguns campos Compose). Antes o toque no `⌫` terminava em nada: nenhum
     * caractere saía e o resultado da tentativa nem era consultado.
     */
    @Test
    fun `apagar cai no evento de tecla quando o editor recusa as duas vias`() {
        val b = Bancada("abc")
        b.sessao.recusaApagarAoRedor = true

        b.motor.apagarPressionado()

        assertEquals("ab", b.sessao.buffer.toString())
        assertEquals(listOf(MotorDeDigitacao.CODIGO_DA_TECLA_APAGAR), b.sessao.eventosDeTeclaEnviados)
    }

    @Test
    fun `apagar palavra cai no evento de tecla quando o editor recusa as duas vias`() {
        val b = Bancada("bom dia")
        b.sessao.recusaApagarAoRedor = true

        b.motor.apagarPalavra()

        assertEquals("bom ", b.sessao.buffer.toString())
    }

    /**
     * Issue #5 — a fase de palavra do apagar segurado. A palavra em composição **é** a palavra antes
     * do cursor, e a implementação anterior encerrava a composição e apagava **um** caractere: segurar
     * no meio de `dia` comia o `a`, e o tique seguinte já pulava para a palavra de trás.
     */
    @Test
    fun `apagar palavra remove a palavra em composicao inteira`() {
        val b = Bancada("bom ")
        b.digitar("dia")
        assertEquals("bom dia", b.sessao.texto())
        b.motor.apagarPalavra()
        assertEquals("bom ", b.sessao.texto())
        b.motor.apagarPalavra()
        assertEquals("", b.sessao.texto())
    }

    // ------------------------------------------------------------------ apagar com seleção

    /**
     * BUG-060 — *"quando tem uma palavra selecionada ele não remove o texto selecionado"*.
     *
     * O motor nunca soube que existia seleção: a única posição que ele recebia era o **início** dela,
     * e toda exclusão saía por `deleteSurroundingText`, que por contrato da plataforma apaga em torno
     * do cursor **excluindo a seleção**. Com "dia" selecionado em `bom dia`, o `⌫` apagava o espaço e
     * deixava "dia" na tela — o texto selecionado continuava lá e uma letra que o usuário não pediu
     * para apagar sumia.
     */
    @Test
    fun `apagar com texto selecionado remove a selecao e nada antes dela`() {
        val b = Bancada("bom dia")
        b.sessao.selecionar(4, 7)
        b.motor.selecaoAlterada(4, -1, -1)

        b.motor.apagarPressionado()

        assertEquals("só o texto selecionado podia sair", "bom ", b.sessao.texto())
        assertEquals("o cursor fica onde a seleção estava", 4, b.sessao.cursor)
    }

    /** A seleção pode ser feita da direita para a esquerda: o início reportado é o maior índice. */
    @Test
    fun `apagar remove a selecao feita de tras para frente`() {
        val b = Bancada("bom dia")
        b.sessao.cursor = 7
        b.sessao.fimDaSelecao = 4
        b.motor.selecaoAlterada(7, -1, -1)

        b.motor.apagarPressionado()

        assertEquals("bom ", b.sessao.texto())
    }

    /** A fase de palavra do apagar segurado também apaga a seleção, e só ela. */
    @Test
    fun `apagar palavra com texto selecionado remove so a selecao`() {
        val b = Bancada("bom dia amigo")
        b.sessao.selecionar(4, 7)
        b.motor.selecaoAlterada(4, -1, -1)

        b.motor.apagarPalavra()

        assertEquals("a palavra de trás não podia ser tocada", "bom  amigo", b.sessao.texto())
    }

    /**
     * Com seleção na tela, a correção pendente não pode ser desfeita: o `⌫` apaga o que o usuário
     * selecionou, e o desfazer reescreveria texto em outra posição.
     */
    @Test
    fun `apagar com selecao nao desfaz a correcao anterior`() {
        val b = Bancada()
        b.digitar("nao")
        b.motor.espacoPressionado()
        assertEquals("não ", b.sessao.texto())
        assertTrue(b.motor.temCorrecaoDesfazivel)

        b.sessao.selecionar(0, 4)
        b.motor.selecaoAlterada(0, -1, -1)
        b.motor.apagarPressionado()

        assertEquals("", b.sessao.texto())
    }

    /**
     * A correção guardada para desfazer pertence ao ponto onde ela foi aplicada. Depois de o cursor
     * andar, um `⌫` que a "desfizesse" alteraria texto longe de onde o usuário está olhando.
     */
    @Test
    fun `a correcao a desfazer e esquecida quando o cursor se move`() {
        val b = Bancada()
        b.digitar("nao")
        b.motor.espacoPressionado()
        assertTrue(b.motor.temCorrecaoDesfazivel)

        b.motor.moverCursor(-1)

        assertFalse(
            "o desfazer não vale mais: ele reescreveria uma palavra que não está mais no cursor",
            b.motor.temCorrecaoDesfazivel
        )
    }

    /**
     * A palavra em composição só pode ser apagada enquanto ela estiver **no campo**. Quando o
     * aplicativo de destino confirma a região por conta própria (ou a reescreve), apagar
     * `quantidade` pontos de código comia um pedaço da palavra anterior — texto que o usuário não
     * pediu para perder.
     */
    @Test
    fun `apagar palavra nao come pedaco da palavra anterior quando a composicao se perdeu`() {
        val b = Bancada()
        b.digitar("dia")
        // O app de destino reescreveu o campo: a composição que o motor guardava não está mais lá.
        b.sessao.buffer.setLength(0)
        b.sessao.buffer.append("bom ")
        b.sessao.moverCursorPara(4)

        b.motor.apagarPalavra()

        assertEquals("o 'b' de 'bom' não era alvo de ninguém", "", b.sessao.texto())
    }

    /**
     * A pontuação inteligente apaga o espaço que ela mesma inseriu **antes** do cursor. Com uma
     * seleção esse espaço está atrás dela: apagá-lo comeria uma letra fora da seleção.
     */
    @Test
    fun `o espaco com selecao substitui a selecao em vez de apagar o espaco de tras`() {
        val b = Bancada("bom dia")
        b.sessao.selecionar(4, 7)
        b.motor.selecaoAlterada(4, -1, -1)

        b.motor.espacoPressionado()

        assertEquals("bom  ", b.sessao.texto())
    }

    /**
     * BUG-061 — *"ele fica removendo letra que não devia"*. A via de apagamento por pontos de código
     * é tentada primeiro; quando a plataforma devolve `false` sem ter apagado, o motor recorre a um
     * laço de unidades UTF-16. Há editores (WebView entre eles) que apagam **e** devolvem `false`:
     * neles o laço apagava um caractere a mais em cima do que já tinha saído.
     */
    @Test
    fun `um editor que apaga e responde que nao apagou nao leva duas letras`() {
        val b = Bancada("casa")
        b.sessao.apagarPontosDeCodigoSemConfirmar = true

        b.motor.apagarPressionado()

        assertEquals("cas", b.sessao.texto())
    }

    // ------------------------------------------------------------------ autocorreção

    @Test
    fun `a autocorrecao devolve acentos ausentes ao confirmar a palavra`() {
        val b = Bancada()
        b.digitar("nao")
        b.motor.espacoPressionado()
        assertEquals("não ", b.sessao.texto())
        assertTrue(b.ouvinte.correcoes.isNotEmpty())
    }

    /**
     * BUG-063 — *"quando o corretor corrige uma palavra e eu dou backspace pra voltar na palavra, ele
     * descorrige; não é pra fazer isso, corrigiu corrigiu"*.
     *
     * O `⌫` tinha um desvio que desfazia a correção em vez de apagar: o primeiro toque depois de uma
     * autocorreção devolvia a grafia errada. Corrigir não é uma ação provisória — o apagar é
     * exclusão e nada mais; revogar a correção é decisão explícita do usuário (a pastilha
     * "Desfazer" / a tecla UNDO_CORRECTION).
     */
    @Test
    fun `apagar depois de uma autocorrecao apaga um caractere e nao desfaz a correcao`() {
        val b = Bancada()
        b.digitar("nao")
        b.motor.espacoPressionado()
        assertEquals("não ", b.sessao.texto())

        b.motor.apagarPressionado()

        assertEquals("a correção fica; sai o espaço", "não", b.sessao.texto())
    }

    /** A correção continua revogável, mas só pela ação explícita — nunca pelo `⌫`. */
    @Test
    fun `a autocorrecao continua desfazivel pela acao explicita`() {
        val b = Bancada()
        b.digitar("nao")
        b.motor.espacoPressionado()
        assertEquals("não ", b.sessao.texto())

        assertTrue("a ação explícita de desfazer precisa continuar funcionando", b.motor.desfazerUltimaCorrecao())
        assertEquals("nao ", b.sessao.texto())
    }

    /** Depois do `⌫` não sobra correção a desfazer: o texto sob o cursor já não é o que foi corrigido. */
    @Test
    fun `depois de apagar nao ha correcao a desfazer`() {
        val b = Bancada()
        b.digitar("nao")
        b.motor.espacoPressionado()
        assertTrue(b.motor.temCorrecaoDesfazivel)

        b.motor.apagarPressionado()

        assertFalse("o desfazer não pode continuar oferecido", b.motor.temCorrecaoDesfazivel)
    }

    @Test
    fun `a autocorrecao e pulada para palavras protegidas`() {
        val b = Bancada()
        b.digitar("NASA")
        // digitarCaractere só aplica maiúscula quando o shift está ativo; usa o travamento de
        // maiúsculas para simular TUDO EM MAIÚSCULAS
        b.motor.shiftTocado()
        b.motor.shiftTocado()
        b.digitar("TESTE")
        b.motor.espacoPressionado()
        assertTrue(b.sessao.texto().contains("TESTE"))
    }

    @Test
    fun `a autocorrecao pode ser desligada nas configuracoes`() {
        val b = Bancada(configuracoes = Configuracoes(autocorrecaoAtiva = false, capitalizacaoAutomatica = false))
        b.digitar("nao")
        b.motor.espacoPressionado()
        assertEquals("nao ", b.sessao.texto())
    }

    @Test
    fun `campo seguro nunca autocorrige nem sugere`() {
        val b = Bancada(perfil = PerfilDoCampo(seguro = true))
        b.digitar("nao")
        b.motor.espacoPressionado()
        assertEquals("nao ", b.sessao.texto())
        assertTrue(b.ouvinte.sugestoes.isEmpty())
    }

    // ------------------------------------------------------------------ pontuação

    @Test
    fun `a virgula recebe um espaco depois de si`() {
        val b = Bancada()
        b.digitar("oi")
        b.motor.pontuacaoDigitada(',')
        assertEquals("oi, ", b.sessao.texto())
    }

    @Test
    fun `espaco duplo vira ponto e espaco`() {
        val b = Bancada()
        b.digitar("oi")
        b.motor.espacoPressionado()
        assertEquals("oi ", b.sessao.texto())
        b.motor.espacoPressionado()
        assertEquals("oi. ", b.sessao.texto())
    }

    // ------------------------------------------------------------------ comandos

    @Test
    fun `digitar um comando completo o expoe na faixa`() {
        val b = Bancada(comandos = listOf(comando("bomdia", "Bom dia!")))
        b.digitar("/")
        b.digitar("bomdia")
        assertNotNull(b.ouvinte.comando)
        assertEquals("bomdia", b.ouvinte.comando?.gatilho)
    }

    @Test
    fun `um comando mais curto nao bloqueia um mais longo enquanto se digita`() {
        val b = Bancada(
            comandos = listOf(comando("bom", "Bom!"), comando("bomdia", "Bom dia!"))
        )
        b.digitar("/")
        b.digitar("bom")
        assertEquals("bom", b.ouvinte.comando?.gatilho)
        b.digitar("dia")
        assertEquals("bomdia", b.ouvinte.comando?.gatilho)
    }

    @Test
    fun `sugestoes de palavra sao suprimidas enquanto se digita um comando`() {
        val b = Bancada(comandos = listOf(comando("bomdia", "Bom dia!")))
        b.digitar("/")
        b.digitar("bom")
        assertTrue(b.ouvinte.sugestoes.isEmpty())
    }

    @Test
    fun `expandir um comando substitui o token pelo texto`() {
        val b = Bancada()
        val cmd = comando("bomdia", "Bom dia! Tudo bem?")
        b.digitar("/")
        b.digitar("bomdia")
        val expandiu = b.motor.expandirComando(cmd)
        assertTrue(expandiu)
        assertEquals("Bom dia! Tudo bem?", b.sessao.texto())
    }

    @Test
    fun `a expansao e recusada quando o cursor mudou de lugar`() {
        val b = Bancada()
        val cmd = comando("bomdia", "Bom dia!")
        b.digitar("/")
        b.digitar("bomdia")
        val digitado = b.sessao.texto()
        b.sessao.moverCursorPara(0)
        b.motor.selecaoAlterada(0, -1, -1)
        val expandiu = b.motor.expandirComando(cmd)
        assertFalse(expandiu)
        assertEquals(digitado, b.sessao.texto())
    }

    @Test
    fun `a expansao e recusada em um campo seguro`() {
        val b = Bancada(perfil = PerfilDoCampo(seguro = true))
        val cmd = comando("bomdia", "Bom dia!")
        b.digitar("/")
        b.digitar("bomdia")
        assertFalse(b.motor.expandirComando(cmd))
    }

    @Test
    fun `a expansao com variaveis renderiza os valores`() {
        val b = Bancada()
        val cmd = comando("bomdia", "Bom dia, {{nome}}!")
        b.digitar("/")
        b.digitar("bomdia")
        assertTrue(b.motor.expandirComando(cmd, mapOf("nome" to "Henrique")))
        assertEquals("Bom dia, Henrique!", b.sessao.texto())
    }

    @Test
    fun `a expansao deixa o cursor utilizavel para continuar digitando`() {
        val b = Bancada()
        val cmd = comando("email", "contato@exemplo.com")
        b.digitar("/")
        b.digitar("email")
        assertTrue(b.motor.expandirComando(cmd))
        b.motor.espacoPressionado()
        b.digitar("obrigado")
        assertEquals("contato@exemplo.com obrigado", b.sessao.texto())
    }

    // ------------------------------------------------------------------ sugestões

    @Test
    fun `sugestoes sao produzidas para a palavra atual`() {
        val b = Bancada()
        b.digitar("ca")
        assertTrue(b.ouvinte.sugestoes.isNotEmpty())
    }

    @Test
    fun `a previsao da proxima palavra aparece quando nenhuma palavra esta sendo digitada`() {
        val b = Bancada("bom dia ")
        b.motor.atualizar()
        assertEquals("próxima", b.ouvinte.sugestoes.firstOrNull()?.texto)
        assertEquals(TipoDeSugestao.PROXIMA_PALAVRA, b.ouvinte.sugestoes.firstOrNull()?.tipo)
    }

    @Test
    fun `aceitar uma sugestao substitui a palavra digitada`() {
        val b = Bancada()
        b.digitar("ca")
        val sugestao = b.ouvinte.sugestoes.first()
        assertTrue(b.motor.aplicarSugestao(sugestao))
        assertEquals(sugestao.texto, b.sessao.texto())
    }

    // ------------------------------------------------------------------ palavra já escrita

    /**
     * O corretor também é do texto que já está no campo: parar o cursor no fim de uma palavra
     * escrita antes — com o gesto do cursor ou tocando com o dedo — oferece correções para ela.
     */
    @Test
    fun `o corretor sugere correcao para a palavra que o cursor ja fechou`() {
        val b = Bancada("qasa ")
        b.sessao.moverCursorPara(4)
        b.motor.selecaoAlterada(inicioDaNovaSelecao = 4, inicioDaComposicao = -1, fimDaComposicao = -1)
        val chip = b.ouvinte.sugestoes.firstOrNull()
        assertEquals("a faixa tem de ser da palavra sob o cursor", TipoDeSugestao.PALAVRA_ANTERIOR, chip?.tipo)
    }

    @Test
    fun `tocar na correcao troca so a palavra fechada pelo cursor`() {
        val b = Bancada("qasa e mais")
        b.sessao.moverCursorPara(4)
        b.motor.selecaoAlterada(4, -1, -1)
        val chip = b.ouvinte.sugestoes.first { it.tipo == TipoDeSugestao.PALAVRA_ANTERIOR }
        assertTrue(b.motor.aplicarSugestao(chip))
        assertEquals("asaq e mais", b.sessao.texto())
        assertEquals("o cursor fica no fim do que foi escrito", 4, b.sessao.cursor)
    }

    @Test
    fun `a troca feita pelo corretor pode ser desfeita`() {
        val b = Bancada("qasa")
        b.motor.atualizar()
        val chip = b.ouvinte.sugestoes.first { it.tipo == TipoDeSugestao.PALAVRA_ANTERIOR }
        assertTrue(b.motor.aplicarSugestao(chip))
        assertTrue("uma troca em texto existente precisa ficar desfazível", b.motor.temCorrecaoDesfazivel)
        assertTrue(b.motor.desfazerUltimaCorrecao())
        assertEquals("qasa", b.sessao.texto())
    }

    @Test
    fun `o cursor no meio de uma palavra nao oferece correcao e nada e trocado`() {
        val b = Bancada("casa")
        b.sessao.moverCursorPara(2)
        b.motor.selecaoAlterada(2, -1, -1)
        assertFalse(b.ouvinte.sugestoes.any { it.tipo == TipoDeSugestao.PALAVRA_ANTERIOR })
        assertFalse(
            "trocar o fragmento 'ca' produziria 'casocasa'",
            b.motor.substituirPalavraFechadaPeloCursor("caso")
        )
        assertEquals("casa", b.sessao.texto())
    }

    @Test
    fun `a pastilha nao troca uma palavra diferente daquela que ela corrigiu`() {
        val b = Bancada("qasa bom")
        b.sessao.moverCursorPara(4)
        b.motor.selecaoAlterada(4, -1, -1)
        val chip = b.ouvinte.sugestoes.first { it.tipo == TipoDeSugestao.PALAVRA_ANTERIOR }
        // O cursor anda para o fim de outra palavra antes de a faixa ser redesenhada: a pastilha
        // que ficou na tela não pode trocar a palavra que ela nunca corrigiu.
        b.sessao.moverCursorPara(8)
        assertFalse(b.motor.aplicarSugestao(chip))
        assertEquals("qasa bom", b.sessao.texto())
    }

    @Test
    fun `o corretor nunca troca uma palavra protegida`() {
        val b = Bancada("ONU")
        b.motor.atualizar()
        assertFalse(b.motor.substituirPalavraFechadaPeloCursor("onu"))
        assertEquals("ONU", b.sessao.texto())
    }

    @Test
    fun `enquanto digita a faixa continua sendo da palavra atual`() {
        val b = Bancada()
        b.digitar("ca")
        assertTrue(b.ouvinte.sugestoes.none { it.tipo == TipoDeSugestao.PALAVRA_ANTERIOR })
        assertTrue(b.ouvinte.sugestoes.all { it.tipo == TipoDeSugestao.PALAVRA_ATUAL })
    }

    // ------------------------------------------------------------------ cursor

    @Test
    fun `o cursor pode ser movido com o gesto da barra de espaco`() {
        val b = Bancada("abcd")
        assertTrue(b.motor.moverCursor(-2))
        assertEquals(2, b.sessao.cursor)
    }

    @Test
    fun `o movimento do cursor para no inicio do campo`() {
        val b = Bancada("", )
        assertFalse(b.motor.moverCursor(-1))
    }

    // ------------------------------------------------------------------ regressões da revisão
    // Cada teste aqui fixa um defeito encontrado na revisão de qualidade: eles nunca podem voltar.

    @Test
    fun `espaco depois de uma pontuacao que ja espacou nao acrescenta um segundo espaco`() {
        val b = Bancada()
        b.digitar("oi")
        b.motor.pontuacaoDigitada('.')
        assertEquals("oi. ", b.sessao.texto())
        b.motor.espacoPressionado()
        assertEquals("oi. ", b.sessao.texto())
        b.motor.espacoPressionado()
        assertEquals("oi. ", b.sessao.texto())
    }

    @Test
    fun `a pontuacao inteligente nunca separa um email digitado em um campo de email`() {
        val b = Bancada(perfil = PerfilDoCampo(ehEmail = true))
        b.digitar("ana")
        b.motor.pontuacaoDigitada('.')
        b.digitar("silva")
        assertEquals("ana.silva", b.sessao.texto())
    }

    @Test
    fun `um numero decimal mantem o seu ponto`() {
        val b = Bancada()
        b.motor.digitarCaractere('3')
        b.motor.pontuacaoDigitada('.')
        b.motor.digitarCaractere('1')
        b.motor.digitarCaractere('4')
        assertEquals("3.14", b.sessao.texto())
    }

    @Test
    fun `a ativacao automatica expande um comando quando o espaco e pressionado`() {
        val b = Bancada(
            configuracoes = Configuracoes(
                capitalizacaoAutomatica = false,
                ativacaoDeComando = com.expansor.keyboard.core.model.AtivacaoDeComando.AUTOMATICA
            ),
            comandos = listOf(comando("bomdia", "Bom dia!"))
        )
        b.motor.digitarSimbolo("/")
        b.digitar("bomdia")
        b.motor.espacoPressionado()
        assertEquals("Bom dia! ", b.sessao.texto())
    }

    @Test
    fun `a pastilha de comando favorito substitui o token sendo digitado`() {
        val b = Bancada(comandos = listOf(comando("bomdia", "Bom dia!")))
        b.motor.digitarSimbolo("/")
        b.digitar("bo")
        val pastilha = Sugestao("/bomdia", TipoDeSugestao.COMANDO_FAVORITO)
        assertTrue(b.motor.aplicarSugestao(pastilha))
        assertEquals("Bom dia!", b.sessao.texto())
    }

    @Test
    fun `desfazer uma correcao feita na pontuacao restaura a palavra digitada`() {
        val b = Bancada()
        b.digitar("nao")
        b.motor.pontuacaoDigitada(',')
        assertEquals("não, ", b.sessao.texto())
        assertTrue(b.motor.desfazerUltimaCorrecao())
        assertEquals("nao, ", b.sessao.texto())
    }

    @Test
    fun `mover o cursor encerra a regiao de composicao`() {
        val b = Bancada("abcd")
        b.digitar("xy")
        assertTrue(b.motor.moverCursor(-1))
        assertEquals(-1, b.sessao.fimDaComposicao)
    }

    @Test
    fun `um token acentuado nunca e tratado como comando`() {
        val b = Bancada(comandos = listOf(comando("nao", "Não")))
        b.motor.digitarSimbolo("/")
        b.digitar("não")
        assertFalse(b.motor.estaDigitandoComando)
    }

    @Test
    fun `um comando digitado em caixa mista ainda expande`() {
        // A auditoria encontrou a pastilha e a ativação automática passando apenas o comando, então
        // o texto antes do cursor ("/BomDia") nunca casava com o gatilho em minúsculas e nada
        // acontecia — em silêncio.
        val b = Bancada(comandos = listOf(comando("bomdia", "Bom dia!")))
        b.motor.digitarSimbolo("/")
        for (c in "BomDia") {
            if (c.isUpperCase()) b.motor.shiftTocado()
            b.motor.digitarCaractere(c.lowercaseChar())
        }
        assertEquals("/BomDia", b.sessao.texto())
        assertTrue(b.motor.expandirComandoNoCursor(b.ouvinte.comando!!))
        assertEquals("Bom dia!", b.sessao.texto())
    }

    @Test
    fun `um campo de email nunca autocorrige o endereco sendo digitado`() {
        // `joao` -> `joão` em um campo "Para:" quebra o endereço em silêncio.
        val b = Bancada(perfil = PerfilDoCampo(ehEmail = true))
        b.digitar("nao")
        b.motor.pontuacaoDigitada('.')
        assertEquals("nao.", b.sessao.texto())
    }
}
