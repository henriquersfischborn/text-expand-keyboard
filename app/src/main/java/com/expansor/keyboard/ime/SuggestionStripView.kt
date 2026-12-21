package com.expansor.keyboard.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.expansor.keyboard.core.model.Command
import com.expansor.keyboard.core.suggest.Suggestion
import com.expansor.keyboard.core.suggest.SuggestionKind
import com.expansor.keyboard.ime.keyboard.KeyboardColors

/**
 * The suggestion / command strip above the keys.
 *
 * It hosts up to three actionable chips and two icon buttons, and it is the only place where the
 * keyboard asks for a decision (expand this command? undo this correction?). Everything shown
 * here is functional: when there is nothing to offer, the strip is empty, not decorative.
 */
class SuggestionStripView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onSuggestionClicked(suggestion: Suggestion)
        fun onCommandChipClicked(command: Command)
        fun onUndoCorrectionClicked()
    }

    var listener: Listener? = null

    private val chips = Array(CHIP_COUNT) { ChipText(context) }

    private var currentSuggestions: List<Suggestion> = emptyList()
    private var currentCommand: Command? = null
    private var undoAvailable = false

    /** Last text sent to the accessibility service, so each decision is announced once. */
    private var lastAnnouncement: String? = null
    private val chipActions = arrayOfNulls<() -> Unit>(CHIP_COUNT)

    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setWillNotDraw(false)

        // No icon buttons here: the five-icon toolbar sits directly below the strip (as in the
        // reference keyboard), so the whole strip belongs to the suggestions.
        for ((index, chip) in chips.withIndex()) {
            addView(chip, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            chip.setOnClickListener { chipActions[index]?.invoke() }
        }
    }

    /**
     * Rebuilds the strip. [command] wins over suggestions (a pending expansion is the most
     * relevant action), then an undo chip, then the word suggestions.
     */
    fun render(
        colors: KeyboardColors,
        suggestions: List<Suggestion>,
        command: Command?,
        prefix: String,
        undoCorrection: Boolean
    ) {
        currentSuggestions = suggestions
        currentCommand = command
        undoAvailable = undoCorrection
        chipActions.fill(null)

        setBackgroundColor(colors.stripBackground)
        dividerPaint.color = colors.stripDivider

        for (chip in chips) {
            chip.visibility = GONE
            chip.reset()
        }

        if (command != null) {
            val expand = context.getString(com.expansor.keyboard.R.string.strip_expand_command)
            chips[0].show("$expand $prefix${command.trigger}", colors.accent, bold = true)
            chipActions[0] = { listener?.onCommandChipClicked(command) }
            announce("$expand $prefix${command.trigger}")
            var slot = 1
            for (s in suggestions) {
                if (slot >= CHIP_COUNT) break
                chips[slot].show(s.text, colors.stripTextStrong, bold = false)
                chipActions[slot] = { listener?.onSuggestionClicked(s) }
                slot++
            }
            invalidate()
            return
        }

        if (undoCorrection) {
            val undo = context.getString(com.expansor.keyboard.R.string.strip_undo_correction)
            chips[0].show(undo, colors.accent, bold = true)
            chipActions[0] = { listener?.onUndoCorrectionClicked() }
            announce(undo)
            var slot = 1
            for (s in suggestions) {
                if (slot >= CHIP_COUNT) break
                chips[slot].show(s.text, colors.stripTextStrong, bold = false)
                chipActions[slot] = { listener?.onSuggestionClicked(s) }
                slot++
            }
            invalidate()
            return
        }

        lastAnnouncement = null
        for ((index, s) in suggestions.take(CHIP_COUNT).withIndex()) {
            val highlighted = s.kind == SuggestionKind.TYPED_WORD ||
                s.kind == SuggestionKind.COMMAND ||
                s.kind == SuggestionKind.FAVORITE_COMMAND
            chips[index].show(s.text, if (highlighted) colors.accent else colors.stripTextStrong, highlighted)
            chipActions[index] = { listener?.onSuggestionClicked(s) }
        }
        invalidate()
    }

    /**
     * A decision that appears in the strip is announced once, so a screen-reader user knows the
     * chip is there. Word suggestions are not announced: they change on every keystroke.
     */
    private fun announce(text: String) {
        if (text == lastAnnouncement) return
        lastAnnouncement = text
        if (isAttachedToWindow) announceForAccessibility(text)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, (height - dp(0.7f)).toFloat(), width.toFloat(), height.toFloat(), dividerPaint)
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    /** A single tappable suggestion label. */
    private class ChipText(context: Context) : TextView(context) {
        init {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(context, 4), 0, dp(context, 4), 0)
            isClickable = true
            // Reachable with a screen reader: the suggestions and the command/undo actions are
            // the only decisions the keyboard asks for, so they must be focusable (and each one
            // carries its own description, added in `show`).
            isFocusable = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        }

        fun reset() {
            text = ""
            contentDescription = null
            visibility = GONE
            // The click listener is installed once in `init` and must survive a reset: clearing
            // it here made every chip dead after the first render (the chip was still clickable,
            // so it also swallowed the tap).
            isClickable = false
        }

        fun show(text: String, color: Int, bold: Boolean) {
            this.text = text
            setTextColor(color)
            typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
            isClickable = true
            contentDescription = text
            visibility = VISIBLE
            setBackgroundColor(0)
        }

        private fun dp(context: Context, value: Int): Int =
            (value * context.resources.displayMetrics.density + 0.5f).toInt()
    }

    companion object {
        const val CHIP_COUNT = 3
    }
}
