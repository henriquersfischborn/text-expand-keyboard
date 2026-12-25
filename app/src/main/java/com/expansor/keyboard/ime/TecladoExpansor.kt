package com.expansor.keyboard.ime

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.expansor.keyboard.AplicativoExpansor
import com.expansor.keyboard.R
import com.expansor.keyboard.core.expansion.IndiceDeComandos
import com.expansor.keyboard.core.expansion.InterpretadorDeVariaveis
import com.expansor.keyboard.core.input.PerfilDoEditor
import com.expansor.keyboard.core.input.PerfilDoCampo
import com.expansor.keyboard.core.lang.EstadoDoLexico
import com.expansor.keyboard.core.model.Comando
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.suggest.Sugestao
import com.expansor.keyboard.core.suggest.TipoDeSugestao
import com.expansor.keyboard.core.text.RegrasDeTexto
import com.expansor.keyboard.core.typing.MotorDeDigitacao
import com.expansor.keyboard.ime.keyboard.DefinicaoDeTecla
import com.expansor.keyboard.ime.keyboard.CoresDoTeclado
import com.expansor.keyboard.ime.keyboard.LayoutsDoTeclado
import com.expansor.keyboard.ime.keyboard.ModoDoTeclado
import com.expansor.keyboard.ime.keyboard.VistaDoTeclado
import com.expansor.keyboard.ime.keyboard.TeclaEspecial
import com.expansor.keyboard.ime.panels.VistaDoPainelDeCopias
import com.expansor.keyboard.ime.panels.VistaDoPainelDeComandos
import com.expansor.keyboard.ime.panels.VistaDoPainelDeEmoji
import com.expansor.keyboard.ime.panels.PainelDoTeclado
import com.expansor.keyboard.ime.panels.EventoDePainel
import com.expansor.keyboard.ime.panels.DestinoDeTextoDoPainel
import com.expansor.keyboard.ime.panels.VistaDoPainelDeFerramentas
import com.expansor.keyboard.ime.panels.VistaDoFormularioDeVariaveis
import com.expansor.keyboard.ui.AtividadePrincipal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * O método de entrada do Expansor.
 *
 * As responsabilidades são deliberadamente finas: o serviço cuida da integração com o Android
 * (conexão, janela, ciclo de vida, retorno tátil e sonoro) e delega toda decisão aos motores puros
 * ([MotorDeDigitacao], os provedores de sugestão/autocorreção e o índice de comandos).
 *
 * Nada do que é digitado aqui é armazenado. Os únicos dados persistidos são os comandos, as
 * configurações e o dicionário pessoal do usuário, gravados exclusivamente por ações explícitas
 * dele.
 */
