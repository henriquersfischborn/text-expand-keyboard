package com.expansor.keyboard.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.expansor.keyboard.core.model.Comando
import com.expansor.keyboard.core.suggest.Sugestao
import com.expansor.keyboard.core.suggest.TipoDeSugestao
import com.expansor.keyboard.ime.keyboard.CoresDoTeclado

/**
 * A faixa de sugestões / comandos acima das teclas.
 *
 * Ela hospeda até três pastilhas acionáveis e dois botões de ícone, e é o único lugar onde o
 * teclado pede uma decisão (expandir este comando? desfazer esta correção?). Tudo o que aparece
 * aqui é funcional: quando não há nada a oferecer, a faixa fica vazia, não decorativa.
 */
class VistaDaFaixaDeSugestoes(context: Context) : LinearLayout(context) {

    interface Ouvinte {
        fun aoClicarSugestao(sugestao: Sugestao)
        fun aoClicarPastilhaDeComando(comando: Comando)
        fun aoClicarDesfazerCorrecao()
    }

    var ouvinte: Ouvinte? = null

    private val pastilhas = Array(QUANTIDADE_DE_PASTILHAS) { PastilhaDeTexto(context) }

    private var sugestoesAtuais: List<Sugestao> = emptyList()
    private var comandoAtual: Comando? = null
    private var desfazerDisponivel = false

    /** Último texto enviado ao serviço de acessibilidade, para cada decisão ser anunciada uma vez. */
    private var ultimoAnuncio: String? = null
    private val acoesDaPastilha = arrayOfNulls<() -> Unit>(QUANTIDADE_DE_PASTILHAS)

    private val tintaDoDivisor = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setWillNotDraw(false)

        // Nenhum botão de ícone aqui: a barra de cinco ícones fica logo abaixo da faixa (como no
        // teclado de referência), então a faixa inteira pertence às sugestões.
        for ((indice, pastilha) in pastilhas.withIndex()) {
            addView(pastilha, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            pastilha.setOnClickListener { acoesDaPastilha[indice]?.invoke() }
        }
    }

    /**
     * Reconstrói a faixa. [comando] tem prioridade sobre as sugestões (uma expansão pendente é a
     * ação mais relevante), depois vem a pastilha de desfazer e, por fim, as sugestões de palavra.
     */
    fun renderizar(
        cores: CoresDoTeclado,
        sugestoes: List<Sugestao>,
        comando: Comando?,
        prefixo: String,
        desfazerCorrecao: Boolean
    ) {
        sugestoesAtuais = sugestoes
        comandoAtual = comando
        desfazerDisponivel = desfazerCorrecao
        acoesDaPastilha.fill(null)

        setBackgroundColor(cores.fundoDaFaixa)
        tintaDoDivisor.color = cores.divisorDaFaixa

        for (pastilha in pastilhas) {
            pastilha.visibility = GONE
            pastilha.limpar()
        }

        if (comando != null) {
            val expandir = context.getString(com.expansor.keyboard.R.string.strip_expand_command)
            pastilhas[0].mostrar("$expandir $prefixo${comando.gatilho}", cores.destaque, negrito = true)
            acoesDaPastilha[0] = { ouvinte?.aoClicarPastilhaDeComando(comando) }
            anunciar("$expandir $prefixo${comando.gatilho}")
            var posicao = 1
            for (s in sugestoes) {
                if (posicao >= QUANTIDADE_DE_PASTILHAS) break
                pastilhas[posicao].mostrar(s.texto, cores.textoForteDaFaixa, negrito = false)
                acoesDaPastilha[posicao] = { ouvinte?.aoClicarSugestao(s) }
                posicao++
            }
            invalidate()
            return
        }

        if (desfazerCorrecao) {
            val desfazer = context.getString(com.expansor.keyboard.R.string.strip_undo_correction)
            pastilhas[0].mostrar(desfazer, cores.destaque, negrito = true)
            acoesDaPastilha[0] = { ouvinte?.aoClicarDesfazerCorrecao() }
            anunciar(desfazer)
            var posicao = 1
            for (s in sugestoes) {
                if (posicao >= QUANTIDADE_DE_PASTILHAS) break
                pastilhas[posicao].mostrar(s.texto, cores.textoForteDaFaixa, negrito = false)
                acoesDaPastilha[posicao] = { ouvinte?.aoClicarSugestao(s) }
                posicao++
            }
            invalidate()
            return
        }

        ultimoAnuncio = null
        for ((indice, s) in sugestoes.take(QUANTIDADE_DE_PASTILHAS).withIndex()) {
            val realcada = s.tipo == TipoDeSugestao.PALAVRA_DIGITADA ||
                s.tipo == TipoDeSugestao.COMANDO ||
                s.tipo == TipoDeSugestao.COMANDO_FAVORITO
            pastilhas[indice].mostrar(s.texto, if (realcada) cores.destaque else cores.textoForteDaFaixa, realcada)
            acoesDaPastilha[indice] = { ouvinte?.aoClicarSugestao(s) }
        }
        invalidate()
    }

    /**
     * Uma decisão que aparece na faixa é anunciada uma vez, para que um usuário de leitor de tela
     * saiba que a pastilha está ali. As sugestões de palavra não são anunciadas: elas mudam a cada
     * tecla digitada.
     */
    private fun anunciar(texto: String) {
        if (texto == ultimoAnuncio) return
        ultimoAnuncio = texto
        if (isAttachedToWindow) announceForAccessibility(texto)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, (height - dp(0.7f)).toFloat(), width.toFloat(), height.toFloat(), tintaDoDivisor)
    }

    private fun dp(valor: Float): Int = (valor * resources.displayMetrics.density + 0.5f).toInt()

    /** Um rótulo de sugestão tocável. */
    private class PastilhaDeTexto(context: Context) : TextView(context) {
        init {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(context, 4), 0, dp(context, 4), 0)
            isClickable = true
            // Alcançável com leitor de tela: as sugestões e as ações de comando/desfazer são as
            // únicas decisões que o teclado pede, então precisam ser focáveis (e cada uma carrega
            // a própria descrição, definida em `mostrar`).
            isFocusable = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        }

        fun limpar() {
            text = ""
            contentDescription = null
            visibility = GONE
            // O listener de clique é instalado uma vez em `init` e precisa sobreviver a uma
            // limpeza: limpá-lo aqui deixava toda pastilha morta depois da primeira renderização
            // (a pastilha continuava clicável, então também engolia o toque).
            isClickable = false
        }

        fun mostrar(texto: String, cor: Int, negrito: Boolean) {
            this.text = texto
            setTextColor(cor)
            typeface = Typeface.create("sans-serif", if (negrito) Typeface.BOLD else Typeface.NORMAL)
            isClickable = true
            contentDescription = texto
            visibility = VISIBLE
            setBackgroundColor(0)
        }

        private fun dp(context: Context, valor: Int): Int =
            (valor * context.resources.displayMetrics.density + 0.5f).toInt()
    }

    companion object {
        const val QUANTIDADE_DE_PASTILHAS = 3
    }
}
