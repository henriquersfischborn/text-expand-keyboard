package com.expansor.keyboard.e2e

import android.content.Context
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.expansor.keyboard.debug.AtividadeDeTesteDeDigitacao
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Teste de diagnóstico: imprime a árvore de acessibilidade de cada janela enquanto o teclado
 * Expansor está na tela. Não é um teste de asserção — ele existe para que o estado de
 * acessibilidade da janela do IME possa ser inspecionado pela linha de comando (ver
 * docs/ACCESSIBILITY_VALIDATION.md).
 *
 *   adb shell am instrument -w -e class com.expansor.keyboard.e2e.TesteDeAcessibilidade \
 *     com.expansor.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner
 */
@RunWith(AndroidJUnit4::class)
class TesteDeAcessibilidade {

    private val contexto: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun despejarArvoreDeJanelas() {
        val instrumentacao = InstrumentationRegistry.getInstrumentation()
        val dispositivo = UiDevice.getInstance(instrumentacao)

        val intencao = Intent(contexto, AtividadeDeTesteDeDigitacao::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        contexto.startActivity(intencao)
        dispositivo.waitForIdle()
        // Tocar no campo é o que de fato faz a janela do IME aparecer.
        dispositivo.wait(Until.findObject(By.clazz("android.widget.EditText")), 3_000)?.click()
        dispositivo.wait(Until.hasObject(By.pkg("com.expansor.keyboard.debug")), 5_000)
        dispositivo.waitForIdle()
        Thread.sleep(1500)

        val automacao = instrumentacao.uiAutomation
        val janelas = automacao.windows
        Log.i(ETIQUETA, "window count = ${janelas.size}")
        for (janela in janelas) {
            val raiz = try {
                janela.root
            } catch (t: Throwable) {
                Log.i(ETIQUETA, "window type=${janela.type} root unavailable: $t")
                null
            } ?: continue
            Log.i(ETIQUETA, "── window type=${janela.type} active=${janela.isActive} focused=${janela.isFocused}")
            imprimirNo(raiz, 0)
        }

        val ativa = automacao.rootInActiveWindow
        Log.i(ETIQUETA, "active root = ${ativa?.packageName}/${ativa?.className} children=${ativa?.childCount}")

        Log.i(ETIQUETA, "UiDevice By.desc('Tecla b') = ${dispositivo.findObject(By.desc("Tecla b"))}")
        Log.i(ETIQUETA, "UiDevice By.descContains('Tecla') = ${dispositivo.findObjects(By.descContains("Tecla")).size}")
    }

    @Test
    fun sondarRegiaoDeToque() {
        val instrumentacao = InstrumentationRegistry.getInstrumentation()
        val dispositivo = UiDevice.getInstance(instrumentacao)
        dispositivo.wakeUp()
        instrumentacao.uiAutomation.executeShellCommand(
            "ime set com.expansor.keyboard.debug/com.expansor.keyboard.ime.TecladoExpansor"
        )
        Thread.sleep(1000)
        val intencao = Intent(contexto, AtividadeDeTesteDeDigitacao::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        contexto.startActivity(intencao)
        dispositivo.waitForIdle()
        dispositivo.wait(Until.findObject(By.clazz("android.widget.EditText")), 3_000)?.click()
        Thread.sleep(2000)

        for (janela in instrumentacao.uiAutomation.windows) {
            Log.i(ETIQUETA, "window type=${janela.type} bounds=${janela.root?.let { n -> android.graphics.Rect().also { n.getBoundsInScreen(it) } }}")
        }
        // Toca dentro da faixa de sugestões, depois na barra de ferramentas, depois em uma linha de teclas.
        for (y in listOf(1480, 1530, 1620, 1700, 1900, 2100)) {
            Log.i(ETIQUETA, "tapping y=$y")
            dispositivo.click(540, y)
            Thread.sleep(400)
        }
    }

    @Test
    fun sondarCaminhoDoToqueNaTecla() {
        val instrumentacao = InstrumentationRegistry.getInstrumentation()
        val dispositivo = UiDevice.getInstance(instrumentacao)
        dispositivo.wakeUp()
        instrumentacao.uiAutomation.executeShellCommand(
            "ime set com.expansor.keyboard.debug/com.expansor.keyboard.ime.TecladoExpansor"
        )
        Thread.sleep(1000)

        val intencao = Intent(contexto, AtividadeDeTesteDeDigitacao::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        contexto.startActivity(intencao)
        dispositivo.waitForIdle()
        dispositivo.wait(Until.findObject(By.clazz("android.widget.EditText")), 3_000)?.click()
        Thread.sleep(1500)

        val teclaA = dispositivo.wait(
            Until.findObject(By.desc(contexto.getString(com.expansor.keyboard.R.string.key_desc_char, "a"))),
            3_000
        )
        Log.i(ETIQUETA, "keyA = $teclaA bounds=${teclaA?.visibleBounds} center=${teclaA?.visibleCenter}")
        teclaA?.click()
        Thread.sleep(800)
        Log.i(ETIQUETA, "after node.click() field='${textoDoCampo()}'")

        val centro = teclaA?.visibleCenter
        if (centro != null) {
            dispositivo.click(centro.x, centro.y)
            Thread.sleep(800)
            Log.i(ETIQUETA, "after device.click() field='${textoDoCampo()}'")
        }
    }

    private fun textoDoCampo(): String {
        var texto = ""
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            texto = AtividadeDeTesteDeDigitacao.instancia?.campoSimples?.text?.toString() ?: "<no activity>"
        }
        return texto
    }

    private fun imprimirNo(no: AccessibilityNodeInfo, profundidade: Int) {
        if (profundidade > PROFUNDIDADE_MAXIMA) return
        val recuo = "  ".repeat(profundidade)
        val limites = android.graphics.Rect().also { no.getBoundsInScreen(it) }
        val descricao = no.contentDescription?.toString()?.take(40).orEmpty()
        Log.i(ETIQUETA, "$recuo${no.className} pkg=${no.packageName} desc='$descricao' bounds=$limites visible=${no.isVisibleToUser} children=${no.childCount}")
        for (i in 0 until no.childCount) {
            val filho = no.getChild(i) ?: continue
            imprimirNo(filho, profundidade + 1)
        }
    }

    private companion object {
        const val ETIQUETA = "A11YPROBE"
        const val PROFUNDIDADE_MAXIMA = 14
    }
}
