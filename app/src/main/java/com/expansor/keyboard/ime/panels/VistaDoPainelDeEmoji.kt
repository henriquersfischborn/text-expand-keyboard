package com.expansor.keyboard.ime.panels

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.OverScroller
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import com.expansor.keyboard.R
import com.expansor.keyboard.core.emoji.CategoriaDeEmoji
import com.expansor.keyboard.core.emoji.EstadoDeCargaDeEmoji
import com.expansor.keyboard.core.emoji.RepositorioDeEmoji
import com.expansor.keyboard.core.model.PaletaDeDestaque
import com.expansor.keyboard.core.text.BuscaDeTexto
import com.expansor.keyboard.ime.keyboard.CoresDoTeclado
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * O painel de emoji: um campo de busca, as abas de categoria e uma grade de emoji que vive dentro
 * da janela do IME.
 *
 * O campo de busca é um [TextView], nunca um `EditText`: um campo de texto dentro da janela do IME
 * não tem método de entrada próprio e jamais receberia uma tecla. O campo é comandado
 * exclusivamente por meio de [DestinoDeTextoDoPainel] — enquanto [aceitaTexto] é true o teclado
 * encaminha cada tecla para cá, de modo que o que o usuário digita para filtrar emoji nunca vaza
 * para o aplicativo de destino.
 *
 * Com a grade à mostra as teclas **não** aparecem: o painel ocupa a área inteira do teclado e o
 * usuário vê só emojis ([usaAsTeclas]). Tocar no campo de busca chama as teclas de volta — e só
 * então a área se divide, com o painel acima delas.
 *
 * Layout, de cima para baixo: o campo de busca (com a ação de fechar), as abas de categoria e uma
 * grade de 8 colunas desenhada no canvas. A grade desenha apenas as linhas visíveis — nenhuma view
 * filha por emoji — então rolar mil glifos custa um único `onDraw` de uma dúzia de trechos de texto.
 *
 * O catálogo em si vive em [RepositorioDeEmoji]: ele interpreta `assets/emoji/emojis.json` uma vez,
 * fora da thread principal, e o painel apenas observa [RepositorioDeEmoji.state].
 */
