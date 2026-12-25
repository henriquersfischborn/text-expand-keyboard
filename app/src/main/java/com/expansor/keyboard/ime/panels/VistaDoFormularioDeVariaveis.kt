package com.expansor.keyboard.ime.panels

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.expansor.keyboard.R
import com.expansor.keyboard.core.expansion.EspecificacaoDeVariavel
import com.expansor.keyboard.core.expansion.InterpretadorDeVariaveis
import com.expansor.keyboard.core.model.Comando
import com.expansor.keyboard.ime.keyboard.CoresDoTeclado

/**
 * O formulário de preenchimento de variáveis, mostrado *acima* das teclas dentro da janela do IME.
 *
 * Por que não uma Activity: abrir outra tela tiraria o foco do aplicativo de destino e o campo de
 * texto perderia a conexão. Por que não um `EditText` aqui: um campo dentro da janela do IME não
 * consegue receber teclas, então o formulário implementa [DestinoDeTextoDoPainel] e o IME
 * encaminha as teclas para ele enquanto está aberto — o texto digitado numa variável nunca pode
 * vazar para o aplicativo de destino antes de o usuário confirmar.
 *
 * Layout: uma linha de pastilhas de variável rolável na horizontal (a que está em foco aparece
 * contornada e carrega o cursor), uma prévia ao vivo do texto resultante e as ações de
 * confirmar/cancelar.
 */
