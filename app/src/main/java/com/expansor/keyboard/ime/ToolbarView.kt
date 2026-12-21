package com.expansor.keyboard.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.expansor.keyboard.ime.keyboard.KeyIcon
import com.expansor.keyboard.ime.keyboard.KeyIcons
import com.expansor.keyboard.ime.keyboard.KeyboardColors

/**
 * The five-icon toolbar above the keys, reproducing the reference keyboard:
 * commands, management app, settings, clipboard, voice — evenly spaced across the width.
 *
 * Every icon does something real. The voice button is only shown when the device actually has a
 * voice input method installed (otherwise it would be a decorative button, which this project
 * does not do).
 */
class ToolbarView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onCommands()
        fun onOpenApp()
        fun onSettings()
        fun onClipboard()
        fun onVoice()
    }

    var listener: Listener? = null

    private val commandsButton = ToolbarButton(context, KeyIcon.GRID, "commands")
    private val appButton = ToolbarButton(context, KeyIcon.APP, "app")
    private val settingsButton = ToolbarButton(context, KeyIcon.SETTINGS, "settings")
    private val clipboardButton = ToolbarButton(context, KeyIcon.CLIPBOARD, "clipboard")
    private val voiceButton = ToolbarButton(context, KeyIcon.MIC, "voice")

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val params = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        addView(commandsButton, LayoutParams(params))
        addView(appButton, LayoutParams(params))
        addView(settingsButton, LayoutParams(params))
        addView(clipboardButton, LayoutParams(params))
        addView(voiceButton, LayoutParams(params))

        commandsButton.setOnClickListener { listener?.onCommands() }
        appButton.setOnClickListener { listener?.onOpenApp() }
        settingsButton.setOnClickListener { listener?.onSettings() }
        clipboardButton.setOnClickListener { listener?.onClipboard() }
        voiceButton.setOnClickListener { listener?.onVoice() }
    }

    fun bind(colors: KeyboardColors, showVoice: Boolean, showClipboard: Boolean, showCommands: Boolean) {
        setBackgroundColor(colors.surface)
        val tint = colors.stripText
        for (button in listOf(commandsButton, appButton, settingsButton, clipboardButton, voiceButton)) {
            button.tint = tint
        }
        voiceButton.visibility = if (showVoice) VISIBLE else GONE
        clipboardButton.visibility = if (showClipboard) VISIBLE else GONE
        commandsButton.visibility = if (showCommands) VISIBLE else GONE
    }

    fun setVoiceVisible(visible: Boolean) {
        voiceButton.visibility = if (visible) VISIBLE else GONE
    }

    /** One evenly spaced icon button. */
    private class ToolbarButton(context: Context, icon: KeyIcon, role: String) : View(context) {

        private val keyIcon = icon
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bounds = android.graphics.RectF()

        var tint: Int = 0xFFC9C9D4.toInt()
            set(value) {
                field = value
                invalidate()
            }

        init {
            isClickable = true
            isFocusable = true
            contentDescription = when (role) {
                "commands" -> context.getString(com.expansor.keyboard.R.string.key_desc_commands)
                "app" -> context.getString(com.expansor.keyboard.R.string.key_desc_open_app)
                "settings" -> context.getString(com.expansor.keyboard.R.string.key_desc_settings)
                "clipboard" -> context.getString(com.expansor.keyboard.R.string.key_desc_clipboard)
                else -> context.getString(com.expansor.keyboard.R.string.key_desc_voice)
            }
        }

        fun setDescription(text: String) {
            contentDescription = text
        }

        override fun onDraw(canvas: Canvas) {
            // Reference icons are ~16 dp tall inside a 34 dp toolbar (measured: 31 px @ 2x).
            val size = minOf(width * 0.55f, height * 0.48f)
            bounds.set(
                (width - size) / 2,
                (height - size) / 2,
                (width + size) / 2,
                (height + size) / 2
            )
            KeyIcons.draw(canvas, keyIcon, bounds, if (isPressed) 0xFFFFFFFF.toInt() else tint, paint)
        }

        override fun setPressed(pressed: Boolean) {
            super.setPressed(pressed)
            invalidate()
        }
    }
}
