package com.expansor.keyboard.core.typing

import android.view.KeyEvent
import com.expansor.keyboard.core.expansion.DetectorDeTokenDeComando
import com.expansor.keyboard.core.expansion.IndiceDeComandos
import com.expansor.keyboard.core.expansion.InterpretadorDeVariaveis
import com.expansor.keyboard.core.input.PerfilDoCampo
import com.expansor.keyboard.core.input.SessaoDeEntrada
import com.expansor.keyboard.core.model.AtivacaoDeComando
import com.expansor.keyboard.core.model.Comando
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.suggest.DecisaoDeAutocorrecao
import com.expansor.keyboard.core.suggest.FormaDaPalavra
import com.expansor.keyboard.core.suggest.MotorDeAutocorrecao
import com.expansor.keyboard.core.suggest.PedidoDeSugestao
import com.expansor.keyboard.core.suggest.ProvedorDeSugestoes
import com.expansor.keyboard.core.suggest.Sugestao
import com.expansor.keyboard.core.suggest.TipoDeSugestao
import com.expansor.keyboard.core.text.RegrasDeTexto
import java.util.Locale

/**
 * A máquina de estados da digitação: palavra em composição, shift/caps, autocorreção no momento
 * de confirmar a palavra, detecção de comando, apagamento e movimentação do cursor.
 *
 * Notas de projeto
 * ----------------
 * * A palavra sendo digitada vive na *região de composição* do editor (`definirTextoEmComposicao`),
 *   exatamente como em um teclado nativo. É isso que faz o sublinhado, o desfazer e o
 *   comportamento das setas dentro de outros apps funcionarem, e significa que sempre sabemos
 *   exatamente qual texto temos permissão para substituir.
 * * A autocorreção só é decidida quando uma palavra é *confirmada* (espaço, pontuação, enter).
 *   Decidir a cada tecla ou deixaria a digitação lenta ou piscaria correções enquanto o usuário
 *   digita.
 * * Corrigir uma palavra que já está no campo é outra via, e não passa pela autocorreção: quando o
 *   cursor fecha uma palavra confirmada (`casa|`), a faixa oferece correções para ela
 *   ([TipoDeSugestao.PALAVRA_ANTERIOR]) e o toque troca o texto
 *   ([substituirPalavraFechadaPeloCursor]). A troca só acontece por toque, nunca sozinha.
 * * O texto ao redor do cursor é guardado em cache uma vez por edição ([contextoAntes]) em vez de
 *   ser relido por cada regra: cada leitura de `InputConnection` é um IPC, então assim mantemos
 *   uma tecla em um único ida-e-volta.
 * * Toda operação destrutiva relê o campo imediatamente antes de agir, para que uma mudança de
 *   cursor ou uma conexão morta nunca destruam texto.
 * * Com texto selecionado, a seleção é o alvo: o `⌫` apaga exatamente ela ([apagarSelecaoSeHouver])
 *   e uma letra digitada substitui-a. Nenhuma das operações "em volta do cursor" serve para isso —
 *   elas excluem a seleção por contrato da plataforma (BUG-060).
 * * Nada digitado aqui é jamais persistido, exceto as palavras que o usuário adiciona
 *   explicitamente ao dicionário pessoal.
 */
