package com.expansor.keyboard.e2e

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.provider.Settings as ConfiguracoesDoAndroid
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.expansor.keyboard.AplicativoExpansor
import com.expansor.keyboard.R
import com.expansor.keyboard.core.model.Comando
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.typing.MotorDeDigitacao
import com.expansor.keyboard.debug.AtividadeDeTesteDeDigitacao
import com.expansor.keyboard.ime.TecladoExpansor
import com.expansor.keyboard.ime.keyboard.CadenciaDeApagamento
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Testes de ponta a ponta contra o IME de verdade, em um aparelho/emulador.
 *
 * Eles conduzem o teclado como uma pessoa faz (tocando nas teclas pelos nós de acessibilidade que o
 * nosso `ExploreByTouchHelper` publica) e depois leem o conteúdo real do `EditText` pela atividade
 * de teste de depuração, então nada é simulado: o que é verificado é o que um usuário obteria.
 *
 * Toda descrição vem dos próprios recursos de texto do app (`key_desc_*`), nunca de um rótulo
 * fixo no código: o teclado fala o idioma do aparelho, então os testes também precisam falar.
 *
 * Rode com:
 *   `adb shell am instrument -w -e class com.expansor.keyboard.e2e.TesteDePontaAPontaDoTeclado \
 *      com.expansor.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner`
 * (ou `./gradlew connectedDebugAndroidTest`, que reinstala o app e pode perder a seleção do IME —
 * isso é comportamento do sistema, não um bug; ver docs/TEST_REPORT.md).
 */
@RunWith(AndroidJUnit4::class)
class TesteDePontaAPontaDoTeclado {

    private lateinit var dispositivo: UiDevice
    private val contexto: Context = ApplicationProvider.getApplicationContext()

    private val componenteDoIme = "com.expansor.keyboard.debug/com.expansor.keyboard.ime.TecladoExpansor"

    @Before
    fun preparar() {
        dispositivo = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        dispositivo.wakeUp()
        shell("input keyevent 82")
        // Guarda o teclado que o dono estava usando: no fim, é ele que volta, não o Gboard. Num
        // aparelho pessoal trocar o teclado ativo e não devolver é efeito colateral inaceitável.
        tecladoAnterior = ConfiguracoesDoAndroid.Secure.getString(
            contexto.contentResolver,
            ConfiguracoesDoAndroid.Secure.DEFAULT_INPUT_METHOD
        )
        shell("ime enable $componenteDoIme")
        shell("ime set $componenteDoIme")
        aguardarImeSelecionado()
        // Nunca deixe uma execução anterior (ou uma sessão manual) decidir o resultado: os testes
        // começam nos padrões embarcados e com a lista de comandos vazia.
        val container = (contexto as AplicativoExpansor).container
        runBlocking { container.configuracoes.gravar(Configuracoes()) }
        container.comandos.comandos.value.toList().forEach { container.comandos.excluir(it.identificador) }
        abrirBancada()
    }

    @After
    fun encerrar() {
        val anterior = tecladoAnterior
        if (anterior.isNullOrBlank()) {
            shell("ime set com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME")
        } else {
            shell("ime set $anterior")
        }
    }

    private var tecladoAnterior: String? = null

    // ------------------------------------------------------------------ digitação

