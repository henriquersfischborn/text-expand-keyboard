package com.expansor.keyboard.ime.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.util.SparseArray
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import com.expansor.keyboard.R
import kotlin.math.abs

/**
 * A superfície do teclado: uma única [View] personalizada que desenha toda a grade de teclas e
 * concentra todo o toque.
 *
 * Por que uma única view em vez de uma View por tecla: uma tecla digitada não pode custar mais do
 * que um redesenho de formas baratas. Sem hierarquia de views não há passagem de layout, não há
 * alocação por tecla e não há despacho de toque por filho — e é isso que impede um digitador
 * rápido de perder caracteres.
 *
 * A acessibilidade *não* se perde no caminho: o [ExploreByTouchHelper] publica um nó virtual por
 * tecla, então o TalkBack consegue focar, ler e ativar cada tecla, e o UiAutomator consegue achar
 * as teclas pela descrição de conteúdo delas.
 */
class VistaDoTeclado @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    interface Ouvinte {
        /** Um caractere (ou texto curto) foi digitado. */
        fun aoDigitarTexto(texto: String)

        /** Uma tecla de função foi pressionada. */
        fun aoTeclaEspecial(codigo: TeclaEspecial)

        /**
         * O dedo ficou parado no apagar tempo o bastante para a intenção deixar de ser "corrigir uma
         * letra": apague a palavra anterior inteira.
         */
        fun aoApagarPalavra()

        /** A barra de espaço foi arrastada; mova o cursor em [delta] caracteres. */
        fun aoMoverCursor(delta: Int)

