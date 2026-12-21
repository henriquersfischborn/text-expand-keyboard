package com.expansor.keyboard.core.input

/**
 * Everything the typing engine is allowed to do with the text field.
 *
 * The IME provides an implementation backed by [android.view.inputconnection.InputConnection];
 * unit tests provide an in-memory fake. Keeping this interface tiny is what makes the typing
 * logic (composing, autocorrect, command detection) testable without an emulator.
 *
 * Implementations MUST tolerate a dead connection: after the field loses focus every call is a
 * no-op returning null/false instead of throwing.
 */
interface InputSession {

    val isAlive: Boolean

    /** Cursor position in the field, or -1 when unknown. */
    val selectionStart: Int

    fun textBeforeCursor(maxChars: Int): CharSequence?

    fun textAfterCursor(maxChars: Int): CharSequence?

    fun selectedText(): CharSequence?

    /**
     * Replaces the composing region (or inserts at the cursor) with [text].
     * @return false when the connection is gone.
     */
    fun setComposingText(text: CharSequence, newCursorPosition: Int = 1): Boolean

    fun commitText(text: CharSequence, newCursorPosition: Int = 1): Boolean

    fun finishComposingText(): Boolean

    /** Deletes [before] UTF-16 units before the cursor. */
    fun deleteSurroundingText(before: Int, after: Int): Boolean

    /**
     * Deletes [before] code points before the cursor (emoji-safe).
     * Returns false when the platform/editor does not support it, so the caller can fall back.
     */
    fun deleteSurroundingCodePoints(before: Int, after: Int): Boolean

    fun sendKeyEvent(keyCode: Int): Boolean

    fun performEditorAction(action: Int): Boolean

    fun beginBatchEdit(): Boolean

    fun endBatchEdit(): Boolean

    /** Current selection/cursor from the editor, best-effort. */
    fun refreshSelection()

    /** Sends a private command understood by our own debug/test editor (never by third parties). */
    fun sendPrivateCommand(command: String, data: android.os.Bundle?): Boolean
}
