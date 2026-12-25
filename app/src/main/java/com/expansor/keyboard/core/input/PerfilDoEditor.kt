package com.expansor.keyboard.core.input

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * Transforma as máscaras de bits cruas do [EditorInfo] no pequeno [PerfilDoCampo] que o teclado
 * utiliza.
 *
 * Mantido livre de instâncias de objetos Android (apenas ints constantes) para poder ser testado
 * na JVM.
 */
object PerfilDoEditor {

    /**
     * O predicado definitivo para "nunca olhe o conteúdo deste campo".
     *
     * Cobre senhas de texto (inclusive as variantes visível e web) e campos de PIN numérico.
     */
    fun ehSeguro(tipoDeEntrada: Int): Boolean {
        val classe = tipoDeEntrada and InputType.TYPE_MASK_CLASS
        val variacao = tipoDeEntrada and InputType.TYPE_MASK_VARIATION
        return when (classe) {
            InputType.TYPE_CLASS_TEXT -> variacao == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variacao == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variacao == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variacao == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    fun ehNumerico(tipoDeEntrada: Int): Boolean {
        val classe = tipoDeEntrada and InputType.TYPE_MASK_CLASS
        return classe == InputType.TYPE_CLASS_NUMBER ||
            classe == InputType.TYPE_CLASS_PHONE ||
            classe == InputType.TYPE_CLASS_DATETIME
    }

    fun ehEmail(tipoDeEntrada: Int): Boolean {
        if (tipoDeEntrada and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        val variacao = tipoDeEntrada and InputType.TYPE_MASK_VARIATION
        return variacao == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variacao == InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT ||
            variacao == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
    }

    fun ehUri(tipoDeEntrada: Int): Boolean {
        if (tipoDeEntrada and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        val variacao = tipoDeEntrada and InputType.TYPE_MASK_VARIATION
        return variacao == InputType.TYPE_TEXT_VARIATION_URI ||
            variacao == InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
    }

    fun descrever(
        nomeDoPacote: String?,
        tipoDeEntrada: Int,
        opcoesDoTeclado: Int,
        aprendizadoDoUsuarioPermitido: Boolean
    ): PerfilDoCampo {
        val seguro = ehSeguro(tipoDeEntrada)
        val semSugestoesMarcado = (tipoDeEntrada and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        val semPersonalizacao = (opcoesDoTeclado and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        val multilinha = (tipoDeEntrada and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val identificadorDeAcao = opcoesDoTeclado and EditorInfo.IME_MASK_ACTION
        val semAcaoDeEnter = (opcoesDoTeclado and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        return PerfilDoCampo(
            nomeDoPacote = nomeDoPacote,
            tipoDeEntrada = tipoDeEntrada,
            opcoesDoTeclado = opcoesDoTeclado,
            seguro = seguro,
            semSugestoes = semSugestoesMarcado,
            semAprendizadoPersonalizado = semPersonalizacao,
            multilinha = multilinha,
            numerico = ehNumerico(tipoDeEntrada),
            ehEmail = ehEmail(tipoDeEntrada),
            ehUri = ehUri(tipoDeEntrada),
            identificadorDeAcao = if (identificadorDeAcao == EditorInfo.IME_ACTION_NONE) 0 else identificadorDeAcao,
            semAcaoDeEnter = semAcaoDeEnter,
            aprendizadoDoUsuarioPermitido = aprendizadoDoUsuarioPermitido
        )
    }
}
