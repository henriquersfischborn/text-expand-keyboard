package com.expansor.keyboard.testing

import android.os.Bundle
import com.expansor.keyboard.core.input.SessaoDeEntrada
import kotlin.math.max
import kotlin.math.min

/**
 * [SessaoDeEntrada] em memória, usada pelos testes de JVM.
 *
 * Ela imita um editor real o suficiente para testar regiões de composição, apagamento por ponto de
 * código, apagamento do texto ao redor e movimentação de cursor — que é exatamente onde os bugs de
 * teclado moram.
 *
 * A seleção é imitada com o contrato da plataforma, não com o que seria conveniente: os dois
 * `deleteSurroundingText*` apagam **em torno** do cursor e **excluem a seleção**, e só
 * [apagarSelecao] mexe nela. Foi um editor falso que supunha o contrário que escondeu o BUG-060 da
 * suíte por meses.
 */
class SessaoDeEntradaFalsa(textoInicial: String = "", posicaoDoCursor: Int = textoInicial.length) : SessaoDeEntrada {

    val buffer = StringBuilder(textoInicial)

    /** Início da seleção — ou o cursor, quando não há seleção. */
    var cursor: Int = posicaoDoCursor

    /** Fim da seleção; igual a [cursor] quando não há seleção. */
    var fimDaSelecao: Int = posicaoDoCursor

    var inicioDaComposicao: Int = -1
    var fimDaComposicao: Int = -1
    var viva: Boolean = true
    var pontosDeCodigoSuportados: Boolean = true

    /**
     * Imita os editores (WebView entre eles) que apagam por pontos de código e **mesmo assim**
     * devolvem `false`: a exclusão aconteceu, a resposta é que não é confiável.
     */
    var apagarPontosDeCodigoSemConfirmar: Boolean = false

    /**
     * Imita o editor que **recusa** as duas vias de apagamento por conexão
     * (`deleteSurroundingText` e `deleteSurroundingTextInCodePoints`) sem apagar nada. O motor tem
     * de cair no evento de tecla; antes, o toque no `⌫` simplesmente não fazia nada.
     */
    var recusaApagarAoRedor: Boolean = false
    var acaoDoEditorExecutada: Int? = null
    val eventosDeTeclaEnviados = mutableListOf<Int>()
    var profundidadeDoLote: Int = 0
    var profundidadeMaximaDoLote: Int = 0

    override val estaViva: Boolean get() = viva

    /**
     * Imita a `SessaoDeEntradaAndroid` real: na primeira edição de um campo o cursor é desconhecido
     * (`-1`) até que o framework o informe, e foi isso que expôs o bug da primeira letra perdida.
     */
    var relatarSelecaoDesconhecida: Boolean = false

    override val inicioDaSelecao: Int get() = if (relatarSelecaoDesconhecida) -1 else cursor

    override val temSelecao: Boolean
        get() = !relatarSelecaoDesconhecida && cursor != fimDaSelecao

    override fun textoAntesDoCursor(maximoDeCaracteres: Int): CharSequence? {
        if (!viva) return null
        val de = max(0, inicioSelecionada - maximoDeCaracteres)
        return buffer.substring(de, inicioSelecionada)
    }

    override fun textoDepoisDoCursor(maximoDeCaracteres: Int): CharSequence? {
        if (!viva) return null
        val ate = min(buffer.length, fimSelecionado + maximoDeCaracteres)
        return buffer.substring(fimSelecionado, ate)
    }

    override fun textoSelecionado(): CharSequence? {
        if (!viva || !temSelecao) return null
        return buffer.substring(inicioSelecionada, fimSelecionado)
    }

    private val inicioSelecionada: Int get() = min(cursor, fimDaSelecao)
    private val fimSelecionado: Int get() = max(cursor, fimDaSelecao)

    override fun definirTextoEmComposicao(texto: CharSequence, novaPosicaoDoCursor: Int): Boolean {
        if (!viva) return false
        substituirEmComposicao(texto.toString())
        inicioDaComposicao = inicio
        fimDaComposicao = inicio + texto.length
        cursor = fimDaComposicao
        fimDaSelecao = cursor
        return true
    }

    override fun confirmarTexto(texto: CharSequence, novaPosicaoDoCursor: Int): Boolean {
        if (!viva) return false
        substituirEmComposicao(texto.toString())
        inicioDaComposicao = -1
        fimDaComposicao = -1
        cursor = inicio + texto.length
        fimDaSelecao = cursor
        return true
    }

    private var inicio: Int = 0

    /**
     * Substitui o que o texto digitado deve ocupar: a região de composição, quando existe, ou o
     * texto selecionado, ou nada (inserção no cursor). É o que `setComposingText`/`commitText` fazem
     * num editor de verdade.
     */
    private fun substituirEmComposicao(texto: String) {
        val de: Int
        val ate: Int
        when {
            temSelecao -> {
                de = inicioSelecionada
                ate = fimSelecionado
            }
            inicioDaComposicao >= 0 -> {
                de = inicioDaComposicao
                ate = if (fimDaComposicao >= 0) fimDaComposicao else inicioDaComposicao
            }
            else -> {
                de = cursor
                ate = cursor
            }
        }
        inicio = de
        buffer.replace(de, ate, texto)
    }

    override fun encerrarComposicao(): Boolean {
        inicioDaComposicao = -1
        fimDaComposicao = -1
        return true
    }

