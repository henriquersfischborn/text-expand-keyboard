package com.expansor.keyboard.ime.panels

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.expansor.keyboard.R
import com.expansor.keyboard.core.clipboard.AreaDeTransferencia
import com.expansor.keyboard.core.clipboard.ItemCopiado
import com.expansor.keyboard.core.model.Comando
import com.expansor.keyboard.core.store.RepositorioDeComandos
import com.expansor.keyboard.core.text.BuscaDeTexto
import com.expansor.keyboard.ime.keyboard.CoresDoTeclado

/**
 * Esqueleto compartilhado pelos painéis de lista simples (comandos, cópias, ferramentas): um
 * cabeçalho com título, um campo de busca opcional comandado pelo próprio teclado e um corpo
 * rolável.
 *
 * O campo de busca é um [TextView], não um `EditText`: um campo de texto dentro da janela do IME
 * não consegue receber teclas, então painéis que precisam de texto digitado implementam
 * [DestinoDeTextoDoPainel] e o IME encaminha as teclas para cá em vez de para o aplicativo de
 * destino.
 */
abstract class VistaDePainelSimples(context: Context) : FrameLayout(context), PainelDoTeclado {

    protected var aoEvento: ((EventoDePainel) -> Unit)? = null
    private var provedorDeCores: () -> CoresDoTeclado = { CoresDoTeclado.escura(com.expansor.keyboard.core.model.PaletaDeDestaque.MENTA) }

    protected val cores: CoresDoTeclado get() = provedorDeCores()
    protected val densidade: Float get() = resources.displayMetrics.density

