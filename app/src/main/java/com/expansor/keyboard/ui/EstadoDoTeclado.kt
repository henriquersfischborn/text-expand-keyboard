package com.expansor.keyboard.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.annotation.RequiresApi
import com.expansor.keyboard.ime.TecladoExpansor

/**
 * O que o sistema relata sobre o teclado Expansor.
 *
 * Todo campo é tri-estado: `true`/`false` quando a verificação realmente funcionou e `null`
 * quando ela não pôde ser feita (sem `InputMethodManager`, uma ROM de fabricante que esconde a
 * lista, uma exceção). As telas desenham `null` como "não verificado" em vez de adivinhar — a
 * única coisa que um cartão de estado não pode fazer é afirmar que o teclado está ativo quando
 * não está.
 */
data class EstadoDoTeclado(
    /** O serviço de IME está registrado no sistema (instalado e conhecido). */
    val instalado: Boolean? = null,
    /** O usuário marcou o Expansor em Ajustes > Sistema > Idiomas e entrada > Teclados. */
    val ativado: Boolean? = null,
    /** O Expansor é o método de entrada selecionado no momento para o sistema. */
    val ativo: Boolean? = null,
    /** Rótulo legível do IME selecionado no momento, quando foi possível resolver. */
    val rotuloDoTecladoAtual: String? = null
) {
    /** Instalado, ativado e selecionado: o teclado está pronto para uso. */
    val tudoCerto: Boolean get() = instalado == true && ativado == true && ativo == true

    /** Ativado nas configurações, mas outro teclado é quem está digitando. */
    val precisaDeSelecao: Boolean get() = ativado == true && ativo == false
}

/** Lê [EstadoDoTeclado] da plataforma. Nunca lança: uma verificação indisponível devolve `null`. */
object VerificadorDeEstadoDoTeclado {

    fun ler(contexto: Context): EstadoDoTeclado {
        val gerenciador = contexto.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            ?: return EstadoDoTeclado()
        val componente = ComponentName(contexto, TecladoExpansor::class.java)

        val instalado = runCatching {
            gerenciador.inputMethodList.any { it.corresponde(componente) }
        }.getOrNull()

        val ativado = runCatching {
            gerenciador.enabledInputMethodList.any { it.corresponde(componente) }
        }.getOrNull()

        val identificadorAtual = identificadorDoMetodoDeEntradaAtual(gerenciador, contexto)
        val nossoIdentificador = "${componente.packageName}/${componente.className}"
        val ativo = identificadorAtual?.let { it == nossoIdentificador }

        val rotulo = runCatching {
            identificadorAtual?.let { identificador ->
                gerenciador.inputMethodList
                    .firstOrNull { "${it.packageName}/${it.serviceName}" == identificador }
                    ?.loadLabel(contexto.packageManager)
                    ?.toString()
            }
        }.getOrNull()

        return EstadoDoTeclado(
            instalado = instalado,
            ativado = ativado,
            ativo = ativo,
            rotuloDoTecladoAtual = rotulo
        )
    }

    /**
     * `InputMethodManager.getCurrentInputMethodInfo()` (API 34) é a resposta autoritativa;
     * abaixo dela, e como reserva quando ela devolve nulo, usa-se a configuração segura que o
     * próprio Android grava quando o usuário escolhe um teclado.
     */
    private fun identificadorDoMetodoDeEntradaAtual(
        gerenciador: InputMethodManager,
        contexto: Context
    ): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val doGerenciador = runCatching { identificadorDaInfoAtual(gerenciador) }.getOrNull()
            if (!doGerenciador.isNullOrEmpty()) return doGerenciador
        }
        return runCatching {
            Settings.Secure.getString(contexto.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun identificadorDaInfoAtual(gerenciador: InputMethodManager): String? =
        gerenciador.currentInputMethodInfo?.let { "${it.packageName}/${it.serviceName}" }

    private fun android.view.inputmethod.InputMethodInfo.corresponde(componente: ComponentName): Boolean =
        packageName == componente.packageName && serviceName == componente.className

    /** A tela do próprio Android onde um IME instalado é ativado. */
    fun intencaoDeConfiguracoes(): Intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)

    /**
     * Abre o seletor de teclado do sistema — a única forma suportada de trocar o IME ativo
     * (um aplicativo não consegue escolher um método de entrada pelo usuário). Devolve false
     * quando não há [InputMethodManager] disponível, para que quem chamou possa cair na tela de
     * configurações.
     */
    fun mostrarSeletor(contexto: Context): Boolean {
        val gerenciador = contexto.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            ?: return false
        return runCatching {
            gerenciador.showInputMethodPicker()
            true
        }.getOrDefault(false)
    }
}