        /** Uma tecla foi pressionada (o retorno de pressão é decidido pelas configurações do IME). */
        fun aoRetornoDePressao(ehTeclaDeFuncao: Boolean, ehRepeticao: Boolean)
    }

    // ------------------------------------------------------------------ configuração

    var ouvinte: Ouvinte? = null

    var cores: CoresDoTeclado = CoresDoTeclado.clara(com.expansor.keyboard.core.model.PaletaDeDestaque.MENTA)
        set(value) {
            field = value
            invalidate()
        }

    var modo: ModoDoTeclado = ModoDoTeclado.ALPHA
        private set

    var comShift: Boolean = false
        private set

    var travaDeMaiusculas: Boolean = false
        private set

    /**
     * O shift foi tocado e vale para o próximo caractere (sem travamento). Fica separado de
     * [comShift] porque a capitalização automática de início de frase também acende [comShift], e aí
     * um toque no shift não mudaria nada na tela: o usuário concluía que o toque não funcionou.
     */
    var shiftMomentaneo: Boolean = false
        private set

    var linhaDeNumeros: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            reconstruir()
        }
    var campoDeEmail: Boolean = false
    var campoDeUri: Boolean = false

    /** Configurações → "Emojis": false remove a tecla de emoji da linha de baixo. */
    var teclaDeEmojiAtiva: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            reconstruir()
        }
    var teclaEnter: DefinicaoDeTecla = LayoutsDoTeclado.teclaEnter(null)
        set(value) {
            field = value
            if (modo == ModoDoTeclado.ALPHA || modo == ModoDoTeclado.SYMBOLS_1 ||
                modo == ModoDoTeclado.SYMBOLS_2 || modo == ModoDoTeclado.NUMERIC
            ) {
                reconstruir()
            }
        }

    var mostrarPreviaDeTecla: Boolean = true
    var mostrarBordasDasTeclas: Boolean = true

    /** Escurece o teclado quando um painel está aberto (as teclas continuam visíveis, mas não tocáveis). */
    var interativa: Boolean = true
        set(value) {
            field = value
            if (!value) limparPressoes()
            invalidate()
        }

    // ------------------------------------------------------------------ geometria

    private var metricas: MetricasDoTeclado = MetricasDoTeclado.calcular(1, 1, 4, resources.displayMetrics.density)
    private var teclasPorLinha: List<List<DefinicaoDeTecla>> = emptyList()

    /**
     * Quem decide a tecla de um toque. É a mesma instância que o teste de JVM varre pixel a pixel,
     * então o que está testado é o código que roda de verdade.
     */
    private var detector: DetectorDeToque = DetectorDeToque(emptyList())

    /** Quando o apagar segurado troca de caractere para palavra (`CadenciaDeApagamento`). */
    private val cadencia = CadenciaDeApagamento()

    private val posicionadas = ArrayList<TeclaPosicionada>(64)

    private class TeclaPosicionada(
        val retangulo: RectF,
        val tecla: DefinicaoDeTecla,
        val linha: Int,
        val indice: Int
    )

    private val densidade: Float get() = resources.displayMetrics.density

    // Tintas reaproveitadas entre quadros (nenhuma alocação dentro de onDraw).
    private val tintaDaTecla = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tintaDoTexto = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private val tintaDaDica = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private val tintaDoIcone = Paint(Paint.ANTI_ALIAS_FLAG)

    /**
     * Arte do backspace. Decodificada uma vez, no primeiro desenho da tecla, e guardada: decodificar
     * bitmap dentro de `onDraw` seria uma alocação por quadro.
     */
    private val imagemDoBackspace: Bitmap? by lazy {
        runCatching {
            BitmapFactory.decodeResource(
                resources,
                R.drawable.ic_tecla_backspace,
                BitmapFactory.Options().apply { inScaled = false }
            )
        }.getOrNull()
    }
    private val tintaDoPopup = Paint(Paint.ANTI_ALIAS_FLAG)
    private val retanguloTemporario = RectF()

    /** Retângulo da tecla crescida pela folga do gesto. Reaproveitado: isto roda a cada `MOVE`. */
    private val retanguloComFolga = RectF()

    // ------------------------------------------------------------------ estado de pressão

    private class EstadoDoPonteiro(
        val id: Int,
        var indiceDaTecla: Int,
        val tecla: DefinicaoDeTecla,
        val xInicial: Float,
        val yInicial: Float
    ) {
        var cancelado = false
        var pressionamentoLongoDisparado = false
        var repeticaoIniciada = false
        var modoDeCursor = false
        var acumuladoDeCursor = 0f
        var ultimoXDoCursor = 0f

        /**
         * Quantos caracteres o modo cursor já moveu. Zero ao soltar significa que o gesto não moveu
         * nada, e então a tecla vale como um toque normal: sem isto, um deslize de 2 mm na barra de
         * espaço matava o espaço em silêncio (o modo cursor não insere texto).
         */
        var movimentosDeCursor = 0
    }

    private val ponteiros = SparseArray<EstadoDoPonteiro>()

    /** O ponteiro que está comandando o popup (acentos de pressionamento longo), ou -1. */
    private var identificadorDoPonteiroDoPopup = -1

    /** True quando o popup foi aberto por um leitor de tela em vez de um dedo. */
    private var popupAbertoPorAcessibilidade = false
    private var itensDoPopup: List<String> = emptyList()
    private var selecionadoNoPopup = -1
    private val retanguloDoPopup = RectF()
    private val retanguloDaTeclaDoPopup = RectF()

    /** Prévia simples da tecla (rótulo ampliado acima da tecla pressionada). */
    private var indiceDaPrevia = -1
    private val retanguloDaPrevia = RectF()

    private val tarefasDePressionamentoLongo = SparseArray<Runnable>()
    private val tarefasDeRepeticao = SparseArray<Runnable>()

    init {
        isClickable = true
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        reconstruir()
    }

    // ------------------------------------------------------------------ API pública

    /** Define o modo do layout; mantém o estado do shift coerente com o modo. */
    fun definirModo(novoModo: ModoDoTeclado) {
        if (modo == novoModo) return
        modo = novoModo
        if (novoModo != ModoDoTeclado.ALPHA) {
            comShift = false
            travaDeMaiusculas = false
            shiftMomentaneo = false
        }
        reconstruir()
    }

    fun definirShift(comShiftAgora: Boolean, travaAgora: Boolean, momentaneaAgora: Boolean) {
        if (comShift == comShiftAgora && travaDeMaiusculas == travaAgora &&
            shiftMomentaneo == momentaneaAgora
        ) {
            return
        }
        val rotulosEstavamComShift = comShift || travaDeMaiusculas
        comShift = comShiftAgora
        travaDeMaiusculas = travaAgora
        shiftMomentaneo = momentaneaAgora
        val rotulosEstaoComShift = comShift || travaDeMaiusculas
        // Os próprios rótulos vêm do layout (`LayoutsDoTeclado.letras(comShift = …)`), então uma
        // mudança de caixa precisa regerar a grade. Apenas invalidar deixava todas as teclas em
        // minúscula com o shift ligado — e a letra seguinte saía em maiúscula, sem aviso.
        if (rotulosEstavamComShift != rotulosEstaoComShift) reconstruir() else invalidate()
        assistenteDeToque.invalidateRoot()
    }

    fun solicitarReconstrucaoDoLayout() = reconstruir()

    /** Devolve as teclas atuais como (índice, descrição) — usado por testes e diagnóstico. */
    fun descricoesDasTeclas(): List<String> = posicionadas.map { descreverTecla(it.tecla) }

    // ------------------------------------------------------------------ layout

    private fun reconstruir() {
        teclasPorLinha = LayoutsDoTeclado.disposicao(
            modo = modo,
            comShift = comShift,
            linhaDeNumeros = linhaDeNumeros && modo == ModoDoTeclado.ALPHA,
            campoDeEmail = campoDeEmail,
            campoDeUri = campoDeUri,
            teclaEnter = teclaEnter,
            teclaDeEmoji = teclaDeEmojiAtiva
        )
        calcularGeometria()
        invalidate()
        if (ViewCompat.isAttachedToWindow(this)) assistenteDeToque.invalidateRoot()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        calcularGeometria()
    }

    private fun calcularGeometria() {
        val w = width
        val h = height
        if (w <= 0 || h <= 0 || teclasPorLinha.isEmpty()) return
        metricas = MetricasDoTeclado.calcular(w, h, teclasPorLinha.size, densidade)
        // A posição das teclas mora no detector: uma implementação só, compartilhada com o teste de
        // JVM. Antes esta aritmética era duplicada no teste, então um erro aqui não aparecia nele.
        detector = DetectorDeToque.construir(teclasPorLinha, metricas)
        posicionadas.clear()
        for (area in detector.areas) {
            posicionadas.add(
                TeclaPosicionada(
                    RectF(area.esquerda, area.topo, area.direita, area.base),
                    area.tecla,
                    area.linha,
                    area.coluna
                )
            )
        }
    }

    // ------------------------------------------------------------------ desenho

    override fun onDraw(canvas: Canvas) {
        // Fundo
        canvas.drawColor(cores.superficie)
        for (i in posicionadas.indices) {
            desenharTecla(canvas, posicionadas[i], i)
        }
        desenharPrevia(canvas)
        desenharPopup(canvas)
    }

    private fun desenharTecla(canvas: Canvas, posicionada: TeclaPosicionada, indice: Int) {
        val tecla = posicionada.tecla
        if (tecla.estilo == EstiloDaTecla.SPACER) return
        val pressionada = estaPressionada(indice)
        val fundo = when (tecla.estilo) {
            EstiloDaTecla.CHARACTER, EstiloDaTecla.SPACE -> if (pressionada) cores.teclaPressionada else cores.fundoDaTecla
            EstiloDaTecla.ACTION -> if (pressionada) cores.teclaDeAcaoPressionada else cores.fundoDaTeclaDeAcao
            EstiloDaTecla.FUNCTION -> if (pressionada) cores.teclaDeFuncaoPressionada else cores.fundoDaTeclaDeFuncao
            EstiloDaTecla.SPACER -> cores.superficie
        }
        tintaDaTecla.style = Paint.Style.FILL
        tintaDaTecla.color = fundo
        canvas.drawRoundRect(posicionada.retangulo, metricas.raioDoCanto, metricas.raioDoCanto, tintaDaTecla)

        if (mostrarBordasDasTeclas && !cores.ehEscuro && tecla.estilo != EstiloDaTecla.ACTION) {
            tintaDaTecla.style = Paint.Style.STROKE
            tintaDaTecla.strokeWidth = 1f * densidade
            tintaDaTecla.color = cores.bordaDaTecla
            retanguloTemporario.set(posicionada.retangulo)
            retanguloTemporario.inset(0.5f * densidade, 0.5f * densidade)
            canvas.drawRoundRect(retanguloTemporario, metricas.raioDoCanto, metricas.raioDoCanto, tintaDaTecla)
        }

        val corDoRotulo = when (tecla.estilo) {
            EstiloDaTecla.ACTION -> cores.rotuloDaTeclaDeAcao
            EstiloDaTecla.FUNCTION -> cores.rotuloDeFuncao
            else -> cores.rotulo
        }

        if (tecla.icone != null && tecla.rotulo.isEmpty()) {
            val icone = tecla.icone
            val size = minOf(posicionada.retangulo.width(), posicionada.retangulo.height()) * 0.44f
            retanguloTemporario.set(
                posicionada.retangulo.centerX() - size / 2,
                posicionada.retangulo.centerY() - size / 2,
                posicionada.retangulo.centerX() + size / 2,
                posicionada.retangulo.centerY() + size / 2
            )
            DesenhosDeIcones.desenhar(canvas, iconePara(icone), retanguloTemporario, corDoRotulo, tintaDoIcone, imagemDoBackspace)
            return
        }

        if (tecla.icone != null && tecla.rotulo.isNotEmpty()) {
            val icone = tecla.icone
            // Ícone + rótulo curto (tecla enter com uma ação).
            val iconSize = posicionada.retangulo.height() * 0.38f
            retanguloTemporario.set(
                posicionada.retangulo.centerX() - iconSize / 2,
                posicionada.retangulo.centerY() - iconSize * 0.95f,
                posicionada.retangulo.centerX() + iconSize / 2,
                posicionada.retangulo.centerY() + iconSize * 0.05f
            )
            DesenhosDeIcones.desenhar(canvas, iconePara(icone), retanguloTemporario, corDoRotulo, tintaDoIcone, imagemDoBackspace)
            tintaDoTexto.color = corDoRotulo
            tintaDoTexto.textSize = metricas.tamanhoDaDica
            tintaDoTexto.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            canvas.drawText(
                tecla.rotulo,
                posicionada.retangulo.centerX(),
                posicionada.retangulo.centerY() + iconSize * 0.05f + metricas.tamanhoDaDica,
                tintaDoTexto
            )
            return
        }

        if (tecla.estilo == EstiloDaTecla.SPACE) {
            // A barra de espaço carrega a dica de idioma em vez de um rótulo "espaço" inútil.
            tintaDoTexto.color = cores.rotuloDeDica
            tintaDoTexto.textSize = metricas.tamanhoDaDica
            tintaDoTexto.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            val textY = posicionada.retangulo.centerY() - (tintaDoTexto.descent() + tintaDoTexto.ascent()) / 2
            canvas.drawText(rotuloDoEspaco, posicionada.retangulo.centerX(), textY, tintaDoTexto)
            return
        }

        tintaDoTexto.color = corDoRotulo
        tintaDoTexto.textSize = when (tecla.estilo) {
            EstiloDaTecla.CHARACTER -> metricas.tamanhoDoRotulo
            else -> metricas.tamanhoDoRotuloDeFuncao
        }
        tintaDoTexto.typeface = if (tecla.estilo == EstiloDaTecla.CHARACTER) {
            android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        } else {
            android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        }
        desenharRotuloCentralizado(
            canvas,
            tecla.rotulo,
            posicionada.retangulo.centerX(),
            posicionada.retangulo.centerY()
        )
    }

    /**
     * Desenha o rótulo centralizado, em uma ou mais linhas separadas por `\n`.
     *
     * A tecla do teclado numérico é de uma coluna só (~30 dp de largura) e o rótulo `1234` numa
     * linha única atravessava as bordas da tecla, aparecendo por cima da vizinha; ele passou a ser
     * `12` sobre `34`. A quebra de linha mora no layout (`LayoutsDoTeclado`), não aqui: quem desenha
     * só respeita o que o dado pediu.
     *
     * Sem alocação: as linhas são percorridas por índice, porque isto roda a cada quadro.
     */
    private fun desenharRotuloCentralizado(
        canvas: Canvas,
        rotulo: String,
        centroX: Float,
        centroY: Float
    ) {
        val alturaDaLinha = (tintaDoTexto.descent() - tintaDoTexto.ascent()) * ESPACO_ENTRE_LINHAS
        var quantidadeDeLinhas = 1
        var quebra = rotulo.indexOf('\n')
        while (quebra >= 0) {
            quantidadeDeLinhas++
            quebra = rotulo.indexOf('\n', quebra + 1)
        }
        val centroDaPrimeiraLinha = centroY - alturaDaLinha * (quantidadeDeLinhas - 1) / 2f
        val ajusteVertical = (tintaDoTexto.descent() + tintaDoTexto.ascent()) / 2
        var inicio = 0
        var linha = 0
        while (true) {
            val quebraAtual = rotulo.indexOf('\n', inicio)
            val fim = if (quebraAtual < 0) rotulo.length else quebraAtual
            canvas.drawText(
                rotulo,
                inicio,
                fim,
                centroX,
                centroDaPrimeiraLinha + linha * alturaDaLinha - ajusteVertical,
                tintaDoTexto
            )
            if (fim >= rotulo.length) return
            inicio = fim + 1
            linha++
        }
    }

    /**
     * O ícone da tecla shift mostra os três estados do teclado de referência: contorno (desligado,
     * ou maiúscula automática de início de frase), preenchido (uma letra só) e preenchido com barra
     * embaixo (caps lock travado).
     */
    private fun iconePara(icone: IconeDeTecla): IconeDeTecla = when {
        icone != IconeDeTecla.SHIFT -> icone
        travaDeMaiusculas -> IconeDeTecla.SHIFT_LOCKED
        shiftMomentaneo -> IconeDeTecla.SHIFT_FILLED
        else -> IconeDeTecla.SHIFT
    }

    private fun desenharPrevia(canvas: Canvas) {
        if (!mostrarPreviaDeTecla || indiceDaPrevia < 0) return
        val posicionada = posicionadas.getOrNull(indiceDaPrevia) ?: return
        if (posicionada.tecla.estilo != EstiloDaTecla.CHARACTER) return
        tintaDaTecla.style = Paint.Style.FILL
        tintaDaTecla.color = cores.fundoDoPopup
        canvas.drawRoundRect(retanguloDaPrevia, metricas.raioDoCanto * 1.2f, metricas.raioDoCanto * 1.2f, tintaDaTecla)
        tintaDoTexto.color = cores.rotuloDoPopup
        tintaDoTexto.textSize = metricas.tamanhoDoRotulo * 1.45f
        tintaDoTexto.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        val y = retanguloDaPrevia.centerY() - (tintaDoTexto.descent() + tintaDoTexto.ascent()) / 2
        canvas.drawText(posicionada.tecla.rotulo, retanguloDaPrevia.centerX(), y, tintaDoTexto)
    }

    private fun desenharPopup(canvas: Canvas) {
        if (itensDoPopup.isEmpty()) return
        // Um popup aberto pela acessibilidade não tem ponteiro próprio.
        if (identificadorDoPonteiroDoPopup < 0 && !popupAbertoPorAcessibilidade) return
        tintaDaTecla.style = Paint.Style.FILL
        tintaDaTecla.color = cores.fundoDoPopup
        canvas.drawRoundRect(retanguloDoPopup, metricas.raioDoCanto, metricas.raioDoCanto, tintaDaTecla)
        tintaDaTecla.style = Paint.Style.STROKE
        tintaDaTecla.strokeWidth = 1f * densidade
        tintaDaTecla.color = cores.bordaDaTecla
        canvas.drawRoundRect(retanguloDoPopup, metricas.raioDoCanto, metricas.raioDoCanto, tintaDaTecla)

        val itemWidth = retanguloDoPopup.width() / itensDoPopup.size.coerceAtLeast(1)
        for (i in itensDoPopup.indices) {
            val left = retanguloDoPopup.left + i * itemWidth
            if (i == selecionadoNoPopup) {
                tintaDaTecla.style = Paint.Style.FILL
                tintaDaTecla.color = cores.popupSelecionado
                retanguloTemporario.set(
                    left + 1.5f * densidade,
                    retanguloDoPopup.top + 1.5f * densidade,
                    left + itemWidth - 1.5f * densidade,
                    retanguloDoPopup.bottom - 1.5f * densidade
                )
                canvas.drawRoundRect(retanguloTemporario, metricas.raioDoCanto * 0.8f, metricas.raioDoCanto * 0.8f, tintaDaTecla)
            }
            tintaDoTexto.color = if (i == selecionadoNoPopup) cores.sobreDestaque else cores.rotuloDoPopup
            tintaDoTexto.textSize = metricas.tamanhoDoRotulo * 1.05f
            tintaDoTexto.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            val y = retanguloDoPopup.centerY() - (tintaDoTexto.descent() + tintaDoTexto.ascent()) / 2
            canvas.drawText(itensDoPopup[i], left + itemWidth / 2, y, tintaDoTexto)
        }
    }

    private fun estaPressionada(indice: Int): Boolean {
        for (i in 0 until ponteiros.size()) {
            val estado = ponteiros.valueAt(i)
            if (estado.indiceDaTecla == indice && !estado.cancelado) return true
        }
        return false
    }

    // ------------------------------------------------------------------ toque

    override fun onTouchEvent(evento: MotionEvent): Boolean {
        if (!interativa) return false
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tratarPonteiroParaBaixo(evento, 0)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                tratarPonteiroParaBaixo(evento, evento.actionIndex)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                tratarMovimento(evento)
                return true
            }
            MotionEvent.ACTION_UP -> {
                resolverPonteiroSolto(evento, 0)
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                resolverPonteiroSolto(evento, evento.actionIndex)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                limparPressoes()
                return true
            }
        }
        return super.onTouchEvent(evento)
    }

    private fun tratarPonteiroParaBaixo(evento: MotionEvent, indice: Int) {
        val x = evento.getX(indice)
        val y = evento.getY(indice)
        // O popup de acentos é desenhado por cima da linha de cima: um toque que cai nele (um
        // segundo dedo) nunca pode digitar a tecla escondida embaixo.
        if (itensDoPopup.isNotEmpty()) {
            if (retanguloDoPopup.contains(x, y)) return
            // Um popup aberto por dedo só era dispensado pelo UP do próprio dedo. Se aquele ponteiro
            // morresse sem UP (teclado escondido, CANCEL do sistema), a faixa do popup ficava inerte
            // para sempre: todo toque ali era consumido e ignorado, sem nada visível de errado.
            // Qualquer toque em outro lugar o dispensa, como já acontecia com o do leitor de tela.
            fecharPopup()
        }
        val id = evento.getPointerId(indice)
        val indiceDaTecla = indiceDaTeclaEm(x, y)
        if (indiceDaTecla < 0) return
        // O id de um dedo se repete a cada gesto. Se o UP/CANCEL do gesto anterior se perdeu, a
        // tarefa dele ainda está na fila e passaria a apagar sem dedo nenhum: cancelar antes de
        // guardar o novo estado é o que garante um único agendamento por ponteiro.
        cancelarRepeticaoDe(id)
        tarefasDePressionamentoLongo.get(id)?.let {
            removeCallbacks(it)
            tarefasDePressionamentoLongo.remove(id)
        }
        val tecla = posicionadas[indiceDaTecla].tecla
        val estado = EstadoDoPonteiro(id, indiceDaTecla, tecla, x, y)
        ponteiros.put(id, estado)
        if (tecla.estilo == EstiloDaTecla.CHARACTER || tecla.estilo == EstiloDaTecla.SPACE) {
            indiceDaPrevia = indiceDaTecla
            calcularRetanguloDaPrevia(indiceDaTecla)
        }
        ouvinte?.aoRetornoDePressao(tecla.estilo != EstiloDaTecla.CHARACTER, false)

        if (tecla.alternativas.isNotEmpty()) {
            val runnable = Runnable { dispararPressionamentoLongo(id) }
            tarefasDePressionamentoLongo.put(id, runnable)
            postDelayed(runnable, ATRASO_DO_PRESSIONAMENTO_LONGO_MS)
        } else if (tecla.acao == AcaoDaTecla.Especial(TeclaEspecial.BACKSPACE)) {
            agendarRepeticaoDeApagamento(id)
        } else if (tecla.acao == AcaoDaTecla.Especial(TeclaEspecial.SPACE)) {
            // Pressionar e segurar a barra de espaço troca o idioma (gesto padrão do Android).
            val runnable = Runnable { dispararPressionamentoLongo(id) }
            tarefasDePressionamentoLongo.put(id, runnable)
            postDelayed(runnable, ATRASO_DO_PRESSIONAMENTO_LONGO_MS)
        }
        invalidate()
    }

    /**
     * Agenda o primeiro tique da repetição do `⌫` para o dedo [id].
     *
     * Precisa ser reutilizável: um dedo que escorrega para fora da tecla tem a repetição cancelada
     * (é o que impede apagar com o dedo já fora dela) e, ao voltar, o gesto tem de continuar de
     * onde parou. Sem o reagendamento, segurar o `⌫` e tremer o dedo fazia a tecla apagar **uma**
     * letra e parar — o sintoma de "o apagar às vezes não responde" (BUG-062).
     */
    private fun agendarRepeticaoDeApagamento(id: Int) {
        cancelarRepeticaoDe(id)
        val runnable = object : Runnable {
            private var repeticao = 0
            override fun run() {
                val estado = ponteiros.get(id) ?: return
                if (estado.cancelado) return
                val teclaDaVez = posicionadaDe(estado)?.tecla ?: return
                if (teclaDaVez.acao != AcaoDaTecla.Especial(TeclaEspecial.BACKSPACE)) return
                // A cadência decide o que este tique apaga e quando é o próximo — inclusive o
                // teto de repetições, que existe para um UP/CANCEL perdido nunca virar uma
                // exclusão sem fim. Ela é Kotlin puro e tem teste de JVM próprio.
                val passo = cadencia.passoDe(++repeticao) ?: return
                estado.repeticaoIniciada = true
                when (passo.unidade) {
                    CadenciaDeApagamento.Unidade.CARACTERE ->
                        ouvinte?.aoTeclaEspecial(TeclaEspecial.BACKSPACE)
                    CadenciaDeApagamento.Unidade.PALAVRA -> ouvinte?.aoApagarPalavra()
                }
                ouvinte?.aoRetornoDePressao(true, true)
                postDelayed(this, passo.esperaAteOProximoMs)
            }
        }
        tarefasDeRepeticao.put(id, runnable)
        postDelayed(runnable, CadenciaDeApagamento.ATRASO_INICIAL_MS)
    }

    private fun tratarMovimento(evento: MotionEvent) {
        if (ponteiros.size() == 0) return
        for (i in 0 until evento.pointerCount) {
            val id = evento.getPointerId(i)
            val estado = ponteiros.get(id) ?: continue
            // Um dedo cancelado continua sendo acompanhado de propósito: se ele voltar para a
            // tecla antes de soltar, o toque precisa voltar a valer (ver o "else if" mais abaixo).
            // Sair cedo aqui era o que tornava o cancelamento definitivo.
            val x = evento.getX(i)
            val y = evento.getY(i)
            val posicionada = posicionadaDe(estado) ?: continue

            if (identificadorDoPonteiroDoPopup == id && itensDoPopup.isNotEmpty()) {
                // Arraste dentro do popup de acentos para escolher um caractere.
                //
                // A escolha só começa depois de o dedo sair da casa onde desceu. O popup é
                // centrado na tecla, então essa casa é a do meio da faixa — e é justamente a que
                // NÃO é a letra base. Antes bastavam 6 dp de deriva para o índice cair nela: um
                // toque de meio segundo em `a`, com o tremor natural do dedo, saía `ã`, e em `c`
                // saía `ć` — a tecla certa produzindo outro caractere (BUG-064). Meia casa é o
                // mínimo que garante que a casa escolhida é outra, e não a de baixo do dedo.
                val itemWidth = retanguloDoPopup.width() / itensDoPopup.size.coerceAtLeast(1)
                if (abs(x - estado.xInicial) > itemWidth * MEIA_CASA_DO_POPUP) {
                    val idx = ((x - retanguloDoPopup.left) / itemWidth).toInt()
                    selecionadoNoPopup = idx.coerceIn(0, itensDoPopup.size - 1)
                    invalidate()
                }
                continue
            }

            if (posicionada.tecla.acao == AcaoDaTecla.Especial(TeclaEspecial.SPACE) && movimentoDeCursorAtivo) {
                if (!estado.modoDeCursor) {
                    if (abs(x - estado.xInicial) > GATILHO_DE_CURSOR_DP * densidade) {
                        estado.modoDeCursor = true
                        estado.ultimoXDoCursor = x
                        // Sair da tecla cancela o espaço; agora só acontece o movimento do cursor.
                        indiceDaPrevia = -1
                    }
                } else {
                    val dx = x - estado.ultimoXDoCursor
                    val step = PASSO_DE_CURSOR_DP * densidade
                    if (abs(dx) >= step) {
                        val moves = (dx / step).toInt()
                        estado.ultimoXDoCursor += moves * step
                        estado.movimentosDeCursor += abs(moves)
                        ouvinte?.aoMoverCursor(moves)
                    }
                }
                invalidate()
                continue
            }

            if (estado.pressionamentoLongoDisparado) continue
            // Deslizar para fora da tecla: cancela a pressão (comportamento do Gboard).
            if (!pontoPertenceATecla(posicionada, x, y)) {
                estado.cancelado = true
                if (indiceDaPrevia == estado.indiceDaTecla) indiceDaPrevia = -1
                cancelarRepeticaoDe(estado.id)
                invalidate()
            } else if (estado.cancelado) {
                // O dedo voltou para a tecla antes de soltar: o toque volta a valer. Antes o
                // cancelamento era irreversível, então um tremor que saísse e voltasse perdia a
                // tecla mesmo com o dedo terminando em cima dela.
                estado.cancelado = false
                if (posicionada.tecla.estilo == EstiloDaTecla.CHARACTER ||
                    posicionada.tecla.estilo == EstiloDaTecla.SPACE
                ) {
                    indiceDaPrevia = estado.indiceDaTecla
                    calcularRetanguloDaPrevia(estado.indiceDaTecla)
                }
                // A repetição do apagar foi cancelada quando o dedo saiu. Enquanto ele continua na
                // tecla, segurar tem de continuar apagando: sem este reagendamento o gesto morria
                // no primeiro tremor.
                if (posicionada.tecla.acao == AcaoDaTecla.Especial(TeclaEspecial.BACKSPACE)) {
                    agendarRepeticaoDeApagamento(estado.id)
                }
                invalidate()
            }
        }
    }

    /**
     * Fecha a tecla de um dedo que soltou.
     *
     * A posição do **levantar** é a que decide, não o último `MOVE`: um dedo que escorregou para
     * fora e voltou sem gerar outro `MOVE` ficava marcado como cancelado e a tecla não fazia nada —
     * o usuário via uma tecla que simplesmente não responde. Soltar de fato fora dela (na mesma
     * folga em que o deslize a cancela) continua abortando o toque.
     */
    private fun resolverPonteiroSolto(evento: MotionEvent, indiceDoPonteiro: Int) {
        val id = evento.getPointerId(indiceDoPonteiro)
        val x = evento.getX(indiceDoPonteiro)
        val y = evento.getY(indiceDoPonteiro)
        val estado = ponteiros.get(id) ?: return
        ponteiros.remove(id)
        cancelarRepeticaoDe(id)
        val longPress = tarefasDePressionamentoLongo.get(id)
        if (longPress != null) {
            removeCallbacks(longPress)
            tarefasDePressionamentoLongo.remove(id)
        }
        indiceDaPrevia = -1

        val posicionada = posicionadaDe(estado)
        if (posicionada == null || (estado.cancelado && !pontoPertenceATecla(posicionada, x, y))) {
            limparPopupSeNecessario(id)
            invalidate()
            return
        }

        if (identificadorDoPonteiroDoPopup == id && itensDoPopup.isNotEmpty()) {
            val selecionado = selecionadoNoPopup
            val itemSelecionado = if (selecionado in itensDoPopup.indices) itensDoPopup[selecionado] else null
            limparPopupSeNecessario(id)
            if (itemSelecionado != null && itemSelecionado != posicionada.tecla.rotulo) {
                ouvinte?.aoDigitarTexto(itemSelecionado)
            } else {
                // Soltou sem escolher um acento: comporta-se como um toque normal na tecla base.
                confirmarTecla(posicionada.tecla)
            }
            invalidate()
            return
        }

        if (estado.modoDeCursor && estado.movimentosDeCursor > 0) {
            // O gesto foi um movimento de cursor; o espaço em si não é inserido.
            invalidate()
            return
        }
        // A repetição automática já apagou os caracteres: confirmar a tecla de novo ao soltar
        // apagava um a mais do que o usuário pediu.
        if (estado.repeticaoIniciada && posicionada.tecla.acao == AcaoDaTecla.Especial(TeclaEspecial.BACKSPACE)) {
            invalidate()
            return
        }
        confirmarTecla(posicionada.tecla)
        invalidate()
    }

    private fun cancelarRepeticaoDe(id: Int) {
        val runnable = tarefasDeRepeticao.get(id) ?: return
        removeCallbacks(runnable)
        tarefasDeRepeticao.remove(id)
    }

    private fun limparPopupSeNecessario(id: Int) {
        if (identificadorDoPonteiroDoPopup == id) {
            fecharPopup()
        }
    }

    private fun fecharPopup() {
        identificadorDoPonteiroDoPopup = -1
        popupAbertoPorAcessibilidade = false
        itensDoPopup = emptyList()
        selecionadoNoPopup = -1
        assistenteDeToque.invalidateRoot()
    }

    /** Índice do item do popup de acentos sob (x, y), ou -1 quando o ponto está fora do popup. */
    private fun indiceDoItemDoPopupEm(x: Float, y: Float): Int {
        if (itensDoPopup.isEmpty()) return -1
        if (!retanguloDoPopup.contains(x, y)) return -1
        val itemWidth = retanguloDoPopup.width() / itensDoPopup.size.coerceAtLeast(1)
        return ((x - retanguloDoPopup.left) / itemWidth).toInt().coerceIn(0, itensDoPopup.lastIndex)
    }

    /** Limites do item [indice] do popup de acentos, nas coordenadas desta view. */
    private fun retanguloDoItemDoPopup(indice: Int, out: RectF) {
        val count = itensDoPopup.size.coerceAtLeast(1)
        val itemWidth = retanguloDoPopup.width() / count
        out.set(
            retanguloDoPopup.left + indice * itemWidth,
            retanguloDoPopup.top,
            retanguloDoPopup.left + (indice + 1) * itemWidth,
            retanguloDoPopup.bottom
        )
    }

    private fun confirmarTecla(tecla: DefinicaoDeTecla) {
        when (val acaoAtual = tecla.acao) {
            is AcaoDaTecla.Texto -> ouvinte?.aoDigitarTexto(acaoAtual.value)
            is AcaoDaTecla.Especial -> ouvinte?.aoTeclaEspecial(acaoAtual.codigo)
        }
    }

    private fun dispararPressionamentoLongo(id: Int) {
        val estado = ponteiros.get(id) ?: return
        val posicionada = posicionadaDe(estado) ?: return
        val acaoAtual = posicionada.tecla.acao
        if (posicionada.tecla.alternativas.isEmpty()) {
            if (acaoAtual == AcaoDaTecla.Especial(TeclaEspecial.SPACE)) {
                estado.pressionamentoLongoDisparado = true
                // Um pressionamento longo na barra de espaço também não pode inserir um espaço.
                estado.cancelado = true
                indiceDaPrevia = -1
                ouvinte?.aoTeclaEspecial(TeclaEspecial.LANGUAGE)
                invalidate()
            }
            return
        }
        estado.pressionamentoLongoDisparado = true
        identificadorDoPonteiroDoPopup = id
        itensDoPopup = posicionada.tecla.alternativas
        selecionadoNoPopup = -1
        retanguloDaTeclaDoPopup.set(posicionada.retangulo)
        calcularRetanguloDoPopup()
        indiceDaPrevia = -1
        invalidate()
        assistenteDeToque.invalidateRoot()
    }

    private fun calcularRetanguloDaPrevia(indiceDaTecla: Int) {
        val posicionada = posicionadas.getOrNull(indiceDaTecla) ?: return
        val w = (posicionada.retangulo.width() * 1.08f).coerceAtMost(metricas.largura * 0.22f)
        val h = (posicionada.retangulo.height() * 1.45f).coerceAtMost(metricas.alturaDaLinha * 1.5f)
        val cx = posicionada.retangulo.centerX()
        val bottom = posicionada.retangulo.top - 4f * densidade
        var top = bottom - h
        if (top < 0f) top = posicionada.retangulo.top
        retanguloDaPrevia.set(
            (cx - w / 2).coerceIn(0f, metricas.largura - w),
            top,
            (cx - w / 2).coerceIn(0f, metricas.largura - w) + w,
            top + h
        )
    }

    private fun calcularRetanguloDoPopup() {
        val itemWidth = retanguloDaTeclaDoPopup.width()
        val totalWidth = (itemWidth * itensDoPopup.size).coerceAtMost(metricas.largura - 2 * metricas.margemLateral)
        val w = totalWidth
        var left = retanguloDaTeclaDoPopup.centerX() - w / 2
        left = left.coerceIn(metricas.margemLateral, metricas.largura - metricas.margemLateral - w)
        val h = retanguloDaTeclaDoPopup.height() * 1.2f
        var top = retanguloDaTeclaDoPopup.top - h - 3f * densidade
        if (top < 0f) top = retanguloDaTeclaDoPopup.top
        retanguloDoPopup.set(left, top, left + w, top + h)
    }

    /**
     * O teclado sobrevive a esconder/mostrar — a `InputMethodService` reaproveita a mesma view — e
     * nada limpava o estado de toque nesse caminho. Um dedo que estava na tela quando a janela sumiu
     * ficava marcado como pressionado para sempre, e o `postDelayed` do pressionamento longo
     * disparava depois, abrindo a janela de acentos sem dedo nenhum: aquela faixa horizontal passava
     * a engolir todo toque.
     */
    override fun onDetachedFromWindow() {
        limparPressoes()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != View.VISIBLE) limparPressoes()
    }

    private fun limparPressoes() {
        ponteiros.clear()
        for (i in 0 until tarefasDePressionamentoLongo.size()) removeCallbacks(tarefasDePressionamentoLongo.valueAt(i))
        for (i in 0 until tarefasDeRepeticao.size()) removeCallbacks(tarefasDeRepeticao.valueAt(i))
        tarefasDePressionamentoLongo.clear()
        tarefasDeRepeticao.clear()
        indiceDaPrevia = -1
        identificadorDoPonteiroDoPopup = -1
        popupAbertoPorAcessibilidade = false
        itensDoPopup = emptyList()
        selecionadoNoPopup = -1
        invalidate()
    }

    // ------------------------------------------------------------------ teste de acerto

    /**
     * Índice da tecla sob (x, y), ou -1. Linear sobre ~45 teclas: nanossegundos.
     *
     * O retângulo desenhado é o que o olho vê; o retângulo de *toque* é esse mesmo retângulo
     * crescido em meio vão de cada lado, para que um toque na emenda entre duas teclas ainda
     * resolva para uma delas (não existe pixel morto entre teclas, como no teclado de referência).
     * Fora da grade — a moldura de 8,75 dp em volta e o recuo lateral da linha ASDF — vence a tecla
     * mais próxima, em vez de o toque ser descartado: era exatamente aí que o teclado parecia
     * "não responder" sem nada visível de errado.
     */
    private fun indiceDaTeclaEm(x: Float, y: Float): Int = detector.indiceEm(
        x = x,
        y = y,
        folgaHorizontal = metricas.espaco / 2f,
        folgaVertical = metricas.espacoEntreLinhas / 2f
    )

    /**
     * A tecla posicionada de um dedo. O índice guardado pode ter envelhecido se a grade foi
     * reconstruída no meio do gesto (a faixa de sugestões muda de altura e desloca as teclas), por
     * isso a tecla em si é a identidade: o índice é só um atalho.
     *
     * O terceiro caso é o que fazia o toque morrer em silêncio: quando a grade é reconstruída com a
     * **mesma** tecla desenhada por uma definição diferente, `DefinicaoDeTecla` não é `==` e o
     * ponteiro inteiro era descartado — o `⌫` tem peso 1,58 nas letras e 1,575 nos símbolos, então
     * segurar o apagar e trocar de página (ou qualquer re-layout que troque o peso) deixava de
     * apagar. A identidade que vale é o que a tecla **faz**, não quanto ela mede.
     */
    private fun posicionadaDe(estado: EstadoDoPonteiro): TeclaPosicionada? {
        val direta = posicionadas.getOrNull(estado.indiceDaTecla)
        if (direta != null && (direta.tecla == estado.tecla || mesmaTecla(direta.tecla, estado.tecla))) return direta
        val encontrado = posicionadas.indexOfFirst { it.tecla == estado.tecla }
        if (encontrado >= 0) {
            estado.indiceDaTecla = encontrado
            return posicionadas[encontrado]
        }
        val porAcao = posicionadas.indexOfFirst { mesmaTecla(it.tecla, estado.tecla) }
        if (porAcao < 0) return null
        estado.indiceDaTecla = porAcao
        return posicionadas[porAcao]
    }

    /**
     * Duas definições que são a mesma tecla para efeito do gesto: mesma ação e mesmo estilo.
     *
     * O que fica de fora é decoração — [DefinicaoDeTecla.peso], ícone, rótulo — porque o rótulo muda
     * com o shift (`a`/`A`) e o `⌫` muda de peso entre layouts. Se a ação mudou, a tecla mudou de
     * verdade e o gesto não vale mais.
     */
    private fun mesmaTecla(a: DefinicaoDeTecla, b: DefinicaoDeTecla): Boolean =
        a.acao == b.acao && a.estilo == b.estilo

    /**
     * Verdadeiro quando o ponto ainda pertence à tecla para efeito do gesto: dentro dela ou na folga
     * de meia altura em volta, que é o que tolera o tremor de quem digita rápido.
     *
     * Uma implementação só para o deslize que cancela e para o levantar que confirma — antes cada um
     * tinha a sua conta, e a do levantar não existia (BUG-062).
     */
    private fun pontoPertenceATecla(posicionada: TeclaPosicionada, x: Float, y: Float): Boolean {
        if (posicionada.retangulo.contains(x, y)) return true
        val folga = FOLGA_DO_GESTO_EM_ALTURAS * posicionada.retangulo.height()
        retanguloComFolga.set(posicionada.retangulo)
        retanguloComFolga.inset(-folga, -folga)
        return retanguloComFolga.contains(x, y)
    }

    // ------------------------------------------------------------------ ganchos de configuração

    /** O idioma é mostrado na barra de espaço; o IME o define. */
    var rotuloDoEspaco: String = "português"
        set(value) {
            field = value
            invalidate()
        }

    var movimentoDeCursorAtivo: Boolean = true

    // ------------------------------------------------------------------ acessibilidade

    private val assistenteDeToque = object : ExploreByTouchHelper(this) {
        override fun getVirtualViewAt(x: Float, y: Float): Int {
            // O popup de acentos fica por cima das teclas, então ele é testado primeiro.
            val indiceDoPopup = indiceDoItemDoPopupEm(x, y)
            if (indiceDoPopup >= 0) return BASE_DO_IDENTIFICADOR_DO_POPUP + indiceDoPopup
            val idx = indiceDaTeclaEm(x, y)
            return if (idx >= 0) idx else HOST_ID
        }

        override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
            // Enquanto o popup de acentos está aberto ele é a única coisa que vale a pena alcançar
            // com um leitor de tela: as teclas embaixo estão cobertas por ele.
            if (itensDoPopup.isNotEmpty()) {
                for (i in itensDoPopup.indices) virtualViewIds.add(BASE_DO_IDENTIFICADOR_DO_POPUP + i)
                return
            }
            for (i in posicionadas.indices) {
                if (posicionadas[i].tecla.estilo != EstiloDaTecla.SPACER) virtualViewIds.add(i)
            }
        }

        override fun onPopulateNodeForVirtualView(virtualViewId: Int, node: AccessibilityNodeInfoCompat) {
            if (virtualViewId >= BASE_DO_IDENTIFICADOR_DO_POPUP) {
                preencherNoDoPopup(virtualViewId - BASE_DO_IDENTIFICADOR_DO_POPUP, node)
                return
            }
            val posicionada = posicionadas.getOrNull(virtualViewId)
            if (posicionada == null) {
                node.contentDescription = ""
                node.setBoundsInParent(Rect(0, 0, 1, 1))
                return
            }
            node.contentDescription = descreverTecla(posicionada.tecla)
            node.className = "android.widget.Button"
            node.isClickable = true
            node.isFocusable = true
            node.isEnabled = interativa
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            // O clique longo abre as opções de acento (e a troca de idioma na barra de espaço):
            // as duas coisas antes só eram alcançáveis por um gesto físico.
            if (posicionada.tecla.alternativas.isNotEmpty() || ehTeclaDeIdioma(posicionada.tecla)) {
                node.addAction(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK)
            }
            if (posicionada.tecla.acao == AcaoDaTecla.Especial(TeclaEspecial.SHIFT)) {
                node.isCheckable = true
                node.isChecked = travaDeMaiusculas
                node.isSelected = comShift || travaDeMaiusculas
            }
            val r = Rect()
            posicionada.retangulo.round(r)
            node.setBoundsInParent(r)
        }

        private fun ehTeclaDeIdioma(tecla: DefinicaoDeTecla): Boolean =
            tecla.acao == AcaoDaTecla.Especial(TeclaEspecial.SPACE)

        private fun preencherNoDoPopup(indice: Int, node: AccessibilityNodeInfoCompat) {
            val item = itensDoPopup.getOrNull(indice)
            if (item == null) {
                node.contentDescription = ""
                node.setBoundsInParent(Rect(0, 0, 1, 1))
                return
            }
            val r = RectF()
            retanguloDoItemDoPopup(indice, r)
            val bounds = Rect()
            r.round(bounds)
            node.contentDescription = item
            node.className = "android.widget.Button"
            node.isClickable = true
            node.isFocusable = true
            node.isEnabled = interativa
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            node.setBoundsInParent(bounds)
        }

        override fun onPerformActionForVirtualView(virtualViewId: Int, action: Int, arguments: android.os.Bundle?): Boolean {
            if (virtualViewId >= BASE_DO_IDENTIFICADOR_DO_POPUP) {
                if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
                val item = itensDoPopup.getOrNull(virtualViewId - BASE_DO_IDENTIFICADOR_DO_POPUP) ?: return false
                fecharPopup()
                ouvinte?.aoDigitarTexto(item)
                sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_CLICKED)
                invalidate()
                invalidateRoot()
                return true
            }
            val posicionada = posicionadas.getOrNull(virtualViewId) ?: return false
            return when (action) {
                AccessibilityNodeInfoCompat.ACTION_CLICK -> {
                    confirmarTecla(posicionada.tecla)
                    sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_CLICKED)
                    true
                }
                AccessibilityNodeInfoCompat.ACTION_LONG_CLICK -> {
                    when {
                        posicionada.tecla.alternativas.isNotEmpty() -> {
                            // O mesmo popup que o dedo recebe: toda alternativa é alcançável, não
                            // só a primeira.
                            abrirPopupParaAcessibilidade(posicionada)
                            sendEventForVirtualView(
                                virtualViewId,
                                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
                            )
                            true
                        }
                        ehTeclaDeIdioma(posicionada.tecla) -> {
                            ouvinte?.aoTeclaEspecial(TeclaEspecial.LANGUAGE)
                            true
                        }
                        else -> false
                    }
                }
                else -> false
            }
        }

        private fun abrirPopupParaAcessibilidade(posicionada: TeclaPosicionada) {
            identificadorDoPonteiroDoPopup = -1
            popupAbertoPorAcessibilidade = true
            itensDoPopup = posicionada.tecla.alternativas
            selecionadoNoPopup = -1
            retanguloDaTeclaDoPopup.set(posicionada.retangulo)
            calcularRetanguloDoPopup()
            indiceDaPrevia = -1
            invalidate()
            invalidateRoot()
        }
    }

    override fun dispatchHoverEvent(evento: MotionEvent): Boolean =
        assistenteDeToque.dispatchHoverEvent(evento) || super.dispatchHoverEvent(evento)

    /** Executa depois que [assistenteDeToque] é inicializado (inicializadores rodam na ordem de declaração). */
    init {
        ViewCompat.setAccessibilityDelegate(this, assistenteDeToque)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        assistenteDeToque.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    /** Descrição legível por humanos usada pelo TalkBack e pelos testes de UI. */
    private fun descreverTecla(tecla: DefinicaoDeTecla): String = when (val acaoAtual = tecla.acao) {
        is AcaoDaTecla.Texto -> context.getString(R.string.key_desc_char, tecla.rotulo)
        is AcaoDaTecla.Especial -> when (acaoAtual.codigo) {
            TeclaEspecial.SHIFT -> if (travaDeMaiusculas) context.getString(R.string.key_desc_caps)
            else context.getString(R.string.key_desc_shift)
            TeclaEspecial.BACKSPACE -> context.getString(R.string.key_desc_backspace)
            TeclaEspecial.ENTER -> context.getString(R.string.key_desc_enter)
            TeclaEspecial.SPACE -> context.getString(R.string.key_desc_space)
            TeclaEspecial.ALPHA -> context.getString(R.string.key_desc_letters)
            TeclaEspecial.SYMBOLS_PAGE_1 -> context.getString(R.string.key_desc_symbols)
            TeclaEspecial.SYMBOLS_PAGE_2 -> context.getString(R.string.key_desc_more_symbols)
            TeclaEspecial.NUMERIC_PAD -> context.getString(R.string.key_desc_numbers)
            TeclaEspecial.CURSOR_LEFT -> context.getString(R.string.key_desc_cursor_left)
            TeclaEspecial.CURSOR_RIGHT -> context.getString(R.string.key_desc_cursor_right)
            TeclaEspecial.EMOJI -> context.getString(R.string.key_desc_emoji)
            TeclaEspecial.LANGUAGE -> context.getString(R.string.key_desc_language)
            TeclaEspecial.COMMANDS -> context.getString(R.string.key_desc_commands)
            TeclaEspecial.CLIPBOARD -> context.getString(R.string.key_desc_clipboard)
            TeclaEspecial.TOOLS -> context.getString(R.string.key_desc_tools)
            TeclaEspecial.UNDO_CORRECTION -> context.getString(R.string.key_desc_undo)
            TeclaEspecial.NONE -> ""
        }
    }

    /** Exposto para o UiAutomator: o retângulo em pixels da tecla cuja descrição contém [trecho]. */
    fun encontrarLimitesDaTecla(trecho: String): Rect? {
        val origem = localizacaoNaTela()
        for (i in posicionadas.indices) {
            if (descreverTecla(posicionadas[i].tecla).contains(trecho, ignoreCase = true)) {
                val r = Rect()
                posicionadas[i].retangulo.round(r)
                r.offset(origem.first, origem.second)
                return r
            }
        }
        return null
    }

    private fun localizacaoNaTela(): Pair<Int, Int> {
        val posicao = IntArray(2)
        getLocationOnScreen(posicao)
        return posicao[0] to posicao[1]
    }

    companion object {
        private const val ATRASO_DO_PRESSIONAMENTO_LONGO_MS = 380L
        private const val GATILHO_DE_CURSOR_DP = 14f
        private const val PASSO_DE_CURSOR_DP = 9f

        /**
         * Fração da largura de uma casa do popup de acentos que o dedo precisa percorrer antes de a
         * seleção mudar. Meia casa garante que a casa escolhida é outra — nunca a que estava sob o
         * dedo quando o popup abriu.
         */
        private const val MEIA_CASA_DO_POPUP = 0.5f

        /**
         * Folga em volta da tecla, em múltiplos da altura dela, em que o dedo ainda conta como "na
         * tecla". Baixa demais cancela o toque de quem digita rápido; alta demais faz um deslize
         * intencional para fora continuar digitando.
         */
        private const val FOLGA_DO_GESTO_EM_ALTURAS = 0.55f

        /**
         * Distância entre as linhas de um rótulo de duas linhas (`12` / `34`), em múltiplos da
         * altura da fonte. Abaixo de 1,0 as linhas ficam mais juntas que a caixa da fonte: é o que
         * faz as duas caberem nos ~36 dp de altura de uma tecla sem encostar nas bordas.
         */
        private const val ESPACO_ENTRE_LINHAS = 0.85f

        /** Ids de view virtual iguais ou acima disto pertencem ao popup de acentos, não a uma tecla. */
        private const val BASE_DO_IDENTIFICADOR_DO_POPUP = 100_000
    }
}
