package com.expansor.keyboard.testing

import android.os.Bundle
import com.expansor.keyboard.core.input.InputSession
import kotlin.math.max
import kotlin.math.min

/**
 * In-memory [InputSession] used by the JVM tests.
 *
 * It models a real editor closely enough to test composing regions, code-point deletion,
 * surrounding-text deletion and caret movement — which is exactly where keyboard bugs live.
 */
class FakeInputSession(initialText: String = "", cursorPosition: Int = initialText.length) : InputSession {

    val buffer = StringBuilder(initialText)
    var cursor: Int = cursorPosition
    var composingStart: Int = -1
    var composingEnd: Int = -1
    var alive: Boolean = true
    var codePointsSupported: Boolean = true
    var editorActionPerformed: Int? = null
    val sentKeyEvents = mutableListOf<Int>()
    var batchDepth: Int = 0
    var maxBatchDepth: Int = 0

    override val isAlive: Boolean get() = alive

    /**
     * Models the real `AndroidInputSession`: on the first edit of a field the caret is unknown
     * (`-1`) until the framework reports it, which is what exposed a lost-first-letter bug.
     */
    var reportUnknownSelection: Boolean = false

    override val selectionStart: Int get() = if (reportUnknownSelection) -1 else cursor

    override fun textBeforeCursor(maxChars: Int): CharSequence? {
        if (!alive) return null
        val from = max(0, cursor - maxChars)
        return buffer.substring(from, cursor)
    }

    override fun textAfterCursor(maxChars: Int): CharSequence? {
        if (!alive) return null
        val to = min(buffer.length, cursor + maxChars)
        return buffer.substring(cursor, to)
    }

    override fun selectedText(): CharSequence? = null

    override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean {
        if (!alive) return false
        replaceComposing(text.toString())
        composingStart = start
        composingEnd = start + text.length
        cursor = composingEnd
        return true
    }

    override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
        if (!alive) return false
        replaceComposing(text.toString())
        composingStart = -1
        composingEnd = -1
        cursor = start + text.length
        return true
    }

    private var start: Int = 0

    private fun replaceComposing(text: String) {
        val from = if (composingStart >= 0) composingStart else cursor
        val to = if (composingEnd >= 0) composingEnd else cursor
        start = from
        buffer.replace(from, to, text)
    }

    override fun finishComposingText(): Boolean {
        composingStart = -1
        composingEnd = -1
        return true
    }

    override fun deleteSurroundingText(before: Int, after: Int): Boolean {
        if (!alive) return false
        val from = max(0, cursor - before)
        val to = min(buffer.length, cursor + after)
        if (from >= to) return false
        buffer.delete(from, to)
        cursor = from
        composingStart = -1
        composingEnd = -1
        return true
    }

    override fun deleteSurroundingCodePoints(before: Int, after: Int): Boolean {
        if (!alive || !codePointsSupported) return false
        if (before <= 0 && after <= 0) return false
        var from = cursor
        var remaining = before
        while (remaining > 0 && from > 0) {
            val cp = Character.codePointBefore(buffer, from)
            from -= Character.charCount(cp)
            remaining--
        }
        val to = min(cursor + after, buffer.length)
        if (from >= to) return false
        buffer.delete(from, to)
        cursor = from
        composingStart = -1
        composingEnd = -1
        return true
    }

    override fun sendKeyEvent(keyCode: Int): Boolean {
        sentKeyEvents += keyCode
        when (keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> if (cursor > 0) cursor--
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> if (cursor < buffer.length) cursor++
        }
        composingStart = -1
        composingEnd = -1
        return true
    }

    override fun performEditorAction(action: Int): Boolean {
        editorActionPerformed = action
        return true
    }

    override fun beginBatchEdit(): Boolean {
        batchDepth++
        if (batchDepth > maxBatchDepth) maxBatchDepth = batchDepth
        return true
    }

    override fun endBatchEdit(): Boolean {
        if (batchDepth > 0) batchDepth--
        return true
    }

    override fun refreshSelection() = Unit

    override fun sendPrivateCommand(command: String, data: Bundle?): Boolean = true

    /** Simulates the user moving the caret with the touch screen. */
    fun moveCaretTo(position: Int) {
        cursor = position.coerceIn(0, buffer.length)
    }

    fun text(): String = buffer.toString()
}
