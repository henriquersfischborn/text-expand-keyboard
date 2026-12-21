package com.expansor.keyboard.ime.panels

import android.view.View
import com.expansor.keyboard.core.model.Command

/** Something a panel asks the IME to do. Panels never touch the InputConnection themselves. */
sealed interface PanelEvent {
    /**
     * Insert literal text (emoji, clipboard item, custom text) at the caret.
     *
     * [keepPanelOpen] is for pickers the user works through in a series (emoji): closing after
     * every pick forced three panel opens to insert three emoji.
     */
    data class InsertText(val text: String, val keepPanelOpen: Boolean = false) : PanelEvent

    /** Run a text expansion for [command]. */
    data class ExpandCommand(val command: Command) : PanelEvent

    /** Close the panel and show the keys again. */
    data object ClosePanel : PanelEvent

    /** Switch from the tools sheet to the emoji picker. */
    data object OpenEmojiPanel : PanelEvent

    /** Switch from the tools sheet to the clipboard panel. */
    data object OpenClipboardPanel : PanelEvent

    /** Open the Expansor settings screen. */
    data object OpenSettings : PanelEvent

    /** Open the command manager (list/create/edit). */
    data object OpenCommandManager : PanelEvent

    /** Hide the whole keyboard (blur the field). */
    data object HideKeyboard : PanelEvent
}

/**
 * A panel that replaces the keys inside the IME window (emoji, commands, clipboard, tools,
 * variable form).
 *
 * Panels are plain Views hosted in the IME's own window — never separate Activities — so the
 * text field keeps focus and nothing the user types into a panel leaks into the target app.
 */
interface KeyboardPanel {
    val view: View

    /**
     * True when the panel draws the user's own content (command bodies, clipboard history). The
     * IME refuses to open such a panel in a password/number/e-mail field, where showing it would
     * put the user's data on a sensitive screen — and nothing could be inserted there anyway.
     */
    val exposesUserData: Boolean get() = false

    /** Called every time the panel becomes visible; refresh data here. */
    fun onOpen()

    /** Called when it is hidden; release anything heavy. */
    fun onClose()
}

/**
 * A panel that owns the keyboard's keys while it is open.
 *
 * This is essential on Android: a text field *inside* the IME window cannot display the system
 * keyboard (the IME window has no IME of its own), so a panel that needs typed text must take
 * the keys over through this sink. Whatever is typed here goes to the panel only — never to the
 * target application.
 */
interface PanelTextSink {
    /** True when the panel currently wants the keys (e.g. a field is focused). */
    val acceptsText: Boolean

    /**
     * The user started typing while the panel was open but its field was not focused yet.
     * A panel that has a search field takes the keys here (and returns true) instead of losing
     * the first keystroke.
     */
    fun beginInput(): Boolean = acceptsText

    fun onText(text: String): Boolean
    fun onBackspace(): Boolean

    /** @return true when the enter key was consumed by the panel. */
    fun onEnter(): Boolean
    fun moveCursor(delta: Int): Boolean
}