    @Test
    fun digitaLetrasNoAppDeDestino() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        digitarTexto("bom")
        // A capitalização automática vem ligada por padrão, então a primeira letra do campo é maiúscula.
        assertEquals("Bom", textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES))
    }

    @Test
    fun apagarRemoveUmCaractere() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        digitarTexto("casa")
        tocar(r(R.string.key_desc_backspace))
        val texto = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue("esperava 'Cas', veio '$texto'", texto.equals("Cas", ignoreCase = true))
    }

    /**
     * BUG-060 — *"quando tem uma palavra selecionada ele não remove o texto selecionado"*.
     *
     * O motor de digitação nunca soube que havia seleção: a única posição que ele recebia era o
     * **início** dela, e toda exclusão saía por `deleteSurroundingText`, que age em torno do cursor e
     * por contrato **exclui a seleção**. Neste campo de verdade, com `dia` selecionado em `bom dia`,
     * o `⌫` apagava o espaço e deixava `dia` destacado — o texto selecionado continuava na tela e uma
     * letra que ninguém pediu para apagar sumia.
     */
    @Test
    fun apagarComTextoSelecionadoRemoveSoASelecao() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val campo = AtividadeDeTesteDeDigitacao.instancia?.campoSimples ?: return@runOnMainSync
            campo.setText("bom dia")
            campo.setSelection(4, 7)
        }
        dispositivo.waitForIdle()
        aguardarTecladoParado()

        tocar(r(R.string.key_desc_backspace))

        val texto = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertEquals("só o texto selecionado podia sair", "bom ", texto)
    }

    /**
     * BUG-062 — *"o botão de backspace às vezes não clica com o toque"*.
     *
     * Um dedo que escorrega para fora da tecla tem a pressão cancelada — é o que impede continuar
     * apagando com o dedo já longe dela. Só que o cancelamento matava a repetição **para sempre**:
     * de volta à tecla e ainda segurando, o `⌫` apagava uma letra e parava. O teste mede a diferença:
     * um único caractere só pode ter vindo do toque de soltura, e a repetição reagendada apaga muito
     * mais do que isso.
     */
    @Test
    fun segurarOApagarContinuaDepoisDeODedoEscorregarParaFora() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        val textoBase = (0 until 8)
            .map { indice -> ('a' + indice).toString().repeat(10) }
            .joinToString(" ")
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val campo = AtividadeDeTesteDeDigitacao.instancia?.campoSimples ?: return@runOnMainSync
            campo.setText(textoBase)
            campo.setSelection(textoBase.length)
        }
        dispositivo.waitForIdle()
        assertEquals(textoBase, textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES))

        assertTrue(
            "a tecla do apagar não foi encontrada",
            segurarEscorregando(r(R.string.key_desc_backspace), 2_000L)
        )

        val depois = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue("o campo perdeu texto do meio: '$textoBase' virou '$depois'", textoBase.startsWith(depois))
        val apagados = textoBase.length - depois.length
        assertTrue(
            "o gesto apagou $apagados caracteres: um é exatamente o que sai quando o escorregão mata a " +
                "repetição; segurando de verdade o campo fica quase vazio (sobrou '$depois')",
            apagados > 1
        )
    }

    /**
     * Issue #5 — o gesto do Gboard: depois de cerca de um segundo com o dedo no apagar, ele deixa de
     * apagar letra por letra e passa a apagar palavra por palavra.
     *
     * A prova é **quantidade**: o modo letra a letra não passa de um caractere por
     * `INTERVALO_DO_CARACTERE_MS` depois do atraso inicial, então esse teto é calculado a partir das
     * constantes de produção. Qualquer coisa acima dele só pode ter vindo da fase de palavra. Assim
     * o teste não depende de quantos tiques couberam no gesto — um aparelho lento apaga menos, mas
     * ainda assim mais do que o modo antigo conseguiria.
     *
     * O texto entra direto no campo de propósito: o que se mede aqui é a exclusão, não a digitação, e
     * 87 teclas sintéticas custariam mais que a suíte inteira sem mudar nada do que se quer provar.
     */
    @Test
    fun segurarOApagarTrocaParaPalavraPorPalavra() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        // Oito palavras de dez letras: cada tique da fase de palavra leva onze caracteres (a palavra
        // e o espaço que a precede), o que abre uma distância enorme do ritmo de um por vez.
        val textoBase = (0 until 8)
            .map { indice -> ('a' + indice).toString().repeat(10) }
            .joinToString(" ")
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val campo = AtividadeDeTesteDeDigitacao.instancia?.campoSimples ?: return@runOnMainSync
            campo.setText(textoBase)
            campo.setSelection(textoBase.length)
        }
        dispositivo.waitForIdle()

        val antes = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertEquals("o campo de teste precisa começar com o texto base", textoBase, antes)

        val duracaoDoGestoMs = 2_000L
        assertTrue(
            "a tecla do apagar não foi encontrada para o toque longo",
            segurar(r(R.string.key_desc_backspace), duracaoDoGestoMs)
        )

        val depois = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue("o campo perdeu texto do meio: '$antes' virou '$depois'", antes.startsWith(depois))
        val maximoSoComLetras =
            (duracaoDoGestoMs - CadenciaDeApagamento.ATRASO_INICIAL_MS) /
                CadenciaDeApagamento.INTERVALO_DO_CARACTERE_MS
        val apagados = antes.length - depois.length
        assertTrue(
            "o apagar segurado removeu $apagados de ${antes.length} caracteres; apagando só letra " +
                "por letra não passaria de $maximoSoComLetras, então a fase de palavra não entrou " +
                "(sobrou '$depois')",
            apagados > maximoSoComLetras
        )
    }

    @Test
    fun espacoConfirmaAPalavraEAcrescentaUmEspaco() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        digitarTexto("oi")
        tocar(r(R.string.key_desc_space))
        val texto = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue("esperava a palavra e um espaço, veio '$texto'", texto.equals("Oi ", ignoreCase = true))
    }

    /**
     * O shift de uma letra, no meio da frase — onde a capitalização automática está desligada e
     * portanto o que sair em maiúscula só pode ter vindo do toque no shift.
     *
     * No **início** do campo o mesmo gesto produz minúscula de propósito (BUG-071): ali a tecla já
     * está em maiúscula pela regra automática, e o toque é o "não quero maiúscula aqui".
     */
    @Test
    fun shiftProduzMaiuscula() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        digitarTexto("oi")
        tocar(r(R.string.key_desc_space))
        aguardarTecladoParado()
        tocar(r(R.string.key_desc_shift))
        tocarTecla('b')
        val texto = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue("esperava um B maiúsculo, veio '$texto'", texto.startsWith("Oi B"))
    }

    /**
     * BUG-071 — *"se eu quiser começar o texto com letra minúscula eu não consigo"*.
     *
     * No campo vazio a capitalização automática já desenha as teclas em maiúscula; o toque no shift
     * tem de apagá-la naquele ponto, senão o começo de qualquer texto é uma maiúscula obrigatória.
     */
    @Test
    fun umToqueNoShiftComecaOTextoEmMinuscula() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        aguardarTecladoParado()
        tocar(r(R.string.key_desc_shift))
        tocarTecla('b')
        val texto = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertEquals("esperava um 'b' minúsculo, veio '$texto'", "b", texto)
    }

    /**
     * BUG-054 — *"o caps lock de uma letra só não funciona: ele faz como se fosse o travado"*.
     *
     * O ciclo do shift travava em qualquer segundo toque, sem prazo. Este é o gesto que caía ali:
     * o usuário toca, não vê nada mudar (no início da frase as teclas já estão em maiúscula pela
     * capitalização automática), toca de novo com calma e passa a digitar. Com o prazo do toque
     * duplo, dois toques separados são dois toques de um caractere — e o campo recebe só a primeira
     * letra em maiúscula.
     */
    @Test
    fun doisToquesSeparadosNoShiftNaoTravamAsMaiusculas() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        // No meio de uma frase a capitalização automática está desligada, então o que aparecer em
        // maiúscula depois disto só pode ter vindo do shift.
        digitarTexto("oi")
        tocar(r(R.string.key_desc_space))
        aguardarTecladoParado()

        tocar(r(R.string.key_desc_shift))
        Thread.sleep(MotorDeDigitacao.JANELA_DO_TOQUE_DUPLO_MS + 250)
        tocar(r(R.string.key_desc_shift))
        tocarTecla('b')
        tocarTecla('c')
        val texto = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertEquals(
            "dois toques separados não podem virar caps lock: esperava 'Oi bc', veio '$texto'",
            "Oi bc",
            texto
        )
    }

    /**
     * O pedido do dono sobre a ordem das bandas: os ícones de configuração em cima e as
     * recomendações logo abaixo deles. A faixa de sugestões completa as teclas, então ela é a
     * última banda antes delas.
     */
    @Test
    fun aFaixaDeSugestoesFicaAbaixoDaBarraDeFerramentas() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        aguardarTecladoParado()
        var faixaTopo = Int.MIN_VALUE
        var barraBase = Int.MAX_VALUE
        var faixaAltura = 0
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val faixa = TecladoExpansor.instanciaParaTestes?.faixaDeSugestoesParaTestes()
                ?: throw AssertionError("a faixa de sugestões não foi criada")
            val barra = TecladoExpansor.instanciaParaTestes?.barraDeFerramentasParaTestes()
                ?: throw AssertionError("a barra de ferramentas não foi criada")
            val posicaoDaFaixa = IntArray(2)
            val posicaoDaBarra = IntArray(2)
            faixa.getLocationOnScreen(posicaoDaFaixa)
            barra.getLocationOnScreen(posicaoDaBarra)
            faixaTopo = posicaoDaFaixa[1]
            faixaAltura = faixa.height
            barraBase = posicaoDaBarra[1] + barra.height
        }
        assertTrue(
            "a faixa de sugestões (topo $faixaTopo, altura $faixaAltura) precisa começar abaixo do " +
                "fim da barra de ícones (base $barraBase)",
            faixaTopo >= barraBase
        )
        assertTrue("a faixa precisa estar na tela para o teste valer", faixaAltura > 0)
    }

    @Test
    fun paginaDeSimbolosDigitaArroba() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        tocar(r(R.string.key_desc_symbols))
        tocarTecla('@')
        assertEquals("@", textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES))
    }

    @Test
    fun toqueLongoExpoeAsOpcoesDeAcento() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        val tecla = localizarTeclaDeLetra('a')
        assertNotNull("a tecla 'a' não foi encontrada", tecla)
        val limites = tecla!!.visibleBounds
        val instrumentacao = InstrumentationRegistry.getInstrumentation()
        // Eventos de ponteiro injetados (não um comando de shell): a conexão de acessibilidade fica
        // livre enquanto o dedo está "para baixo", e é isso que permite ler o popup no meio do gesto.
        val instanteDoToque = android.os.SystemClock.uptimeMillis()
        val aoPressionar = MotionEvent.obtain(
            instanteDoToque, instanteDoToque, MotionEvent.ACTION_DOWN,
            limites.centerX().toFloat(), limites.centerY().toFloat(), 0
        )
        instrumentacao.sendPointerSync(aoPressionar)
        Thread.sleep(700) // mais longo que o atraso de toque longo do teclado
        // Lido pelo próprio serviço de acessibilidade (UiAutomation), não pela visão filtrada do
        // UiAutomator: é exatamente a árvore que um leitor de tela recebe com o popup aberto.
        val acentuado = aguardarNoDeAcentoDoServicoDeAcessibilidade('a')
        val instanteDeSoltar = android.os.SystemClock.uptimeMillis()
        val aoSoltar = MotionEvent.obtain(
            instanteDoToque, instanteDeSoltar, MotionEvent.ACTION_UP,
            limites.centerX().toFloat(), limites.centerY().toFloat(), 0
        )
        instrumentacao.sendPointerSync(aoSoltar)
        assertNotNull(
            "o popup de acentos não foi publicado aos serviços de acessibilidade: um leitor de " +
                "tela não alcançaria as variantes além da padrão",
            acentuado
        )
        dispositivo.waitForIdle()
    }

    /** Procura uma variante acentuada de [letra] na árvore de acessibilidade de todas as janelas. */
    private fun aguardarNoDeAcentoDoServicoDeAcessibilidade(letra: Char): String? {
        val automacao = InstrumentationRegistry.getInstrumentation().uiAutomation
        val prazo = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < prazo) {
            for (janela in automacao.windows) {
                val raiz = try {
                    janela.root
                } catch (_: Throwable) {
                    null
                } ?: continue
                localizarAcentoEm(raiz, letra)?.let { return it }
            }
            Thread.sleep(100)
        }
        return null
    }

    private fun localizarAcentoEm(no: AccessibilityNodeInfo, letra: Char): String? {
        val rotulo = no.contentDescription?.toString() ?: no.text?.toString()
        if (rotulo != null && rotulo.length == 1 && letraBaseDe(rotulo[0]) == letra) return rotulo
        for (i in 0 until no.childCount) {
            val filho = no.getChild(i) ?: continue
            localizarAcentoEm(filho, letra)?.let { return it }
        }
        return null
    }

    /** `a` para `ã`, `á`, `À`…: a letra sem os seus diacríticos, ou null para uma letra simples. */
    private fun letraBaseDe(c: Char): Char? {
        if (c in 'a'..'z' || c in 'A'..'Z') return null
        val base = java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD)
            .firstOrNull() ?: return null
        return base.lowercaseChar().takeIf { it in 'a'..'z' }
    }

    // ------------------------------------------------------------------ reconhecimento de toque (Issue #2)

    /**
     * Guarda do Issue #2: *"frequentemente os toques nas teclas não são reconhecidos"*.
     *
     * Uma rajada sem pausa entre as teclas é o cenário do dedo rápido. Todos os eventos são
     * injetados antes de qualquer espera, então o teclado precisa resolvê-los na ordem em que
     * chegam — nada de "deu tempo de redesenhar".
     */
    @Test
    fun toquesRapidosEmSequenciaNaoPerdemNenhumCaractere() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        aguardarTecladoParado()
        val sequencia = "asdfghjkl"
        val alvos = sequencia.map { letra ->
            val limites = limitesDaTeclaDeLetra(letra)
            assertNotNull("a tecla '$letra' não foi encontrada na tela", limites)
            limites!!
        }
        val instrumentacao = InstrumentationRegistry.getInstrumentation()
        var instante = android.os.SystemClock.uptimeMillis()
        val eventos = ArrayList<MotionEvent>()
        for (limites in alvos) {
            val x = limites.exactCenterX()
            val y = limites.exactCenterY()
            eventos += MotionEvent.obtain(instante, instante, MotionEvent.ACTION_DOWN, x, y, 0)
            eventos += MotionEvent.obtain(instante, instante + 24, MotionEvent.ACTION_UP, x, y, 0)
            // 40 ms por tecla: mais rápido que um digitador humano apressado.
            instante += 40
        }
        for (evento in eventos) {
            instrumentacao.sendPointerSync(evento)
            evento.recycle()
        }
        dispositivo.waitForIdle()
        val texto = aguardarTexto(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertEquals(
            "a rajada de toques precisa produzir exatamente a sequência digitada, sem perder tecla",
            sequencia,
            texto.lowercase()
        )
    }

    /**
     * O recuo invisível à esquerda da linha ASDF devolvia "nenhuma tecla": o ponteiro inteiro era
     * descartado em `tratarPonteiroParaBaixo` e o toque não digitava, não vibrava e não desenhava
     * nada. Quem mira o `a` pela coluna do `q` caía exatamente ali.
     */
    @Test
    fun toqueNoRecuoLateralDoTecladoAindaDigitaATeclaMaisProxima() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        aguardarTecladoParado()
        val a = limitesDaTeclaDeLetra('a')
        assertNotNull("a tecla 'a' não foi encontrada", a)
        // 12 dp à esquerda do 'a': dentro do recuo invisível da linha ASDF, fora da folga de acerto
        // do próprio 'a' — é o ponto que antes não respondia.
        val x = a!!.left - 12f * contexto.resources.displayMetrics.density
        toqueRapido(x, a.exactCenterY())
        dispositivo.waitForIdle()
        val texto = aguardarTexto(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertEquals(
            "o recuo à esquerda do 'a' é a faixa que antes não respondia: precisa digitar 'a'",
            "a",
            texto.lowercase()
        )
    }

    /**
     * O dedo que sai da tecla e volta antes de soltar. Antes, o cancelamento era irreversível e a
     * tecla era descartada mesmo com o dedo terminando em cima dela.
     */
    @Test
    fun toqueQueSaiEDevolveParaATeclaAindaDigita() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        aguardarTecladoParado()
        val a = limitesDaTeclaDeLetra('a')
        assertNotNull("a tecla 'a' não foi encontrada", a)
        val x = a!!.exactCenterX()
        val y = a.exactCenterY()
        // Longe o bastante para estourar a folga de cancelamento (0,55 da altura), mas ainda dentro
        // da janela do teclado: sair da janela faria o sistema mandar CANCEL, que é outro assunto.
        val foraY = y + a.height() * 1.4f
        // Entregue direto à view, e não pelo `sendPointerSync`: um MOVE injetado pode ser engolido
        // pelo despachante do sistema, e o que este teste precisa provar é a regra do teclado
        // (cancelou e voltou ⇒ digita), não o caminho do sistema — esse a rajada acima já cobre.
        gestoNoTeclado(
            MotionEvent.ACTION_DOWN to (x to y),
            MotionEvent.ACTION_MOVE to (x to foraY),
            MotionEvent.ACTION_MOVE to (x to y),
            MotionEvent.ACTION_UP to (x to y)
        )
        dispositivo.waitForIdle()
        val texto = aguardarTexto(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertEquals("o dedo voltou para a tecla antes de soltar, então o 'a' tinha de entrar", "a", texto.lowercase())
    }

    /**
     * Entrega uma sequência de eventos direto à `VistaDoTeclado`, em coordenadas de tela.
     *
     * O `dispatchTouchEvent` da view espera coordenadas dela mesma, então a origem na tela é
     * descontada aqui — assim os testes podem continuar falando em pixels de tela, como o resto do
     * arquivo.
     */
    private fun gestoNoTeclado(vararg passos: Pair<Int, Pair<Float, Float>>) {
        val instrumentacao = InstrumentationRegistry.getInstrumentation()
        instrumentacao.runOnMainSync {
            val vista = TecladoExpansor.instanciaParaTestes?.vistaDoTecladoParaTestes()
                ?: throw AssertionError("o teclado não está vivo")
            val origem = IntArray(2)
            vista.getLocationOnScreen(origem)
            var instante = android.os.SystemClock.uptimeMillis()
            for ((acao, ponto) in passos) {
                val evento = MotionEvent.obtain(
                    instante,
                    instante,
                    acao,
                    ponto.first - origem[0],
                    ponto.second - origem[1],
                    0
                )
                vista.dispatchTouchEvent(evento)
                evento.recycle()
                instante += 15
            }
        }
    }

    /**
     * A barra de espaço tem um gatilho de 14 dp para virar movimento de cursor. Uma deriva de 2 dp
     * não pode transformar um toque de espaço em nada.
     */
    @Test
    fun toqueNaBarraDeEspacoComDerivaMinimaInsereEspaco() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        aguardarTecladoParado()
        val espaco = limitesNaTela(r(R.string.key_desc_space))
        assertNotNull("a barra de espaço não foi encontrada", espaco)
        val x = espaco!!.exactCenterX()
        val y = espaco.exactCenterY()
        val instrumentacao = InstrumentationRegistry.getInstrumentation()
        val inicio = android.os.SystemClock.uptimeMillis()
        // 2 dp de deriva: o tremor normal de um polegar, muito abaixo do gatilho de 14 dp.
        val deriva = 2f * contexto.resources.displayMetrics.density
        val eventos = listOf(
            MotionEvent.obtain(inicio, inicio, MotionEvent.ACTION_DOWN, x, y, 0),
            MotionEvent.obtain(inicio, inicio + 15, MotionEvent.ACTION_MOVE, x + deriva, y + deriva, 0),
            MotionEvent.obtain(inicio, inicio + 30, MotionEvent.ACTION_UP, x + deriva, y + deriva, 0)
        )
        for (evento in eventos) {
            instrumentacao.sendPointerSync(evento)
            evento.recycle()
        }
        dispositivo.waitForIdle()
        val texto = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue("um toque de espaço com deriva de 2 dp precisa inserir o espaço, veio '$texto'", texto == " ")
    }

    /** Um toque curto de verdade (28 ms), na coordenada de tela pedida. */
    private fun toqueRapido(x: Float, y: Float, duracaoMs: Long = 28) {
        val instrumentacao = InstrumentationRegistry.getInstrumentation()
        val inicio = android.os.SystemClock.uptimeMillis()
        val eventos = listOf(
            MotionEvent.obtain(inicio, inicio, MotionEvent.ACTION_DOWN, x, y, 0),
            MotionEvent.obtain(inicio, inicio + duracaoMs, MotionEvent.ACTION_UP, x, y, 0)
        )
        for (evento in eventos) {
            instrumentacao.sendPointerSync(evento)
            evento.recycle()
        }
    }

    /**
     * Coordenadas de toque vêm da árvore de acessibilidade, nunca da geometria interna da view.
     *
     * A primeira versão destes testes usava `VistaDoTeclado.encontrarLimitesDaTecla` e errava o alvo:
     * o teclado ainda estava terminando a animação de entrada, então a posição lida não era a que o
     * sistema usava para despachar o toque (a rajada saiu "1e..." no lugar de "as...", e o toque na
     * barra de espaço digitou um "P"). Os nós de acessibilidade são a posição que o próprio sistema
     * publica, a mesma que os outros testes deste arquivo já usam há tempo.
     */
    private fun limitesNaTela(descricao: String): android.graphics.Rect? =
        dispositivo.wait(Until.findObject(By.desc(descricao)), 2_000)?.visibleBounds

    private fun limitesDaTeclaDeLetra(letra: Char): android.graphics.Rect? =
        localizarTeclaDeLetra(letra)?.visibleBounds

    /** Espera o teclado parar de se mover antes de medir onde as teclas estão. */
    private fun aguardarTecladoParado() {
        dispositivo.waitForIdle()
        Thread.sleep(250)
        dispositivo.waitForIdle()
    }

    /** O texto do campo, esperando o suficiente para o IPC do editor chegar. */
    private fun aguardarTexto(idDoCampo: Int, prazoMs: Long = 1_500): String {
        val prazo = System.currentTimeMillis() + prazoMs
        var texto = textoDoCampo(idDoCampo)
        while (texto.isEmpty() && System.currentTimeMillis() < prazo) {
            Thread.sleep(25)
            texto = textoDoCampo(idDoCampo)
        }
        return texto
    }

    // ------------------------------------------------------------------ painéis

    @Test
    fun painelDeEmojiInsereUmEmoji() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue("a tecla de emoji não foi encontrada", tocar(r(R.string.key_desc_emoji)))
        // As células de emoji são os botões descritos como "Inserir …", nunca as teclas — e com o
        // seletor aberto as teclas saem da tela (veja `painelDeEmojiEscondeAsTeclasDeLetra`).
        val emoji = aguardarCelulaDeEmoji()
        assertNotNull("a grade de emojis não publicou nenhuma célula acessível", emoji)
        emoji!!.click()
        dispositivo.waitForIdle()
        val texto = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue("um emoji deveria ter sido inserido, veio '$texto'", texto.isNotEmpty())
        // Um emoji é um único ponto de código fora do BMP: duas unidades UTF-16.
        assertTrue(
            "esperava um par de surrogates em '$texto'",
            texto.codePointCount(0, texto.length) < texto.length
        )
    }

    /**
     * O seletor de emoji abre **sem as teclas de letras**: o painel toma a área inteira do teclado e
     * o que se vê são só emojis (pedido do dono no aparelho dele).
     *
     * Com as teclas na tela o painel ficava com 220 dp e a grade cabia em três fileiras, o que
     * também é a razão de a lista parecer que não subia.
     */
    @Test
    fun painelDeEmojiEscondeAsTeclasDeLetra() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue("a tecla de emoji não foi encontrada", tocar(r(R.string.key_desc_emoji)))
        dispositivo.waitForIdle()
        val descricaoDaLetraA = r(R.string.key_desc_char, "a")
        assertNull(
            "com o seletor de emoji aberto a tecla '$descricaoDaLetraA' não pode estar na tela",
            dispositivo.wait(Until.findObject(By.desc(descricaoDaLetraA)), 1_000)
        )
        val teclado = TecladoExpansor.instanciaParaTestes?.vistaDoTecladoParaTestes()
            ?: throw AssertionError("o teclado não foi criado")
        assertEquals(
            "as teclas precisam ficar GONE com o seletor de emoji aberto",
            android.view.View.GONE,
            teclado.visibility
        )
        assertNotNull("a grade de emojis não publicou nenhuma célula acessível", aguardarCelulaDeEmoji())
    }

    /**
     * A grade de emoji rola para cima com o dedo.
     *
     * O dono relatou que "o slider de emojis não vai pra cima". A causa era o arremesso
     * (`GradeDeEmoji.arremessar`) com o sinal da velocidade invertido: a lista subia com o dedo e
     * voltava para o topo ao soltar. A prova aqui é a única que importa — depois do arrasto, o topo
     * da grade está em outra fileira.
     */
    @Test
    fun aGradeDeEmojiRolaComOArrastoParaCima() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue("a tecla de emoji não foi encontrada", tocar(r(R.string.key_desc_emoji)))
        // "Recentes" pode ter um emoji só — e aí não há o que rolar. Uma categoria tem a grade cheia.
        abrirCategoriaCheia()
        val antes = emojisNaTela()
        assertTrue("a categoria precisa mostrar emojis suficientes para rolar, veio $antes", antes.size >= 8)

        // O arrasto começa no meio da grade e sobe duas células: longe da borda inferior, que o
        // sistema reserva para o gesto de "início", e longe da borda de cima.
        val celulas = dispositivo.findObjects(By.clazz("android.widget.Button"))
            .filter { it.contentDescription?.contains(marcadorDeEmoji()) == true }
            .sortedBy { it.visibleBounds.centerY() }
        val celula = celulas[celulas.size / 2]
        val limites = celula.visibleBounds
        arrastarVertical(limites.centerX(), limites.centerY(), limites.centerY() - limites.height() * 2)
        dispositivo.waitForIdle()

        assertEquals(
            "o arrasto é rolagem, não escolha: nenhum emoji pode ter sido inserido",
            "",
            textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        )
        // O seletor continua aberto (as teclas seguem escondidas) com a grade rolada.
        assertEquals(
            "o seletor de emoji não pode ter se fechado com o arrasto",
            android.view.View.GONE,
            aguardarVisibilidadeDoTeclado(android.view.View.GONE)
        )
        val painel = TecladoExpansor.instanciaParaTestes?.painelDeEmojiParaTestes()
            ?: throw AssertionError("o seletor de emoji não foi criado")
        assertTrue("a grade não rolou nenhum pixel (scrollY=${painel.rolagemDaGradeParaTestes()})", painel.rolagemDaGradeParaTestes() > 0)
        // A prova que interessa: o que está no topo da grade agora não é o que estava antes. A
        // árvore de acessibilidade da grade não serve de sonda aqui — ela é republicada por
        // `ExploreByTouchHelper` e fica vazia enquanto o arremesso não termina.
        assertTrue(
            "a grade rolou ${painel.rolagemDaGradeParaTestes()} px mas continua mostrando a primeira fileira",
            painel.fileiraDoTopoParaTestes() >= 2
        )
    }

    /**
     * Arrasta o dedo na vertical em 120 ms — bem menos que os 380 ms do pressionamento longo, para
     * o gesto nunca virar uma escolha de emoji.
     */
    private fun arrastarVertical(x: Int, deY: Int, paraY: Int, passos: Int = 12) {
        val instrumentacao = InstrumentationRegistry.getInstrumentation()
        val inicio = SystemClock.uptimeMillis()
        fun evento(tipo: Int, y: Int, quando: Long) =
            MotionEvent.obtain(inicio, quando, tipo, x.toFloat(), y.toFloat(), 0)
        instrumentacao.sendPointerSync(evento(MotionEvent.ACTION_DOWN, deY, inicio))
        for (passo in 1..passos) {
            val y = deY + (paraY - deY) * passo / passos
            instrumentacao.sendPointerSync(evento(MotionEvent.ACTION_MOVE, y, inicio + 120L * passo / passos))
        }
        instrumentacao.sendPointerSync(evento(MotionEvent.ACTION_UP, paraY, inicio + 130L))
    }

    /** Abre a primeira categoria de emoji, que sempre tem a grade cheia (ao contrário de "Recentes"). */
    private fun abrirCategoriaCheia() {
        val aba = dispositivo.wait(Until.findObject(By.text(r(R.string.emoji_cat_faces))), 5_000)
            ?: throw AssertionError("a aba de categorias não apareceu no seletor de emoji")
        aba.click()
        dispositivo.waitForIdle()
        val prazo = System.currentTimeMillis() + 5_000
        while (emojisNaTela().size < 8 && System.currentTimeMillis() < prazo) Thread.sleep(150)
    }

    /** Os emojis publicados agora, pela descrição de acessibilidade de cada célula. */
    private fun emojisNaTela(): List<String> =
        dispositivo.findObjects(By.clazz("android.widget.Button"))
            .mapNotNull { it.contentDescription }
            .filter { it.contains(marcadorDeEmoji()) }

    /**
     * Espera a view do teclado chegar a [esperada] (`View.VISIBLE` ou `View.GONE`) e devolve o que
     * encontrou.
     *
     * A visibilidade das teclas é decisão do IME (`aplicarLayoutDoPainel`), e o painel a muda por um
     * evento assíncrono vindo da própria view do painel: o teste precisa esperar a troca, não
     * presumi-la.
     */
    private fun aguardarVisibilidadeDoTeclado(esperada: Int, prazoMs: Long = 2_000): Int {
        val teclado = TecladoExpansor.instanciaParaTestes?.vistaDoTecladoParaTestes()
            ?: throw AssertionError("o teclado não foi criado")
        val prazo = System.currentTimeMillis() + prazoMs
        while (teclado.visibility != esperada && System.currentTimeMillis() < prazo) Thread.sleep(50)
        return teclado.visibility
    }

    private fun marcadorDeEmoji(): String = r(R.string.emoji_insert_desc, "").trim()

    /**
     * O defeito que a revisão de acessibilidade chamou de bloqueador: o campo de busca do painel de
     * emojis é alimentado pelo próprio teclado (`DestinoDeTextoDoPainel`), então as teclas precisam
     * voltar quando o usuário toca na busca — e o que é digitado nela nunca pode chegar ao
     * aplicativo.
     */
    @Test
    fun buscaDeEmojiEAEditavelENuncaVazaParaOApp() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue("a tecla de emoji não foi encontrada", tocar(r(R.string.key_desc_emoji)))
        assertTrue("o campo de busca não foi encontrado", tocar(r(R.string.emoji_search_hint)))
        dispositivo.waitForIdle()
        assertEquals("abrir a busca não pode digitar no app", "", textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES))
        // O seletor abre sem as teclas; tocar na busca é o que as chama de volta, porque sem elas
        // não haveria como digitar o filtro.
        assertEquals(
            "tocar na busca precisa trazer as teclas de letras de volta",
            android.view.View.VISIBLE,
            aguardarVisibilidadeDoTeclado(android.view.View.VISIBLE)
        )
        assertNotNull(
            "as teclas voltaram, mas não ficaram alcançáveis pelo leitor de tela",
            localizarTeclaDeLetra('a')
        )

        // As letras vão para o filtro do painel, não para o documento.
        tocar(r(R.string.key_desc_char, "a"))
        tocar(r(R.string.key_desc_char, "m"))
        tocar(r(R.string.key_desc_char, "o"))
        dispositivo.waitForIdle()
        assertEquals(
            "digitar na busca de emoji vazou para o aplicativo",
            "",
            textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        )

        val emoji = aguardarCelulaDeEmoji()
        assertNotNull("a busca não devolveu nenhum emoji", emoji)
        emoji!!.click()
        dispositivo.waitForIdle()
        val texto = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue(
            "escolher um resultado da busca deve inserir exatamente o emoji, veio '$texto'",
            texto.codePointCount(0, texto.length) < texto.length && texto.trim().length <= 4
        )
    }

    private fun aguardarCelulaDeEmoji(): UiObject2? {
        // "Inserir %1$s" sem argumento deixa só o verbo: as teclas são descritas como "Tecla …",
        // então isso não pode casar com uma delas.
        val marcador = r(R.string.emoji_insert_desc, "").trim()
        val prazo = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < prazo) {
            val celula = dispositivo.findObjects(By.clazz("android.widget.Button"))
                .firstOrNull { it.contentDescription?.contains(marcador) == true }
            if (celula != null) return celula
            Thread.sleep(150)
        }
        return null
    }

    // ------------------------------------------------------------------ autocorreção

    @Test
    fun autocorrecaoDevolveOsAcentos() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        aguardarLexicoPronto()
        digitarTexto("nao")
        // A palavra é confirmada pela tecla de espaço, que é onde a autocorreção acontece.
        tocar(r(R.string.key_desc_space))
        val texto = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES).trim()
        // A capitalização automática deixa a primeira letra maiúscula; o acento é o que importa.
        assertTrue("esperava 'não', veio '$texto'", texto.equals("não", ignoreCase = true))
    }

    /**
     * BUG-063 — *"quando o corretor corrige uma palavra e eu dou backspace pra voltar na palavra, ele
     * descorrige; não é pra fazer isso, corrigiu corrigiu"*.
     *
     * O primeiro `⌫` depois de uma autocorreção desfazia a correção (`não` voltava a ser `nao`) em
     * vez de apagar. Agora ele apaga como sempre: sai o espaço e a palavra corrigida fica.
     */
    @Test
    fun apagarDepoisDaAutocorrecaoNaoDesfazACorrecao() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        aguardarLexicoPronto()
        digitarTexto("nao")
        tocar(r(R.string.key_desc_space))
        val corrigido = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue("esperava a correção aplicada, veio '$corrigido'", corrigido.equals("Não ", ignoreCase = true))

        tocar(r(R.string.key_desc_backspace))

        val depois = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertEquals("esperava a palavra corrigida sem o espaço", "Não", depois)
    }

    /**
     * BUG-064 — *"às vezes eu clico numa tecla e ele digita outra"*.
     *
     * O popup de acentos é centrado na tecla, então a casa que fica **debaixo do dedo** no instante em
     * que ele abre é a do meio da faixa — e não a letra base, que é a primeira. Bastavam 6 dp de
     * deriva para o índice cair nela: um toque de meio segundo em `a`, com o tremor natural do dedo,
     * digitava `ã` (e `c` saía `ć`). Agora só escolhe quem sai da casa onde desceu.
     */
    @Test
    fun tocarESegurarLevementeNumaLetraComAcentoNaoDigitaOutraLetra() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        aguardarTecladoParado()
        val tecla = localizarTeclaDeLetra('a')
        assertNotNull("a tecla 'a' não foi encontrada no teclado", tecla)
        val limites = tecla!!.visibleBounds
        val centroX = limites.centerX()
        val centroY = limites.centerY()
        val automacao = InstrumentationRegistry.getInstrumentation().uiAutomation
        // Meio segundo com o dedo na tecla (o popup de acentos abre aos 380 ms) e um tremor de 10 dp.
        val deriva = (10 * contexto.resources.displayMetrics.density).toInt()
        injetar(automacao, MotionEvent.ACTION_DOWN, centroX, centroY)
        repetirMovimentos(automacao, centroX, centroY, 9)
        repetirMovimentos(automacao, centroX + deriva, centroY, 3)
        injetar(automacao, MotionEvent.ACTION_UP, centroX + deriva, centroY)
        dispositivo.waitForIdle()

        val texto = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertEquals("a tecla 'a' com tremor de dedo tem de digitar 'a'", "A", texto)
    }

    @Test
    fun campoDeSenhaNaoSugereNemCorrige() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SENHA)
        aguardarLexicoPronto()
        digitarTexto("nao", AtividadeDeTesteDeDigitacao.ID_CAMPO_SENHA)
        tocar(r(R.string.key_desc_space))
        // Nada é corrigido e nada é capitalizado em um campo de senha.
        assertEquals("nao ", textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SENHA))
    }

    @Test
    fun campoNumericoComecaNoLayoutNumerico() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_NUMERO)
        val tecla = dispositivo.wait(Until.findObject(By.desc(r(R.string.key_desc_char, "7"))), 3_000)
        assertNotNull("layout numérico não apareceu", tecla)
    }

    // ------------------------------------------------------------------ comandos

    @Test
    fun comandoDigitadoExpandeDepoisDaConfirmacao() {
        val container = (contexto as AplicativoExpansor).container
        container.comandos.adicionar(
            Comando(
                identificador = "e2e-bomdia",
                gatilho = "bomdia",
                nome = "Bom dia",
                corpo = "Bom dia! Tudo bem?",
                confirmarAntesDeExpandir = true
            )
        )
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        digitarComando("bomdia")
        assertEquals("/bomdia", textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES))
        tocarPastilhaDeComando()
        dispositivo.waitForIdle()
        assertEquals("Bom dia! Tudo bem?", textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES))
    }

    @Test
    fun cancelarUmComandoMantemOTextoDigitado() {
        val container = (contexto as AplicativoExpansor).container
        container.comandos.adicionar(
            Comando(
                identificador = "e2e-cancel",
                gatilho = "cancelar",
                nome = "Cancelar",
                corpo = "texto que não deve aparecer",
                confirmarAntesDeExpandir = true
            )
        )
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        digitarComando("cancelar")
        tocar(r(R.string.key_desc_backspace))
        dispositivo.waitForIdle()
        val texto = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue("o texto deveria ser preservado, veio '$texto'", texto.contains("cancelar") || texto.contains("cancel"))
    }

    @Test
    fun comandoComVariaveisAsPedeAntesDeInserir() {
        val container = (contexto as AplicativoExpansor).container
        container.comandos.adicionar(
            Comando(
                identificador = "e2e-var",
                gatilho = "ola",
                nome = "Olá",
                corpo = "Olá, {{nome}}!",
                confirmarAntesDeExpandir = true
            )
        )
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        digitarComando("ola")
        tocarPastilhaDeComando()
        dispositivo.waitForIdle()
        // O formulário de variáveis é mostrado; o token NÃO pode ter sido substituído ainda.
        assertEquals("/ola", textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES))
        // Estas teclas vão para o formulário, não para o campo, então o efeito delas não pode ser
        // verificado aqui. As teclas são endereçadas pela letra que mostram, então o valor é
        // digitado em minúsculas.
        digitarTexto("ana", verificar = false)
        tocar(r(R.string.variables_confirm))
        dispositivo.waitForIdle()
        assertEquals("Olá, ana!", textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES))
    }

    // ------------------------------------------------------------------ janela do IME

    /**
     * BUG-065 — *"às vezes em alguns campos de texto o teclado não abre; eu clico e ele simplesmente
     * não abre. Aí eu tenho que fechar o aplicativo e abrir de novo"*.
     *
     * `InputMethodService.resetStateForNewConfiguration` roda em **toda** mudança de configuração
     * (girar o aparelho, tamanho da fonte, modo escuro do sistema — `res/xml/method.xml` não declara
     * `configChanges`) e chama `initViews()`, que infla um `inputArea` novo e esquece `mInputView`
     * **sem desanexar** a view que estava no antigo. Na exibição seguinte a plataforma chama
     * `onCreateInputView()` de novo e entrega o resultado a `setInputView`, que faz
     * `mInputFrame.addView(view)` no frame novo: com a view ainda filha do frame velho, o `addView`
     * lança *"The specified child already has a parent"*, o processo do teclado morre — e a sessão
     * do método de entrada no aplicativo de destino fica quebrada, então o teclado não abre mais
     * até o aplicativo ser reaberto.
     *
     * A mudança de configuração é a mesma que a plataforma aplica, entregue à mesma instância viva
     * do serviço. Sem a correção, este teste derruba o processo na chamada abaixo.
     */
    @Test
    fun oTecladoContinuaAbrindoDepoisDeUmaMudancaDeConfiguracao() {
        focarCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        digitarTexto("ab")
        // O espaço confirma a palavra. O que este teste mede é o teclado continuar vivo e
        // digitando; o que acontece com uma palavra ainda *em composição* quando o editor reinicia
        // é outro defeito (BUG-066) e não pode decidir o resultado deste.
        tocar(r(R.string.key_desc_space))
        val antesDaMudanca = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue(
            "o campo precisa começar com a palavra e o espaço (veio '$antesDaMudanca')",
            antesDaMudanca.length >= 3
        )

        val servico = requireNotNull(TecladoExpansor.instanciaParaTestes) {
            "BUG-065: o teclado precisa estar vivo para a mudança de configuração ser aplicada"
        }
        val outraOrientacao = Configuration(servico.resources.configuration).apply {
            orientation = if (orientation == Configuration.ORIENTATION_LANDSCAPE) {
                Configuration.ORIENTATION_PORTRAIT
            } else {
                Configuration.ORIENTATION_LANDSCAPE
            }
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            servico.onConfigurationChanged(outraOrientacao)
        }
        aguardarJanelaDoIme()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val vista = servico.vistaDoTecladoParaTestes()
            assertNotNull(
                "BUG-065: a view do teclado precisa sobreviver à mudança de configuração",
                vista
            )
            assertTrue(
                "BUG-065: a view do teclado precisa estar de volta na janela do IME " +
                    "(parent=${vista?.parent})",
                vista?.isAttachedToWindow == true
            )
        }
        assertEquals(
            "a mudança de configuração não pode mexer no texto que já estava no campo",
            antesDaMudanca,
            textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        )
        // E as teclas têm de continuar chegando ao campo depois disso: é o que o dono faz quando
        // volta a tocar no campo em vez de reabrir o aplicativo.
        digitarTexto("cd")
        val texto = textoDoCampo(AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES)
        assertTrue(
            "BUG-065: o teclado precisa continuar digitando depois da mudança de configuração " +
                "(o campo tinha '$antesDaMudanca' e virou '$texto')",
            texto.equals(antesDaMudanca + "cd", ignoreCase = true)
        )
    }

    // ------------------------------------------------------------------ auxiliares

    /** Um texto dos próprios recursos do teclado, para os testes seguirem o idioma do aparelho. */
    private fun r(id: Int, vararg argumentos: Any): String =
        if (argumentos.isEmpty()) contexto.getString(id) else contexto.getString(id, *argumentos)

    private fun descricaoDaPastilha(gatilho: String): String =
        r(R.string.strip_expand_command) + " " + (contexto as AplicativoExpansor).container.configuracoes.atual.prefixoDeComando + gatilho

    /** Limites na tela da nossa própria janela de IME. */
    private fun limitesDaJanelaDoIme(): android.graphics.Rect {
        val automacao = InstrumentationRegistry.getInstrumentation().uiAutomation
        for (janela in automacao.windows) {
            if (janela.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue
            val raiz = runCatching { janela.root }.getOrNull() ?: continue
            if (raiz.packageName?.toString() != contexto.packageName) continue
            val retangulo = android.graphics.Rect()
            raiz.getBoundsInScreen(retangulo)
            return retangulo
        }
        throw AssertionError("a janela do teclado Expansor não foi encontrada")
    }

    /**
     * Toca na pastilha do comando pendente.
     *
     * A pastilha é a única visível enquanto um comando espera (as sugestões são suprimidas durante
     * a digitação de comando), ela ocupa toda a largura da faixa, e a faixa é a **segunda** banda da
     * janela do IME — a primeira é a barra de ícones. O centro dela continua sendo uma geometria
     * estável, mais confiável aqui do que caçar o nó em uma faixa redesenhada a cada tecla.
     */
    private fun tocarPastilhaDeComando() {
        val janela = limitesDaJanelaDoIme()
        val alturaDaFaixaPx = (30 * contexto.resources.displayMetrics.density).toInt()
        val alturaDaBarraPx = (34 * contexto.resources.displayMetrics.density).toInt()
        dispositivo.click(janela.centerX(), janela.top + alturaDaBarraPx + alturaDaFaixaPx / 2)
        dispositivo.waitForIdle()
    }

    private fun abrirBancada() {
        val intencao = Intent(contexto, AtividadeDeTesteDeDigitacao::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        contexto.startActivity(intencao)
        dispositivo.wait(Until.hasObject(By.pkg(contexto.packageName).depth(0)), 5_000)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    /** Espera até o sistema realmente ter o Expansor como IME atual. */
    private fun aguardarImeSelecionado() {
        val prazo = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < prazo) {
            val atual = ConfiguracoesDoAndroid.Secure.getString(
                contexto.contentResolver,
                ConfiguracoesDoAndroid.Secure.DEFAULT_INPUT_METHOD
            )
            if (atual == componenteDoIme) return
            Thread.sleep(100)
        }
        throw AssertionError("o sistema não trocou para $componenteDoIme a tempo")
    }

    /** Espera até a nossa própria janela de IME estar na tela *e* ter um editor vinculado. */
    private fun aguardarJanelaDoIme(tempoLimiteMs: Long = 8_000) {
        val automacao = InstrumentationRegistry.getInstrumentation().uiAutomation
        val prazo = System.currentTimeMillis() + tempoLimiteMs
        while (System.currentTimeMillis() < prazo) {
            val aparecendo = try {
                automacao.windows.any { janela ->
                    janela.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                        runCatching { janela.root?.packageName?.toString() }.getOrNull() == contexto.packageName
                }
            } catch (_: Throwable) {
                false
            }
            // Teclas apertadas antes de o serviço ter uma InputConnection são descartadas por
            // projeto, então "o teclado está na tela" não basta: espere o editor também estar vinculado.
            val vinculado = TecladoExpansor.instanciaParaTestes?.temEditorAtivoParaTestes() == true
            if (aparecendo && vinculado) {
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                return
            }
            Thread.sleep(50)
        }
        throw AssertionError("o teclado Expansor nunca ficou pronto")
    }

    private fun focarCampo(id: Int) {
        val indice = when (id) {
            AtividadeDeTesteDeDigitacao.ID_CAMPO_MULTILINHA -> 1
            AtividadeDeTesteDeDigitacao.ID_CAMPO_SENHA -> 2
            AtividadeDeTesteDeDigitacao.ID_CAMPO_NUMERO -> 3
            AtividadeDeTesteDeDigitacao.ID_CAMPO_EMAIL -> 4
            else -> 0
        }
        val atividade = AtividadeDeTesteDeDigitacao.instancia ?: run {
            abrirBancada()
            AtividadeDeTesteDeDigitacao.instancia
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val campo = when (id) {
                AtividadeDeTesteDeDigitacao.ID_CAMPO_SENHA -> atividade?.campoSenha
                AtividadeDeTesteDeDigitacao.ID_CAMPO_NUMERO -> atividade?.campoNumerico
                AtividadeDeTesteDeDigitacao.ID_CAMPO_EMAIL -> atividade?.campoEmail
                AtividadeDeTesteDeDigitacao.ID_CAMPO_MULTILINHA -> atividade?.campoMultilinha
                else -> atividade?.campoSimples
            }
            campo?.text?.clear()
        }
        // A bancada lista um EditText por campo, nesta ordem: simples, multilinha, senha, número,
        // e-mail. Tocar nele é o que faz o teclado aparecer.
        val campos = dispositivo.findObjects(By.clazz("android.widget.EditText"))
        assertTrue("esperava pelo menos ${indice + 1} campos de texto, encontrei ${campos.size}", campos.size > indice)
        campos[indice].click()
        aguardarJanelaDoIme()
    }

    private fun textoDoCampo(id: Int): String {
        var texto = ""
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val atividade = AtividadeDeTesteDeDigitacao.instancia ?: return@runOnMainSync
            texto = when (id) {
                AtividadeDeTesteDeDigitacao.ID_CAMPO_SENHA -> atividade.campoSenha.text.toString()
                AtividadeDeTesteDeDigitacao.ID_CAMPO_NUMERO -> atividade.campoNumerico.text.toString()
                AtividadeDeTesteDeDigitacao.ID_CAMPO_EMAIL -> atividade.campoEmail.text.toString()
                AtividadeDeTesteDeDigitacao.ID_CAMPO_MULTILINHA -> atividade.campoMultilinha.text.toString()
                else -> atividade.campoSimples.text.toString()
            }
        }
        return texto
    }

    /**
     * Digita [texto] uma tecla por vez, conferindo que cada tecla realmente chegou. Um toque
     * sintético pode ser engolido enquanto a janela do IME se redesenha; o toque de um usuário não
     * pode, então o teste tenta de novo em vez de falhar por uma injeção perdida.
     */
    private fun digitarTexto(texto: String, idDoCampo: Int = AtividadeDeTesteDeDigitacao.ID_CAMPO_SIMPLES, verificar: Boolean = true) {
        for (c in texto) {
            val antes = if (verificar) textoDoCampo(idDoCampo).length else 0
            tocarTecla(c)
            if (verificar && textoDoCampo(idDoCampo).length == antes) {
                Thread.sleep(150)
                tocarTecla(c)
            }
        }
        dispositivo.waitForIdle()
    }

    /** Digita `/comando`: troca para a página de símbolos pela barra, depois volta para as letras. */
    private fun digitarComando(gatilho: String) {
        tocar(r(R.string.key_desc_symbols))
        tocarTecla('/')
        tocar(r(R.string.key_desc_letters))
        digitarTexto(gatilho)
        dispositivo.waitForIdle()
    }

    private fun tocarTecla(c: Char) {
        // As teclas carregam a caixa com que o layout é desenhado: com capitalização automática ou
        // shift ligado, a tecla de 'b' é descrita como "Tecla B". As duas grafias são tentadas.
        val variantes = listOf(c.toString(), c.lowercaseChar().toString(), c.uppercaseChar().toString())
            .distinct()
            .map { r(R.string.key_desc_char, it) }
        for (descricao in variantes) {
            if (tocar(descricao)) return
        }
        // Alguns caracteres só existem na página de símbolos.
        tocar(r(R.string.key_desc_symbols))
        for (descricao in variantes) {
            if (tocar(descricao)) {
                tocar(r(R.string.key_desc_letters))
                return
            }
        }
        tocar(r(R.string.key_desc_letters))
    }

    /** Encontra uma tecla de letra na caixa em que o layout atual a desenha. */
    private fun localizarTeclaDeLetra(c: Char): UiObject2? {
        for (rotulo in listOf(c.lowercaseChar().toString(), c.uppercaseChar().toString()).distinct()) {
            val no = dispositivo.wait(Until.findObject(By.desc(r(R.string.key_desc_char, rotulo))), 2_000)
            if (no != null) return no
        }
        return null
    }

    /**
     * Toca pela descrição de acessibilidade, caindo para o texto visível: os botões dos painéis são
     * `TextView` simples (o rótulo *é* o texto), enquanto as teclas publicam uma descrição.
     */
    private fun tocar(descricao: String): Boolean {
        val no = dispositivo.wait(Until.findObject(By.desc(descricao)), 700)
            ?: dispositivo.wait(Until.findObject(By.text(descricao)), 1_500)
            ?: return false
        no.click()
        dispositivo.waitForIdle()
        return true
    }

    /**
     * Mantém o dedo na tecla por [duracaoMs] e solta — um toque longo de verdade.
     *
     * Os eventos são injetados um a um, com o relógio do sistema como referência, em vez de pelo
     * `swipe` do UiAutomator: lá a duração é "5 ms por passo" no papel, mas cada passo custa o que
     * custar, e no emulador um gesto pedido de 1,6 s durou mais de 2,5 s — tempo de sobra para apagar
     * até o fim um campo curto e fazer o teste medir a coisa errada.
     *
     * O `MOVE` fica no mesmo ponto de propósito: qualquer deriva além da folga da tecla cancelaria o
     * toque, e o teste passaria a medir o cancelamento em vez da repetição.
     */
    private fun segurar(descricao: String, duracaoMs: Long): Boolean {
        val no = dispositivo.wait(Until.findObject(By.desc(descricao)), 2_000) ?: return false
        val centro = no.visibleCenter
        val automacao = InstrumentationRegistry.getInstrumentation().uiAutomation
        injetar(automacao, MotionEvent.ACTION_DOWN, centro.x, centro.y)
        val fim = SystemClock.uptimeMillis() + duracaoMs
        while (SystemClock.uptimeMillis() < fim) {
            Thread.sleep(50)
            injetar(automacao, MotionEvent.ACTION_MOVE, centro.x, centro.y)
        }
        injetar(automacao, MotionEvent.ACTION_UP, centro.x, centro.y)
        dispositivo.waitForIdle()
        return true
    }

    private fun injetar(
        automacao: android.app.UiAutomation,
        acao: Int,
        x: Int,
        y: Int
    ) {
        val agora = SystemClock.uptimeMillis()
        val evento = MotionEvent.obtain(agora, agora, acao, x.toFloat(), y.toFloat(), 0)
        try {
            automacao.injectInputEvent(evento, true)
        } finally {
            evento.recycle()
        }
    }

    /**
     * Como [segurar], mas com o dedo escorregando para **fora** da tecla no meio do gesto e voltando
     * — o tremor de quem digita com o aparelho apoiado.
     *
     * O desvio é de uma altura de tecla para cima, longe o bastante para o teclado considerar que o
     * dedo saiu (a folga do gesto é de meia altura) e ainda dentro da janela, para que o `MOVE` chegue
     * a quem já tem o gesto.
     */
    private fun segurarEscorregando(descricao: String, duracaoMs: Long): Boolean {
        val no = dispositivo.wait(Until.findObject(By.desc(descricao)), 2_000) ?: return false
        val limites = no.visibleBounds
        val centroX = limites.centerX()
        val centroY = limites.centerY()
        val foraY = limites.top - limites.height()
        val automacao = InstrumentationRegistry.getInstrumentation().uiAutomation
        injetar(automacao, MotionEvent.ACTION_DOWN, centroX, centroY)
        val fim = SystemClock.uptimeMillis() + duracaoMs
        // ~400 ms de dedo parado, antes ou logo depois do primeiro tique da repetição.
        repetirMovimentos(automacao, centroX, centroY, 8)
        injetar(automacao, MotionEvent.ACTION_MOVE, centroX, foraY)
        repetirMovimentos(automacao, centroX, foraY, 2)
        injetar(automacao, MotionEvent.ACTION_MOVE, centroX, centroY)
        while (SystemClock.uptimeMillis() < fim) {
            repetirMovimentos(automacao, centroX, centroY, 1)
        }
        injetar(automacao, MotionEvent.ACTION_UP, centroX, centroY)
        dispositivo.waitForIdle()
        return true
    }

    private fun repetirMovimentos(
        automacao: android.app.UiAutomation,
        x: Int,
        y: Int,
        vezes: Int
    ) {
        repeat(vezes) {
            Thread.sleep(50)
            injetar(automacao, MotionEvent.ACTION_MOVE, x, y)
        }
    }

    private fun aguardarLexicoPronto() {
        val container = (contexto as AplicativoExpansor).container
        val prazo = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < prazo) {
            if (container.lexico.estaPronto(container.configuracoes.atual.idiomaPrincipal)) return
            Thread.sleep(150)
        }
    }

    private fun shell(comando: String) {
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).executeShellCommand(comando)
    }
}
