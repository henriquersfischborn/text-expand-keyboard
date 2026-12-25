package com.expansor.keyboard.core.input

/**
 * O que o editor nos disse sobre o campo em que estamos digitando.
 *
 * Construído uma vez por [android.inputmethodservice.InputMethodService.onStartInput] a partir de
 * [android.view.inputmethod.EditorInfo]; o teclado nunca mais inspeciona o tipoDeEntrada bruto.
 */
data class PerfilDoCampo(
    val nomeDoPacote: String? = null,
    val tipoDeEntrada: Int = 0,
    val opcoesDoTeclado: Int = 0,
    /** Senha / senha visível / senha web: nada é aprendido, sugerido ou expandido. */
    val seguro: Boolean = false,
    /** O app pediu para não haver sugestões/interface de composição. */
    val semSugestoes: Boolean = false,
    /** IME_FLAG_NO_PERSONALIZED_LEARNING ou modo anônimo: nenhum aprendizado, nenhum uso de dado pessoal. */
    val semAprendizadoPersonalizado: Boolean = false,
    val multilinha: Boolean = false,
    /** Campo apenas numérico: sem autocorreção, layout numérico por padrão. */
    val numerico: Boolean = false,
    val ehEmail: Boolean = false,
    val ehUri: Boolean = false,
    /** Identificador da ação da tecla enter (IME_ACTION_*), ou 0 quando não existe nenhuma. */
    val identificadorDeAcao: Int = 0,
    val semAcaoDeEnter: Boolean = false,
    /** A preferência "aprender palavras novas" do usuário para esta sessão. */
    val aprendizadoDoUsuarioPermitido: Boolean = true
) {
    /**
     * Campos onde expansões de texto nunca devem rodar.
     *
     * E-mail também entra aqui: `/bomdia` no campo "Para:" é um fragmento de endereço, não prosa,
     * e o painel de comandos colaria um parágrafo inteiro dentro de um endereço.
     */
    val expansoesPermitidas: Boolean get() = !seguro && !numerico && !ehUri && !ehEmail

    /**
     * Campos onde sugestões de palavra/autocorreção não fazem sentido.
     *
     * E-mail entra porque autocorrigir a parte local é destrutivo: `joao` vira `joão` e o
     * endereço silenciosamente deixa de existir.
     */
    val sugestoesPermitidas: Boolean
        get() = !seguro && !semSugestoes && !numerico && !ehUri && !ehEmail

    /** Se o teclado pode memorizar palavras digitadas neste campo. */
    val aprendizadoPermitido: Boolean
        get() = aprendizadoDoUsuarioPermitido && !seguro && !semAprendizadoPersonalizado && !numerico

    /**
     * Se a palavra sendo digitada pode ser entregue ao corretor ortográfico da plataforma.
     *
     * Esse serviço pertence a outro app (na maioria dos aparelhos, um com acesso à rede), então um
     * campo que pediu para não haver aprendizado personalizado — modo anônimo, modo privado,
     * IME_FLAG_NO_PERSONALIZED_LEARNING — nunca chega até ele.
     */
    val corretorDoSistemaPermitido: Boolean
        get() = sugestoesPermitidas && !semAprendizadoPersonalizado

    companion object {
        val PADRAO = PerfilDoCampo()
    }
}