class VistaDoFormularioDeVariaveis(
    context: Context,
    private val provedorDeCores: () -> CoresDoTeclado
) : LinearLayout(context), DestinoDeTextoDoPainel {

    interface Ouvinte {
        fun aoConfirmar(valores: Map<String, String>)
        fun aoCancelar()
    }

    var ouvinte: Ouvinte? = null

    private val cores: CoresDoTeclado get() = provedorDeCores()

    private val linhaDoCabecalho = LinearLayout(context)
    private val linhaDePastilhas = LinearLayout(context)
    private val rolagemDasPastilhas = HorizontalScrollView(context)
    private val vistaDaPrevia = TextView(context)
    private val botaoDeConfirmar = TextView(context)

    private var comando: Comando? = null
    private var idioma: String = "pt_BR"
    private var especificacoes: List<EspecificacaoDeVariavel> = emptyList()
    private val valores = HashMap<String, String>()
    private var indiceFocado = 0

    init {
        orientation = VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(6))
        linhaDoCabecalho.orientation = HORIZONTAL
        linhaDoCabecalho.gravity = Gravity.CENTER_VERTICAL
        linhaDePastilhas.orientation = HORIZONTAL
        linhaDePastilhas.gravity = Gravity.CENTER_VERTICAL
        rolagemDasPastilhas.isHorizontalScrollBarEnabled = false
        rolagemDasPastilhas.addView(linhaDePastilhas)
        vistaDaPrevia.maxLines = 2
        vistaDaPrevia.ellipsize = android.text.TextUtils.TruncateAt.END
        vistaDaPrevia.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        vistaDaPrevia.setPadding(dp(4), dp(2), dp(4), dp(2))
        botaoDeConfirmar.gravity = Gravity.CENTER
        botaoDeConfirmar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        botaoDeConfirmar.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        botaoDeConfirmar.isClickable = true
        botaoDeConfirmar.setOnClickListener { confirmar() }

        addView(linhaDoCabecalho, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))
        addView(rolagemDasPastilhas, LayoutParams(LayoutParams.MATCH_PARENT, dp(38)))
        addView(vistaDaPrevia, LayoutParams(LayoutParams.MATCH_PARENT, dp(30)))
        addView(botaoDeConfirmar, LayoutParams(LayoutParams.MATCH_PARENT, dp(38)))
    }

    // ------------------------------------------------------------------ ciclo de vida

    /** Prepara o formulário para [comando]; devolve false quando não há nada a perguntar. */
    fun mostrar(comando: Comando, idioma: String): Boolean {
        especificacoes = InterpretadorDeVariaveis.extrairEntradas(comando.corpo)
        if (especificacoes.isEmpty()) return false
        this.comando = comando
        this.idioma = idioma
        valores.clear()
        for (especificacao in especificacoes) {
            if (!especificacao.valorPadrao.isNullOrEmpty()) valores[especificacao.chave] = especificacao.valorPadrao
        }
        indiceFocado = 0
        construirCabecalho()
        renderizar()
        visibility = VISIBLE
        return true
    }

    fun esconder() {
        visibility = GONE
        comando = null
        especificacoes = emptyList()
        valores.clear()
    }

    val estaVisivel: Boolean get() = visibility == VISIBLE

    // ------------------------------------------------------------------ renderização

    private fun construirCabecalho() {
        linhaDoCabecalho.removeAllViews()
        val titulo = TextView(context).apply {
            text = context.getString(R.string.variables_title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(cores.textoSecundarioDoPainel)
        }
        linhaDoCabecalho.addView(titulo, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val cancelar = TextView(context).apply {
            text = context.getString(R.string.variables_cancel)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(cores.destaque)
            isClickable = true
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener { cancelar() }
        }
        linhaDoCabecalho.addView(cancelar)
    }

    private fun renderizar() {
        linhaDePastilhas.removeAllViews()
        for ((indice, especificacao) in especificacoes.withIndex()) {
            val emFoco = indice == indiceFocado
            val valor = valores[especificacao.chave].orEmpty()
            val rotulo = if (valor.isEmpty()) especificacao.nomeDeExibicao else "${especificacao.nomeDeExibicao}: $valor"
            val coresDaPastilha = cores
            val fundoDaPastilha = if (emFoco) coresDaPastilha.destaque else coresDaPastilha.fundoDaTecla
            val rotuloDaPastilha = if (emFoco) coresDaPastilha.sobreDestaque else coresDaPastilha.textoDoPainel
            val pastilha = TextView(context).apply {
                text = if (emFoco) "$rotulo|" else rotulo
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(rotuloDaPastilha)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                isClickable = true
                background = GradientDrawable().apply {
                    cornerRadius = dp(9).toFloat()
                    setColor(fundoDaPastilha)
                }
                setOnClickListener {
                    indiceFocado = indice
                    renderizar()
                }
            }
            val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            lp.rightMargin = dp(6)
            linhaDePastilhas.addView(pastilha, lp)
        }
        vistaDaPrevia.setTextColor(cores.textoSecundarioDoPainel)
        vistaDaPrevia.text = "“" + InterpretadorDeVariaveis.renderizar(comando?.corpo.orEmpty(), valores, idioma)
            .replace('\n', ' ') + "”"
        botaoDeConfirmar.text = context.getString(R.string.variables_confirm)
        botaoDeConfirmar.setTextColor(cores.sobreDestaque)
        val corDoConfirmar = if (podeConfirmar()) cores.destaque else cores.textoSecundarioDoPainel
        botaoDeConfirmar.background = GradientDrawable().apply {
            cornerRadius = dp(9).toFloat()
            setColor(corDoConfirmar)
        }
        botaoDeConfirmar.isEnabled = podeConfirmar()
        rolagemDasPastilhas.post { rolagemDasPastilhas.fullScroll(View.FOCUS_FORWARD) }
    }

    private fun podeConfirmar(): Boolean = especificacoes.all { it.valorPadrao != null || valores[it.chave]?.isNotEmpty() == true }

    private fun confirmar() {
        if (!podeConfirmar()) return
        val carga = HashMap<String, String>()
        for (especificacao in especificacoes) {
            // Envia todo campo que o formulário possui, inclusive os que o usuário esvaziou: uma
            // string vazia é uma decisão ("esta variável está vazia"), não uma resposta faltando.
            valores[especificacao.chave]?.let { carga[especificacao.chave] = it }
        }
        ouvinte?.aoConfirmar(carga)
    }

    private fun cancelar() {
        ouvinte?.aoCancelar()
    }

    // ------------------------------------------------------------------ DestinoDeTextoDoPainel

    override val aceitaTexto: Boolean get() = estaVisivel

    override fun aoTexto(texto: String): Boolean {
        if (!estaVisivel || especificacoes.isEmpty()) return false
        val especificacao = especificacoes[indiceFocado]
        valores[especificacao.chave] = (valores[especificacao.chave].orEmpty()) + texto
        renderizar()
        return true
    }

    override fun aoApagar(): Boolean {
        if (!estaVisivel || especificacoes.isEmpty()) return false
        val especificacao = especificacoes[indiceFocado]
        val atual = valores[especificacao.chave].orEmpty()
        if (atual.isEmpty()) {
            if (indiceFocado > 0) indiceFocado--
        } else {
            valores[especificacao.chave] = atual.dropLast(1)
        }
        renderizar()
        return true
    }

    override fun aoEnter(): Boolean {
        if (!estaVisivel) return false
        if (indiceFocado < especificacoes.lastIndex) {
            indiceFocado++
            renderizar()
        } else if (podeConfirmar()) {
            confirmar()
        }
        return true
    }

    override fun moverCursor(delta: Int): Boolean {
        if (!estaVisivel) return false
        val proximo = (indiceFocado + delta).coerceIn(0, especificacoes.size - 1)
        if (proximo == indiceFocado) return false
        indiceFocado = proximo
        renderizar()
        return true
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density + 0.5f).toInt()
}
