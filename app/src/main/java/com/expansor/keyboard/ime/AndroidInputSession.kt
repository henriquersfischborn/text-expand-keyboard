package com.expansor.keyboard.ime

import android.os.Bundle
import android.view.KeyEvent
import android.view.inputmethod.InputConnection
import com.expansor.keyboard.core.input.InputSession
import kotlin.math.max

/**
 * [InputSession] backed by the real [InputConnection] of the field we are typing into.
 *
 * The connection is re-read from [connectionProvider] on every call instead of being cached:
 * after `onFinishInput`, `setInputView` or a process-related rebind the object changes and a
 * cached reference would silently write into a dead channel.
 *
 * The caret position is *predicted* locally (every edit adjusts [cursor]) so the typing engine
 * can tell its own edits apart from a real cursor movement without an extra IPC per keystroke.
 * [onEditorSelection] feeds back the authoritative value the framework reports.
 */
class AndroidInputSession(
    private val connectionProvider: () -> InputConnection?
) : InputSession {

    private var cursor: Int = -1
    private var composingLength: Int = 0

    override val isAlive: Boolean
        get() = connectionProvider() != null

    override val selectionStart: Int
        get() = cursor

    /** Called from `onUpdateSelection` with the editor's authoritative caret position. */
    fun onEditorSelection(newSelectionStart: Int) {
        cursor = newSelectionStart
    }

    /** Called when a new field starts; the caret is unknown until the editor reports it. */
    fun resetSelection() {
        cursor = -1
        composingLength = 0
    }

    override fun refreshSelection() {
        // No-op by design: the value is maintained by prediction + onUpdateSelection.
    }

    override fun textBeforeCursor(maxChars: Int): CharSequence? =
        connectionProvider()?.getTextBeforeCursor(maxChars, 0)

    override fun textAfterCursor(maxChars: Int): CharSequence? =
        connectionProvider()?.getTextAfterCursor(maxChars, 0)

    override fun selectedText(): CharSequence? =
        connectionProvider()?.getSelectedText(0)

    override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean {
        val ic = connectionProvider() ?: return false
        val ok = ic.setComposingText(text, newCursorPosition)
        if (ok) {
            if (cursor >= 0) cursor += text.length - composingLength
            composingLength = text.length
        }
        return ok
    }

    override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
        val ic = connectionProvider() ?: return false
        val ok = ic.commitText(text, newCursorPosition)
        if (ok) {
            if (cursor >= 0) cursor += text.length - composingLength
            composingLength = 0
        }
        return ok
    }

    override fun finishComposingText(): Boolean {
        val ic = connectionProvider() ?: return false
        val ok = ic.finishComposingText()
        composingLength = 0
        return ok
    }

    override fun deleteSurroundingText(before: Int, after: Int): Boolean {
        val ic = connectionProvider() ?: return false
        val ok = ic.deleteSurroundingText(before, after)
        if (ok && cursor >= 0) cursor = max(0, cursor - before)
        composingLength = 0
        return ok
    }

    override fun deleteSurroundingCodePoints(before: Int, after: Int): Boolean {
        val ic = connectionProvider() ?: return false
        val ok = try {
            ic.deleteSurroundingTextInCodePoints(before, after)
        } catch (_: Throwable) {
            false
        }
        if (ok && cursor >= 0) cursor = max(0, cursor - before)
        composingLength = 0
        return ok
    }

    override fun sendKeyEvent(keyCode: Int): Boolean {
        val ic = connectionProvider() ?: return false
        val down = ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        val up = ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        // A key event may move the caret in a way we cannot predict; let the editor tell us.
        cursor = -1
        composingLength = 0
        return down && up
    }

    override fun performEditorAction(action: Int): Boolean {
        val ic = connectionProvider() ?: return false
        cursor = -1
        composingLength = 0
        return ic.performEditorAction(action)
    }

    override fun beginBatchEdit(): Boolean = connectionProvider()?.beginBatchEdit() ?: false

    override fun endBatchEdit(): Boolean = connectionProvider()?.endBatchEdit() ?: false

    override fun sendPrivateCommand(command: String, data: Bundle?): Boolean =
        connectionProvider()?.performPrivateCommand(command, data) ?: false
}
