package com.expansor.keyboard.ime.keyboard

/** Behaviour of a key, independent of how it is drawn. */
sealed interface KeyAction {
    /** Literal text to insert (a single character or a short sequence). */
    data class Text(val value: String) : KeyAction

    /** A keyboard command handled by the IME. */
    data class Special(val code: SpecialKey) : KeyAction
}

/** Non-character keys. The keyboard renders an icon for each. */
enum class SpecialKey {
    SHIFT,
    BACKSPACE,
    ENTER,
    SPACE,
    ALPHA,        // switch to letters
    SYMBOLS_PAGE_1,
    SYMBOLS_PAGE_2,
    NUMERIC_PAD,  // the "1234" key of the reference layout
    EMOJI,
    LANGUAGE,
    COMMANDS,     // opens the command panel
    CLIPBOARD,
    TOOLS,        // opens the tools row
    VOICE,
    UNDO_CORRECTION,
    CURSOR_LEFT,
    CURSOR_RIGHT,
    NONE
}

enum class KeyStyle {
    /** A letter/number/symbol key. */
    CHARACTER,

    /** Shift, backspace, enter, layout switches: visually distinct. */
    FUNCTION,

    /** The wide space bar. */
    SPACE,

    /** A key that performs an editor action (search/send/done) — accented. */
    ACTION,

    /** An invisible key used to align rows with different key counts. Never touchable. */
    SPACER
}

/**
 * A single key of a layout.
 *
 * @param label what is drawn on the key (a single glyph, or empty when [style] draws an icon)
 * @param action what happens when it is pressed
 * @param weight horizontal weight inside its row; a standard letter key is 1.0
 * @param alternates long-press alternatives in the order shown in the popup
 * @param icon icon to draw instead of the label, when not null
 */
data class KeyDef(
    val label: String,
    val action: KeyAction,
    val weight: Float = 1f,
    val alternates: List<String> = emptyList(),
    val style: KeyStyle = KeyStyle.CHARACTER,
    val icon: KeyIcon? = null,
    /** Only for [SpecialKey.ENTER]: shows the editor action (search/send/…) in the UI. */
    val isEnter: Boolean = false
) {
    val isCharacter: Boolean get() = action is KeyAction.Text

    companion object {
        fun char(c: Char, alternates: List<String> = emptyList(), weight: Float = 1f): KeyDef =
            KeyDef(label = c.toString(), action = KeyAction.Text(c.toString()), alternates = alternates, weight = weight)

        fun text(text: String, weight: Float = 1f): KeyDef =
            KeyDef(label = text, action = KeyAction.Text(text), weight = weight)

        fun function(
            code: SpecialKey,
            icon: KeyIcon? = null,
            label: String = "",
            weight: Float = 1f,
            style: KeyStyle = KeyStyle.FUNCTION
        ): KeyDef = KeyDef(label = label, action = KeyAction.Special(code), weight = weight, style = style, icon = icon)
    }
}

/** Icons drawn with Canvas paths (original artwork, no third-party assets). */
enum class KeyIcon {
    SHIFT,
    SHIFT_FILLED,      // caps lock engaged
    BACKSPACE,
    ENTER,
    EMOJI,
    COMMANDS,
    CLIPBOARD,
    SETTINGS,
    LANGUAGE,
    MIC,
    UNDO,
    CHEVRON_LEFT,
    CHEVRON_RIGHT,
    TOOLS,
    SEARCH,
    SEND,
    DONE,
    NEXT,
    GO,
    /** Four squares: the toolbar's "commands" button of the reference layout. */
    GRID,
    /** The Expansor mark: opens the management app. */
    APP
}

/** The layouts the keyboard can show. */
enum class KeyboardMode {
    ALPHA,
    SYMBOLS_1,
    SYMBOLS_2,
    NUMERIC
}