    protected val raiz: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }
    protected val campoDeBusca: TextView = TextView(context)
    protected val corpo: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(8))
    }
    private val rolagem: ScrollView = ScrollView(context).apply {
        isFillViewport = true
        addView(corpo)
    }

    protected var consulta: String = ""

    init {
        addView(raiz, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        raiz.addView(construirCabecalho(), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
        raiz.addView(rolagem, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun definirTratadorDeEventos(tratador: (EventoDePainel) -> Unit) {
        aoEvento = tratador
    }

    fun definirProvedorDeCores(provedor: () -> CoresDoTeclado) {
        provedorDeCores = provedor
    }

    /** Monta a linha do cabeçalho; as subclasses acrescentam o título e os botões delas. */
    protected open fun construirCabecalho(): View {
        val cabecalho = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(4), 0)
        }
        val titulo = TextView(context).apply {
            text = tituloDoCabecalho()
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        cabecalho.addView(titulo, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val fechar = TextView(context).apply {
            text = "✕"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            isClickable = true
            contentDescription = context.getString(R.string.panel_close)
            setOnClickListener { aoEvento?.invoke(EventoDePainel.FecharPainel) }
            setPadding(dp(12), 0, dp(12), 0)
        }
        cabecalho.addView(fechar, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        return cabecalho
    }

    protected abstract fun tituloDoCabecalho(): String

    /** Reconstrói o corpo; chamado ao abrir e sempre que a consulta muda. */
    protected abstract fun reconstruirCorpo()

    override val view: View get() = this

    /** Reaplica a paleta sem reiniciar o que o usuário estava fazendo (busca, consulta). */
    fun atualizarCores() {
        aplicarCores()
        reconstruirCorpo()
    }

    override fun aoAbrir() {
        aplicarCores()
        reconstruirCorpo()
    }

    override fun aoFechar() {
        consulta = ""
    }

    protected fun aplicarCores() {
        val c = cores
        raiz.setBackgroundColor(c.fundoDoPainel)
        corpo.setBackgroundColor(c.fundoDoPainel)
        for (i in 0 until raiz.childCount) {
            ((raiz.getChildAt(i) as? LinearLayout)?.getChildAt(0) as? TextView)?.setTextColor(c.textoDoPainel)
        }
    }

    // ------------------------------------------------------------------ auxiliares

    protected fun linha(texto: String, secundario: String? = null, negrito: Boolean = false): LinearLayout {
        val c = cores
        val linha = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isClickable = true
            isFocusable = true
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(c.fundoDaTecla)
            }
        }
        val titulo = TextView(context).apply {
            this.text = texto
            setTextColor(c.textoDoPainel)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif", if (negrito) Typeface.BOLD else Typeface.NORMAL)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        linha.addView(titulo)
        if (!secundario.isNullOrBlank()) {
            val sub = TextView(context).apply {
                this.text = secundario
                setTextColor(c.textoSecundarioDoPainel)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12.5f)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            linha.addView(sub)
        }
        val lp = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(6)
        linha.layoutParams = lp
        return linha
    }

    protected fun mensagemVazia(mensagem: String): TextView = TextView(context).apply {
        text = mensagem
        setTextColor(cores.textoSecundarioDoPainel)
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(24), dp(16), dp(24))
    }

    protected fun dp(valor: Int): Int = (valor * densidade + 0.5f).toInt()

    protected fun substituirCorpo(views: List<View>) {
        corpo.removeAllViews()
        for (v in views) corpo.addView(v)
        corpo.requestLayout()
    }
}

/** Comandos que o usuário pode disparar direto do teclado. */
class VistaDoPainelDeComandos(
    context: Context,
    private val repositorio: RepositorioDeComandos,
    private val provedorDePrefixo: () -> String
) : VistaDePainelSimples(context), DestinoDeTextoDoPainel {

    private var buscaAtiva = false

    /** Cópias do texto do próprio usuário: nunca mostradas sobre campo de senha/e-mail/número. */
    override val expoeDadosDoUsuario: Boolean get() = true

    override fun tituloDoCabecalho(): String = context.getString(R.string.panel_commands_title)

    override fun construirCabecalho(): View {
        val cabecalho = super.construirCabecalho() as LinearLayout
        // Insere o campo de busca antes do botão de fechar.
        campoDeBusca.apply {
            setTextColor(cores.textoDoPainel)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            hint = context.getString(R.string.panel_commands_search)
            isClickable = true
            isFocusable = false
            setOnClickListener { ativarBusca(true) }
        }
        val lp = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        cabecalho.addView(campoDeBusca, 1, lp)
        return cabecalho
    }

    private fun ativarBusca(ativa: Boolean) {
        buscaAtiva = ativa
        if (!ativa) {
            consulta = ""
            campoDeBusca.text = ""
            campoDeBusca.hint = context.getString(R.string.panel_commands_search)
        } else {
            campoDeBusca.text = ""
            campoDeBusca.hint = ""
        }
        reconstruirCorpo()
    }

    override fun aoAbrir() {
        super.aoAbrir()
        ativarBusca(false)
    }

    override fun reconstruirCorpo() {
        val todos = repositorio.comandos.value
        val filtrados = if (consulta.isBlank()) {
            todos.sortedWith(
                compareByDescending<Comando> { it.favorito }
                    .thenByDescending { it.ativo }
                    .thenBy { it.nome.lowercase() }
            )
        } else {
            todos.filter { BuscaDeTexto.corresponde(consulta, it.nome, it.gatilho, it.corpo) }
        }
        val views = ArrayList<View>(filtrados.size + 2)
        if (filtrados.isEmpty()) {
            views.add(mensagemVazia(context.getString(R.string.panel_commands_empty)))
            val gerenciar = TextView(context).apply {
                text = context.getString(R.string.panel_commands_manage)
                setTextColor(cores.destaque)
                gravity = Gravity.CENTER
                isClickable = true
                setPadding(dp(12), dp(8), dp(12), dp(16))
                setOnClickListener { aoEvento?.invoke(EventoDePainel.AbrirGerenciadorDeComandos) }
            }
            views.add(gerenciar)
        }
        val prefixo = provedorDePrefixo()
        for (comando in filtrados.take(80)) {
            val previa = comando.corpo.replace('\n', ' ').take(70)
            val linhaDoComando = linha("$prefixo${comando.gatilho}", "${comando.nomeDeExibicao} · $previa", negrito = comando.favorito)
            linhaDoComando.isEnabled = comando.ativo
            linhaDoComando.alpha = if (comando.ativo) 1f else 0.45f
            linhaDoComando.setOnClickListener {
                if (comando.ativo) aoEvento?.invoke(EventoDePainel.ExpandirComando(comando))
            }
            views.add(linhaDoComando)
        }
        if (filtrados.isNotEmpty()) {
            val gerenciar = TextView(context).apply {
                text = context.getString(R.string.panel_commands_manage)
                setTextColor(cores.destaque)
                gravity = Gravity.CENTER
                isClickable = true
                setPadding(dp(12), dp(10), dp(12), dp(16))
                setOnClickListener { aoEvento?.invoke(EventoDePainel.AbrirGerenciadorDeComandos) }
            }
            views.add(gerenciar)
        }
        substituirCorpo(views)
    }

    // ---- DestinoDeTextoDoPainel: as teclas pertencem ao campo de busca enquanto ele está ativo ----

    override val aceitaTexto: Boolean get() = buscaAtiva

    override fun iniciarEntrada(): Boolean {
        if (!buscaAtiva) ativarBusca(true)
        return true
    }

    override fun aoTexto(texto: String): Boolean {
        if (!buscaAtiva || texto.isEmpty()) return false
        consulta += texto
        campoDeBusca.text = consulta
        reconstruirCorpo()
        return true
    }

    override fun aoApagar(): Boolean {
        if (!buscaAtiva) return false
        if (consulta.isEmpty()) {
            ativarBusca(false)
            return true
        }
        consulta = consulta.dropLast(1)
        campoDeBusca.text = consulta
        reconstruirCorpo()
        return true
    }

    override fun aoEnter(): Boolean {
        if (!buscaAtiva) return false
        ativarBusca(false)
        return true
    }

    override fun moverCursor(delta: Int): Boolean = false
}

/** Textos copiados recentemente, guardados só na memória desta sessão do teclado. */
class VistaDoPainelDeCopias(
    context: Context,
    private val areaDeTransferencia: AreaDeTransferencia
) : VistaDePainelSimples(context) {

    override fun tituloDoCabecalho(): String = context.getString(R.string.panel_clipboard_title)

    override fun construirCabecalho(): View {
        val cabecalho = super.construirCabecalho() as LinearLayout
        val limpar = TextView(context).apply {
            text = context.getString(R.string.panel_clipboard_clear)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            isClickable = true
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener {
                areaDeTransferencia.limpar()
                reconstruirCorpo()
            }
        }
        cabecalho.addView(limpar, 1, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        return cabecalho
    }

    override fun aoAbrir() {
        // Ler a área de transferência é uma ação explícita do usuário: só acontece quando o painel
        // abre. A vigilância começa aqui, não quando o teclado aparece (docs/PRIVACY.md).
        areaDeTransferencia.iniciarObservacao()
        super.aoAbrir()
    }

    override fun aoFechar() {
        areaDeTransferencia.pararObservacao()
        super.aoFechar()
    }

    override fun reconstruirCorpo() {
        val itens = areaDeTransferencia.itens.value
        if (itens.isEmpty()) {
            substituirCorpo(listOf(mensagemVazia(context.getString(R.string.panel_clipboard_empty))))
            return
        }
        val views = ArrayList<View>(itens.size)
        for (item in itens) {
            val previa = item.texto.replace('\n', ' ').take(120)
            val linhaDoItem = linha(previa, context.getString(R.string.panel_clipboard_paste))
            linhaDoItem.setOnClickListener { aoEvento?.invoke(EventoDePainel.InserirTexto(item.texto)) }
            linhaDoItem.setOnLongClickListener {
                areaDeTransferencia.remover(ItemCopiado(item.texto, item.instante))
                reconstruirCorpo()
                true
            }
            views.add(linhaDoItem)
        }
        substituirCorpo(views)
    }
}

/** Folha de ferramentas: atalhos para os recursos que não precisam de tecla própria. */
class VistaDoPainelDeFerramentas(context: Context) : VistaDePainelSimples(context) {

    override fun tituloDoCabecalho(): String = context.getString(R.string.panel_tools_title)

    override fun reconstruirCorpo() {
        val entradas = mutableListOf<Pair<String, () -> Unit>>()
        entradas += context.getString(R.string.panel_tools_commands) to { aoEvento?.invoke(EventoDePainel.AbrirGerenciadorDeComandos) }
        entradas += context.getString(R.string.panel_tools_clipboard) to { aoEvento?.invoke(EventoDePainel.AbrirPainelDeCopias) }
        entradas += context.getString(R.string.panel_tools_emoji) to { aoEvento?.invoke(EventoDePainel.AbrirPainelDeEmoji) }
        entradas += context.getString(R.string.panel_tools_settings) to { aoEvento?.invoke(EventoDePainel.AbrirConfiguracoes) }
        entradas += context.getString(R.string.strip_blur) to { aoEvento?.invoke(EventoDePainel.EsconderTeclado) }

        val views = entradas.map { (rotulo, acao) ->
            linha(rotulo).apply { setOnClickListener { acao() } }
        }
        substituirCorpo(views)
    }

    override fun aoAbrir() = super.aoAbrir()
}
