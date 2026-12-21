package com.expansor.keyboard.ime.keyboard

/**
 * All keyboard layouts, expressed as rows of weighted keys.
 *
 * The arrangement reproduces the layout of the keyboard the owner was using (three reference
 * screenshots): QWERTY with an optional number row, a five-icon toolbar above it, backspace on
 * the right edge of the ZXCVBNM row, comma/emoji/space/period/enter on the bottom row, and two
 * symbol pages with `=\<`, `?123` and `1234` page-switch keys. Muscle memory is the point: key
 * positions must not move.
 *
 * Everything is data: the renderer derives pixel geometry from the weights and the current
 * width, so no layout depends on a specific screen size.
 */
object KeyboardLayouts {

    /** Accented variants offered by long-press, in popup order. */
    val ACCENTS: Map<Char, List<Char>> = mapOf(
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

    private val ROW_Q = "qwertyuiop".toList()
    private val ROW_A = "asdfghjkl".toList()
    private val ROW_Z = "zxcvbnm".toList()
    private val NUMBERS = "1234567890".toList()

    // Weights measured from the reference screenshots, in "letter key" units: a letter key on the
    // reference is 60.5 px wide at density 2.0 (30.25 dp on a 360 dp screen), and every other key
    // is expressed as a multiple of that. The numbers are ratios, so they hold on any width.
    private const val W_LETTER = 1f
    private const val W_SHIFT = 1.575f
    private const val W_BACKSPACE = 1.58f
    private const val W_SIDE_KEY = 1.575f
    private const val W_SYMBOL = 1f
    private const val W_LEFT_MODE = 1.575f
    private const val W_COMMA = 1f
    private const val W_EMOJI = 1f
    private const val W_SPACE = 4.45f
    private const val W_NUMERIC_KEY = 1f
    private const val W_ENTER = 1.58f

    /**
     * Invisible inset on each side of the ASDFGHJKL row.
     *
     * On the reference that row is centred with margins of half a key pitch (35 px = 0.58 letter),
     * which a weighted spacer plus the two gaps around it reproduces with a weight of 0.434 —
     * that is what keeps the A-row keys exactly as wide as the Q-row keys (30.2 dp).
     */
    private const val W_ROW_INSET = 0.434f

    fun layout(
        mode: KeyboardMode,
        shifted: Boolean = false,
        numberRow: Boolean = true,
        emailField: Boolean = false,
        uriField: Boolean = false,
        enterKey: KeyDef = enterKey(null),
        emojiKey: Boolean = true
    ): List<List<KeyDef>> = when (mode) {
        KeyboardMode.ALPHA -> alpha(shifted, numberRow, emailField, uriField, enterKey, emojiKey)
        KeyboardMode.SYMBOLS_1 -> symbolsPage1(enterKey)
        KeyboardMode.SYMBOLS_2 -> symbolsPage2(enterKey)
        KeyboardMode.NUMERIC -> numeric(enterKey)
    }

    // ------------------------------------------------------------------ letters

    private fun alpha(
        shifted: Boolean,
        numberRow: Boolean,
        emailField: Boolean,
        uriField: Boolean,
        enterKey: KeyDef,
        emojiKey: Boolean
    ): List<List<KeyDef>> {
        val rows = ArrayList<List<KeyDef>>(5)
        if (numberRow) rows += NUMBERS.map { KeyDef.char(it) }
        rows += ROW_Q.map { letter(it, shifted) }
        // The ASDF row is inset on both sides, exactly like the reference keyboard.
        rows += listOf(spacer(W_ROW_INSET)) + ROW_A.map { letter(it, shifted) } + listOf(spacer(W_ROW_INSET))
        rows += listOf(
            KeyDef.function(SpecialKey.SHIFT, KeyIcon.SHIFT, weight = W_SHIFT)
        ) + ROW_Z.map { letter(it, shifted) } + listOf(
            KeyDef.function(SpecialKey.BACKSPACE, KeyIcon.BACKSPACE, weight = W_BACKSPACE)
        )
        rows += bottomAlphaRow(emailField, uriField, enterKey, emojiKey)
        return rows
    }

    private fun letter(c: Char, shifted: Boolean): KeyDef {
        val accents = ACCENTS[c].orEmpty().map { if (shifted) it.uppercaseChar() else it }
        val label = if (shifted) c.uppercaseChar() else c
        return KeyDef(
            label = label.toString(),
            action = KeyAction.Text(label.toString()),
            alternates = accents.map { it.toString() },
            weight = W_LETTER,
            style = KeyStyle.CHARACTER
        )
    }

    private fun spacer(weight: Float): KeyDef = KeyDef(
        label = "",
        action = KeyAction.Special(SpecialKey.NONE),
        weight = weight,
        style = KeyStyle.SPACER
    )

    private fun bottomAlphaRow(
        emailField: Boolean,
        uriField: Boolean,
        enterKey: KeyDef,
        emojiKey: Boolean
    ): List<KeyDef> {
        val row = ArrayList<KeyDef>(6)
        row += KeyDef.function(SpecialKey.SYMBOLS_PAGE_1, label = "?123", weight = W_LEFT_MODE)
        row += when {
            emailField -> KeyDef.char('@', weight = W_COMMA)
            uriField -> KeyDef.char('/', weight = W_COMMA)
            else -> KeyDef.char(',', weight = W_COMMA)
        }
        // With emoji turned off in Settings the key is not drawn at all and the space bar takes
        // its width — the setting used to be stored and never applied to the keyboard.
        var spaceWeight = W_SPACE
        if (emailField || uriField) {
            row += KeyDef.char('.', weight = W_EMOJI)
        } else if (emojiKey) {
            row += KeyDef.function(SpecialKey.EMOJI, KeyIcon.EMOJI, weight = W_EMOJI)
        } else {
            spaceWeight += W_EMOJI
        }
        row += KeyDef.function(SpecialKey.SPACE, null, weight = spaceWeight, style = KeyStyle.SPACE)
        row += KeyDef.char('.', weight = W_COMMA)
        row += enterKey
        return row
    }

    // ------------------------------------------------------------------ symbols

    private fun symbolsPage1(enterKey: KeyDef): List<List<KeyDef>> = listOf(
        NUMBERS.map { KeyDef.char(it) },
        listOf('@', '#', '$', '_', '&', '-', '+', '(', ')', '/').map { KeyDef.char(it) },
        listOf(
            KeyDef.function(SpecialKey.SYMBOLS_PAGE_2, label = "=\\<", weight = W_SIDE_KEY)
        ) + listOf('*', '"', '\'', ':', ';', '!', '?').map { symbol(it) } +
            listOf(KeyDef.function(SpecialKey.BACKSPACE, KeyIcon.BACKSPACE, weight = W_SIDE_KEY)),
        bottomSymbolsRow(showArrows = false, enterKey = enterKey)
    )

    private fun symbolsPage2(enterKey: KeyDef): List<List<KeyDef>> = listOf(
        listOf('~', '`', '|', '•', '√', 'π', '÷', '×', '§', '∆').map { KeyDef.char(it) },
        listOf('£', '¢', '€', '¥', '^', '°', '=', '{', '}', '\\').map { KeyDef.char(it) },
        listOf(
            KeyDef.function(SpecialKey.SYMBOLS_PAGE_1, label = "?123", weight = W_SIDE_KEY)
        ) + listOf('%', '©', '®', '™', '✓', '[', ']').map { symbol(it) } +
            listOf(KeyDef.function(SpecialKey.BACKSPACE, KeyIcon.BACKSPACE, weight = W_SIDE_KEY)),
        bottomSymbolsRow(showArrows = true, enterKey = enterKey)
    )

    private fun symbol(c: Char) = KeyDef.char(c, weight = W_SYMBOL)

    private fun bottomSymbolsRow(showArrows: Boolean, enterKey: KeyDef): List<KeyDef> {
        val row = ArrayList<KeyDef>(6)
        row += KeyDef.function(SpecialKey.ALPHA, label = "ABC", weight = W_LEFT_MODE)
        row += if (showArrows) {
            KeyDef.function(SpecialKey.CURSOR_LEFT, label = "<", weight = W_COMMA)
        } else {
            KeyDef.char(',', weight = W_COMMA)
        }
        row += KeyDef.function(SpecialKey.NUMERIC_PAD, label = "1234", weight = W_NUMERIC_KEY)
        row += KeyDef.function(SpecialKey.SPACE, null, weight = W_SPACE, style = KeyStyle.SPACE)
        row += if (showArrows) {
            KeyDef.function(SpecialKey.CURSOR_RIGHT, label = ">", weight = W_COMMA)
        } else {
            KeyDef.char('.', weight = W_COMMA)
        }
        row += enterKey
        return row
    }

    // ------------------------------------------------------------------ numeric

    private fun numeric(enterKey: KeyDef): List<List<KeyDef>> = listOf(
        NUMBERS.map { KeyDef.char(it) },
        listOf('+', '-', '×', '÷', '=', '%', '(', ')', '[', ']').map { KeyDef.char(it) },
        listOf(
            KeyDef.function(SpecialKey.SYMBOLS_PAGE_1, label = "=\\<", weight = W_SIDE_KEY)
        ) + listOf(',', '.', ':', ';', '!', '?', '_').map { symbol(it) } +
            listOf(KeyDef.function(SpecialKey.BACKSPACE, KeyIcon.BACKSPACE, weight = W_SIDE_KEY)),
        listOf(
            KeyDef.function(SpecialKey.ALPHA, label = "ABC", weight = W_LEFT_MODE),
            KeyDef.function(SpecialKey.CURSOR_LEFT, label = "<", weight = W_COMMA),
            KeyDef.char('0', weight = W_NUMERIC_KEY),
            KeyDef.function(SpecialKey.SPACE, null, weight = W_SPACE, style = KeyStyle.SPACE),
            KeyDef.function(SpecialKey.CURSOR_RIGHT, label = ">", weight = W_COMMA),
            enterKey
        )
    )

    // ------------------------------------------------------------------ enter key

    /**
     * The enter key for a given editor action (IME_ACTION_*), or a plain newline key when the
     * editor has no action. It always shows the return arrow (like the reference keyboard) and
     * adds a short label when pressing it triggers a search/send/done action.
     *
     * @param labelFor resolves the label from the caller's resources: the layouts are data with
     *   no `Context`, and the label has to follow the keyboard's language ("Buscar" vs "Search").
     */
    fun enterKey(actionId: Int?, labelFor: (Int) -> String = { "" }): KeyDef {
        val (label, icon) = when (actionId) {
            android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH -> labelFor(actionId) to KeyIcon.SEARCH
            android.view.inputmethod.EditorInfo.IME_ACTION_SEND -> labelFor(actionId) to KeyIcon.SEND
            android.view.inputmethod.EditorInfo.IME_ACTION_DONE -> labelFor(actionId) to KeyIcon.DONE
            android.view.inputmethod.EditorInfo.IME_ACTION_NEXT -> labelFor(actionId) to KeyIcon.NEXT
            android.view.inputmethod.EditorInfo.IME_ACTION_GO -> labelFor(actionId) to KeyIcon.GO
            else -> "" to KeyIcon.ENTER
        }
        return KeyDef(
            label = label,
            action = KeyAction.Special(SpecialKey.ENTER),
            weight = W_ENTER,
            style = KeyStyle.ACTION,
            icon = icon,
            isEnter = true
        )
    }
}
