package com.expansor.keyboard.ime.keyboard

/**
 * Todos os layouts do teclado, expressos como linhas de teclas com pesos.
 *
 * O arranjo reproduz o layout do teclado que o dono usava (três capturas de tela de referência):
 * QWERTY com linha de números opcional, uma barra de ferramentas de cinco ícones acima, apagar na
 * borda direita da linha ZXCVBNM, vírgula/emoji/espaço/ponto/enter na linha de baixo, e duas
 * páginas de símbolos com as teclas de troca de página `=\<`, `?123` e `1234`. A memória muscular é
 * o ponto central: as posições das teclas não devem mudar.
 *
 * Tudo é dado: o renderizador deriva a geometria em pixels a partir dos pesos e da largura atual,
 * portanto nenhum layout depende de um tamanho de tela específico.
 */
object LayoutsDoTeclado {

    /** Variantes acentuadas oferecidas por pressionamento longo, na ordem do popup. */
    val ACENTOS: Map<Char, List<Char>> = mapOf(
        'a' to listOf('á', 'à', 'â', 'ã', 'ä', 'å'),
        'e' to listOf('é', 'è', 'ê', 'ë'),
        'i' to listOf('í', 'ì', 'î', 'ï'),
        'o' to listOf('ó', 'ò', 'ô', 'õ', 'ö', 'ø'),
        'u' to listOf('ú', 'ù', 'û', 'ü'),
        'c' to listOf('ç', 'ć'),
        'n' to listOf('ñ'),
        's' to listOf('ś', 'š'),
        'y' to listOf('ý', 'ÿ')
    )

    private val LINHA_Q = "qwertyuiop".toList()
    private val LINHA_A = "asdfghjkl".toList()
    private val LINHA_Z = "zxcvbnm".toList()
    private val NUMEROS = "1234567890".toList()

    // Pesos medidos a partir das capturas de tela de referência, em unidades de "tecla de letra":
    // uma tecla de letra na referência tem 60,5 px de largura com densidade 2.0 (30,25 dp numa tela
    // de 360 dp), e toda outra tecla é expressa como um múltiplo disso. Os números são razões,
    // portanto valem em qualquer largura.
    private const val P_LETRA = 1f
    private const val P_SHIFT = 1.575f
    private const val P_APAGAR = 1.58f
    private const val P_TECLA_LATERAL = 1.575f
    private const val P_SIMBOLO = 1f
    private const val P_MODO_ESQUERDO = 1.575f
    private const val P_VIRGULA = 1f
    private const val P_EMOJI = 1f
    private const val P_ESPACO = 4.45f
    private const val P_TECLA_NUMERICA = 1f
    private const val P_ENTER = 1.58f

    /**
     * Recuo invisível de cada lado da linha ASDFGHJKL.
     *
     * Na referência essa linha é centralizada com margens de meio passo de tecla (35 px = 0,58 de
     * letra), o que um espaçador com peso somado aos dois vãos em volta reproduz com peso 0,434 —
     * é isso que mantém as teclas da linha A exatamente tão largas quanto as da linha Q (30,2 dp).
     */
    private const val P_RECUO_DA_LINHA = 0.434f

    fun disposicao(
        modo: ModoDoTeclado,
        comShift: Boolean = false,
        linhaDeNumeros: Boolean = true,
        campoDeEmail: Boolean = false,
        campoDeUri: Boolean = false,
        teclaEnter: DefinicaoDeTecla = teclaEnter(null),
        teclaDeEmoji: Boolean = true
    ): List<List<DefinicaoDeTecla>> = when (modo) {
        ModoDoTeclado.ALPHA -> letras(comShift, linhaDeNumeros, campoDeEmail, campoDeUri, teclaEnter, teclaDeEmoji)
        ModoDoTeclado.SYMBOLS_1 -> simbolosPagina1(teclaEnter)
        ModoDoTeclado.SYMBOLS_2 -> simbolosPagina2(teclaEnter)
        ModoDoTeclado.NUMERIC -> numerico(teclaEnter)
    }

