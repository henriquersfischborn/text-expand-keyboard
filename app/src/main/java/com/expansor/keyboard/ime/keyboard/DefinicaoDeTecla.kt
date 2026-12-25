package com.expansor.keyboard.ime.keyboard

/** Comportamento de uma tecla, independente de como ela é desenhada. */
sealed interface AcaoDaTecla {
    /** Texto literal a inserir (um único caractere ou uma sequência curta). */
    data class Texto(val value: String) : AcaoDaTecla

    /** Um comando do teclado tratado pelo IME. */
    data class Especial(val codigo: TeclaEspecial) : AcaoDaTecla
}

/** Teclas que não são caracteres. O teclado desenha um ícone para cada uma. */
enum class TeclaEspecial {
    SHIFT,
    BACKSPACE,
    ENTER,
    SPACE,
    ALPHA,        // muda para as letras
    SYMBOLS_PAGE_1,
    SYMBOLS_PAGE_2,
    NUMERIC_PAD,  // a tecla "1234" do layout de referência
    EMOJI,
    LANGUAGE,
    COMMANDS,     // abre o painel de comandos
    CLIPBOARD,
    TOOLS,        // abre a linha de ferramentas
    UNDO_CORRECTION,
    CURSOR_LEFT,
    CURSOR_RIGHT,
    NONE
}

enum class EstiloDaTecla {
    /** Uma tecla de letra/número/símbolo. */
    CHARACTER,

    /** Shift, apagar, enter, trocas de layout: visualmente distintas. */
    FUNCTION,

    /** A barra de espaço larga. */
    SPACE,

    /** Uma tecla que executa uma ação do editor (buscar/enviar/concluir) — destacada. */
    ACTION,

    /** Uma tecla invisível usada para alinhar linhas com contagens de teclas diferentes. Nunca tocável. */
    SPACER
}

/**
 * Uma única tecla de um layout.
 *
 * @param rotulo o que é desenhado na tecla (um único glifo, ou vazio quando [estilo] desenha um ícone)
 * @param acao o que acontece quando ela é pressionada
 * @param peso peso horizontal dentro da sua linha; uma tecla de letra padrão é 1.0
 * @param alternativas alternativas de pressionamento longo, na ordem em que aparecem no popup
 * @param icone ícone a desenhar no lugar do rótulo, quando não nulo
 */
data class DefinicaoDeTecla(
    val rotulo: String,
    val acao: AcaoDaTecla,
    val peso: Float = 1f,
    val alternativas: List<String> = emptyList(),
    val estilo: EstiloDaTecla = EstiloDaTecla.CHARACTER,
    val icone: IconeDeTecla? = null,
    /** Somente para [TeclaEspecial.ENTER]: mostra a ação do editor (buscar/enviar/…) na UI. */
    val ehEnter: Boolean = false
) {
    val ehCaractere: Boolean get() = acao is AcaoDaTecla.Texto

    companion object {
        fun caractere(c: Char, alternativas: List<String> = emptyList(), peso: Float = 1f): DefinicaoDeTecla =
            DefinicaoDeTecla(rotulo = c.toString(), acao = AcaoDaTecla.Texto(c.toString()), alternativas = alternativas, peso = peso)

        fun texto(texto: String, peso: Float = 1f): DefinicaoDeTecla =
            DefinicaoDeTecla(rotulo = texto, acao = AcaoDaTecla.Texto(texto), peso = peso)

        fun funcao(
            codigo: TeclaEspecial,
            icone: IconeDeTecla? = null,
            rotulo: String = "",
            peso: Float = 1f,
            estilo: EstiloDaTecla = EstiloDaTecla.FUNCTION
        ): DefinicaoDeTecla = DefinicaoDeTecla(rotulo = rotulo, acao = AcaoDaTecla.Especial(codigo), peso = peso, estilo = estilo, icone = icone)
    }
}

/** Ícones desenhados com caminhos de Canvas (arte original, sem assets de terceiros). */
enum class IconeDeTecla {
    SHIFT,
    SHIFT_FILLED,      // shift armado para um caractere
    SHIFT_LOCKED,      // trava de maiúsculas acionada (seta preenchida + barra embaixo)
    BACKSPACE,
    ENTER,
    EMOJI,
    COMMANDS,
    CLIPBOARD,
    SETTINGS,
    LANGUAGE,
    UNDO,
    CHEVRON_LEFT,
    CHEVRON_RIGHT,
    TOOLS,
    SEARCH,
    SEND,
    DONE,
    NEXT,
    GO,
    /** Quatro quadrados: o botão "comandos" da barra de ferramentas do layout de referência. */
    GRID,
    /** A marca do Expansor: abre o aplicativo de gerenciamento. */
    APP
}

/** Os layouts que o teclado consegue mostrar. */
enum class ModoDoTeclado {
    ALPHA,
    SYMBOLS_1,
    SYMBOLS_2,
    NUMERIC
}