    /**
     * O mesmo contrato da implementação real: a região de composição que o editor reconhece tem o
     * comprimento esperado e termina no cursor.
     */
    override fun regiaoDeComposicaoAtiva(comprimentoEsperado: Int): Boolean {
        if (comprimentoEsperado <= 0) return false
        if (inicioDaComposicao < 0 || fimDaComposicao < inicioDaComposicao) return false
        if (fimDaComposicao != cursor || cursor != fimDaSelecao) return false
        return fimDaComposicao - inicioDaComposicao == comprimentoEsperado
    }

    override fun apagarTextoAoRedor(antes: Int, depois: Int): Boolean =
        apagarAoRedorDoCursor(antes, depois, porPontoDeCodigo = false)

    override fun apagarPontosDeCodigoAoRedor(antes: Int, depois: Int): Boolean =
        apagarAoRedorDoCursor(antes, depois, porPontoDeCodigo = true)

    /**
     * O contrato do `deleteSurroundingText` da plataforma: as unidades saem de **antes do início** e
     * de **depois do fim** da seleção — a seleção em si fica onde está. Sem seleção, tudo se resume
     * ao cursor, que é o caso comum.
     */
    private fun apagarAoRedorDoCursor(antes: Int, depois: Int, porPontoDeCodigo: Boolean): Boolean {
        if (!viva || (porPontoDeCodigo && !pontosDeCodigoSuportados)) return false
        // Editor que recusa as DUAS vias por conexão e não apaga nada: é o que sobra em WebViews e em
        // alguns campos Compose, e é o caso que o motor precisa cobrir com o evento de tecla.
        if (recusaApagarAoRedor) return false
        if (antes <= 0 && depois <= 0) return false
        val de = recuarPeloBuffer(inicioSelecionada, antes, porPontoDeCodigo)
        val ate = avancarPeloBuffer(fimSelecionado, depois, porPontoDeCodigo)
        if (de == inicioSelecionada && ate == fimSelecionado) return false
        // Do fim para o começo: apagar o trecho de trás primeiro manteria os índices da frente.
        if (ate > fimSelecionado) buffer.delete(fimSelecionado, ate)
        if (de < inicioSelecionada) buffer.delete(de, inicioSelecionada)
        val comprimentoDaSelecao = fimSelecionado - inicioSelecionada
        cursor = de
        fimDaSelecao = de + comprimentoDaSelecao
        inicioDaComposicao = -1
        fimDaComposicao = -1
        return !(porPontoDeCodigo && apagarPontosDeCodigoSemConfirmar)
    }

    private fun recuarPeloBuffer(de: Int, quantidade: Int, porPontoDeCodigo: Boolean): Int {
        var posicao = de
        var restante = quantidade
        while (restante > 0 && posicao > 0) {
            posicao -= if (porPontoDeCodigo) Character.charCount(Character.codePointBefore(buffer, posicao)) else 1
            restante--
        }
        return posicao
    }

    private fun avancarPeloBuffer(de: Int, quantidade: Int, porPontoDeCodigo: Boolean): Int {
        var posicao = de
        var restante = quantidade
        while (restante > 0 && posicao < buffer.length) {
            posicao += if (porPontoDeCodigo) Character.charCount(Character.codePointAt(buffer, posicao)) else 1
            restante--
        }
        return posicao
    }

    /**
     * Apaga a seleção inteira por `commitText("")`, como a implementação real. Sem seleção não há o
     * que apagar — e é isso que o motor precisa saber para não cair num apagamento em volta do
     * cursor.
     */
    override fun apagarSelecao(): Boolean {
        if (!viva || !temSelecao) return false
        val de = inicioSelecionada
        buffer.delete(de, fimSelecionado)
        cursor = de
        fimDaSelecao = de
        inicioDaComposicao = -1
        fimDaComposicao = -1
        return true
    }

    override fun enviarEventoDeTecla(codigoDaTecla: Int): Boolean {
        eventosDeTeclaEnviados += codigoDaTecla
        when (codigoDaTecla) {
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> if (cursor > 0) moverCursorPara(cursor - 1)
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> if (cursor < buffer.length) moverCursorPara(cursor + 1)
            // O editor que ignora `deleteSurroundingText*` entende a tecla física: é exatamente esse
            // o motivo de o motor recorrer a ela.
            android.view.KeyEvent.KEYCODE_DEL -> if (inicioSelecionada > 0 && inicioSelecionada == fimSelecionado) {
                buffer.deleteCharAt(inicioSelecionada - 1)
                cursor -= 1
                fimDaSelecao = cursor
            }
        }
        inicioDaComposicao = -1
        fimDaComposicao = -1
        return true
    }

    override fun executarAcaoDoEditor(acao: Int): Boolean {
        acaoDoEditorExecutada = acao
        return true
    }

    override fun iniciarEdicaoEmLote(): Boolean {
        profundidadeDoLote++
        if (profundidadeDoLote > profundidadeMaximaDoLote) profundidadeMaximaDoLote = profundidadeDoLote
        return true
    }

    override fun encerrarEdicaoEmLote(): Boolean {
        if (profundidadeDoLote > 0) profundidadeDoLote--
        return true
    }

    override fun atualizarSelecao() = Unit

    override fun enviarComandoPrivado(comando: String, dados: Bundle?): Boolean = true

    /** Simula o usuário movendo o cursor com a tela de toque (a seleção se recolhe nele). */
    fun moverCursorPara(posicao: Int) {
        cursor = posicao.coerceIn(0, buffer.length)
        fimDaSelecao = cursor
    }

    /** Simula o usuário selecionando texto com a tela de toque (ou "selecionar tudo"). */
    fun selecionar(de: Int, ate: Int) {
        val a = de.coerceIn(0, buffer.length)
        val b = ate.coerceIn(0, buffer.length)
        cursor = min(a, b)
        fimDaSelecao = max(a, b)
    }

    fun texto(): String = buffer.toString()
}