    // ------------------------------------------------------------------ letras

    private fun letras(
        comShift: Boolean,
        linhaDeNumeros: Boolean,
        campoDeEmail: Boolean,
        campoDeUri: Boolean,
        teclaEnter: DefinicaoDeTecla,
        teclaDeEmoji: Boolean
    ): List<List<DefinicaoDeTecla>> {
        val linhas = ArrayList<List<DefinicaoDeTecla>>(5)
        if (linhaDeNumeros) linhas += NUMEROS.map { DefinicaoDeTecla.caractere(it) }
        linhas += LINHA_Q.map { letra(it, comShift) }
        // A linha ASDF tem recuo dos dois lados, exatamente como no teclado de referência.
        linhas += listOf(espacador(P_RECUO_DA_LINHA)) + LINHA_A.map { letra(it, comShift) } + listOf(espacador(P_RECUO_DA_LINHA))
        linhas += listOf(
            DefinicaoDeTecla.funcao(TeclaEspecial.SHIFT, IconeDeTecla.SHIFT, peso = P_SHIFT)
        ) + LINHA_Z.map { letra(it, comShift) } + listOf(
            DefinicaoDeTecla.funcao(TeclaEspecial.BACKSPACE, IconeDeTecla.BACKSPACE, peso = P_APAGAR)
        )
        linhas += linhaInferiorDeLetras(campoDeEmail, campoDeUri, teclaEnter, teclaDeEmoji)
        return linhas
    }

    /**
     * Uma tecla de letra. O [rotulo][DefinicaoDeTecla.rotulo] acompanha o shift (a tecla mostra `A`
     * com o shift ligado), mas a **ação é sempre a letra base**, minúscula: quem decide a caixa do
     * caractere é o motor de digitação, a partir do estado dele.
     *
     * Antes a ação carregava a caixa desenhada. Quando a view achava que o shift estava ligado e o
     * motor não — ou vice-versa, situação em que basta um redesenho atrasado — a tecla mandava a
     * maiúscula já pronta e o `MotorDeDigitacao` não tinha como corrigi-la, porque ele só aplica
     * maiúscula e nunca rebaixa para minúscula. Era um dos caminhos para "tudo sai em maiúscula"
     * (BUG-054).
     */
    private fun letra(c: Char, comShift: Boolean): DefinicaoDeTecla {
        val acentos = ACENTOS[c].orEmpty().map { if (comShift) it.uppercaseChar() else it }
        val rotulo = if (comShift) c.uppercaseChar() else c
        return DefinicaoDeTecla(
            rotulo = rotulo.toString(),
            acao = AcaoDaTecla.Texto(c.toString()),
            alternativas = acentos.map { it.toString() },
            peso = P_LETRA,
            estilo = EstiloDaTecla.CHARACTER
        )
    }

    private fun espacador(peso: Float): DefinicaoDeTecla = DefinicaoDeTecla(
        rotulo = "",
        acao = AcaoDaTecla.Especial(TeclaEspecial.NONE),
        peso = peso,
        estilo = EstiloDaTecla.SPACER
    )

    private fun linhaInferiorDeLetras(
        campoDeEmail: Boolean,
        campoDeUri: Boolean,
        teclaEnter: DefinicaoDeTecla,
        teclaDeEmoji: Boolean
    ): List<DefinicaoDeTecla> {
        val linha = ArrayList<DefinicaoDeTecla>(6)
        linha += DefinicaoDeTecla.funcao(TeclaEspecial.SYMBOLS_PAGE_1, rotulo = "?123", peso = P_MODO_ESQUERDO)
        linha += when {
            campoDeEmail -> DefinicaoDeTecla.caractere('@', peso = P_VIRGULA)
            campoDeUri -> DefinicaoDeTecla.caractere('/', peso = P_VIRGULA)
            else -> DefinicaoDeTecla.caractere(',', peso = P_VIRGULA)
        }
        // Com o emoji desligado nas Configurações a tecla não é desenhada de jeito nenhum e a barra
        // de espaço assume a largura dela — a configuração era gravada e nunca aplicada ao teclado.
        var pesoDoEspaco = P_ESPACO
        if (campoDeEmail || campoDeUri) {
            linha += DefinicaoDeTecla.caractere('.', peso = P_EMOJI)
        } else if (teclaDeEmoji) {
            linha += DefinicaoDeTecla.funcao(TeclaEspecial.EMOJI, IconeDeTecla.EMOJI, peso = P_EMOJI)
        } else {
            pesoDoEspaco += P_EMOJI
        }
        linha += DefinicaoDeTecla.funcao(TeclaEspecial.SPACE, null, peso = pesoDoEspaco, estilo = EstiloDaTecla.SPACE)
        linha += DefinicaoDeTecla.caractere('.', peso = P_VIRGULA)
        linha += teclaEnter
        return linha
    }