class VistaDoPainelDeEmoji(
    context: Context,
    private val repositorio: RepositorioDeEmoji,
    private val provedorDeCores: () -> CoresDoTeclado = { CoresDoTeclado.escura(PaletaDeDestaque.MENTA) }
) : LinearLayout(context), PainelDoTeclado, DestinoDeTextoDoPainel {

    private var aoEvento: ((EventoDePainel) -> Unit)? = null

    private val cores: CoresDoTeclado get() = provedorDeCores()
    private val densidade: Float get() = resources.displayMetrics.density

    private val campoDeBusca = TextView(context)
    private val rolagemDasPastilhas = HorizontalScrollView(context)
    private val linhaDePastilhas = LinearLayout(context)
    private val grade = GradeDeEmoji(context)

    /** As abas como existem agora: a aba "Recentes" é implícita e vem primeiro. */
    private var abas: List<CategoriaDeEmoji> = emptyList()

    /** 0 = "Recentes", 1..[abas].size = `abas[índice - 1]`. */
    private var abaSelecionada: Int = ABA_DE_RECENTES

    /** Enquanto nada for escolhido, o painel abre em Recentes quando existe histórico. */
    private var abrirEmRecentesPendente = true

    /**
     * True enquanto as teclas do teclado pertencem ao campo de busca (veja [aceitaTexto]).
     *
     * É o mesmo booleano que decide se as teclas aparecem na tela ([usaAsTeclas]): com a grade à
     * mostra as teclas somem, para o usuário ver só os emojis, e voltam quando ele toca no campo de
     * busca — sem elas não haveria como digitar o filtro (um `EditText` dentro da janela do IME não
     * tem método de entrada próprio, BUG-030).
     *
     * Toda transição avisa o IME, que redistribui teclas e painel **sem** reabrir o painel: reabrir
     * apagaria a consulta que está sendo digitada (BUG-037).
     */
    private var modoDeBusca = false
        set(value) {
            if (field == value) return
            field = value
            aoEvento?.invoke(EventoDePainel.RecalcularLayoutDoPainel)
        }

    /** O filtro digitado até agora. Sobrevive ao Enter: os resultados ficam na tela. */
    private var consulta = ""

    /** True quando a grade deve mostrar os resultados de [consulta] em vez da aba selecionada. */
    private var mostrandoResultados = false

    /** Amortece o filtro: o campo mostra cada caractere na hora, a grade acompanha depois. */
    private val tarefaDeBusca = Runnable { aplicarBusca() }

    /** Coleta o estado de carga; só está viva enquanto o painel está aberto. */
    private val escopoDoPainel = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tarefaDeEstado: Job? = null

    init {
        orientation = VERTICAL
        addView(construirCabecalho(), LayoutParams(LayoutParams.MATCH_PARENT, dp(CABECALHO_DP)))
        rolagemDasPastilhas.isHorizontalScrollBarEnabled = false
        rolagemDasPastilhas.addView(
            linhaDePastilhas,
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
        )
        addView(rolagemDasPastilhas, LayoutParams(LayoutParams.MATCH_PARENT, dp(PASTILHAS_DP)))
        addView(grade, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    // ------------------------------------------------------------------ API pública

    fun definirTratadorDeEvento(tratador: (EventoDePainel) -> Unit) {
        aoEvento = tratador
    }

    override val view: View get() = this

    /**
     * Com a grade à mostra o painel toma a coluna do teclado inteira — barra de ícones e faixa de
     * sugestões inclusive —, para a grade render quase cinco fileiras em vez das três de antes.
     * Durante a busca as teclas voltam e ele se recolhe à banda acima delas.
     */
    override val ocupaAColunaInteira: Boolean get() = !usaAsTeclas

    /** Relê o tema; chame quando a paleta mudar com o painel aberto. */
    fun atualizarCores() {
        aplicarCores()
        reconstruirPastilhas()
        atualizarCampoDeBusca()
        grade.invalidate()
    }

    /**
     * Quantos pixels a grade já rolou — usado pelos testes instrumentados para provar que o arrasto
     * para cima move a lista (e não só que a árvore de acessibilidade mudou).
     */
    fun rolagemDaGradeParaTestes(): Int = grade.scrollY

    /** A fileira que está no topo da grade: o que o usuário vê muda quando ela rola. */
    fun fileiraDoTopoParaTestes(): Int = grade.fileiraDoTopo()

    // ------------------------------------------------------------------ ciclo de vida

    override fun aoAbrir() {
        modoDeBusca = false
        removeCallbacks(tarefaDeBusca)
        consulta = ""
        mostrandoResultados = false
        abaSelecionada = ABA_DE_RECENTES
        abrirEmRecentesPendente = true
        abas = repositorio.categorias()
        aplicarCores()
        reconstruirPastilhas()
        atualizarCampoDeBusca()

        tarefaDeEstado?.cancel()
        tarefaDeEstado = escopoDoPainel.launch {
            repositorio.estado.collect { aoMudarEstadoDeCarga(it) }
        }
        // Idempotente e barato: só dispara a interpretação em segundo plano na primeira vez.
        repositorio.preCarregar()
        aoMudarEstadoDeCarga(repositorio.estado.value)
    }

    override fun aoFechar() {
        tarefaDeEstado?.cancel()
        tarefaDeEstado = null
        modoDeBusca = false
        removeCallbacks(tarefaDeBusca)
        consulta = ""
        mostrandoResultados = false
        grade.glifos = emptyList()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        tarefaDeEstado?.cancel()
        tarefaDeEstado = null
    }

    // ------------------------------------------------------------------ estado de carga

    private fun aoMudarEstadoDeCarga(estado: EstadoDeCargaDeEmoji) {
        abas = if (estado is EstadoDeCargaDeEmoji.Pronto) repositorio.categorias() else emptyList()
        if (abaSelecionada != ABA_DE_RECENTES && abaSelecionada > abas.size) abaSelecionada = ABA_DE_RECENTES
        if (abrirEmRecentesPendente && estado is EstadoDeCargaDeEmoji.Pronto) {
            abrirEmRecentesPendente = false
            abaSelecionada = if (repositorio.recentes().isEmpty() || abas.isEmpty()) {
                if (abas.isEmpty()) ABA_DE_RECENTES else PRIMEIRA_ABA_DE_CATEGORIA
            } else {
                ABA_DE_RECENTES
            }
        }
        reconstruirPastilhas()
        atualizarGrade()
    }

    // ------------------------------------------------------------------ cabeçalho

    private fun construirCabecalho(): View {
        val cabecalho = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(2), dp(2), dp(2))
        }
        campoDeBusca.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            isSingleLine = true
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(8), 0)
            setOnClickListener { ativarBusca() }
            // Nunca é alvo de foco: esta view existe só para *mostrar* o que o destino recebe.
            isFocusable = false
            isFocusableInTouchMode = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        cabecalho.addView(campoDeBusca, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

        val fechar = TextView(context).apply {
            text = "✕"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            contentDescription = context.getString(R.string.panel_close)
            setOnClickListener { aoEvento?.invoke(EventoDePainel.FecharPainel) }
            isFocusable = false
            setPadding(dp(10), 0, dp(10), 0)
        }
        cabecalho.addView(fechar, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        return cabecalho
    }

    private fun reconstruirPastilhas() {
        linhaDePastilhas.removeAllViews()
        linhaDePastilhas.setPadding(dp(4), dp(2), dp(4), dp(2))
        adicionarPastilha(
            context.getString(R.string.emoji_cat_recents),
            ativa = abaSelecionada == ABA_DE_RECENTES
        ) { selecionarAba(ABA_DE_RECENTES) }
        for ((indice, categoria) in abas.withIndex()) {
            adicionarPastilha(rotuloDe(categoria), ativa = abaSelecionada == indice + 1) {
                selecionarAba(indice + 1)
            }
        }
    }

    /**
     * O rótulo da aba vem das nossas strings, não do asset: o `label` do asset é uma única string
     * em pt-BR, enquanto o painel precisa acompanhar o idioma da interface do teclado.
     */
    private fun rotuloDe(categoria: CategoriaDeEmoji): String {
        val id = BuscaDeTexto.normalizar(categoria.identificador)
        val resId = when (id) {
            "carinhas", "faces", "smileys" -> R.string.emoji_cat_faces
            "pessoas", "people", "gestos", "hands" -> R.string.emoji_cat_people
            "animais", "animals", "natureza", "nature" -> R.string.emoji_cat_nature
            "comidas", "food", "bebidas" -> R.string.emoji_cat_food
            "atividades", "activity", "esportes" -> R.string.emoji_cat_activity
            "viagem", "travel", "lugares", "places" -> R.string.emoji_cat_travel
            "objetos", "objects" -> R.string.emoji_cat_objects
            "simbolos", "symbols" -> R.string.emoji_cat_symbols
            "bandeiras", "flags" -> R.string.emoji_cat_flags
            else -> 0
        }
        return if (resId != 0) context.getString(resId) else categoria.rotulo.ifEmpty { categoria.identificador }
    }

    private fun adicionarPastilha(rotulo: String, ativa: Boolean, aoClicar: () -> Unit) {
        val c = cores
        val pastilha = TextView(context).apply {
            text = rotulo
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(if (ativa) c.destaque else c.textoSecundarioDoPainel)
            typeface = Typeface.create(
                if (ativa) "sans-serif-medium" else "sans-serif",
                Typeface.NORMAL
            )
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = fundoArredondado(
                preenchimento = if (ativa) comAlfa(c.destaque, 0.16f) else Color.TRANSPARENT,
                contorno = if (ativa) comAlfa(c.destaque, 0.35f) else 0
            )
            setOnClickListener { aoClicar() }
            isClickable = true
        }
        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        lp.rightMargin = dp(4)
        lp.gravity = Gravity.CENTER_VERTICAL
        linhaDePastilhas.addView(pastilha, lp)
    }

    // ------------------------------------------------------------------ campo de busca

    private fun ativarBusca() {
        modoDeBusca = true
        mostrandoResultados = consulta.isNotEmpty()
        atualizarCampoDeBusca()
        if (mostrandoResultados) atualizarGrade()
    }

    /** Sai da busca; a grade volta para a aba selecionada. */
    private fun sairDaBusca(limparConsulta: Boolean) {
        modoDeBusca = false
        removeCallbacks(tarefaDeBusca)
        if (limparConsulta) consulta = ""
        mostrandoResultados = consulta.isNotEmpty()
        atualizarCampoDeBusca()
        atualizarGrade()
    }

    /**
     * O campo mostra a consulta mais um cursor enquanto as teclas pertencem a ele. O cursor é um
     * caractere comum de propósito: não existe editor aqui para posicionar um cursor de verdade.
     */
    private fun atualizarCampoDeBusca() {
        val c = cores
        val hint = context.getString(R.string.emoji_search_hint)
        campoDeBusca.hint = if (modoDeBusca) "" else hint
        campoDeBusca.text = when {
            modoDeBusca -> consultaVisivel() + CURSOR
            consulta.isNotEmpty() -> consultaVisivel()
            else -> ""
        }
        campoDeBusca.setTextColor(if (modoDeBusca) c.textoDoPainel else c.textoSecundarioDoPainel)
        campoDeBusca.setHintTextColor(c.textoSecundarioDoPainel)
        campoDeBusca.background = fundoArredondado(
            preenchimento = if (modoDeBusca) comAlfa(c.destaque, 0.10f) else 0,
            contorno = if (modoDeBusca) c.destaque else comAlfa(c.bordaDaTecla, 0.75f),
            larguraDoContornoDp = if (modoDeBusca) 1.4f else 1f
        )
        campoDeBusca.contentDescription = if (consulta.isEmpty()) hint else consulta
    }

    /**
     * O final da consulta, para o cursor nunca sair rolando do campo: o campo é de uma linha só e
     * um filtro longo esconderia o caractere que o usuário acabou de digitar.
     */
    private fun consultaVisivel(): String =
        if (consulta.length <= MAXIMO_DE_CARACTERES_NO_CAMPO) consulta else RETICENCIAS + consulta.takeLast(MAXIMO_DE_CARACTERES_NO_CAMPO)

    private fun agendarBusca() {
        removeCallbacks(tarefaDeBusca)
        postDelayed(tarefaDeBusca, ATRASO_DA_BUSCA_MS)
    }

    private fun aplicarBusca() {
        mostrandoResultados = consulta.isNotEmpty()
        atualizarGrade()
    }

    // ------------------------------------------------------------------ conteúdo da grade

    private fun selecionarAba(tab: Int) {
        // Tocar numa aba devolve as teclas para o aplicativo.
        abaSelecionada = tab
        abrirEmRecentesPendente = false
        modoDeBusca = false
        removeCallbacks(tarefaDeBusca)
        consulta = ""
        mostrandoResultados = false
        reconstruirPastilhas()
        atualizarCampoDeBusca()
        atualizarGrade()
        grade.rolarAoTopo()
    }

    private fun atualizarGrade() {
        val estado = repositorio.estado.value
        if (estado !is EstadoDeCargaDeEmoji.Pronto) {
            grade.glifos = emptyList()
            grade.mensagemVazia = when (estado) {
                is EstadoDeCargaDeEmoji.Falhou -> context.getString(R.string.emoji_empty_failed)
                else -> context.getString(R.string.emoji_empty_loading)
            }
            return
        }
        when {
            mostrandoResultados && consulta.isNotEmpty() -> {
                grade.glifos = repositorio.buscar(consulta)
                grade.mensagemVazia = context.getString(R.string.emoji_empty_search)
            }
            abaSelecionada == ABA_DE_RECENTES -> {
                grade.glifos = repositorio.recentes()
                grade.mensagemVazia = context.getString(R.string.emoji_empty_recents)
            }
            else -> {
                val categoria = abas.getOrNull(abaSelecionada - PRIMEIRA_ABA_DE_CATEGORIA)
                grade.glifos = categoria?.emojis?.map { it.emoji } ?: emptyList()
                grade.mensagemVazia = ""
            }
        }
    }

    private fun escolherEmoji(glifo: String) {
        // O emoji vai para o documento; o painel permanece aberto para uma série precisar de uma única abertura.
        modoDeBusca = false
        removeCallbacks(tarefaDeBusca)
        atualizarCampoDeBusca()
        repositorio.registrarRecente(glifo)
        abrirEmRecentesPendente = false
        if (!mostrandoResultados && abaSelecionada == ABA_DE_RECENTES) atualizarGrade() // os recentes se reordenam ao vivo
        aoEvento?.invoke(EventoDePainel.InserirTexto(glifo, manterPainelAberto = true))
    }

    /** O TalkBack lê o nome do emoji no catálogo em vez do glifo cru. */
    private fun descrever(glifo: String): String {
        val nomeDoEmoji = repositorio.entradaDe(glifo)?.nome.orEmpty()
        return if (nomeDoEmoji.isEmpty()) glifo else context.getString(R.string.emoji_insert_desc, nomeDoEmoji)
    }

    private fun aplicarCores() {
        val c = cores
        setBackgroundColor(c.fundoDoPainel)
        rolagemDasPastilhas.setBackgroundColor(c.fundoDoPainel)
        grade.invalidate()
    }

    // ------------------------------------------------------------------ DestinoDeTextoDoPainel

    /** True apenas enquanto o campo de busca possui as teclas: o IME pergunta isso a cada tecla. */
    override val aceitaTexto: Boolean get() = modoDeBusca

    /**
     * As teclas só aparecem durante a busca. Com a grade à mostra o painel toma a área inteira do
     * teclado e o usuário vê só emojis — que é como o dono pediu o seletor.
     */
    override val usaAsTeclas: Boolean get() = modoDeBusca

    /**
     * A primeira letra digitada com a grade à mostra destina-se ao campo de busca: as teclas estão
     * visíveis por baixo deste painel, então nunca podem cair no aplicativo.
     */
    override fun iniciarEntrada(): Boolean {
        if (modoDeBusca) return true
        ativarBusca()
        return true
    }

    override fun aoTexto(texto: String): Boolean {
        if (!modoDeBusca || texto.isEmpty()) return false
        consulta += texto
        mostrandoResultados = true
        atualizarCampoDeBusca()
        agendarBusca()
        return true
    }

    override fun aoApagar(): Boolean {
        if (!modoDeBusca) return false
        removeCallbacks(tarefaDeBusca)
        if (consulta.isEmpty()) {
            // Nada a apagar: sai da busca e devolve a grade.
            sairDaBusca(limparConsulta = false)
            return true
        }
        consulta = consulta.dropLast(1)
        if (consulta.isEmpty()) {
            sairDaBusca(limparConsulta = false)
        } else {
            mostrandoResultados = true
            atualizarCampoDeBusca()
            atualizarGrade()
        }
        return true
    }

    override fun aoEnter(): Boolean {
        if (!modoDeBusca) return false
        removeCallbacks(tarefaDeBusca)
        modoDeBusca = false
        mostrandoResultados = consulta.isNotEmpty()
        atualizarCampoDeBusca()
        atualizarGrade() // os resultados ficam na tela até uma aba ser escolhida
        return true
    }

    override fun moverCursor(delta: Int): Boolean = false

    // ------------------------------------------------------------------ auxiliares

    private fun fundoArredondado(
        preenchimento: Int,
        contorno: Int,
        larguraDoContornoDp: Float = 1f
    ): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(9).toFloat()
        setColor(preenchimento)
        if (Color.alpha(contorno) != 0) setStroke(dp(larguraDoContornoDp).coerceAtLeast(1), contorno)
    }

    private fun comAlfa(color: Int, fraction: Float): Int = Color.argb(
        (255 * fraction).toInt().coerceIn(0, 255),
        Color.red(color),
        Color.green(color),
        Color.blue(color)
    )

    private fun dp(value: Int): Int = (value * densidade + 0.5f).toInt()

    private fun dp(value: Float): Int = (value * densidade + 0.5f).toInt()

    // ------------------------------------------------------------------ a grade

    /**
     * Grade de emoji no canvas: 8 colunas, células quadradas, rolagem interna com arremesso e
     * prévia por pressionamento longo.
     *
     * Ela é uma única [View] pelo mesmo motivo que
     * [com.expansor.keyboard.ime.keyboard.VistaDoTeclado] é uma: centenas de views filhas
     * custariam uma passagem de layout e um nó de desenho cada, e a grade precisa continuar
     * responsiva sob um dedo rápido.
     */
    private inner class GradeDeEmoji(context: Context) : View(context) {

        var glifos: List<String> = emptyList()
            set(value) {
                field = value
                rolador.forceFinished(true)
                scrollTo(0, 0)
                indicePressionado = -1
                indiceDaPrevia = -1
                invalidarGrade()
            }

        var mensagemVazia: String = ""
            set(value) {
                field = value
                invalidate()
            }

        private val tintaDoGlifo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        private val tintaDaCelula = Paint(Paint.ANTI_ALIAS_FLAG)
        private val tintaVazia = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        private val retanguloDaCelula = RectF()
        private val retanguloDePintura = RectF()

        private val rolador = OverScroller(context)
        private val toleranciaDeToque = ViewConfiguration.get(context).scaledTouchSlop
        private val velocidadeMinimaDeArremesso = ViewConfiguration.get(context).scaledMinimumFlingVelocity
        private val velocidadeMaximaDeArremesso = ViewConfiguration.get(context).scaledMaximumFlingVelocity

        private var indicePressionado = -1
        private var indiceDaPrevia = -1
        private var xInicial = 0f
        private var yInicial = 0f
        private var ultimoY = 0f
        private var rolando = false
        private var rastreadorDeVelocidade: VelocityTracker? = null

        private val tarefaDePressionamentoLongo = Runnable { iniciarPrevia() }

        private val densidadeDaVista: Float get() = resources.displayMetrics.density
        private val margemLateral: Float get() = MARGEM_LATERAL_DP * densidadeDaVista

        private val assistenteDeToque = object : ExploreByTouchHelper(this@GradeDeEmoji) {
            override fun getVirtualViewAt(x: Float, y: Float): Int {
                val indice = indiceEm(x, y)
                return if (indice >= 0) indice else HOST_ID
            }

            override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
                if (glifos.isEmpty()) return
                val cell = tamanhoDaCelula()
                if (cell <= 0f) return
                val primeiraLinha = max(0, (scrollY / cell).toInt())
                val ultimaLinha = min(quantidadeDeLinhas() - 1, ((scrollY + height) / cell).toInt())
                for (linha in primeiraLinha..ultimaLinha) {
                    for (coluna in 0 until COLUNAS) {
                        val indice = linha * COLUNAS + coluna
                        if (indice < glifos.size) virtualViewIds.add(indice)
                    }
                }
            }

            override fun onPopulateNodeForVirtualView(
                virtualViewId: Int,
                node: AccessibilityNodeInfoCompat
            ) {
                val glifo = glifos.getOrNull(virtualViewId)
                if (glifo == null) {
                    node.contentDescription = ""
                    node.setBoundsInParent(Rect(0, 0, 1, 1))
                    return
                }
                node.contentDescription = descrever(glifo)
                node.className = "android.widget.Button"
                node.isClickable = true
                node.isFocusable = true
                node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
                limitesDaCelula(virtualViewId, retanguloDaCelula)
                val bounds = Rect()
                retanguloDaCelula.round(bounds)
                bounds.offset(0, -scrollY)
                node.setBoundsInParent(bounds)
            }

            override fun onPerformActionForVirtualView(
                virtualViewId: Int,
                action: Int,
                arguments: Bundle?
            ): Boolean {
                if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
                escolherEm(virtualViewId)
                sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_CLICKED)
                return true
            }
        }

        override fun onFocusChanged(
            gainFocus: Boolean,
            direction: Int,
            previouslyFocusedRect: Rect?
        ) {
            super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
            assistenteDeToque.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        }

        override fun dispatchHoverEvent(event: MotionEvent): Boolean =
            assistenteDeToque.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        init {
            isClickable = true
            isFocusable = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            ViewCompat.setAccessibilityDelegate(this, assistenteDeToque)
        }

        // ---------------------------------------------------------- geometria

        private fun tamanhoDaCelula(): Float {
            val available = width - 2 * margemLateral
            return if (available <= 0f) 0f else available / COLUNAS
        }

        private fun quantidadeDeLinhas(): Int {
            if (glifos.isEmpty()) return 0
            return ceil(glifos.size / COLUNAS.toFloat()).toInt()
        }

        private fun alturaDoConteudo(): Int = (quantidadeDeLinhas() * tamanhoDaCelula()).toInt()

        private fun limitesDaCelula(indice: Int, saida: RectF) {
            val cell = tamanhoDaCelula()
            val linha = indice / COLUNAS
            val coluna = indice % COLUNAS
            val left = margemLateral + coluna * cell
            val top = linha * cell
            saida.set(left, top, left + cell, top + cell)
        }

        /** Índice da primeira fileira desenhada — a que está no topo da grade visível. */
        fun fileiraDoTopo(): Int {
            val cell = tamanhoDaCelula()
            return if (cell <= 0f) 0 else (scrollY / cell).toInt()
        }

        /** Índice da célula sob o toque, levando em conta o deslocamento da rolagem. */
        private fun indiceEm(x: Float, y: Float): Int {
            val cell = tamanhoDaCelula()
            if (cell <= 0f) return -1
            val contentY = y + scrollY
            if (contentY < 0f) return -1
            val coluna = ((x - margemLateral) / cell).toInt()
            if (coluna < 0 || coluna >= COLUNAS) return -1
            val linha = (contentY / cell).toInt()
            val indice = linha * COLUNAS + coluna
            return if (indice in glifos.indices) indice else -1
        }

        override fun computeVerticalScrollRange(): Int = alturaDoConteudo()

        override fun computeVerticalScrollExtent(): Int = height

        override fun computeVerticalScrollOffset(): Int = scrollY

        fun rolarAoTopo() {
            rolador.forceFinished(true)
            scrollTo(0, 0)
            invalidate()
        }

        private fun rolagemMaxima(): Int = max(0, alturaDoConteudo() - height)

        private fun limitarRolagem() {
            val limit = rolagemMaxima()
            if (scrollY > limit) scrollTo(0, limit)
            if (scrollY < 0) scrollTo(0, 0)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            limitarRolagem()
        }

        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
            super.onScrollChanged(l, t, oldl, oldt)
            assistenteDeToque.invalidateRoot()
        }

        // ---------------------------------------------------------- desenho

        override fun onDraw(canvas: Canvas) {
            val c = cores
            val cell = tamanhoDaCelula()
            if (cell <= 0f) return
            if (glifos.isEmpty()) {
                desenharVazio(canvas, c)
                return
            }
            val primeiraLinha = max(0, (scrollY / cell).toInt())
            val ultimaLinha = min(quantidadeDeLinhas() - 1, ((scrollY + height) / cell).toInt())
            tintaDoGlifo.textSize = cell * PROPORCAO_DO_GLIFO
            val baseline = -(tintaDoGlifo.ascent() + tintaDoGlifo.descent()) / 2f
            for (linha in primeiraLinha..ultimaLinha) {
                for (coluna in 0 until COLUNAS) {
                    val indice = linha * COLUNAS + coluna
                    if (indice >= glifos.size) break
                    limitesDaCelula(indice, retanguloDaCelula)
                    if (indice == indicePressionado) {
                        tintaDaCelula.reset()
                        tintaDaCelula.isAntiAlias = true
                        tintaDaCelula.color = c.teclaPressionada
                        val inset = 2f * densidadeDaVista
                        retanguloDePintura.set(
                            retanguloDaCelula.left + inset,
                            retanguloDaCelula.top + inset,
                            retanguloDaCelula.right - inset,
                            retanguloDaCelula.bottom - inset
                        )
                        canvas.drawRoundRect(retanguloDePintura, cell * 0.18f, cell * 0.18f, tintaDaCelula)
                    }
                    tintaDoGlifo.color = c.textoDoPainel
                    canvas.drawText(
                        glifos[indice],
                        retanguloDaCelula.centerX(),
                        retanguloDaCelula.centerY() + baseline,
                        tintaDoGlifo
                    )
                }
            }
            desenharPrevia(canvas, c, cell)
        }

        private fun desenharVazio(canvas: Canvas, c: CoresDoTeclado) {
            if (mensagemVazia.isEmpty()) return
            tintaVazia.color = c.textoSecundarioDoPainel
            tintaVazia.textSize = 13.5f * densidadeDaVista
            canvas.drawText(
                mensagemVazia,
                width / 2f,
                height / 2f - (tintaVazia.ascent() + tintaVazia.descent()) / 2f,
                tintaVazia
            )
        }

        private fun desenharPrevia(canvas: Canvas, c: CoresDoTeclado, cell: Float) {
            if (indiceDaPrevia < 0) return
            val glifo = glifos.getOrNull(indiceDaPrevia) ?: return
            val size = cell * PROPORCAO_DA_PREVIA
            limitesDaCelula(indiceDaPrevia, retanguloDaCelula)
            var left = retanguloDaCelula.centerX() - size / 2f
            left = left.coerceIn(margemLateral, (width - margemLateral - size).coerceAtLeast(margemLateral))
            // Prefere acima do dedo, mas nunca fora da faixa visível.
            var top = retanguloDaCelula.top - size - 3f * densidadeDaVista
            if (top < scrollY) top = retanguloDaCelula.top
            val maxTop = scrollY + height - size
            if (maxTop > scrollY && top > maxTop) top = maxTop
            retanguloDePintura.set(left, top, left + size, top + size)

            tintaDaCelula.reset()
            tintaDaCelula.isAntiAlias = true
            tintaDaCelula.style = Paint.Style.FILL
            tintaDaCelula.color = c.fundoDoPopup
            canvas.drawRoundRect(retanguloDePintura, cell * 0.22f, cell * 0.22f, tintaDaCelula)
            tintaDaCelula.style = Paint.Style.STROKE
            tintaDaCelula.strokeWidth = 1f * densidadeDaVista
            tintaDaCelula.color = c.bordaDaTecla
            canvas.drawRoundRect(retanguloDePintura, cell * 0.22f, cell * 0.22f, tintaDaCelula)

            tintaDoGlifo.textSize = size * PROPORCAO_DO_GLIFO
            val baseline = -(tintaDoGlifo.ascent() + tintaDoGlifo.descent()) / 2f
            canvas.drawText(glifo, retanguloDePintura.centerX(), retanguloDePintura.centerY() + baseline, tintaDoGlifo)
        }

        override fun computeScroll() {
            if (rolador.computeScrollOffset()) {
                scrollTo(0, rolador.currY)
                postInvalidateOnAnimation()
            }
        }

        private fun invalidarGrade() {
            invalidate()
            if (isAttachedToWindow) assistenteDeToque.invalidateRoot()
        }

        // ---------------------------------------------------------- toque

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    rolador.forceFinished(true)
                    rastreadorDeVelocidade?.recycle()
                    rastreadorDeVelocidade = VelocityTracker.obtain().apply { addMovement(event) }
                    xInicial = event.x
                    yInicial = event.y
                    ultimoY = event.y
                    rolando = false
                    indiceDaPrevia = -1
                    indicePressionado = indiceEm(event.x, event.y)
                    if (indicePressionado >= 0) postDelayed(tarefaDePressionamentoLongo, ATRASO_DO_PRESSIONAMENTO_LONGO_MS)
                    invalidate()
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    rastreadorDeVelocidade?.addMovement(event)
                    val dy = event.y - yInicial
                    if (!rolando && abs(dy) > toleranciaDeToque && abs(dy) > abs(event.x - xInicial)) {
                        rolando = true
                        cancelarPressao()
                    }
                    if (rolando) {
                        scrollTo(0, (scrollY + (ultimoY - event.y)).toInt())
                        limitarRolagem()
                        ultimoY = event.y
                        invalidate()
                    }
                    return true
                }

                MotionEvent.ACTION_POINTER_UP -> {
                    return true
                }

                MotionEvent.ACTION_UP -> {
                    removeCallbacks(tarefaDePressionamentoLongo)
                    rastreadorDeVelocidade?.let { tracker ->
                        tracker.addMovement(event)
                        tracker.computeCurrentVelocity(1000, velocidadeMaximaDeArremesso.toFloat())
                        val vy = tracker.yVelocity
                        if (rolando && abs(vy) > velocidadeMinimaDeArremesso) arremessar(vy)
                    }
                    rastreadorDeVelocidade?.recycle()
                    rastreadorDeVelocidade = null
                    val previewed = indiceDaPrevia
                    val tapped = if (rolando) -1 else indicePressionado
                    indicePressionado = -1
                    indiceDaPrevia = -1
                    if (previewed >= 0) escolherEm(previewed) else if (tapped >= 0) escolherEm(tapped)
                    invalidate()
                    return true
                }

                MotionEvent.ACTION_CANCEL -> {
                    cancelarPressao()
                    rastreadorDeVelocidade?.recycle()
                    rastreadorDeVelocidade = null
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        private fun cancelarPressao() {
            removeCallbacks(tarefaDePressionamentoLongo)
            if (indicePressionado >= 0) indicePressionado = -1
            if (indiceDaPrevia >= 0) indiceDaPrevia = -1
            invalidate()
        }

        private fun iniciarPrevia() {
            if (rolando || indicePressionado < 0) return
            indiceDaPrevia = indicePressionado
            indicePressionado = -1
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            invalidate()
        }

        private fun arremessar(velocityY: Float) {
            val limit = rolagemMaxima()
            if (limit <= 0) return
            // O sinal é **negado**: `yVelocity` é a velocidade do dedo, e o dedo subindo (velocidade
            // negativa) empurra o conteúdo para cima, o que na posição de rolagem é para baixo (o
            // `scrollY` cresce). Passar `velocityY` direto fazia o arremesso correr ao contrário: a
            // lista subia com o dedo e voltava para o topo ao soltar — o "slider que não vai para
            // cima" que o dono relatou no seletor de emoji.
            rolador.fling(0, scrollY, 0, -velocityY.toInt(), 0, 0, 0, limit)
            postInvalidateOnAnimation()
        }

        private fun escolherEm(indice: Int) {
            val glifo = glifos.getOrNull(indice) ?: return
            escolherEmoji(glifo)
        }
    }

    private companion object {
        const val COLUNAS = 8
        const val MARGEM_LATERAL_DP = 4f
        const val PROPORCAO_DO_GLIFO = 0.62f
        const val PROPORCAO_DA_PREVIA = 2.2f
        const val CABECALHO_DP = 38
        const val PASTILHAS_DP = 34
        const val ABA_DE_RECENTES = 0
        const val PRIMEIRA_ABA_DE_CATEGORIA = 1
        const val ATRASO_DO_PRESSIONAMENTO_LONGO_MS = 380L
        const val ATRASO_DA_BUSCA_MS = 120L
        const val CURSOR = "|"
        const val RETICENCIAS = "…"
        const val MAXIMO_DE_CARACTERES_NO_CAMPO = 32
    }
}
