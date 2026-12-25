package com.expansor.keyboard.ime.panels

import android.view.View
import com.expansor.keyboard.core.model.Comando

/** Algo que um painel pede ao IME para fazer. Os painéis nunca tocam na InputConnection por conta própria. */
sealed interface EventoDePainel {
    /**
     * Insere texto literal (emoji, item copiado, texto personalizado) na posição do cursor.
     *
     * [manterPainelAberto] serve para seletores que o usuário percorre em série (emoji): fechar a
     * cada escolha obrigava a abrir o painel três vezes para inserir três emoji.
     */
    data class InserirTexto(val texto: String, val manterPainelAberto: Boolean = false) : EventoDePainel

    /** Executa uma expansão de texto para [comando]. */
    data class ExpandirComando(val comando: Comando) : EventoDePainel

    /** Fecha o painel e mostra as teclas novamente. */
    data object FecharPainel : EventoDePainel

    /** Passa da folha de ferramentas para o seletor de emoji. */
    data object AbrirPainelDeEmoji : EventoDePainel

    /** Passa da folha de ferramentas para o painel de cópias. */
    data object AbrirPainelDeCopias : EventoDePainel

    /** Abre a tela de configurações do Expansor. */
    data object AbrirConfiguracoes : EventoDePainel

    /** Abre o gerenciador de comandos (listar/criar/editar). */
    data object AbrirGerenciadorDeComandos : EventoDePainel

    /** Esconde o teclado inteiro (tira o foco do campo). */
    data object EsconderTeclado : EventoDePainel

    /**
     * O painel mudou de tamanho e o IME precisa redistribuir a área de conteúdo **sem** reabrir o
     * painel.
     *
     * É o caminho do painel de emoji: com a grade à mostra as teclas somem (o usuário vê só
     * emojis) e, quando ele toca na busca, as teclas voltam para baixo. Quem decide é o painel, por
     * [`DestinoDeTextoDoPainel.usaAsTeclas`]; este evento só pede a nova conta a
     * `TecladoExpansor.aplicarLayoutDoPainel`.
     */
    data object RecalcularLayoutDoPainel : EventoDePainel
}

/**
 * Um painel que substitui as teclas dentro da janela do IME (emoji, comandos, cópias, ferramentas,
 * formulário de variáveis).
 *
 * Painéis são Views comuns hospedadas na própria janela do IME — nunca Activities separadas — para
 * que o campo de texto mantenha o foco e nada do que o usuário digita num painel vaze para o
 * aplicativo de destino.
 */
interface PainelDoTeclado {
    val view: View

    /**
     * True quando o painel desenha conteúdo do próprio usuário (corpos de comando, histórico da
     * área de transferência). O IME se recusa a abrir um painel assim num campo de senha/número/
     * e-mail, onde mostrá-lo colocaria os dados do usuário numa tela sensível — e nada poderia ser
     * inserido ali de qualquer forma.
     */
    val expoeDadosDoUsuario: Boolean get() = false

    /**
     * True quando o painel quer a coluna inteira do teclado, incluindo a barra de ícones e a faixa
     * de sugestões: as duas somem e a altura delas passa a ser dele.
     *
     * É o caso do seletor de emoji com a grade à mostra — sem as teclas, faixa e barra não teriam o
     * que completar, e continuar com elas custaria 74 dp de emojis na tela.
     */
    val ocupaAColunaInteira: Boolean get() = false

    /** Chamado toda vez que o painel fica visível; atualize os dados aqui. */
    fun aoAbrir()

    /** Chamado quando ele é escondido; libere o que for pesado. */
    fun aoFechar()
}

/**
 * Um painel que toma posse das teclas do teclado enquanto está aberto.
 *
 * Isso é essencial no Android: um campo de texto *dentro* da janela do IME não consegue exibir o
 * teclado do sistema (a janela do IME não tem um IME próprio), então um painel que precisa de texto
 * digitado tem de tomar as teclas para si por meio deste destino. O que for digitado aqui vai
 * somente para o painel — nunca para o aplicativo de destino.
 */
interface DestinoDeTextoDoPainel {
    /** True quando o painel quer as teclas neste momento (por exemplo, um campo está focado). */
    val aceitaTexto: Boolean

    /**
     * True quando o painel precisa das teclas **na tela** agora.
     *
     * Separado de [aceitaTexto] porque as duas coisas deixaram de ser a mesma: o painel de emoji
     * abre sem as teclas (a grade ocupa a área inteira, que é como o dono quer ver os emojis) e só
     * as chama quando o usuário toca no campo de busca. Quem responde `false` aqui recebe a área
     * inteira e abdica da digitação até mudar de ideia — e, ao mudar, avisa o IME com
     * `EventoDePainel.RecalcularLayoutDoPainel`.
     */
    val usaAsTeclas: Boolean get() = true

    /**
     * O usuário começou a digitar com o painel aberto, mas o campo dele ainda não estava focado.
     * Um painel que tem campo de busca toma as teclas aqui (e devolve true) em vez de perder a
     * primeira tecla digitada.
     */
    fun iniciarEntrada(): Boolean = aceitaTexto

    fun aoTexto(texto: String): Boolean
    fun aoApagar(): Boolean

    /**
     * O `⌫` ficou segurado até a fase de apagar palavra (ver `CadenciaDeApagamento`).
     *
     * O padrão apaga um caractere: uma busca de painel tem uma consulta curta, em que apagar por
     * palavra não economiza nada e surpreende. Quem tiver palavra a apagar sobrescreve.
     */
    fun aoApagarPalavra(): Boolean = aoApagar()

    /** @return true quando a tecla enter foi consumida pelo painel. */
    fun aoEnter(): Boolean
    fun moverCursor(delta: Int): Boolean
}
