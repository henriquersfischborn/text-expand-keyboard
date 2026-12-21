package com.expansor.keyboard.ime.panels

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.expansor.keyboard.R
import com.expansor.keyboard.core.expansion.VariableParser
import com.expansor.keyboard.core.expansion.VariableSpec
import com.expansor.keyboard.core.model.Command
import com.expansor.keyboard.ime.keyboard.KeyboardColors

/**
 * The variable-filling form, shown *above* the keys inside the IME window.
 *
 * Why not an Activity: opening another screen would steal focus from the target app and the text
 * field would lose its connection. Why not an `EditText` here: a field inside the IME window
 * cannot receive keystrokes, so the form implements [PanelTextSink] and the IME routes the keys
 * to it while it is open — the text being typed into a variable can never leak into the target
 * application before the user confirms.
 *
 * Layout: one horizontally scrollable row of variable chips (the focused one is outlined and
 * carries the caret), a live preview of the resulting text, and the confirm/cancel actions.
 */
class VariableFormView(
    context: Context,
    private val colorsProvider: () -> KeyboardColors
) : LinearLayout(context), PanelTextSink {

    interface Listener {
        fun onConfirm(values: Map<String, String>)
        fun onCancel()
    }

    var listener: Listener? = null

    private val colors: KeyboardColors get() = colorsProvider()

    private val headerRow = LinearLayout(context)
    private val chipsRow = LinearLayout(context)
    private val chipsScroll = HorizontalScrollView(context)
    private val previewView = TextView(context)
    private val confirmButton = TextView(context)

    private var command: Command? = null
    private var language: String = "pt_BR"
    private var specs: List<VariableSpec> = emptyList()
    private val values = HashMap<String, String>()
    private var focusedIndex = 0

    init {
        orientation = VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(6))
        headerRow.orientation = HORIZONTAL
        headerRow.gravity = Gravity.CENTER_VERTICAL
        chipsRow.orientation = HORIZONTAL
        chipsRow.gravity = Gravity.CENTER_VERTICAL
        chipsScroll.isHorizontalScrollBarEnabled = false
        chipsScroll.addView(chipsRow)
        previewView.maxLines = 2
        previewView.ellipsize = android.text.TextUtils.TruncateAt.END
        previewView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        previewView.setPadding(dp(4), dp(2), dp(4), dp(2))
        confirmButton.gravity = Gravity.CENTER
        confirmButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        confirmButton.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        confirmButton.isClickable = true
        confirmButton.setOnClickListener { confirm() }

        addView(headerRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))
        addView(chipsScroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(38)))
        addView(previewView, LayoutParams(LayoutParams.MATCH_PARENT, dp(30)))
        addView(confirmButton, LayoutParams(LayoutParams.MATCH_PARENT, dp(38)))
    }

    // ------------------------------------------------------------------ lifecycle

    /** Prepares the form for [command]; returns false when it has nothing to ask. */
    fun show(command: Command, language: String): Boolean {
        specs = VariableParser.extractInputs(command.body)
        if (specs.isEmpty()) return false
        this.command = command
        this.language = language
        values.clear()
        for (spec in specs) {
            if (!spec.defaultValue.isNullOrEmpty()) values[spec.key] = spec.defaultValue
        }
        focusedIndex = 0
        buildHeader()
        render()
        visibility = VISIBLE
        return true
    }

    fun hide() {
        visibility = GONE
        command = null
        specs = emptyList()
        values.clear()
    }

    val isShowing: Boolean get() = visibility == VISIBLE

    // ------------------------------------------------------------------ rendering

    private fun buildHeader() {
        headerRow.removeAllViews()
        val title = TextView(context).apply {
            text = context.getString(R.string.variables_title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(colors.panelSecondary)
        }
        headerRow.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val cancel = TextView(context).apply {
            text = context.getString(R.string.variables_cancel)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(colors.accent)
            isClickable = true
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener { cancel() }
        }
        headerRow.addView(cancel)
    }

    private fun render() {
        chipsRow.removeAllViews()
        for ((index, spec) in specs.withIndex()) {
            val focused = index == focusedIndex
            val value = values[spec.key].orEmpty()
            val label = if (value.isEmpty()) spec.displayName else "${spec.displayName}: $value"
            val chipColors = colors
            val chipBackground = if (focused) chipColors.accent else chipColors.keyBackground
            val chipLabel = if (focused) chipColors.onAccent else chipColors.panelText
            val chip = TextView(context).apply {
                text = if (focused) "$label|" else label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(chipLabel)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                isClickable = true
                background = GradientDrawable().apply {
                    cornerRadius = dp(9).toFloat()
                    setColor(chipBackground)
                }
                setOnClickListener {
                    focusedIndex = index
                    render()
                }
            }
            val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            lp.rightMargin = dp(6)
            chipsRow.addView(chip, lp)
        }
        previewView.setTextColor(colors.panelSecondary)
        previewView.text = "“" + VariableParser.render(command?.body.orEmpty(), values, language)
            .replace('\n', ' ') + "”"
        confirmButton.text = context.getString(R.string.variables_confirm)
        confirmButton.setTextColor(colors.onAccent)
        val confirmColor = if (canConfirm()) colors.accent else colors.panelSecondary
        confirmButton.background = GradientDrawable().apply {
            cornerRadius = dp(9).toFloat()
            setColor(confirmColor)
        }
        confirmButton.isEnabled = canConfirm()
        chipsScroll.post { chipsScroll.fullScroll(View.FOCUS_FORWARD) }
    }

    private fun canConfirm(): Boolean = specs.all { it.defaultValue != null || values[it.key]?.isNotEmpty() == true }

    private fun confirm() {
        if (!canConfirm()) return
        val payload = HashMap<String, String>()
        for (spec in specs) {
            // Send every field the form owns, including the ones the user cleared: an empty
            // string is a decision ("this variable is empty"), not a missing answer.
            values[spec.key]?.let { payload[spec.key] = it }
        }
        listener?.onConfirm(payload)
    }

    private fun cancel() {
        listener?.onCancel()
    }

    // ------------------------------------------------------------------ PanelTextSink

    override val acceptsText: Boolean get() = isShowing

    override fun onText(text: String): Boolean {
        if (!isShowing || specs.isEmpty()) return false
        val spec = specs[focusedIndex]
        values[spec.key] = (values[spec.key].orEmpty()) + text
        render()
        return true
    }

    override fun onBackspace(): Boolean {
        if (!isShowing || specs.isEmpty()) return false
        val spec = specs[focusedIndex]
        val current = values[spec.key].orEmpty()
        if (current.isEmpty()) {
            if (focusedIndex > 0) focusedIndex--
        } else {
            values[spec.key] = current.dropLast(1)
        }
        render()
        return true
    }

    override fun onEnter(): Boolean {
        if (!isShowing) return false
        if (focusedIndex < specs.lastIndex) {
            focusedIndex++
            render()
        } else if (canConfirm()) {
            confirm()
        }
        return true
    }

    override fun moveCursor(delta: Int): Boolean {
        if (!isShowing) return false
        val next = (focusedIndex + delta).coerceIn(0, specs.size - 1)
        if (next == focusedIndex) return false
        focusedIndex = next
        render()
        return true
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
}