class MotorDeDigitacao(
    private val sessao: SessaoDeEntrada,
    private val configuracoes: () -> Configuracoes,
    private val idioma: () -> Idioma,
    private val indiceDeComandos: () -> IndiceDeComandos,
    private val autocorrecao: MotorDeAutocorrecao?,
    private val sugestoes: ProvedorDeSugestoes?,
    private val ouvinte: Ouvinte,
    /** Relógio do ciclo do shift; injetado para o teste do toque duplo não depender de espera real. */
    private val relogio: () -> Long = System::currentTimeMillis
) {

    interface Ouvinte {
        fun sugestoesAtualizadas(itens: List<Sugestao>)
        fun pastilhaDeComandoAtualizada(comando: Comando?, trechoDigitado: String)
        /**
         * @param maiusculaAtiva a próxima letra sai maiúscula (shift manual **ou** capitalização
         *   automática de início de frase) — é o que decide a caixa dos rótulos das teclas.
         * @param travamentoAtivo o caps lock está ligado.
         * @param momentaneaAtiva o shift foi tocado pelo usuário e vale para um caractere só. É
         *   separado de [maiusculaAtiva] porque a capitalização automática já pinta os rótulos em
         *   maiúscula, e sem esta distinção o usuário não tem como ver que o toque valeu.
         */
        fun estadoDeMaiusculasAlterado(
            maiusculaAtiva: Boolean,
            travamentoAtivo: Boolean,
            momentaneaAtiva: Boolean
        )
        fun correcaoAplicada(original: String, corrigida: String)
        /** A ação de editor a exibir na tecla enter (0 = quebra de linha simples). */
        fun acaoDoEditorAlterada(identificadorDeAcao: Int)
        /**
         * O usuário recusou uma correção e manteve uma palavra que o dicionário não conhecia. Só
         * dispara quando o campo, as configurações e a própria palavra permitem aprendizado
         * pessoal.
         */
        fun palavraDesconhecidaMantida(palavra: String) {}

        /**
         * Duas palavras que o usuário escreveu em sequência (`oi` e depois `bom`).
         *
         * É o único sinal que alimenta a previsão de frases pessoais. Quem decide se pode aprender
         * — campo sensível, modo incógnito, configuração desligada — é quem escuta, não o motor:
         * aqui não há política, só o fato de uma palavra ter vindo depois da outra.
         *
         * @param anterior a palavra imediatamente antes, ou vazio no início do campo/frase.
         */
        fun palavraConfirmada(anterior: String, palavra: String) {}
    }

    var perfil: PerfilDoCampo = PerfilDoCampo.PADRAO
        private set

    /** A palavra atualmente na região de composição. */
    private val emComposicao = StringBuilder()

    /** Texto antes do cursor, guardado em cache uma vez por edição (ver a documentação da classe). */
    private var contextoAntes: String = ""

    /** Posição de cursor que esperamos depois das nossas próprias edições; divergência = usuário moveu. */
    private var cursorEsperado = -1

    private var shiftPressionado = false
    private var travamentoDeMaiusculas = false

    /**
     * O usuário pediu explicitamente minúscula neste ponto, contra a capitalização automática.
     *
     * Sem isto, o início de um campo e o começo de uma frase não tinham saída: a regra automática
     * pintava as teclas em maiúscula e `shiftTocado()` só sabia *acrescentar* shift manual, então o
     * toque não mudava nada na tela e a primeira letra saía maiúscula de qualquer jeito.
     *
     * Vale só para a posição atual: qualquer edição ou movimento de cursor a apaga
     * ([atualizarContexto]), porque a regra é recalculada do zero para o texto novo.
     */
    private var capitalizacaoAutomaticaSuprimida = false

    /**
     * O último toque no shift deixou o shift **desligado**, e nada aconteceu desde então.
     *
     * É o que faz dois toques rápidos travarem as maiúsculas também quando o primeiro deles estava
     * apagando a capitalização automática, e não armando shift — no início da frase não existe
     * "armar", já está armado. Qualquer edição apaga o sinal ([atualizarContexto]), senão um toque
     * no shift, uma letra digitada e um toque de novo (tudo dentro da janela de 400 ms) travariam
     * as maiúsculas sem o usuário ter pedido.
     */
    private var ultimoToqueDesligouShift = false

    /**
     * Instante do último toque no shift, para o toque duplo que liga o travamento.
     *
     * Zero significa "nenhum toque ainda": o intervalo calculado a partir dele é maior que
     * [JANELA_DO_TOQUE_DUPLO_MS], que é o que se quer.
     */
    private var instanteDoUltimoToqueDeShift = 0L

    /** Última correção automática, guardada para que o apagar possa desfazê-la. */
    private var ultimaCorrecao: RegistroDeCorrecao? = null

    /**
     * A palavra confirmada para a qual a faixa está oferecendo correções
     * ([TipoDeSugestao.PALAVRA_ANTERIOR]); vazia quando não há nenhuma.
     *
     * É a validade da pastilha: o toque só substitui a palavra se ela ainda for esta, nunca uma
     * outra que o cursor tenha alcançado depois.
     */
    private var palavraAnteriorComSugestoes = ""

    /**
     * Verdadeiro quando o espaço imediatamente antes do cursor foi inserido pela pontuação
     * inteligente. Só nesse caso um toque seguinte no espaço é engolido — caso contrário a tecla
     * se recusaria a digitar dois espaços (o usuário pode querer indentação, e o
     * "ponto por espaço duplo" pode estar desligado).
     */
    private var ultimoEspacoFoiAutomatico = false

    val palavraEmComposicao: String get() = emComposicao.toString()

    val travamentoDeMaiusculasAtivo: Boolean get() = travamentoDeMaiusculas

    val shiftAtivo: Boolean
        get() = shiftPressionado || travamentoDeMaiusculas || capitalizacaoAutomaticaAtiva()

    /** Verdadeiro quando um token de comando está sendo digitado no cursor. */
    val estaDigitandoComando: Boolean
        get() = perfil.expansoesPermitidas &&
            DetectorDeTokenDeComando.detectar(contextoAntes, configuracoes().prefixoDeComando) != null

    // ------------------------------------------------------------------ ciclo de vida

    fun iniciarEntrada(perfilDoCampo: PerfilDoCampo) {
        perfil = perfilDoCampo
        // A região de composição pertence ao campo anterior: a plataforma chama `onStartInput` com
        // `restarting = true` depois de uma mudança de configuração e quando um aplicativo chama
        // `restartInput`, e esquecer só o buffer local deixava a região viva com a palavra antiga —
        // a primeira letra da palavra nova a substituía (BUG-066).
        sessao.encerrarComposicao()
        limparComposicao()
        ultimaCorrecao = null
        shiftPressionado = false
        travamentoDeMaiusculas = false
        capitalizacaoAutomaticaSuprimida = false
        ultimoToqueDesligouShift = false
        instanteDoUltimoToqueDeShift = 0L
        ouvinte.acaoDoEditorAlterada(if (perfilDoCampo.semAcaoDeEnter) 0 else perfilDoCampo.identificadorDeAcao)
        atualizarContexto()
        atualizar()
    }

    fun encerrarEntrada() {
        limparComposicao()
        ultimaCorrecao = null
        palavraAnteriorComSugestoes = ""
        contextoAntes = ""
        ouvinte.sugestoesAtualizadas(emptyList())
        ouvinte.pastilhaDeComandoAtualizada(null, "")
    }

    /** Chamado pelo IME quando o editor informa uma nova seleção. */
    fun selecaoAlterada(inicioDaNovaSelecao: Int, inicioDaComposicao: Int, fimDaComposicao: Int) {
        // O editor espelha nossas próprias edições; só um cursor *diferente* significa que o
        // usuário (ou o app) o moveu — mas "diferente" também acontece quando o informe chega
        // atrasado, e aí a palavra em composição continua no campo e continua sendo nossa.
        if (cursorEsperado >= 0 && inicioDaNovaSelecao != cursorEsperado) {
            // `ultimaCorrecao` não é descartada aqui de propósito: um eco do editor que divirja da
            // previsão (BUG-008) apagaria em silêncio o desfazer que o usuário ainda vê na faixa.
            // Quem valida o desfazer é a releitura do campo em `desfazerUltimaCorrecao`, que só age
            // se a palavra corrigida ainda estiver imediatamente antes do cursor.
            if (composicaoAindaEstaNoCampo()) {
                cursorEsperado = inicioDaNovaSelecao
            } else {
                // Encerrar a composição faz parte do abandono, não é zelo: sem isso a região que o
                // editor ainda considera nossa ficava órfã, e a tecla seguinte escrevia o buffer
                // por cima dela (BUG-008).
                sessao.encerrarComposicao()
                limparComposicao()
            }
        } else if (cursorEsperado < 0) {
            // Não tínhamos previsão para comparar — a primeira edição em um campo, ou logo depois
            // de um evento de tecla. O que o editor informa é a verdade: adotamos e mantemos a
            // palavra que estamos compondo, senão a próxima tecla *substituiria* a primeira letra
            // em vez de acrescentar a ela (um bug real encontrado no aparelho).
            cursorEsperado = inicioDaNovaSelecao
        }
        atualizarContexto()
        atualizar()
    }

    /**
     * O campo é a autoridade sobre o texto, então é ele que decide se um informe de seleção
     * divergente é um eco atrasado (a palavra que compomos continua inteira antes do cursor) ou um
     * movimento de cursor de verdade (o texto antes do cursor é outro).
     */
    private fun composicaoAindaEstaNoCampo(): Boolean {
        if (emComposicao.isEmpty()) return false
        val antes = textoAntes(emComposicao.length)
        return antes.length == emComposicao.length && antes.endsWith(emComposicao)
    }

    /**
     * Garante que a região de composição é mesmo nossa antes de escrever [emComposicao] nela.
     *
     * Um editor que confirma a palavra por conta própria (WebView, alguns campos Compose) deixa de
     * reconhecer a região; escrever então **insere** o buffer inteiro no cursor em vez de
     * substituí-lo, e `casa` + `s` virava `casacasa`. Nesse caso a palavra é reancorada: sai do
     * campo e volta como região de composição. Fora dele, isto não custa nenhum IPC — a resposta
     * vem da previsão local.
     */
    private fun garantirComposicao() {
        if (emComposicao.isEmpty()) return
        if (sessao.regiaoDeComposicaoAtiva(emComposicao.length)) return
        val palavra = emComposicao.toString()
        val antes = textoAntes(palavra.length)
        if (antes.length != palavra.length || !antes.endsWith(palavra)) return
        if (!apagarPontosDeCodigoAntes(palavra.length)) return
        sessao.definirTextoEmComposicao(palavra, 1)
        sincronizarCursor()
    }

    private fun limparComposicao() {
        emComposicao.setLength(0)
        cursorEsperado = -1
    }

    // ------------------------------------------------------------------ letras

    fun digitarCaractere(bruto: Char) {
        if (!sessao.estaViva) return
        ultimoEspacoFoiAutomatico = false
        // Com texto selecionado, a letra digitada *substitui* a seleção. A palavra em composição que
        // guardávamos não sobrevive a isso: continuar a partir dela reintroduziria letras que o
        // usuário acabou de apagar.
        if (sessao.temSelecao && emComposicao.isNotEmpty()) {
            emComposicao.setLength(0)
        }
        garantirComposicao()
        val maiuscula = shiftAtivo
        val caractere = if (bruto.isLetter() && maiuscula) bruto.uppercaseChar() else bruto
        emComposicao.append(caractere)
        sessao.definirTextoEmComposicao(emComposicao, 1)
        sincronizarCursor()
        shiftPressionado = false
        ultimaCorrecao = null
        aposEdicao()
    }

    /** Insere um texto que não pode pertencer a uma palavra (símbolo, emoji, caractere de formatação). */
    fun digitarSimbolo(texto: CharSequence) {
        if (!sessao.estaViva) return
        ultimaCorrecao = null
        ultimoEspacoFoiAutomatico = false
        // Um símbolo é um tiro só: o shift nunca continua armado depois dele (símbolo não tem caixa).
        shiftPressionado = false
        if (emComposicao.isNotEmpty()) {
            // Um símbolo encerra a palavra, mas não pode ser autocorrigido.
            garantirComposicao()
            sessao.confirmarTexto(emComposicao.toString(), 1)
            emComposicao.setLength(0)
        }
        sessao.confirmarTexto(texto, 1)
        sincronizarCursor()
        aposEdicao()
    }

    // ------------------------------------------------------------------ espaço / enter

    fun espacoPressionado() {
        if (!sessao.estaViva) return
        val c = configuracoes()

        // Expansão automática de comando: o usuário terminou de digitar um comando completo. Ela
        // roda antes de a palavra ser confirmada — o gatilho pode ainda estar na região de
        // composição.
        if (expandirComandoAutomaticamente()) {
            sessao.confirmarTexto(" ", 1)
            sincronizarCursor()
            aposEdicao()
            return
        }

        if (emComposicao.isNotEmpty()) {
            confirmarPalavraEmComposicao(manterEspacoFinal = true)
            aposEdicao()
            return
        }

        // A pontuação inteligente apaga o espaço que ela mesma inseriu antes do cursor. Com uma
        // seleção esse espaço está *atrás* dela, fora do que o usuário escolheu apagar.
        if (!sessao.temSelecao && c.pontoComEspacoDuplo && !perfil.ehUri && !perfil.ehEmail &&
            deveTransformarEspacoDuploEmPonto()
        ) {
            sessao.apagarTextoAoRedor(1, 0)
            sessao.confirmarTexto(". ", 1)
            sincronizarCursor()
            ultimaCorrecao = null
            aposEdicao()
            return
        }

        // O cursor já segue o espaço que a nossa própria pontuação inseriu: empilhar outro
        // produzia "oi.  ". Um espaço digitado pelo usuário nunca é engolido — e com uma seleção o
        // espaço substitui a seleção, então ele nunca pode ser descartado.
        if (!sessao.temSelecao && ultimoEspacoFoiAutomatico && contextoAntes.endsWith(" ")) return

        sessao.confirmarTexto(" ", 1)
        ultimoEspacoFoiAutomatico = false
        sincronizarCursor()
        aposEdicao()
    }

    /**
     * Expande o comando imediatamente antes do cursor quando o usuário escolheu ativação
     * automática. Retorna verdadeiro quando algo foi expandido (o chamador então acrescenta o
     * terminador).
     */
    private fun expandirComandoAutomaticamente(): Boolean {
        val c = configuracoes()
        if (c.ativacaoDeComando != AtivacaoDeComando.AUTOMATICA) return false
        if (!perfil.expansoesPermitidas) return false
        val comando = comandoAntesDoCursor() ?: return false
        // `Comando.confirmarAntesDeExpandir` governa o caminho da *pastilha*, onde o toque é a
        // confirmação. Escolher "Automática" nas Configurações é a resposta global do usuário à
        // mesma pergunta, e ela precisa vencer aqui: recusar a expansão deixaria o token
        // confirmado com o terminador, depois do que ele já não poderia ser expandido de forma
        // alguma.
        return expandirComandoNoCursor(comando)
    }

    /**
     * Expande [comando] sobre o token que está de fato no cursor, na caixa em que o usuário o
     * digitou (`/BomDia`): a lista de comandos é comparada sem diferenciar maiúsculas, então a
     * substituição também precisa ser. Chamadores que passavam apenas o comando falhavam em
     * silêncio com caixa mista.
     */
    fun expandirComandoNoCursor(comando: Comando, valores: Map<String, String> = emptyMap()): Boolean {
        val prefixo = configuracoes().prefixoDeComando
        val digitado = DetectorDeTokenDeComando.detectar(contextoAntes, prefixo)?.gatilho
        return expandirComando(comando, valores, gatilhoDigitado = digitado ?: comando.gatilho)
    }

    private fun deveTransformarEspacoDuploEmPonto(): Boolean {
        // contextoAntes termina com exatamente um espaço que segue um caractere de palavra.
        val antes = contextoAntes
        if (antes.length < 2) return false
        return antes[antes.length - 1] == ' ' && RegrasDeTexto.ehCaractereDePalavra(antes[antes.length - 2])
    }

    fun enterPressionado() {
        if (!sessao.estaViva) return
        ultimoEspacoFoiAutomatico = false
        expandirComandoAutomaticamente()
        if (emComposicao.isNotEmpty()) confirmarPalavraEmComposicao(manterEspacoFinal = false)
        val acao = if (perfil.semAcaoDeEnter) 0 else perfil.identificadorDeAcao
        if (acao != 0 && !perfil.multilinha) {
            sessao.executarAcaoDoEditor(acao)
        } else {
            sessao.confirmarTexto("\n", 1)
        }
        sincronizarCursor()
        aposEdicao()
    }

    // ------------------------------------------------------------------ pontuação

    /**
     * Pontuação e sinais de fechamento. Aplica o espaçamento inteligente exatamente uma vez e
     * nunca dentro de URLs/e-mails, onde o usuário está digitando sintaxe e não prosa.
     */
    fun pontuacaoDigitada(p: Char) {
        if (!sessao.estaViva) return
        val c = configuracoes()
        // Um comando completo seguido de pontuação é expandido em vez de confirmado.
        expandirComandoAutomaticamente()
        // Se o cursor está em sintaxe de endereço/número e não em uma frase. Isso precisa ser
        // decidido *antes* de a pontuação ser inserida: em `ana` + `.` o texto antes do cursor
        // ainda não pode parecer um domínio, então o próprio campo de e-mail/URL é o sinal.
        val emSintaxe = perfil.ehEmail || perfil.ehUri || perfil.numerico ||
            RegrasDeTexto.dentroDeUrlOuEmail(contextoAntes) ||
            RegrasDeTexto.pontuacaoContinuaSintaxe(contextoAntes, p)
        if (emComposicao.isNotEmpty()) {
            confirmarPalavraEmComposicao(manterEspacoFinal = false)
        } else if (c.pontuacaoInteligente && !emSintaxe && p != '\'' && !sessao.temSelecao) {
            val antes = contextoAntes
            if (antes.length >= 2 &&
                antes[antes.length - 1] == ' ' &&
                RegrasDeTexto.ehCaractereDePalavra(antes[antes.length - 2])
            ) {
                sessao.apagarTextoAoRedor(1, 0)
            }
        }
        sessao.confirmarTexto(p.toString(), 1)
        sincronizarCursor()
        shiftPressionado = false
        var espacoInserido = false
        if (c.pontuacaoInteligente && !emSintaxe && RegrasDeTexto.precisaDeEspacoDepois(p)) {
            val depois = sessao.textoDepoisDoCursor(1)?.toString()
            if (depois.isNullOrEmpty() || (depois[0] != ' ' && !RegrasDeTexto.ehPontuacaoDeFechamento(depois[0]))) {
                sessao.confirmarTexto(" ", 1)
                espacoInserido = true
            }
        }
        ultimoEspacoFoiAutomatico = espacoInserido
        sincronizarCursor()
        aposEdicao()
    }

    // ------------------------------------------------------------------ apagamento

    fun apagarPressionado() {
        if (!sessao.estaViva) return
        ultimoEspacoFoiAutomatico = false
        // Corrigiu, corrigiu: o `⌫` apaga texto, não revoga a correção que o usuário já viu no campo.
        // O desfazer continua existindo como ação explícita — a pastilha "Desfazer" da faixa e a
        // tecla UNDO_CORRECTION —, mas nunca pelo apagar (BUG-063, pedido do dono).
        ultimaCorrecao = null

        // Uma seleção é o alvo da tecla: apagar em volta do cursor deixaria o texto selecionado na
        // tela e comeria o caractere *antes* dele (BUG-060).
        if (apagarSelecaoSeHouver()) {
            aposEdicao()
            return
        }

        if (emComposicao.isNotEmpty()) {
            // A palavra em composição pode já ter sido confirmada pelo editor; reancorá-la antes de
            // recomeçar a composição é o que impede a letra apagada de voltar.
            garantirComposicao()
            emComposicao.removeLastCodePoint()
            if (emComposicao.isEmpty()) sessao.encerrarComposicao() else sessao.definirTextoEmComposicao(emComposicao, 1)
            sincronizarCursor()
            aposEdicao()
            return
        }
        // Um toque no `⌫` tem de apagar alguma coisa quando há texto antes do cursor. Se as duas vias
        // da plataforma se recusarem, o evento de tecla é o último recurso — antes o toque terminava
        // em silêncio (o resultado nem era consultado).
        if (!apagarPontosDeCodigoAntes(1)) apagarComTeclaDeApagar()
        aposEdicao()
    }

    /**
     * Apaga a palavra antes do cursor — o `⌫` segurado além da fase de caractere.
     *
     * A palavra em composição *é* a palavra antes do cursor, e apagá-la inteira é o que o gesto
     * promete. A implementação anterior encerrava a composição e apagava **um** caractere, então
     * segurar o apagar no meio de uma palavra longa comia uma letra e depois pulava para a palavra
     * anterior: `segurando` virava `segurand` e o tique seguinte levava a palavra de trás.
     */
    fun apagarPalavra() {
        if (!sessao.estaViva) return
        if (apagarSelecaoSeHouver()) {
            aposEdicao()
            return
        }
        ultimaCorrecao = null
        if (emComposicao.isNotEmpty()) {
            val palavra = emComposicao.toString()
            val quantidade = palavra.codePointCount(0, palavra.length)
            emComposicao.setLength(0)
            // Encerrar antes de apagar: dentro de uma região de composição, editores que ignoram
            // `apagarTextoAoRedor` (WebView) deixariam o texto pela metade.
            sessao.encerrarComposicao()
            // A palavra só pode ser apagada se ela ainda estiver no campo. Quando o editor já a
            // confirmou por conta própria (ou outro app reescreveu a região), apagar `quantidade`
            // pontos comia a palavra *anterior* — texto que o usuário não pediu para perder.
            if (textoAntes(quantidade * 2).endsWith(palavra)) {
                if (!apagarPontosDeCodigoAntes(quantidade)) apagarComTeclaDeApagar(quantidade)
                aposEdicao()
                return
            }
            // Não está mais lá: cai no caminho normal, que recalcula a palavra a partir do editor.
        }
        val antes = textoAntes(64)
        var i = antes.length
        while (i > 0 && !RegrasDeTexto.ehCaractereDePalavra(antes[i - 1])) i--
        while (i > 0 && (RegrasDeTexto.ehCaractereDePalavra(antes[i - 1]) || antes[i - 1] == '\'')) i--
        val quantidade = antes.length - i
        if (!apagarPontosDeCodigoAntes(if (quantidade > 0) quantidade else 1)) {
            apagarComTeclaDeApagar(if (quantidade > 0) quantidade else 1)
        }
        aposEdicao()
    }

    /**
     * Apaga o texto selecionado e devolve verdadeiro quando havia uma seleção.
     *
     * A seleção é a única região do campo de que o teclado tem certeza absoluta — o usuário a
     * escolheu. Toda operação de apagamento da interface, por outro lado, age em torno do cursor e
     * **exclui** a seleção: sem este desvio, `⌫` com "dia" selecionado em `bom dia` apagava o
     * espaço, deixava "dia" na tela e ainda deixava o cursor num ponto que não correspondia mais ao
     * texto (BUG-060).
     */
    private fun apagarSelecaoSeHouver(): Boolean {
        if (!sessao.temSelecao) return false
        // O que guardávamos como palavra em composição não vale mais: o editor tem uma seleção, e
        // nossa região não é mais dela. Encerrar primeiro impede que a próxima tecla a reponha.
        if (emComposicao.isNotEmpty()) {
            emComposicao.setLength(0)
            sessao.encerrarComposicao()
        }
        ultimaCorrecao = null
        palavraAnteriorComSugestoes = ""
        // Se a plataforma recusar, nada é apagado de propósito: cair no apagamento de um caractere
        // *antes* da seleção seria exatamente o defeito que este caminho existe para impedir.
        sessao.apagarSelecao()
        limparComposicao()
        sincronizarCursor()
        return true
    }

    // ------------------------------------------------------------------ shift / caps

    /**
     * O ciclo do shift, como no teclado de referência: o primeiro toque arma **uma** letra
     * maiúscula; um segundo toque logo em seguida trava as maiúsculas; um toque com o travamento
     * ligado desliga.
     *
     * O ciclo age sobre o que está **na tela**, e não só sobre o shift manual. Quando é a
     * capitalização automática que está pintando as teclas — campo vazio, depois de um ponto
     * final —, o primeiro toque é o "não quero maiúscula aqui": ele apaga a automática
     * ([capitalizacaoAutomaticaSuprimida]) e o texto começa em minúscula. Antes o toque não tinha
     * como desfazer a automática, e o começo de uma frase era uma maiúscula obrigatória.
     *
     * O segundo toque só trava vindo dentro de [JANELA_DO_TOQUE_DUPLO_MS]. Antes, dois toques com
     * qualquer distância entre eles travavam, e quem tocasse de novo por não ter visto nada mudar
     * caía no travamento e via a frase inteira em maiúscula: o "shift de uma letra" parecia caps
     * lock ligado (BUG-054).
     */
    fun shiftTocado() {
        val agora = relogio()
        val intervalo = agora - instanteDoUltimoToqueDeShift
        val dentroDaJanela = intervalo in 0..JANELA_DO_TOQUE_DUPLO_MS
        val desligadoNoToqueAnterior = dentroDaJanela && ultimoToqueDesligouShift
        instanteDoUltimoToqueDeShift = agora
        val automaticaPintando = capitalizacaoAutomaticaAtiva()

        when {
            travamentoDeMaiusculas -> {
                travamentoDeMaiusculas = false
                shiftPressionado = false
                // Desligar a trava também desliga a automática quando ela é quem pinta, senão no
                // início da frase as teclas voltariam acesas no mesmo quadro e o toque pareceria
                // não ter feito nada.
                capitalizacaoAutomaticaSuprimida = regraDeCapitalizacaoAutomatica()
            }
            shiftPressionado && dentroDaJanela -> {
                shiftPressionado = false
                travamentoDeMaiusculas = true
                capitalizacaoAutomaticaSuprimida = false
            }
            // Dois toques rápidos com o shift já desligado pelo primeiro também travam: é o gesto
            // do início de frase — o primeiro toque apaga a automática, o segundo, rápido, trava.
            desligadoNoToqueAnterior -> {
                shiftPressionado = false
                travamentoDeMaiusculas = true
                capitalizacaoAutomaticaSuprimida = false
            }
            // Toque fora do prazo com o shift armado: desarma — o "toquei sem querer". Se a
            // automática voltaria a pintar a letra aqui, ela também fica apagada: sem isso o
            // desarme não teria efeito nenhum na tela.
            shiftPressionado -> {
                shiftPressionado = false
                capitalizacaoAutomaticaSuprimida = regraDeCapitalizacaoAutomatica()
            }
            // Só a automática está pintando: este toque é o "esta letra quero minúscula".
            automaticaPintando -> capitalizacaoAutomaticaSuprimida = true
            else -> {
                shiftPressionado = true
                capitalizacaoAutomaticaSuprimida = false
            }
        }
        ultimoToqueDesligouShift = !shiftAtivo
        emitirEstadoDeMaiusculas()
    }

    fun redefinirShift() {
        if (shiftPressionado || travamentoDeMaiusculas || capitalizacaoAutomaticaSuprimida) {
            shiftPressionado = false
            travamentoDeMaiusculas = false
            capitalizacaoAutomaticaSuprimida = false
            ultimoToqueDesligouShift = false
            emitirEstadoDeMaiusculas()
        }
    }

    /**
     * A regra automática, sem considerar o pedido do usuário: é a pergunta "a próxima letra
     * *deveria* sair maiúscula neste ponto do texto?". Quem decide se ela vale agora é
     * [capitalizacaoAutomaticaAtiva].
     */
    private fun regraDeCapitalizacaoAutomatica(): Boolean {
        val c = configuracoes()
        if (!c.capitalizacaoAutomatica) return false
        if (perfil.seguro || perfil.numerico || perfil.ehUri || perfil.ehEmail) return false
        return RegrasDeTexto.deveCapitalizarProxima(contextoAntes)
    }

    private fun capitalizacaoAutomaticaAtiva(): Boolean =
        !capitalizacaoAutomaticaSuprimida && regraDeCapitalizacaoAutomatica()

    private fun emitirEstadoDeMaiusculas() {
        ouvinte.estadoDeMaiusculasAlterado(
            maiusculaAtiva = shiftAtivo,
            travamentoAtivo = travamentoDeMaiusculas,
            momentaneaAtiva = shiftPressionado
        )
    }

    // ------------------------------------------------------------------ cursor

    /**
     * Move o cursor em [deslocamento] caracteres usando eventos de tecla DPAD — a única forma
     * portátil de um IME mover o cursor (não há API pública de `InputConnection` para isso).
     * Nunca passa do início/fim do editor.
     */
    fun moverCursor(deslocamento: Int): Boolean {
        if (!sessao.estaViva || deslocamento == 0) return false
        // A palavra que estávamos compondo já não é nossa para substituir; encerrar a região de
        // composição primeiro evita que editores que ignoram movimentos de cursor dentro de uma
        // composição (WebView) deixem a próxima letra substituir a palavra inteira.
        if (emComposicao.isNotEmpty()) sessao.encerrarComposicao()
        limparComposicao()
        // A correção a desfazer pertence ao ponto onde ela foi aplicada; longe dele, um `⌫` que a
        // "desfizesse" reescreveria texto que o usuário não está vendo.
        ultimaCorrecao = null
        val disponivel = if (deslocamento < 0) {
            sessao.textoAntesDoCursor(kotlin.math.abs(deslocamento))?.length ?: 0
        } else {
            sessao.textoDepoisDoCursor(kotlin.math.abs(deslocamento))?.length ?: 0
        }
        if (disponivel == 0) return false
        val tecla = if (deslocamento < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(kotlin.math.abs(deslocamento).coerceAtMost(disponivel)) { sessao.enviarEventoDeTecla(tecla) }
        sincronizarCursor()
        aposEdicao()
        return true
    }

    // ------------------------------------------------------------------ sugestões

    /** Recalcula a faixa de sugestões e o estado de maiúsculas. Roda uma vez por edição. */
    fun atualizar() {
        if (!sessao.estaViva) return
        val c = configuracoes()
        emitirEstadoDeMaiusculas()
        palavraAnteriorComSugestoes = ""

        val exato = comandoAntesDoCursor()
        ouvinte.pastilhaDeComandoAtualizada(exato, exato?.let { it.gatilho } ?: "")

        if (estaDigitandoComando) {
            // Enquanto um comando está sendo digitado, a faixa pertence ao comando, não às palavras.
            ouvinte.sugestoesAtualizadas(emptyList())
            return
        }
        if (!perfil.sugestoesPermitidas || !c.sugestoesAtivas) {
            ouvinte.sugestoesAtualizadas(emptyList())
            return
        }
        val provedor = sugestoes
        if (provedor == null) {
            ouvinte.sugestoesAtualizadas(emptyList())
            return
        }
        val palavraAnterior = palavraFechadaPeloCursor()
        val pedido = PedidoDeSugestao(
            antes = contextoAntes,
            palavraAtual = emComposicao.toString(),
            palavraAnterior = palavraAnterior,
            idioma = idioma(),
            configuracoes = c,
            campoSeguro = perfil.seguro,
            limite = 3
        )
        val itens = try {
            provedor.sugerir(pedido)
        } catch (_: Throwable) {
            emptyList()
        }
        // Uma pastilha de correção só pode tocar no texto da palavra para a qual ela foi
        // calculada. Guardar isso aqui é o que impede uma pastilha que ficou um quadro na tela de
        // trocar a palavra errada depois que o cursor andou sozinho.
        if (itens.any { it.tipo == TipoDeSugestao.PALAVRA_ANTERIOR }) {
            palavraAnteriorComSugestoes = palavraAnterior
        }
        ouvinte.sugestoesAtualizadas(itens)
    }

    /**
     * A palavra que o cursor está fechando agora (`casa|`) e que o editor já considera confirmada,
     * ou vazio quando não há uma: nada antes do cursor, uma palavra em composição, o cursor depois
     * de um separador, ou o cursor no meio de uma palavra.
     *
     * O caractere depois do cursor é lido de propósito. Com o cursor em `ca|sa` a palavra antes
     * dele é um fragmento, e oferecer correção para `ca` faria o toque virar `cacasa` — o teste
     * `corrigir a palavra anterior nunca toca no meio de uma palavra` guarda isso. É a única
     * leitura extra daqui, e ela só acontece com o cursor parado no fim de uma palavra já
     * confirmada, nunca durante a digitação (que tem tudo em composição).
     */
    private fun palavraFechadaPeloCursor(antes: String = contextoAntes): String {
        if (emComposicao.isNotEmpty()) return ""
        if (antes.isEmpty()) return ""
        if (!RegrasDeTexto.ehCaractereInternoDePalavra(antes[antes.length - 1])) return ""
        val depois = sessao.textoDepoisDoCursor(1)
        if (!depois.isNullOrEmpty() && RegrasDeTexto.ehCaractereInternoDePalavra(depois[0])) return ""
        return FormaDaPalavra.ultimaPalavraAntesDe(antes).orEmpty()
    }

    // ------------------------------------------------------------------ comandos
    private fun comandoAntesDoCursor(): Comando? {
        if (!perfil.expansoesPermitidas) return null
        val trecho = DetectorDeTokenDeComando.detectar(contextoAntes, configuracoes().prefixoDeComando) ?: return null
        return indiceDeComandos().exato(trecho.gatilho)
    }

    /** Correspondências por prefixo para o painel de comandos enquanto o usuário digita. */
    fun sugestoesDeComandoParaOTrechoAtual(limite: Int = 6): List<Comando> {
        val trecho = DetectorDeTokenDeComando.detectar(contextoAntes, configuracoes().prefixoDeComando) ?: return emptyList()
        return indiceDeComandos().correspondenciasDePrefixo(trecho.gatilho, limite)
    }

    /**
     * Substitui o comando digitado pelo texto renderizado dele.
     *
     * Esta é a única operação que apaga texto que o usuário não apagou explicitamente, então ela
     * valida tudo outra vez imediatamente antes de tocar no editor:
     *  1. a conexão está viva;
     *  2. o campo não é seguro/numérico/URI;
     *  3. o `/comando` exato (opcionalmente seguido de um único espaço) ainda está imediatamente
     *     antes do cursor.
     * Se qualquer verificação falhar, retorna falso e o texto fica intocado.
     */
    fun expandirComando(
        comando: Comando,
        valores: Map<String, String> = emptyMap(),
        gatilhoDigitado: String = comando.gatilho
    ): Boolean {
        val c = configuracoes()
        if (!sessao.estaViva || !perfil.expansoesPermitidas) return false
        // O gatilho normalmente ainda está na região de composição: encerre-a antes de editar, ou
        // editores que ignoram apagarTextoAoRedor dentro de uma composição (WebView) duplicam a
        // expansão.
        if (emComposicao.isNotEmpty()) {
            sessao.encerrarComposicao()
            emComposicao.setLength(0)
        }
        val textoDoTrecho = c.prefixoDeComando + gatilhoDigitado
        val caracteresAApagar = textoDoTrecho.length + 1 // +1 de sondagem para o espaço final opcional
        val antes = textoAntes(caracteresAApagar + 1)
        val comEspaco = antes.endsWith("$textoDoTrecho ")
        if (!comEspaco && !antes.endsWith(textoDoTrecho)) return false

        val renderizado = InterpretadorDeVariaveis.renderizar(comando.corpo, valores, idioma().etiqueta)
        if (renderizado.isEmpty()) return false

        val comprimentoAApagar = textoDoTrecho.length + if (comEspaco) 1 else 0
        val final = antes.takeLast(comprimentoAApagar)
        val pontosDeCodigo = final.codePointCount(0, final.length)

        sessao.iniciarEdicaoEmLote()
        val apagado = apagarPontosDeCodigoAntes(pontosDeCodigo)
        if (!apagado) {
            sessao.encerrarEdicaoEmLote()
            return false
        }
        sessao.confirmarTexto(renderizado, 1)
        if (comEspaco) sessao.confirmarTexto(" ", 1)
        sessao.encerrarEdicaoEmLote()
        emComposicao.setLength(0)
        sincronizarCursor()
        aposEdicao()
        return true
    }

    /** Conveniência para o painel de comandos: expande e retorna falso quando a verificação recusou. */
    fun expandirComandoPorIdentificador(comando: Comando, valores: Map<String, String>): Boolean =
        expandirComando(comando, valores)

    /** Substitui um comando que *não* está no cursor (acesso rápido aos favoritos). */
    fun inserirExpansao(comando: Comando, valores: Map<String, String> = emptyMap()): Boolean {
        if (!sessao.estaViva || !perfil.expansoesPermitidas) return false
        val renderizado = InterpretadorDeVariaveis.renderizar(comando.corpo, valores, idioma().etiqueta)
        if (renderizado.isEmpty()) return false
        if (emComposicao.isNotEmpty()) {
            garantirComposicao()
            sessao.confirmarTexto(emComposicao.toString(), 1)
            emComposicao.setLength(0)
        }
        sessao.confirmarTexto(renderizado, 1)
        sincronizarCursor()
        aposEdicao()
        return true
    }

    // ------------------------------------------------------------------ toque na sugestão

    fun aplicarSugestao(sugestao: Sugestao): Boolean {
        if (!sessao.estaViva) return false
        when (sugestao.tipo) {
            TipoDeSugestao.PALAVRA_ATUAL, TipoDeSugestao.PALAVRA_DIGITADA -> {
                if (emComposicao.isEmpty()) return false
                garantirComposicao()
                val mantida = sugestao.texto
                val aprendivel = sugestao.tipo == TipoDeSugestao.PALAVRA_DIGITADA &&
                    perfil.aprendizadoPermitido &&
                    configuracoes().aprendizadoDePalavras &&
                    ehPalavraAprendivel(mantida)
                sessao.confirmarTexto(mantida, 1)
                emComposicao.setLength(0)
                ultimaCorrecao = null
                sincronizarCursor()
                aposEdicao()
                if (aprendivel) ouvinte.palavraDesconhecidaMantida(mantida)
                return true
            }

            TipoDeSugestao.PALAVRA_ANTERIOR -> return substituirPalavraFechadaPeloCursor(sugestao.texto)

            TipoDeSugestao.PROXIMA_PALAVRA -> {
                if (emComposicao.isNotEmpty()) {
                    sessao.confirmarTexto(emComposicao.toString(), 1)
                    emComposicao.setLength(0)
                    sessao.confirmarTexto(" ", 1)
                } else if (!contextoAntes.endsWith(" ")) {
                    sessao.confirmarTexto(" ", 1)
                }
                // Aceitar uma previsão é o sinal mais forte que existe: a frase aconteceu de fato
                // na cabeça do usuário, e o par entra no modelo pessoal como qualquer outro.
                val anterior = FormaDaPalavra.ultimaPalavraAntesDe(contextoAntes).orEmpty()
                sessao.confirmarTexto(sugestao.texto, 1)
                sincronizarCursor()
                aposEdicao()
                ouvinte.palavraConfirmada(anterior, sugestao.texto)
                return true
            }

            TipoDeSugestao.COMANDO, TipoDeSugestao.COMANDO_FAVORITO -> {
                val gatilho = sugestao.texto.removePrefix(configuracoes().prefixoDeComando).lowercase(Locale.ROOT)
                val comando = indiceDeComandos().exato(gatilho) ?: return false
                // Enquanto um token de comando está sendo digitado, qualquer uma das pastilhas
                // precisa *substituí*-lo: acrescentar a expansão depois do token produzia
                // "/boBom dia!".
                val trecho = DetectorDeTokenDeComando.detectar(contextoAntes, configuracoes().prefixoDeComando)
                return if (sugestao.tipo == TipoDeSugestao.COMANDO || trecho != null) {
                    expandirComando(comando, gatilhoDigitado = trecho?.gatilho ?: comando.gatilho)
                } else {
                    inserirExpansao(comando)
                }
            }
        }
    }

    /**
     * Troca a palavra que o cursor está fechando — texto que o editor já considera confirmado —
     * por [correcao], e registra a troca para que o apagar (e a ação "Desfazer") a revertam.
     *
     * A releitura do campo aqui não é zelo: entre o desenho da pastilha e o toque, o cursor pode
     * ter andado ou o app pode ter reescrito o texto. A única palavra que temos o direito de
     * apagar é a que está no cursor **agora**, então a palavra é recalculada do editor e todas as
     * guardas são refeitas — palavra protegida, campo sem sugestões, cursor no meio de uma palavra
     * ou nada a mudar devolvem falso e não tocam em nada.
     */
    fun substituirPalavraFechadaPeloCursor(correcao: String): Boolean {
        if (!sessao.estaViva || !perfil.sugestoesPermitidas) return false
        if (correcao.isEmpty()) return false
        val palavra = palavraFechadaPeloCursor(antes = textoAntes(LIMITE_DE_CONTEXTO))
        if (palavra.isEmpty() || palavra == correcao) return false
        if (palavra != palavraAnteriorComSugestoes) return false
        if (RegrasDeTexto.ehPalavraProtegida(palavra)) return false
        sessao.iniciarEdicaoEmLote()
        val apagado = apagarPontosDeCodigoAntes(palavra.codePointCount(0, palavra.length))
        if (!apagado) {
            sessao.encerrarEdicaoEmLote()
            return false
        }
        sessao.confirmarTexto(correcao, 1)
        sessao.encerrarEdicaoEmLote()
        emComposicao.setLength(0)
        ultimaCorrecao = RegistroDeCorrecao(palavra, correcao)
        sincronizarCursor()
        aposEdicao()
        ouvinte.correcaoAplicada(palavra, correcao)
        return true
    }

    /**
     * Restaura a palavra que uma correção automática substituiu (a ação "desfazer").
     *
     * A correção pode ter sido seguida de pontuação e de um espaço (a correção acontece em `.` e
     * `,` também), então o texto depois da palavra corrigida é validado como "apenas separadores
     * finais" e então reposto literalmente: `não, ` volta a ser `nao, `.
     */
    fun desfazerUltimaCorrecao(): Boolean {
        val registro = ultimaCorrecao ?: return false
        ultimaCorrecao = null
        if (!sessao.estaViva) return false
        val antes = textoAntes(registro.corrigida.length + RETROSPECTO_DESFAZER)
        val posicao = antes.lastIndexOf(registro.corrigida)
        if (posicao < 0) return false
        val sufixo = antes.substring(posicao + registro.corrigida.length)
        if (sufixo.any { it !in CARACTERES_FINAIS_DESFAZER }) return false
        val aSubstituir = registro.corrigida + sufixo
        sessao.iniciarEdicaoEmLote()
        apagarPontosDeCodigoAntes(aSubstituir.codePointCount(0, aSubstituir.length))
        sessao.confirmarTexto(registro.original + sufixo, 1)
        sessao.encerrarEdicaoEmLote()
        emComposicao.setLength(0)
        sincronizarCursor()
        aposEdicao()
        return true
    }

    val temCorrecaoDesfazivel: Boolean
        get() = ultimaCorrecao != null

    /** Mantém exatamente o que o usuário digitou, recusando a correção pendente. */
    fun manterPalavraDigitada(): Boolean {
        if (emComposicao.isEmpty()) return false
        return aplicarSugestao(Sugestao(emComposicao.toString(), TipoDeSugestao.PALAVRA_DIGITADA))
    }

    /** Uma palavra que vale lembrar: letras, apóstrofos e hifens, longa o bastante para ser palavra. */
    private fun ehPalavraAprendivel(palavra: String): Boolean {
        if (palavra.length < MINIMO_DE_CARACTERES_PARA_APRENDER) return false
        if (RegrasDeTexto.ehPalavraProtegida(palavra)) return false
        return palavra.all { it.isLetter() || it == '\'' || it == '-' }
    }

    // ------------------------------------------------------------------ auxiliares

    private fun confirmarPalavraEmComposicao(manterEspacoFinal: Boolean) {
        garantirComposicao()
        val palavra = emComposicao.toString()
        emComposicao.setLength(0)
        if (palavra.isEmpty()) {
            if (manterEspacoFinal) {
                sessao.confirmarTexto(" ", 1)
                sincronizarCursor()
            }
            return
        }
        val c = configuracoes()
        val correcaoPermitida =
            perfil.sugestoesPermitidas && c.autocorrecaoAtiva && !RegrasDeTexto.ehPalavraProtegida(palavra) && !estaDigitandoComando

        var palavraFinal = palavra
        if (correcaoPermitida && autocorrecao != null) {
            val decisao: DecisaoDeAutocorrecao = try {
                autocorrecao.avaliar(palavra, contextoAntes, idioma(), c.nivelDeAutocorrecao)
            } catch (_: Throwable) {
                DecisaoDeAutocorrecao.NENHUMA
            }
            val substituto = decisao.substituto
            if (substituto != null && substituto != palavra) {
                palavraFinal = substituto
                ultimaCorrecao = RegistroDeCorrecao(palavra, substituto)
                ouvinte.correcaoAplicada(palavra, substituto)
            }
        }
        ultimoEspacoFoiAutomatico = false
        sessao.confirmarTexto(palavraFinal, 1)
        if (manterEspacoFinal) sessao.confirmarTexto(" ", 1)
        sincronizarCursor()
        // A palavra que acabou de ser confirmada entra no modelo de frases com a que veio antes
        // dela. `contextoAntes` ainda termina nesta palavra (a região de composição fica antes do
        // cursor), e é `palavraAntesDaUltima` que devolve a *anterior* a ela.
        ouvinte.palavraConfirmada(RegrasDeTexto.palavraAntesDaUltima(contextoAntes).orEmpty(), palavraFinal)
    }

    private fun textoAntes(limite: Int): String = sessao.textoAntesDoCursor(limite)?.toString() ?: ""

    private fun atualizarContexto() {
        val novoContexto = textoAntes(LIMITE_DE_CONTEXTO)
        // O pedido de minúscula do usuário vale para o ponto onde ele tocou o shift, e o ponto é o
        // texto antes do cursor. Enquanto esse texto for o mesmo, o toque continua valendo — é o que
        // impede um informe de seleção redundante do editor (que não mudou nada) de reacender a
        // capitalização automática entre o toque no shift e a letra. Quando o texto muda, a regra é
        // recalculada do zero e a automática volta sozinha na frase seguinte.
        if (novoContexto != contextoAntes) {
            capitalizacaoAutomaticaSuprimida = false
            ultimoToqueDesligouShift = false
        }
        contextoAntes = novoContexto
    }

    private fun sincronizarCursor() {
        sessao.atualizarSelecao()
        val selecao = sessao.inicioDaSelecao
        cursorEsperado = if (selecao >= 0) selecao else -1
    }

    private fun aposEdicao() {
        atualizarContexto()
        atualizar()
    }

    /** Apaga [quantidade] pontos de código antes do cursor, com recuo para unidades UTF-16. */
    private fun apagarPontosDeCodigoAntes(quantidade: Int): Boolean {
        if (quantidade <= 0) return true
        // Fotografia **fresca** do campo, tirada imediatamente antes da tentativa. Antes a
        // comparação usava [contextoAntes], o cache por edição, e não era a mesma coisa: o cache
        // envelhece entre a última notificação de seleção e o toque, e uma divergência de um
        // caractere era lida como "o editor já apagou". A tecla então não apagava nada, sem som,
        // sem vibração e sem nada na tela — o "o apagar às vezes não clica".
        val antesDaTentativa = textoAntes(quantidade)
        if (sessao.apagarPontosDeCodigoAoRedor(quantidade, 0)) {
            sincronizarCursor()
            return true
        }
        // A plataforma recusou a via por pontos de código. Antes de repetir pela via de unidades,
        // confira no campo que nada saiu: há editores que apagam e devolvem false, e o laço abaixo
        // comia um caractere a mais em cima do que aquela chamada já tinha apagado (BUG-061).
        if (textoAntes(quantidade) != antesDaTentativa) {
            sincronizarCursor()
            return true
        }
        var restante = quantidade
        while (restante > 0) {
            val antes = textoAntes(2)
            // Campo vazio: não há o que apagar por aqui. Devolver false manda o chamador para o
            // evento de tecla, que também não tem o que apagar — e é assim que deve ser.
            if (antes.isEmpty()) return false
            val unidades = if (antes.length >= 2 && Character.isHighSurrogate(antes[antes.length - 2])) 2 else 1
            if (!sessao.apagarTextoAoRedor(unidades, 0)) return false
            restante--
        }
        sincronizarCursor()
        return true
    }

    /**
     * O último recurso do apagar: a tecla `KEYCODE_DEL` de verdade.
     *
     * `deleteSurroundingText(InCodePoints)` é opcional na prática — WebView e alguns campos
     * Compose devolvem false, ou aceitam a chamada sem apagar nada. Quando as duas vias da
     * plataforma falham, o toque no `⌫` antes terminava em nada: nenhum caractere saía e o
     * resultado nem era consultado. Todo editor entende o evento de tecla, e é o caminho que o
     * próprio teclado do sistema usa.
     */
    private fun apagarComTeclaDeApagar(quantidade: Int = 1) {
        val vezes = quantidade.coerceIn(1, LIMITE_DE_APAGAMENTO_POR_EVENTO)
        repeat(vezes) { sessao.enviarEventoDeTecla(CODIGO_DA_TECLA_APAGAR) }
        sessao.atualizarSelecao()
        atualizarContexto()
    }

    private fun StringBuilder.removeLastCodePoint() {
        if (isEmpty()) return
        if (length >= 2 && Character.isLowSurrogate(this[length - 1]) && Character.isHighSurrogate(this[length - 2])) {
            setLength(length - 2)
        } else {
            setLength(length - 1)
        }
    }

    /**
     * A troca que a autocorreção fez e a ação "Desfazer" pode revogar.
     *
     * Não guarda se havia espaço depois da palavra: o desfazer repõe o texto lido do campo (palavra
     * corrigida + separadores finais), então um flag para isso nunca era consultado.
     */
    private data class RegistroDeCorrecao(
        val original: String,
        val corrigida: String
    )

    companion object {
        /** Quanto texto antes do cursor inspecionamos (limita toda leitura por IPC). */
        const val LIMITE_DE_CONTEXTO = 200

        /** Palavra mais curta que pode ser aprendida no dicionário pessoal. */
        const val MINIMO_DE_CARACTERES_PARA_APRENDER = 3

        /** Caracteres extras lidos depois de uma palavra corrigida ao procurar seus separadores. */
        private const val RETROSPECTO_DESFAZER = 4

        /** Separadores que podem seguir uma palavra corrigida e são repostos pelo desfazer. */
        private const val CARACTERES_FINAIS_DESFAZER = " \t.,;:!?…)]}\"'_"

        /**
         * Distância máxima entre dois toques no shift para que o segundo ligue o travamento de
         * maiúsculas. Acima disto são dois toques com intenções separadas, e o segundo desarma.
         */
        const val JANELA_DO_TOQUE_DUPLO_MS = 400L

        /**
         * `android.view.KeyEvent.KEYCODE_DEL`: a tecla física de apagar, o último recurso quando o
         * editor recusa as duas vias de apagamento por conexão. O valor é replicado aqui porque
         * `core/` não importa `android.view`.
         */
        const val CODIGO_DA_TECLA_APAGAR = 67

        /** Teto de eventos de tecla enviados de uma vez (uma palavra longa nunca passa disto). */
        const val LIMITE_DE_APAGAMENTO_POR_EVENTO = 32
    }
}