class TecladoExpansor : InputMethodService(),
    VistaDoTeclado.Ouvinte,
    VistaDaFaixaDeSugestoes.Ouvinte,
    VistaDaBarraDeFerramentas.Ouvinte,
    MotorDeDigitacao.Ouvinte,
    VistaDoFormularioDeVariaveis.Ouvinte {

    private val containerDoApp get() = (application as AplicativoExpansor).container

    private val escopoDoServico = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var sessaoDeEntrada: SessaoDeEntradaAndroid
    private lateinit var motor: MotorDeDigitacao

    // Views (criadas uma vez, reaproveitadas por toda a vida do serviço).
    private var vistaRaiz: LinearLayout? = null
    private lateinit var faixa: VistaDaFaixaDeSugestoes
    private lateinit var barraDeFerramentas: VistaDaBarraDeFerramentas
    private lateinit var vistaDoTeclado: VistaDoTeclado
    private lateinit var hospedeiroDoPainel: FrameLayout
    private lateinit var formularioDeVariaveis: VistaDoFormularioDeVariaveis

    private var painelDeComandos: VistaDoPainelDeComandos? = null
    private var painelDeCopias: VistaDoPainelDeCopias? = null
    private var painelDeFerramentas: VistaDoPainelDeFerramentas? = null
    private var painelAtivo: PainelDoTeclado? = null

    private var comandoDeVariaveisPendente: Comando? = null
    private var comandoDeVariaveisSubstituiToken: Boolean = false

    /** Último campo em que fomos avisados de que se digita; a view pode ainda não existir quando ele chega. */
    private var perfilAtual: PerfilDoCampo = PerfilDoCampo.PADRAO

    /** Incrementado a cada `onStartInput`: invalida respostas assíncronas de um campo mais antigo. */
    private var identificadorDaSessaoDoCampo = 0

    /** Sessão de campo a que pertence a resposta de disponibilidade do corretor (-1 = ainda desconhecida). */
    private var sessaoDoCorretor = -1
    private var corretorEstavaDisponivel = false

    private var sugestoesAtuais: List<Sugestao> = emptyList()
    private var comandoPendente: Comando? = null
    private var desfazerDisponivel = false
    private var renderizacaoDaFaixaAgendada = false
    private var cores: CoresDoTeclado = CoresDoTeclado.clara(com.expansor.keyboard.core.model.PaletaDeDestaque.MENTA)

    @Volatile
    private var indiceDeComandos: IndiceDeComandos = IndiceDeComandos(emptyList(), "/")

    private val vibrador: Vibrator? by lazy { getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator }
    private val gerenciadorDeAudio: AudioManager? by lazy { getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    private val efeitosDeClique = HashMap<Int, VibrationEffect>()

    private val manipuladorPrincipal = android.os.Handler(android.os.Looper.getMainLooper())

    private val configuracoes: Configuracoes get() = containerDoApp.configuracoes.atual

    // ------------------------------------------------------------------ ciclo de vida

    override fun onCreate() {
        super.onCreate()
        instanciaParaTestes = this
        sessaoDeEntrada = SessaoDeEntradaAndroid { currentInputConnection }
        motor = MotorDeDigitacao(
            sessao = sessaoDeEntrada,
            configuracoes = { containerDoApp.configuracoes.atual },
            idioma = { containerDoApp.configuracoes.atual.idiomaPrincipal },
            indiceDeComandos = { indiceDeComandos },
            autocorrecao = containerDoApp.motorDeAutocorrecao,
            sugestoes = containerDoApp.motorDeSugestoes,
            ouvinte = this
        )
        escopoDoServico.launch {
            containerDoApp.comandos.comandos.collectLatest { list ->
                indiceDeComandos = IndiceDeComandos(list, containerDoApp.configuracoes.atual.prefixoDeComando)
                motor.atualizar()
            }
        }
        escopoDoServico.launch {
            containerDoApp.configuracoes.configuracoes.collectLatest { conf ->
                indiceDeComandos = IndiceDeComandos(containerDoApp.comandos.comandos.value, conf.prefixoDeComando)
                aplicarAparencia()
            }
        }
        // O léxico carrega em segundo plano, depois do primeiro quadro. Sem esta coleta, a faixa
        // ficava vazia até a *próxima* tecla — e um campo aberto e parado parecia um teclado sem
        // corretor nenhum. Ao ficar pronto: descarta as respostas calculadas enquanto carregava e
        // recalcula a faixa do campo atual.
        escopoDoServico.launch {
            containerDoApp.lexico.estado.collect { estado ->
                if (estado !is EstadoDoLexico.Pronto) return@collect
                containerDoApp.motorDeSugestoes.invalidar()
                motor.atualizar()
            }
        }
    }

    override fun onDestroy() {
        escopoDoServico.cancel()
        // O suporte ao corretor do sistema é um singleton de processo (ContainerDoApp): fechá-lo
        // aqui desativava o complemento para sempre depois da primeira vez que o serviço foi
        // religado. A conexão binder dele desaparece junto com o processo; não há nada por serviço
        // a liberar.
        if (instanciaParaTestes === this) instanciaParaTestes = null
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val raiz = vistaRaiz ?: construirVistaRaiz().also { vistaRaiz = it }
        aplicarAparencia()
        // `onStartInput` pode chegar antes de a view existir; aplique o layout do campo agora.
        aplicarLayoutDoCampo()
        // Toda mudança de configuração (girar o aparelho, tamanho da fonte, modo escuro do sistema)
        // faz a plataforma reinflar o decor da janela em `resetStateForNewConfiguration` →
        // `initViews`, que esquece `mInputView` **sem desanexar** a view que estava no `inputArea`
        // antigo. Como esta view é reaproveitada (uma por serviço, e não uma por chamada como o
        // `InputMethodService` supõe), devolvê-la ainda presa ao frame antigo faz o `addView` do
        // frame novo lançar "The specified child already has a parent": o processo do teclado morre
        // e o teclado não abre mais até o aplicativo de destino ser reaberto.
        (raiz.parent as? ViewGroup)?.removeView(raiz)
        return raiz
    }

    override fun onStartInput(info: EditorInfo?, restarting: Boolean) {
        super.onStartInput(info, restarting)
        val conf = configuracoes
        val perfil = PerfilDoEditor.descrever(
            nomeDoPacote = info?.packageName,
            tipoDeEntrada = info?.inputType ?: 0,
            opcoesDoTeclado = info?.imeOptions ?: 0,
            aprendizadoDoUsuarioPermitido = conf.aprendizadoDePalavras
        )
        perfilAtual = perfil
        identificadorDaSessaoDoCampo++
        sessaoDeEntrada.reiniciarSelecao()
        motor.iniciarEntrada(perfil)
        containerDoApp.lexico.garantirCarregado(conf.idiomaPrincipal)
        if (conf.sugestoesBilingues) {
            containerDoApp.lexico.garantirCarregado(outroIdioma(conf.idiomaPrincipal))
        }
        fecharFormularioDeVariaveisEmSilencio()
        fecharPainel()
        aplicarLayoutDoCampo()
    }

    /**
     * Aplica o layout que corresponde ao campo (teclado numérico, auxiliares de e-mail/URL).
     *
     * É seguro chamar antes de a view de entrada existir: o serviço pode entregar `onStartInput`
     * primeiro.
     */
    private fun aplicarLayoutDoCampo() {
        if (!::vistaDoTeclado.isInitialized) return
        vistaDoTeclado.campoDeEmail = perfilAtual.ehEmail
        vistaDoTeclado.campoDeUri = perfilAtual.ehUri
        vistaDoTeclado.definirModo(
            if (perfilAtual.numerico) ModoDoTeclado.NUMERIC else ModoDoTeclado.ALPHA
        )
        vistaDoTeclado.solicitarReconstrucaoDoLayout()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        aplicarAparencia()
        // A área de transferência *não* é lida aqui: ela é lida quando o usuário abre o painel de
        // cópias (VistaDoPainelDeCopias.aoAbrir), que é o que docs/PRIVACY.md promete.
        motor.atualizar()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        containerDoApp.areaDeTransferencia.pararObservacao()
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        motor.encerrarEntrada()
        // Grava o que foi aprendido de frases enquanto este campo estava aberto. A gravação normal é
        // atrasada (a cada 4 s) para não escrever em disco no caminho da digitação.
        containerDoApp.frasesPessoais.descarregar()
        fecharFormularioDeVariaveisEmSilencio()
        fecharPainel()
        super.onFinishInput()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(
            oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd
        )
        sessaoDeEntrada.aoSelecaoDoEditor(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        motor.selecaoAlterada(newSelStart, candidatesStart, candidatesEnd)
    }

    /** Teclados modernos também ficam embutidos em paisagem; a UI de extração esconderia o nosso design. */
    override fun onEvaluateFullscreenMode(): Boolean = false

    /** O voltar fecha o painel aberto primeiro; só depois esconde o teclado. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && painelAtivo != null) {
            fecharPainel()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        if (!isFullscreenMode) {
            outInsets.contentTopInsets = outInsets.visibleTopInsets
        }
    }

    // ------------------------------------------------------------------ construção da view

    private fun construirVistaRaiz(): LinearLayout {
        val conf = configuracoes
        cores = CoresDoTeclado.paraModo(conf.modoDeTema, conf.paletaDeDestaque, ehSistemaEscuro())

        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cores.superficie)
        }

        // A janela do IME se estende por trás da barra de navegação do sistema. Sem este
        // preenchimento, a linha de baixo das teclas fica sob a área de gestos, e um toque nessas
        // teclas é capturado pelo sistema (o gesto de voltar esconde o teclado) em vez de digitar.
        // O preenchimento aumenta a janela exatamente pelo valor do inset, para as teclas ficarem
        // acima dele, como no teclado de referência.
        ViewCompat.setOnApplyWindowInsetsListener(raiz) { vista, insets ->
            val barraDeNavegacao = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            val gestos = insets.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures()).bottom
            val inferior = maxOf(barraDeNavegacao, gestos)
            if (vista.paddingBottom != inferior) {
                vista.setPadding(vista.paddingLeft, vista.paddingTop, vista.paddingRight, inferior)
            }
            insets
        }

        // A barra de ferramentas do teclado de referência: comandos, aplicativo, configurações,
        // cópias e a versão instalada. Ela é a primeira banda, acima da faixa de sugestões — o
        // pedido do dono: os ícones de configuração em cima, as recomendações logo abaixo deles e
        // as teclas por último, de modo que a faixa fique colada nas teclas que ela completa.
        barraDeFerramentas = VistaDaBarraDeFerramentas(this).apply { ouvinte = this@TecladoExpansor }
        raiz.addView(barraDeFerramentas, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ALTURA_DA_BARRA_DP)))

        faixa = VistaDaFaixaDeSugestoes(this).apply { ouvinte = this@TecladoExpansor }
        raiz.addView(faixa, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ALTURA_DA_FAIXA_DP)))

        formularioDeVariaveis = VistaDoFormularioDeVariaveis(this) { cores }.apply {
            ouvinte = this@TecladoExpansor
            visibility = View.GONE
        }
        raiz.addView(
            formularioDeVariaveis,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        val moldura = FrameLayout(this)
        molduraDeConteudo = moldura
        vistaDoTeclado = VistaDoTeclado(this).apply {
            ouvinte = this@TecladoExpansor
            linhaDeNumeros = conf.linhaDeNumeros
            mostrarPreviaDeTecla = conf.previaDeTecla
            mostrarBordasDasTeclas = conf.bordasDasTeclas
            movimentoDeCursorAtivo = conf.moverCursorComEspaco
        }
        moldura.addView(
            vistaDoTeclado,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        hospedeiroDoPainel = FrameLayout(this).apply { visibility = View.GONE }
        moldura.addView(
            hospedeiroDoPainel,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        raiz.addView(moldura, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(alturaDasTeclasDp(conf))))

        aplicarAparencia()
        return raiz
    }

    private var molduraDeConteudo: FrameLayout? = null

    /** Aplica o tema, o tamanho e as configurações de comportamento às views existentes. */
    private fun aplicarAparencia() {
        if (vistaRaiz == null) return
        val conf = configuracoes
        cores = CoresDoTeclado.paraModo(conf.modoDeTema, conf.paletaDeDestaque, ehSistemaEscuro())

        vistaRaiz?.setBackgroundColor(cores.superficie)
        aplicarBandasFixas(conf)
        barraDeFerramentas.vincular(
            cores = cores,
            mostrarCopias = conf.areaDeTransferenciaAtiva,
            // A lista de comandos é texto do próprio usuário: o botão nem é desenhado num campo em
            // que o painel se recusaria a abrir.
            mostrarComandos = conf.mostrarBotaoDeComando && perfilAtual.expansoesPermitidas
        )
        molduraDeConteudo?.let { aplicarLayoutDoPainel() }
        vistaDoTeclado.cores = cores
        vistaDoTeclado.linhaDeNumeros = conf.linhaDeNumeros
        vistaDoTeclado.teclaDeEmojiAtiva = conf.emojiAtivo
        vistaDoTeclado.mostrarPreviaDeTecla = conf.previaDeTecla
        vistaDoTeclado.mostrarBordasDasTeclas = conf.bordasDasTeclas
        vistaDoTeclado.movimentoDeCursorAtivo = conf.moverCursorComEspaco
        vistaDoTeclado.rotuloDoEspaco = rotuloDoEspacoPara(conf)
        vistaDoTeclado.solicitarReconstrucaoDoLayout()
        // "Quantos emoji recentes" era gravado e nunca aplicado ao repositório.
        containerDoApp.repositorioDeEmoji.limiteDeRecentes = conf.limiteDeEmojisRecentes
        // Retematiza o painel aberto sem reabri-lo: `aoAbrir` reinicia a busca (a consulta que
        // estava sendo digitada sumia a cada emissão das configurações).
        (painelAtivo as? com.expansor.keyboard.ime.panels.VistaDePainelSimples)?.let {
            it.definirProvedorDeCores { cores }
            it.atualizarCores()
        }
        (painelAtivo as? VistaDoPainelDeEmoji)?.atualizarCores()
        renderizarFaixa()
    }

    /** A barra de espaço carrega o par de idiomas, como o "PT · EN" do teclado de referência. */
    private fun rotuloDoEspacoPara(conf: Configuracoes): String =
        if (conf.idiomaPrincipal == Idioma.PT_BR) {
            getString(R.string.space_hint_pair_pt)
        } else {
            getString(R.string.space_hint_pair_en)
        }

    private fun alturaDasTeclasDp(conf: Configuracoes): Int {
        // A faixa pode ser forçada na tela por uma decisão pendente, e aí ela ocupa os seus 40 dp de
        // verdade: a área das teclas precisa devolver esse espaço (antes ela aumentava a janela).
        val stripDp = if (faixaDesejada(conf)) ALTURA_DA_FAIXA_DP else 0
        val barraDp = if (conf.mostrarBarraDeFerramentas) ALTURA_DA_BARRA_DP else 0
        return (conf.alturaDoTeclado.alturaDp - stripDp - barraDp).coerceAtLeast(170)
    }

    /** Se a faixa está (ou precisa estar) na tela neste momento. */
    private fun faixaDesejada(conf: Configuracoes): Boolean =
        conf.mostrarFaixaDeSugestoes || comandoPendente != null || desfazerDisponivel

    /**
     * True quando o painel aberto toma a coluna inteira do teclado — inclusive a barra de ícones e a
     * faixa de sugestões, que somem e entregam a altura delas a ele.
     *
     * É o caso do seletor de emoji com a grade à mostra: sem as teclas, a faixa e a barra não
     * teriam o que completar, e ficar com elas custaria 74 dp de emojis.
     */
    private fun painelOcupaAColunaInteira(): Boolean = painelAtivo?.ocupaAColunaInteira == true

    /**
     * Liga, desliga e dimensiona a barra de ícones e a faixa de sugestões.
     *
     * Um lugar só para as duas bandas: elas dependem das configurações **e** do painel aberto, e
     * quando cada caminho (aparência, faixa redesenhada, layout do painel) mexia nelas por conta
     * própria, uma das versões sempre ficava para trás.
     */
    private fun aplicarBandasFixas(conf: Configuracoes = configuracoes) {
        val escondidas = painelOcupaAColunaInteira()
        val comFaixa = faixaDesejada(conf) && !escondidas
        faixa.visibility = if (comFaixa) View.VISIBLE else View.GONE
        faixa.layoutParams = faixa.layoutParams.apply {
            height = dp(if (comFaixa) ALTURA_DA_FAIXA_DP else 0)
        }
        val comBarra = conf.mostrarBarraDeFerramentas && !escondidas
        barraDeFerramentas.visibility = if (comBarra) View.VISIBLE else View.GONE
        barraDeFerramentas.layoutParams = barraDeFerramentas.layoutParams.apply {
            height = dp(if (comBarra) ALTURA_DA_BARRA_DP else 0)
        }
    }

    /**
     * Altura do painel de busca que divide a tela com as teclas.
     *
     * A constante é a altura *preferida*. Numa tela baixa (paisagem), pedi-la empurraria o IME para
     * fora da tela e cortaria a linha de baixo das teclas, então ela é limitada pelo que sobra
     * depois das teclas e de uma faixa mínima de área do editor. O limite ainda pode ser atingido
     * em telas muito pequenas; ali o IME mantém as teclas visíveis e abdica de linhas do painel.
     */
    private fun alturaDoPainelDeDigitacaoDp(conf: Configuracoes, alturaDasTeclasPx: Int): Int {
        val faixaDp = if (faixaDesejada(conf)) ALTURA_DA_FAIXA_DP else 0
        val barraDp = if (conf.mostrarBarraDeFerramentas) ALTURA_DA_BARRA_DP else 0
        val screenDp = resources.configuration.screenHeightDp
        val teclasDp = alturaDasTeclasPx / resources.displayMetrics.density
        val espacoParaOPainel = screenDp - AREA_MINIMA_DO_EDITOR_DP - faixaDp - barraDp - teclasDp
        return kotlin.math.min(ALTURA_DO_PAINEL_DE_DIGITACAO_DP.toFloat(), espacoParaOPainel)
            .coerceAtLeast(ALTURA_MINIMA_DO_PAINEL_DP.toFloat())
            .toInt()
    }

    private fun ehSistemaEscuro(): Boolean {
        val modoNoturno = resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK
        return modoNoturno == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density + 0.5f).toInt()

    // ------------------------------------------------------------------ teclas

    override fun aoDigitarTexto(texto: String) {
        if (texto.isEmpty()) return
        // Um painel (ou o formulário de variáveis) possui as teclas enquanto está aberto. O destino
        // decide; se ele recusar, o caractere é descartado — nunca enviado ao aplicativo atrás do
        // painel.
        val sink = obterDestinoDeTexto()
        if (sink != null) {
            val aceita = sink.aceitaTexto || sink.iniciarEntrada()
            if (aceita && sink.aoTexto(texto)) {
                sincronizarDesfazer()
                return
            }
            if (painelAtivo != null) {
                sincronizarDesfazer()
                return
            }
        }
        if (texto.length == 1) {
            val caractere = texto[0]
            when {
                caractere.isLetter() -> motor.digitarCaractere(caractere)
                ehPontuacao(caractere) -> motor.pontuacaoDigitada(caractere)
                else -> motor.digitarSimbolo(texto)
            }
        } else {
            motor.digitarSimbolo(texto)
        }
        sincronizarDesfazer()
    }

    private fun ehPontuacao(caractere: Char): Boolean =
        caractere == ',' || caractere == '.' || caractere == ';' || caractere == ':' || caractere == '!' || caractere == '?' ||
            caractere == ')' || caractere == ']' || caractere == '}' || caractere == '%' || caractere == '…'

    override fun aoTeclaEspecial(codigo: TeclaEspecial) {
        val sink = obterDestinoDeTexto()
        when (codigo) {
            TeclaEspecial.BACKSPACE -> {
                if (sink != null && sink.aceitaTexto && sink.aoApagar()) {
                    sincronizarDesfazer()
                    return
                }
                if (painelAtivo != null) return
                motor.apagarPressionado()
            }

            TeclaEspecial.ENTER -> {
                if (sink != null && sink.aceitaTexto && sink.aoEnter()) {
                    sincronizarDesfazer()
                    return
                }
                if (painelAtivo != null) return
                motor.enterPressionado()
            }

            TeclaEspecial.SPACE -> {
                if (sink != null && sink.aceitaTexto && sink.aoTexto(" ")) {
                    sincronizarDesfazer()
                    return
                }
                if (painelAtivo != null) return
                motor.espacoPressionado()
            }
            TeclaEspecial.SHIFT -> motor.shiftTocado()
            TeclaEspecial.ALPHA -> {
                fecharPainel()
                // Sair das letras limpava o estado de shift desenhado; o motor precisa esquecê-lo
                // também, senão a letra seguinte saía em maiúscula enquanto as teclas pareciam
                // minúsculas.
                motor.redefinirShift()
                vistaDoTeclado.definirModo(ModoDoTeclado.ALPHA)
            }

            TeclaEspecial.SYMBOLS_PAGE_1 -> {
                motor.redefinirShift()
                vistaDoTeclado.definirModo(ModoDoTeclado.SYMBOLS_1)
            }

            TeclaEspecial.SYMBOLS_PAGE_2 -> {
                motor.redefinirShift()
                vistaDoTeclado.definirModo(ModoDoTeclado.SYMBOLS_2)
            }

            TeclaEspecial.NUMERIC_PAD -> {
                motor.redefinirShift()
                vistaDoTeclado.definirModo(ModoDoTeclado.NUMERIC)
            }
            TeclaEspecial.CURSOR_LEFT -> motor.moverCursor(-1)
            TeclaEspecial.CURSOR_RIGHT -> motor.moverCursor(1)
            TeclaEspecial.EMOJI -> alternarPainelDeEmoji()
            TeclaEspecial.LANGUAGE -> alternarIdioma()
            TeclaEspecial.COMMANDS -> alternarPainel(instanciaDoPainelDeComandos())
            TeclaEspecial.CLIPBOARD -> alternarPainel(instanciaDoPainelDeCopias())
            TeclaEspecial.TOOLS -> alternarPainel(instanciaDoPainelDeFerramentas())
            TeclaEspecial.UNDO_CORRECTION -> motor.desfazerUltimaCorrecao()
            TeclaEspecial.NONE -> Unit
        }
        sincronizarDesfazer()
    }

    override fun aoApagarPalavra() {
        // A fase de palavra é o mesmo `⌫` segurado: vale o mesmo destino de texto do apagar normal,
        // só muda o tamanho do que sai. Um painel de busca implementa `aoApagarPalavra` se quiser
        // palavra lá também; o padrão apaga um caractere.
        val sink = obterDestinoDeTexto()
        if (sink != null && sink.aceitaTexto && sink.aoApagarPalavra()) {
            sincronizarDesfazer()
            return
        }
        if (painelAtivo != null) return
        motor.apagarPalavra()
        sincronizarDesfazer()
    }

    override fun aoMoverCursor(delta: Int) {
        if (delta == 0) return
        val sink = obterDestinoDeTexto()
        if (sink != null && sink.aceitaTexto) {
            sink.moverCursor(delta)
            return
        }
        if (painelAtivo != null) return
        motor.moverCursor(delta)
    }

    override fun aoRetornoDePressao(ehTeclaDeFuncao: Boolean, ehRepeticao: Boolean) {
        val conf = configuracoes
        // Repetições não vibram de novo: segurar o apagar viraria um chocalho.
        if (conf.vibracaoAtiva && !ehRepeticao) vibrar(conf.intensidadeDaVibracao)
        if (conf.somAtivo && !ehRepeticao) {
            gerenciadorDeAudio?.playSoundEffect(
                // Letras e teclas de função recebem dois sons de sistema diferentes; o código
                // anterior passava a mesma constante nos dois ramos, então o desvio não fazia nada.
                if (ehTeclaDeFuncao) AudioManager.FX_KEYPRESS_SPACEBAR else AudioManager.FX_KEYPRESS_STANDARD,
                0.6f
            )
        }
    }

    private fun vibrar(intensidade: Int) {
        val v = vibrador ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && v.hasAmplitudeControl()) {
            val chave = intensidade.coerceIn(1, 4)
            val efeito = efeitosDeClique.getOrPut(chave) {
                VibrationEffect.createOneShot(16L, (chave * 60).coerceIn(1, 255))
            }
            runCatching { v.vibrate(efeito) }
        } else {
            vistaDoTeclado.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    // ------------------------------------------------------------------ retornos do motor de digitação

    override fun sugestoesAtualizadas(itens: List<Sugestao>) {
        sugestoesAtuais = itens
        renderizarFaixa()
        talvezEnriquecerComCorretorDoSistema(itens)
    }

    /** Resposta em cache de "existe um corretor do sistema?" para o campo atual. */
    private fun corretorEstaDisponivel(conf: Configuracoes): Boolean {
        if (sessaoDoCorretor != identificadorDaSessaoDoCampo) {
            sessaoDoCorretor = identificadorDaSessaoDoCampo
            corretorEstavaDisponivel = containerDoApp.corretorDoSistema.estaDisponivel
        }
        return corretorEstavaDisponivel
    }

    /**
     * Complemento opcional: quando o léxico local não conhece nada da palavra sendo digitada,
     * pergunta ao corretor ortográfico do próprio aparelho (API oficial `TextServicesManager`) por
     * candidatas.
     *
     * Toda chamada é assíncrona, estritamente limitada pelo timeout do provedor, e a resposta é
     * descartada a menos que a mesma palavra ainda esteja sendo digitada quando ela chega — assim um
     * provedor lento nunca trava a digitação nem substitui uma palavra que o usuário já deixou para
     * trás. Se o aparelho não tem corretor (ou o usuário o desativou), nada acontece.
     */
    private fun talvezEnriquecerComCorretorDoSistema(itensLocais: List<Sugestao>) {
        val conf = configuracoes
        if (!conf.corretorDoSistema || !conf.sugestoesAtivas) return
        if (itensLocais.isNotEmpty()) return
        // Um campo que pediu para não haver aprendizado personalizado nunca chega ao corretor
        // ortográfico da plataforma: aquele serviço é outro aplicativo e pode não ser local.
        if (!motor.perfil.corretorDoSistemaPermitido || motor.estaDigitandoComando) return
        val palavra = motor.palavraEmComposicao
        if (palavra.length < MINIMO_DE_LETRAS_PARA_O_CORRETOR_DO_SISTEMA) return
        if (containerDoApp.lexico.lexico()?.contem(palavra, conf.idiomaPrincipal) == true) return
        // `isAvailable()` é uma chamada binder ao serviço do sistema; perguntar isso a cada palavra
        // desconhecida era um IPC no caminho da digitação. Uma resposta por sessão de campo basta.
        if (!corretorEstaDisponivel(conf)) return
        val localidade = if (conf.idiomaPrincipal == Idioma.PT_BR) Locale.forLanguageTag("pt-BR") else Locale.US
        // A resposta só vale para o campo em que foi pedida: um provedor lento nunca pode pintar
        // sugestões sobre uma caixa de senha para a qual o usuário mudou enquanto isso.
        val sessao = identificadorDaSessaoDoCampo
        containerDoApp.corretorDoSistema.solicitarSugestoes(palavra, localidade) { candidatas ->
            if (candidatas.isEmpty()) return@solicitarSugestoes
            val filtradas = candidatas
                .asSequence()
                .filter { !it.equals(palavra, ignoreCase = true) }
                .take(3)
                .map { Sugestao(it, TipoDeSugestao.PALAVRA_ATUAL) }
                .toList()
            if (filtradas.isEmpty()) return@solicitarSugestoes
            manipuladorPrincipal.post {
                if (sessao != identificadorDaSessaoDoCampo) return@post
                if (!motor.perfil.corretorDoSistemaPermitido) return@post
                if (motor.palavraEmComposicao != palavra) return@post
                sugestoesAtuais = filtradas
                renderizarFaixa()
            }
        }
    }

    override fun pastilhaDeComandoAtualizada(comando: Comando?, trechoDigitado: String) {
        comandoPendente = comando
        renderizarFaixa()
    }

    override fun estadoDeMaiusculasAlterado(
        maiusculaAtiva: Boolean,
        travamentoAtivo: Boolean,
        momentaneaAtiva: Boolean
    ) {
        if (::vistaDoTeclado.isInitialized) {
            vistaDoTeclado.definirShift(maiusculaAtiva, travamentoAtivo, momentaneaAtiva)
        }
    }

    override fun correcaoAplicada(original: String, corrigida: String) {
        desfazerDisponivel = true
        renderizarFaixa()
    }

    /**
     * O usuário recusou uma correção e manteve uma palavra desconhecida: esse é o sinal mais claro
     * possível de que a palavra é dele. Ela vai para o dicionário pessoal — nunca para um log, nunca
     * para um arquivo que registre a frase de onde ela veio.
     */
    override fun palavraDesconhecidaMantida(palavra: String) {
        containerDoApp.dicionarioPessoal.adicionar(palavra)
    }

    /**
     * O usuário escreveu [palavra] logo depois de [anterior]: é isto que ensina o teclado a prever
     * a próxima palavra das frases que ele usa (`oi` -> `bom`).
     *
     * As guardas não são zelo: campo de senha, campo marcado como "sem sugestões", modo incógnito e
     * a opção desligada nas configurações nunca chegam ao disco. A primeira palavra de uma frase não
     * ensina nada (não há par) e é descartada.
     */
    override fun palavraConfirmada(anterior: String, palavra: String) {
        if (anterior.isEmpty() || palavra.isEmpty()) return
        if (!configuracoes.aprenderFrasesPessoais) return
        if (!motor.perfil.aprendizadoPermitido) return
        containerDoApp.frasesPessoais.registrar(anterior, palavra)
    }

    override fun acaoDoEditorAlterada(identificadorDeAcao: Int) {
        if (!::vistaDoTeclado.isInitialized) return
        vistaDoTeclado.teclaEnter = LayoutsDoTeclado.teclaEnter(
            if (identificadorDeAcao > 0) identificadorDeAcao else null,
            rotuloPara = ::rotuloDoEnter
        )
    }

    /** O rótulo curto da tecla enter, no idioma da interface do teclado. */
    private fun rotuloDoEnter(acaoId: Int): String = when (acaoId) {
        EditorInfo.IME_ACTION_SEARCH -> getString(R.string.key_enter_search)
        EditorInfo.IME_ACTION_SEND -> getString(R.string.key_enter_send)
        EditorInfo.IME_ACTION_DONE -> getString(R.string.key_enter_done)
        EditorInfo.IME_ACTION_NEXT -> getString(R.string.key_enter_next)
        EditorInfo.IME_ACTION_GO -> getString(R.string.key_enter_go)
        else -> ""
    }

    private fun sincronizarDesfazer() {
        desfazerDisponivel = motor.temCorrecaoDesfazivel
        renderizarFaixa()
    }

    private fun renderizarFaixa() {
        if (renderizacaoDaFaixaAgendada) return
        renderizacaoDaFaixaAgendada = true
        manipuladorPrincipal.post {
            renderizacaoDaFaixaAgendada = false
            renderizarFaixaAgora()
        }
    }

    /**
     * Vários retornos de chamada do motor podem disparar para uma única tecla (pastilha de comando,
     * sugestões, desfazer). Todos terminam aqui; o `post` acima colapsa todos num único desenho por
     * quadro.
     */
    private fun renderizarFaixaAgora() {
        if (!::faixa.isInitialized) return
        // O painel que toma a coluna inteira (a grade de emoji) escondeu a faixa de propósito; uma
        // renderização atrasada não pode trazê-la de volta por cima dos emojis.
        if (painelOcupaAColunaInteira()) {
            faixa.visibility = View.GONE
            return
        }
        val conf = configuracoes
        // Um comando pendente ou uma correção que pode ser desfeita é uma decisão que o usuário
        // precisa poder tomar, então essas coisas mantêm a faixa na tela mesmo com as sugestões de
        // palavra desligadas.
        val deveMostrar = comandoPendente != null || desfazerDisponivel
        if (!conf.mostrarFaixaDeSugestoes && !deveMostrar) {
            faixa.visibility = View.GONE
            // A área das teclas retoma os 40 dp que a faixa estava ocupando.
            if (faixa.layoutParams?.height != 0) {
                faixa.layoutParams = faixa.layoutParams?.apply { height = 0 }
                aplicarLayoutDoPainel()
            }
            return
        }
        faixa.visibility = View.VISIBLE
        // `aplicarAparencia` reduz a faixa a altura zero quando as sugestões estão desligadas; uma
        // decisão a ser tomada precisa do espaço de volta — e as teclas têm de abrir mão dele.
        val desejada = dp(ALTURA_DA_FAIXA_DP)
        if (faixa.layoutParams?.height != desejada) {
            faixa.layoutParams = faixa.layoutParams?.apply { height = desejada }
            aplicarLayoutDoPainel()
        }
        val itens = if (sugestoesAtuais.isEmpty() && comandoPendente == null) {
            sugestoesDeComandosFavoritos(conf)
        } else {
            sugestoesAtuais
        }
        faixa.renderizar(
            cores = cores,
            sugestoes = itens,
            comando = comandoPendente,
            prefixo = conf.prefixoDeComando,
            desfazerCorrecao = desfazerDisponivel
        )
    }

    private fun sugestoesDeComandosFavoritos(conf: Configuracoes): List<Sugestao> {
        if (!conf.sugestoesDeComandoAtivas) return emptyList()
        // Nunca num campo de senha, numérico ou de URI: os gatilhos (`/cpf`, `/senha`) são dados do
        // próprio usuário e não podem ser pintados sobre uma caixa de senha. Nada poderia ser
        // inserido ali de qualquer forma.
        if (!perfilAtual.expansoesPermitidas) return emptyList()
        return containerDoApp.comandos.comandos.value
            .asSequence()
            .filter { it.ativo && it.favorito }
            .take(3)
            .map { Sugestao(conf.prefixoDeComando + it.gatilho, TipoDeSugestao.COMANDO_FAVORITO) }
            .toList()
    }

    // ------------------------------------------------------------------ faixa de sugestões

    override fun aoClicarSugestao(sugestao: Sugestao) {
        motor.aplicarSugestao(sugestao)
        sincronizarDesfazer()
    }

    override fun aoClicarPastilhaDeComando(comando: Comando) {
        val entradas = InterpretadorDeVariaveis.extrairEntradas(comando.corpo)
        if (entradas.isEmpty()) {
            val sucesso = motor.expandirComandoNoCursor(comando)
            if (sucesso) {
                comandoPendente = null
                fecharFormularioDeVariaveisEmSilencio()
            }
        } else {
            // Uma coisa de cada vez: um painel atrás do formulário ficaria com as teclas só para si.
            fecharPainel()
            comandoDeVariaveisPendente = comando
            comandoDeVariaveisSubstituiToken = true
            val exibido = formularioDeVariaveis.mostrar(comando, configuracoes.idiomaPrincipal.etiqueta)
            if (!exibido) {
                comandoDeVariaveisPendente = null
            }
        }
        renderizarFaixa()
    }

    override fun aoClicarDesfazerCorrecao() {
        motor.desfazerUltimaCorrecao()
        desfazerDisponivel = false
        renderizarFaixa()
    }
    // ------------------------------------------------------------------ formulário de variáveis

    override fun aoConfirmar(valores: Map<String, String>) {
        val comando = comandoDeVariaveisPendente ?: return
        val ok = if (comandoDeVariaveisSubstituiToken) {
            motor.expandirComandoNoCursor(comando, valores)
        } else {
            motor.inserirExpansao(comando, valores)
        }
        comandoDeVariaveisPendente = null
        formularioDeVariaveis.esconder()
        if (ok) {
            comandoPendente = null
            desfazerDisponivel = false
        }
        renderizarFaixa()
    }

    override fun aoCancelar() {
        comandoDeVariaveisPendente = null
        formularioDeVariaveis.esconder()
        renderizarFaixa()
    }

    private fun fecharFormularioDeVariaveisEmSilencio() {
        comandoDeVariaveisPendente = null
        if (::formularioDeVariaveis.isInitialized) formularioDeVariaveis.esconder()
    }

    // ------------------------------------------------------------------ painéis

    private fun obterDestinoDeTexto(): DestinoDeTextoDoPainel? {
        // O formulário de variáveis tem prioridade: ele é desenhado acima das teclas e, quando está
        // aberto, é o que o usuário está preenchendo — um painel deixado aberto atrás dele não pode
        // roubar as teclas.
        if (::formularioDeVariaveis.isInitialized && formularioDeVariaveis.estaVisivel) return formularioDeVariaveis
        (painelAtivo as? DestinoDeTextoDoPainel)?.let { return it }
        return null
    }
    private fun instanciaDoPainelDeComandos(): PainelDoTeclado {
        return painelDeComandos ?: VistaDoPainelDeComandos(this, containerDoApp.comandos) { configuracoes.prefixoDeComando }.also {
            it.definirTratadorDeEventos { evento -> tratarEventoDePainel(evento) }
            it.definirProvedorDeCores { cores }
            painelDeComandos = it
        }
    }

    private fun instanciaDoPainelDeCopias(): PainelDoTeclado {
        return painelDeCopias ?: VistaDoPainelDeCopias(this, containerDoApp.areaDeTransferencia).also {
            it.definirTratadorDeEventos { evento -> tratarEventoDePainel(evento) }
            it.definirProvedorDeCores { cores }
            painelDeCopias = it
        }
    }

    private fun instanciaDoPainelDeFerramentas(): PainelDoTeclado {
        return painelDeFerramentas ?: VistaDoPainelDeFerramentas(this).also {
            it.definirTratadorDeEventos { evento -> tratarEventoDePainel(evento) }
            it.definirProvedorDeCores { cores }
            painelDeFerramentas = it
        }
    }

    private var painelDeEmoji: PainelDoTeclado? = null

    private fun alternarPainelDeEmoji() {
        // Configurações → "Emojis". A tecla não é desenhada quando isso está desligado, e a entrada
        // nas ferramentas explica por quê em vez de abrir um painel que o usuário desativou.
        if (!configuracoes.emojiAtivo) {
                    mostrarAviso(R.string.toast_emoji_disabled)
            return
        }
        val painel = painelDeEmoji ?: criarPainelDeEmoji().also { painelDeEmoji = it }
        alternarPainel(painel)
    }

    private fun criarPainelDeEmoji(): PainelDoTeclado =
        VistaDoPainelDeEmoji(this, containerDoApp.repositorioDeEmoji) { cores }.also {
            it.definirTratadorDeEvento { evento -> tratarEventoDePainel(evento) }
        }

    private fun alternarPainel(painel: PainelDoTeclado) {
        if (painelAtivo === painel) {
            fecharPainel()
            return
        }
        // Guarda única para todos os caminhos que abrem um painel: o botão da barra de ferramentas,
        // a tecla e a folha de ferramentas. Um painel que desenha conteúdo do próprio usuário nunca
        // abre num campo em que nada poderia ser inserido (senha, número, e-mail, URI).
        if (painel.expoeDadosDoUsuario && !perfilAtual.expansoesPermitidas) {
                    mostrarAviso(R.string.toast_expansion_blocked)
            return
        }
        painelAtivo?.aoFechar()
        hospedeiroDoPainel.removeAllViews()
        hospedeiroDoPainel.addView(
            painel.view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        painelAtivo = painel
        aplicarLayoutDoPainel()
        painel.aoAbrir()
    }

    private fun fecharPainel() {
        painelAtivo?.aoFechar()
        painelAtivo = null
        if (::hospedeiroDoPainel.isInitialized) {
            hospedeiroDoPainel.removeAllViews()
        }
        aplicarLayoutDoPainel()
    }

    /**
     * Dispõe a área de conteúdo conforme o que estiver aberto.
     *
     * Um painel que recebe texto digitado ([DestinoDeTextoDoPainel] — as buscas de emoji e de
     * comando) mantém as teclas na tela na parte de baixo enquanto o painel fica acima delas: um
     * campo de texto dentro da janela do IME não tem método de entrada próprio, então esconder as
     * teclas tornava aquelas buscas impossíveis de digitar (o protocolo `DestinoDeTextoDoPainel`
     * existia exatamente para isso e não tinha view por trás). Painéis que só listam coisas tomam a
     * área inteira e as teclas se escondem.
     *
     * Quem decide se as teclas aparecem **neste momento** é o painel, por
     * [`DestinoDeTextoDoPainel.usaAsTeclas`]: o seletor de emoji abre sem teclas (a grade ocupa a
     * área inteira) e só as chama quando o usuário toca na busca.
     *
     * Um painel com [`PainelDoTeclado.ocupaAColunaInteira`] leva também a barra de ícones e a faixa
     * de sugestões: as duas somem e a altura delas passa a ser do painel, de modo que a janela do
     * IME continua do mesmo tamanho que tinha com o teclado na tela.
     */
    private fun aplicarLayoutDoPainel() {
        val moldura = molduraDeConteudo ?: return
        if (!::hospedeiroDoPainel.isInitialized || !::vistaDoTeclado.isInitialized) return
        val conf = configuracoes
        val painel = painelAtivo
        val painelDeDigitacao = (painel as? DestinoDeTextoDoPainel)?.usaAsTeclas == true
        // Barra e faixa somem quando o painel toma a coluna inteira, e a altura delas vai para ele —
        // por isso estas duas contas ignoram a visibilidade: é `aplicarBandasFixas` quem a decide.
        aplicarBandasFixas(conf)
        val alturaDasTeclas = dp(alturaDasTeclasDp(conf))
        val alturaDaFaixa = if (faixaDesejada(conf)) dp(ALTURA_DA_FAIXA_DP) else 0
        val alturaDaBarra = if (conf.mostrarBarraDeFerramentas) dp(ALTURA_DA_BARRA_DP) else 0
        val alturaDoPainel = when {
            painelDeDigitacao -> dp(alturaDoPainelDeDigitacaoDp(conf, alturaDasTeclas))
            painel != null && painelOcupaAColunaInteira() ->
                alturaDasTeclas + alturaDaFaixa + alturaDaBarra
            else -> alturaDasTeclas
        }

        // Com o painel tomando a coluna, as teclas somem e a moldura é só ele: a janela do IME fica
        // exatamente do tamanho que ela tinha com o teclado, e o aplicativo não perde uma linha.
        moldura.layoutParams = moldura.layoutParams.apply {
            height = when {
                painelDeDigitacao -> alturaDasTeclas + alturaDoPainel
                else -> maxOf(alturaDasTeclas, alturaDoPainel)
            }
        }
        hospedeiroDoPainel.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            alturaDoPainel,
            android.view.Gravity.TOP
        )
        vistaDoTeclado.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            alturaDasTeclas,
            android.view.Gravity.BOTTOM
        )

        when {
            painel == null -> {
                hospedeiroDoPainel.visibility = View.GONE
                vistaDoTeclado.visibility = View.VISIBLE
                vistaDoTeclado.interativa = true
            }

            painelDeDigitacao -> {
                hospedeiroDoPainel.visibility = View.VISIBLE
                vistaDoTeclado.visibility = View.VISIBLE
                vistaDoTeclado.interativa = true
            }

            else -> {
                hospedeiroDoPainel.visibility = View.VISIBLE
                vistaDoTeclado.visibility = View.GONE
                vistaDoTeclado.interativa = false
            }
        }
        moldura.requestLayout()
    }

    private fun tratarEventoDePainel(evento: EventoDePainel) {
        when (evento) {
            is EventoDePainel.InserirTexto -> {
                motor.digitarSimbolo(evento.texto)
                if (!evento.manterPainelAberto) fecharPainel()
            }

            is EventoDePainel.ExpandirComando -> {
                val entradas = InterpretadorDeVariaveis.extrairEntradas(evento.comando.corpo)
                // Num campo de senha/número/URI nada pode ser expandido. O painel continua aberto e
                // diz por quê, em vez de fechar como se tivesse funcionado.
                if (!motor.perfil.expansoesPermitidas) {
                    mostrarAviso(R.string.toast_expansion_blocked)
                    return
                }
                fecharPainel()
                if (entradas.isEmpty()) {
                    // A partir do painel não existe token a substituir: o texto entra na posição do cursor.
                    if (!motor.inserirExpansao(evento.comando)) {
                    mostrarAviso(R.string.toast_expansion_blocked)
                    }
                } else {
                    comandoDeVariaveisPendente = evento.comando
                    comandoDeVariaveisSubstituiToken = false
                    formularioDeVariaveis.mostrar(evento.comando, configuracoes.idiomaPrincipal.etiqueta)
                }
            }

            EventoDePainel.AbrirPainelDeEmoji -> alternarPainelDeEmoji()
            EventoDePainel.AbrirPainelDeCopias -> alternarPainel(instanciaDoPainelDeCopias())
            EventoDePainel.FecharPainel -> fecharPainel()
            // O painel só está redefinindo as próprias medidas (a busca do emoji chama as teclas e
            // as devolve); reabri-lo apagaria a consulta que ele está mostrando.
            EventoDePainel.RecalcularLayoutDoPainel -> aplicarLayoutDoPainel()
            EventoDePainel.AbrirConfiguracoes -> abrirAplicativoDeGerenciamento(AtividadePrincipal.EXTRA_TELA_CONFIGURACOES)
            EventoDePainel.AbrirGerenciadorDeComandos -> abrirAplicativoDeGerenciamento(AtividadePrincipal.EXTRA_TELA_COMANDOS)
            EventoDePainel.EsconderTeclado -> requestHideSelf(0)
        }
    }

    /** Retorno curto e sem conteúdo, no toast do próprio sistema dentro da janela do IME. */
    private fun mostrarAviso(mensagem: Int) {
        android.widget.Toast.makeText(this, mensagem, android.widget.Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------------------ idioma e configurações

    private fun outroIdioma(atual: Idioma): Idioma =
        if (atual == Idioma.PT_BR) Idioma.EN else Idioma.PT_BR

    private fun alternarIdioma() {
        val proximo = outroIdioma(configuracoes.idiomaPrincipal)
        escopoDoServico.launch {
            containerDoApp.configuracoes.atualizar { it.copy(idiomaPrincipal = proximo) }
            containerDoApp.lexico.garantirCarregado(proximo)
            motor.atualizar()
        }
    }


    private fun abrirAplicativoDeGerenciamento(tela: String) {
        val intent = Intent(this, AtividadePrincipal::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(AtividadePrincipal.EXTRA_TELA, tela)
        }
        runCatching { startActivity(intent) }
    }

    // ------------------------------------------------------------------ barra de ferramentas

    override fun aoAbrirComandos() = alternarPainel(instanciaDoPainelDeComandos())

    override fun aoAbrirAplicativo() = abrirAplicativoDeGerenciamento(AtividadePrincipal.EXTRA_TELA_COMANDOS)

    override fun aoAbrirConfiguracoes() = abrirAplicativoDeGerenciamento(AtividadePrincipal.EXTRA_TELA_CONFIGURACOES)

    override fun aoAbrirCopias() = alternarPainel(instanciaDoPainelDeCopias())

    // ------------------------------------------------------------------ ganchos de teste/diagnóstico

    /**
     * Usado pelos testes instrumentados: expõe a view viva do teclado para o UiAutomator conferir
     * a geometria das teclas. Não faz parte do comportamento voltado ao usuário.
     */
    fun vistaDoTecladoParaTestes(): VistaDoTeclado? = if (::vistaDoTeclado.isInitialized) vistaDoTeclado else null

    /** Exposta para o teste conferir o empilhamento: a faixa de sugestões fica **abaixo** da barra de ícones. */
    fun faixaDeSugestoesParaTestes(): VistaDaFaixaDeSugestoes? = if (::faixa.isInitialized) faixa else null

    /** Exposta para o mesmo teste do empilhamento. */
    fun barraDeFerramentasParaTestes(): VistaDaBarraDeFerramentas? =
        if (::barraDeFerramentas.isInitialized) barraDeFerramentas else null

    fun motorDeDigitacaoParaTestes(): MotorDeDigitacao = motor

    /** O seletor de emoji vivo, quando ele é o painel aberto — usado pelos testes instrumentados. */
    fun painelDeEmojiParaTestes(): VistaDoPainelDeEmoji? = painelDeEmoji as? VistaDoPainelDeEmoji

    /**
     * True quando um editor está realmente conectado. O UiAutomator não distingue um teclado que
     * está apenas na tela de um que já tem uma `InputConnection`, e uma tecla pressionada nesse
     * intervalo se perderia em silêncio — os testes instrumentados esperam por isto antes de digitar.
     */
    fun temEditorAtivoParaTestes(): Boolean = currentInputConnection != null

    companion object {
        /**
         * A instância viva do serviço, apenas para testes instrumentados (eles rodam neste
         * processo). Limpa em [onDestroy] para nunca manter o serviço vivo.
         */
        @Volatile
        var instanciaParaTestes: TecladoExpansor? = null
            private set

        /**
         * Altura da faixa de sugestões.
         *
         * O teclado de referência não tem faixa nenhuma nas capturas de tela (o campo estava
         * vazio). Ela nasceu com 30 dp — estreita demais para as pastilhas, que encostavam nas
         * bordas da banda — e agora tem 40 dp. Os presets de `AlturaDoTeclado` cresceram os mesmos
         * 10 dp, de modo que a **área das teclas continua com os 224 dp calibrados** pela
         * referência; só a faixa ficou maior.
         */
        private const val ALTURA_DA_FAIXA_DP = 40

        /** Altura da barra de ferramentas de ícones, medida das capturas do teclado de referência (68 px @ 2x). */
        private const val ALTURA_DA_BARRA_DP = 34

        /**
         * Altura que o painel de busca de emoji/comando ocupa acima das teclas enquanto está
         * aberto. As teclas continuam visíveis abaixo dele porque um campo de texto dentro da
         * janela do IME não tem método de entrada próprio — o próprio teclado precisa alimentar o
         * campo de busca.
         */
        private const val ALTURA_DO_PAINEL_DE_DIGITACAO_DP = 220

        /** Nunca deixar o painel abaixo disto, nem numa tela baixa demais para o tamanho preferido. */
        private const val ALTURA_MINIMA_DO_PAINEL_DP = 120

        /** Espaço vertical reservado para o campo do aplicativo enquanto um painel de busca está aberto. */
        private const val AREA_MINIMA_DO_EDITOR_DP = 120

        /** Abaixo deste comprimento não vale a pena consultar o corretor do sistema (e ele costuma errar). */
        private const val MINIMO_DE_LETRAS_PARA_O_CORRETOR_DO_SISTEMA = 4
    }
}