    // ------------------------------------------------------------------ símbolos

    private fun simbolosPagina1(teclaEnter: DefinicaoDeTecla): List<List<DefinicaoDeTecla>> = listOf(
        NUMEROS.map { DefinicaoDeTecla.caractere(it) },
        listOf('@', '#', '$', '_', '&', '-', '+', '(', ')', '/').map { DefinicaoDeTecla.caractere(it) },
        listOf(
            DefinicaoDeTecla.funcao(TeclaEspecial.SYMBOLS_PAGE_2, rotulo = "=\\<", peso = P_TECLA_LATERAL)
        ) + listOf('*', '"', '\'', ':', ';', '!', '?').map { simbolo(it) } +
            listOf(DefinicaoDeTecla.funcao(TeclaEspecial.BACKSPACE, IconeDeTecla.BACKSPACE, peso = P_TECLA_LATERAL)),
        linhaInferiorDeSimbolos(mostrarSetas = false, teclaEnter = teclaEnter)
    )

    private fun simbolosPagina2(teclaEnter: DefinicaoDeTecla): List<List<DefinicaoDeTecla>> = listOf(
        listOf('~', '`', '|', '•', '√', 'π', '÷', '×', '§', '∆').map { DefinicaoDeTecla.caractere(it) },
        listOf('£', '¢', '€', '¥', '^', '°', '=', '{', '}', '\\').map { DefinicaoDeTecla.caractere(it) },
        listOf(
            DefinicaoDeTecla.funcao(TeclaEspecial.SYMBOLS_PAGE_1, rotulo = "?123", peso = P_TECLA_LATERAL)
        ) + listOf('%', '©', '®', '™', '✓', '[', ']').map { simbolo(it) } +
            listOf(DefinicaoDeTecla.funcao(TeclaEspecial.BACKSPACE, IconeDeTecla.BACKSPACE, peso = P_TECLA_LATERAL)),
        linhaInferiorDeSimbolos(mostrarSetas = true, teclaEnter = teclaEnter)
    )

    private fun simbolo(c: Char) = DefinicaoDeTecla.caractere(c, peso = P_SIMBOLO)

    private fun linhaInferiorDeSimbolos(mostrarSetas: Boolean, teclaEnter: DefinicaoDeTecla): List<DefinicaoDeTecla> {
        val linha = ArrayList<DefinicaoDeTecla>(6)
        linha += DefinicaoDeTecla.funcao(TeclaEspecial.ALPHA, rotulo = "ABC", peso = P_MODO_ESQUERDO)
        linha += if (mostrarSetas) {
            DefinicaoDeTecla.funcao(TeclaEspecial.CURSOR_LEFT, rotulo = "<", peso = P_VIRGULA)
        } else {
            DefinicaoDeTecla.caractere(',', peso = P_VIRGULA)
        }
        // Duas linhas de propósito: `1234` numa tecla de uma coluna só (~30 dp) não cabia e o
        // rótulo atravessava as bordas, aparecendo por cima da tecla vizinha. `12` sobre `34` é o
        // que o dono pediu, e cabe com folga.
        linha += DefinicaoDeTecla.funcao(TeclaEspecial.NUMERIC_PAD, rotulo = "12\n34", peso = P_TECLA_NUMERICA)
        linha += DefinicaoDeTecla.funcao(TeclaEspecial.SPACE, null, peso = P_ESPACO, estilo = EstiloDaTecla.SPACE)
        linha += if (mostrarSetas) {
            DefinicaoDeTecla.funcao(TeclaEspecial.CURSOR_RIGHT, rotulo = ">", peso = P_VIRGULA)
        } else {
            DefinicaoDeTecla.caractere('.', peso = P_VIRGULA)
        }
        linha += teclaEnter
        return linha
    }

