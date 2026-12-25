package com.expansor.keyboard.ime

import android.os.Bundle
import android.view.KeyEvent
import android.view.inputmethod.InputConnection
import com.expansor.keyboard.core.input.SessaoDeEntrada
import kotlin.math.max

/**
 * [SessaoDeEntrada] apoiada na [InputConnection] real do campo em que estamos digitando.
 *
 * A conexão é relida de [provedorDeConexao] a cada chamada em vez de ser guardada em cache: depois
 * de `onFinishInput`, de `setInputView` ou de uma religação ligada ao processo, o objeto muda e uma
 * referência em cache estaria escrevendo silenciosamente num canal morto.
 *
 * A posição do cursor é *prevista* localmente (cada edição ajusta [cursor] e [fimDaSelecao]) para
 * que o motor de digitação consiga distinguir as próprias edições de um movimento real do cursor sem
 * um IPC extra por tecla. [aoSelecaoDoEditor] devolve o valor autoritativo que o framework reporta —
 * as duas pontas dele, porque uma seleção não vazia muda o significado de toda edição seguinte.
 */
class SessaoDeEntradaAndroid(
    private val provedorDeConexao: () -> InputConnection?
) : SessaoDeEntrada {

    private var cursor: Int = -1

    /**
     * Onde a seleção termina. Igual a [cursor] quando não há seleção; os dois formam a região que o
     * editor tem destacada, e é a única região do campo que o usuário escolheu explicitamente.
     */
    private var fimDaSelecao: Int = -1
    private var comprimentoDaComposicao: Int = 0

    /** Limites da região de composição que o editor acredita que temos aberta (-1 = nenhuma). */
    private var inicioDaComposicao: Int = -1
    private var fimDaComposicao: Int = -1

    override val estaViva: Boolean
        get() = provedorDeConexao() != null

    override val inicioDaSelecao: Int
        get() = cursor

    /**
     * Se o editor tem texto selecionado agora.
     *
     * A resposta é a previsão local enquanto ela vale. Quando **não** vale — campo recém-iniciado,
     * depois de um evento de tecla ou de uma ação do editor — a única resposta honesta vem do
     * próprio editor: o aplicativo pode ter selecionado texto (`setSelection`) sem que o framework
     * nos avise antes da próxima tecla. Chutar "não há seleção" ali é o que fazia o `⌫` apagar o
     * caractere antes da seleção (BUG-060). A leitura extra só acontece nesses estados.
     */
    override val temSelecao: Boolean
        get() = if (cursor >= 0 && fimDaSelecao >= 0) {
            fimDaSelecao != cursor
        } else {
            !textoSelecionado().isNullOrEmpty()
        }

    /** Chamado a partir de `onUpdateSelection` com a posição autoritativa do cursor no editor. */
    fun aoSelecaoDoEditor(novoInicioDaSelecao: Int, novoFimDaSelecao: Int) {
        cursor = novoInicioDaSelecao
        fimDaSelecao = novoFimDaSelecao
    }

    /**
     * O mesmo informe, com a região de composição que o editor reconhece
     * (`onUpdateSelection(…, candidatesStart, candidatesEnd)`).
     *
     * Só uma região **positiva** atualiza o que sabemos. `candidatesStart < 0` quer dizer "não há
     * região" em uns editores e "não sei" em outros (e há quem reporte `0, 0`), e tratar esses casos
     * como "o editor confirmou a palavra" faria o teclado reancorar a composição a cada tecla, com
     * dois IPCs a mais por letra. A previsão local continua valendo até o editor dizer outra coisa.
     */
    fun aoSelecaoDoEditor(
        novoInicioDaSelecao: Int,
        novoFimDaSelecao: Int,
        candidatosInicio: Int,
        candidatosFim: Int
    ) {
        aoSelecaoDoEditor(novoInicioDaSelecao, novoFimDaSelecao)
        if (candidatosInicio >= 0 && candidatosFim > candidatosInicio) {
            inicioDaComposicao = candidatosInicio
            fimDaComposicao = candidatosFim
        }
    }

    /** Chamado quando um novo campo começa; o cursor é desconhecido até o editor reportá-lo. */
    fun reiniciarSelecao() {
        cursor = -1
        fimDaSelecao = -1
        comprimentoDaComposicao = 0
        inicioDaComposicao = -1
        fimDaComposicao = -1
    }

    override fun atualizarSelecao() {
        // Sem efeito de propósito: o valor é mantido pela previsão + onUpdateSelection.
    }

    override fun textoAntesDoCursor(maximoDeCaracteres: Int): CharSequence? =
        provedorDeConexao()?.getTextBeforeCursor(maximoDeCaracteres, 0)

    override fun textoDepoisDoCursor(maximoDeCaracteres: Int): CharSequence? =
        provedorDeConexao()?.getTextAfterCursor(maximoDeCaracteres, 0)

    override fun textoSelecionado(): CharSequence? =
        provedorDeConexao()?.getSelectedText(0)

    override fun definirTextoEmComposicao(texto: CharSequence, novaPosicaoDoCursor: Int): Boolean {
        val ic = provedorDeConexao() ?: return false
        val ok = ic.setComposingText(texto, novaPosicaoDoCursor)
        if (ok) {
            val novo = preverCursorDepoisDeInserir(texto)
            if (novo >= 0) {
                cursor = novo
                fimDaSelecao = novo
                inicioDaComposicao = (novo - texto.length).coerceAtLeast(0)
                fimDaComposicao = novo
            } else {
                inicioDaComposicao = -1
                fimDaComposicao = -1
            }
            comprimentoDaComposicao = texto.length
        }
        return ok
    }

    override fun confirmarTexto(texto: CharSequence, novaPosicaoDoCursor: Int): Boolean {
        val ic = provedorDeConexao() ?: return false
        val ok = ic.commitText(texto, novaPosicaoDoCursor)
        if (ok) {
            val novo = preverCursorDepoisDeInserir(texto)
            if (novo >= 0) {
                cursor = novo
                fimDaSelecao = novo
            }
            comprimentoDaComposicao = 0
            inicioDaComposicao = -1
            fimDaComposicao = -1
        }
        return ok
    }

    override fun encerrarComposicao(): Boolean {
        val ic = provedorDeConexao() ?: return false
        val ok = ic.finishComposingText()
        comprimentoDaComposicao = 0
        inicioDaComposicao = -1
        fimDaComposicao = -1
        return ok
    }

    /**
     * A região de composição que o editor reconhece tem exatamente o comprimento do buffer e
     * termina no cursor? Se sim, [definirTextoEmComposicao] **substitui** essa região; se não,
     * substitui nada e insere o texto no cursor.
     */
    override fun regiaoDeComposicaoAtiva(comprimentoEsperado: Int): Boolean {
        if (comprimentoEsperado <= 0) return false
        if (inicioDaComposicao < 0 || fimDaComposicao < inicioDaComposicao) return false
        if (cursor >= 0 && fimDaComposicao != cursor) return false
        return fimDaComposicao - inicioDaComposicao == comprimentoEsperado
    }

    /**
     * Onde o cursor fica depois de inserir [texto].
     *
     * Sem seleção, o texto entra no lugar da região de composição: o cursor anda o que o texto
     * cresceu além dela. **Com** seleção, o texto substitui a seleção inteira, de modo que o ponto de
     * partida é o início dela — contar a composição aí deixava a previsão errada por todo o tamanho
     * da seleção, e era essa previsão que decidia se o usuário tinha movido o cursor (BUG-008).
     */
    private fun preverCursorDepoisDeInserir(texto: CharSequence): Int {
        if (cursor < 0) return -1
        val base = if (temSelecao) minOf(cursor, fimDaSelecao) else cursor - comprimentoDaComposicao
        return (base + texto.length).coerceAtLeast(0)
    }

    override fun apagarTextoAoRedor(antes: Int, depois: Int): Boolean {
        val ic = provedorDeConexao() ?: return false
        val ok = ic.deleteSurroundingText(antes, depois)
        if (ok && cursor >= 0 && !temSelecao) cursor = max(0, cursor - antes)
        comprimentoDaComposicao = 0
        inicioDaComposicao = -1
        fimDaComposicao = -1
        return ok
    }

    override fun apagarPontosDeCodigoAoRedor(antes: Int, depois: Int): Boolean {
        val ic = provedorDeConexao() ?: return false
        val ok = try {
            ic.deleteSurroundingTextInCodePoints(antes, depois)
        } catch (_: Throwable) {
            false
        }
        if (ok && cursor >= 0 && !temSelecao) cursor = max(0, cursor - antes)
        comprimentoDaComposicao = 0
        inicioDaComposicao = -1
        fimDaComposicao = -1
        return ok
    }

    /**
     * Apaga o texto selecionado por `commitText("")`: substituir a seleção por nada é o único
     * caminho público que apaga exatamente a seleção, já que as duas variantes de
     * `deleteSurroundingText` a excluem por contrato.
     */
    override fun apagarSelecao(): Boolean {
        if (!temSelecao) return false
        val ic = provedorDeConexao() ?: return false
        val ok = ic.commitText("", 1)
        if (ok) {
            // Com a posição desconhecida não inventamos uma: `-1` mantém a previsão inválida, e a
            // próxima edição volta a perguntar ao editor em vez de agir sobre um palpite.
            val inicio = if (cursor >= 0 && fimDaSelecao >= 0) minOf(cursor, fimDaSelecao) else -1
            cursor = inicio
            fimDaSelecao = inicio
            comprimentoDaComposicao = 0
            inicioDaComposicao = -1
            fimDaComposicao = -1
        }
        return ok
    }

    override fun enviarEventoDeTecla(codigoDaTecla: Int): Boolean {
        val ic = provedorDeConexao() ?: return false
        val pressionou = ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, codigoDaTecla))
        val soltou = ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, codigoDaTecla))
        // Um evento de tecla pode mover o cursor de um jeito que não conseguimos prever; deixe o
        // editor nos avisar.
        cursor = -1
        fimDaSelecao = -1
        comprimentoDaComposicao = 0
        inicioDaComposicao = -1
        fimDaComposicao = -1
        return pressionou && soltou
    }

    override fun executarAcaoDoEditor(acao: Int): Boolean {
        val ic = provedorDeConexao() ?: return false
        cursor = -1
        fimDaSelecao = -1
        comprimentoDaComposicao = 0
        inicioDaComposicao = -1
        fimDaComposicao = -1
        return ic.performEditorAction(acao)
    }

    override fun iniciarEdicaoEmLote(): Boolean = provedorDeConexao()?.beginBatchEdit() ?: false

    override fun encerrarEdicaoEmLote(): Boolean = provedorDeConexao()?.endBatchEdit() ?: false

    override fun enviarComandoPrivado(comando: String, dados: Bundle?): Boolean =
        provedorDeConexao()?.performPrivateCommand(comando, dados) ?: false
}