    // ------------------------------------------------------------------ numérico

    private fun numerico(teclaEnter: DefinicaoDeTecla): List<List<DefinicaoDeTecla>> = listOf(
        NUMEROS.map { DefinicaoDeTecla.caractere(it) },
        listOf('+', '-', '×', '÷', '=', '%', '(', ')', '[', ']').map { DefinicaoDeTecla.caractere(it) },
        listOf(
            DefinicaoDeTecla.funcao(TeclaEspecial.SYMBOLS_PAGE_1, rotulo = "=\\<", peso = P_TECLA_LATERAL)
        ) + listOf(',', '.', ':', ';', '!', '?', '_').map { simbolo(it) } +
            listOf(DefinicaoDeTecla.funcao(TeclaEspecial.BACKSPACE, IconeDeTecla.BACKSPACE, peso = P_TECLA_LATERAL)),
        listOf(
            DefinicaoDeTecla.funcao(TeclaEspecial.ALPHA, rotulo = "ABC", peso = P_MODO_ESQUERDO),
            DefinicaoDeTecla.funcao(TeclaEspecial.CURSOR_LEFT, rotulo = "<", peso = P_VIRGULA),
            DefinicaoDeTecla.caractere('0', peso = P_TECLA_NUMERICA),
            DefinicaoDeTecla.funcao(TeclaEspecial.SPACE, null, peso = P_ESPACO, estilo = EstiloDaTecla.SPACE),
            DefinicaoDeTecla.funcao(TeclaEspecial.CURSOR_RIGHT, rotulo = ">", peso = P_VIRGULA),
            teclaEnter
        )
    )

    // ------------------------------------------------------------------ tecla enter

    /**
     * A tecla enter para uma determinada ação do editor (IME_ACTION_*), ou uma tecla simples de
     * nova linha quando o editor não tem ação. Ela sempre mostra a seta de retorno (como no teclado
     * de referência) e acrescenta um rótulo curto quando pressioná-la dispara uma ação de
     * buscar/enviar/concluir.
     *
     * @param rotuloPara resolve o rótulo a partir dos recursos de quem chama: os layouts são dados
     *   sem `Context`, e o rótulo precisa acompanhar o idioma do teclado ("Buscar" vs "Search").
     */
    fun teclaEnter(actionId: Int?, rotuloPara: (Int) -> String = { "" }): DefinicaoDeTecla {
        val (rotulo, icone) = when (actionId) {
            android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH -> rotuloPara(actionId) to IconeDeTecla.SEARCH
            android.view.inputmethod.EditorInfo.IME_ACTION_SEND -> rotuloPara(actionId) to IconeDeTecla.SEND
            android.view.inputmethod.EditorInfo.IME_ACTION_DONE -> rotuloPara(actionId) to IconeDeTecla.DONE
            android.view.inputmethod.EditorInfo.IME_ACTION_NEXT -> rotuloPara(actionId) to IconeDeTecla.NEXT
            android.view.inputmethod.EditorInfo.IME_ACTION_GO -> rotuloPara(actionId) to IconeDeTecla.GO
            else -> "" to IconeDeTecla.ENTER
        }
        return DefinicaoDeTecla(
            rotulo = rotulo,
            acao = AcaoDaTecla.Especial(TeclaEspecial.ENTER),
            peso = P_ENTER,
            estilo = EstiloDaTecla.ACTION,
            icone = icone,
            ehEnter = true
        )
    }
}
