package com.expansor.keyboard.ime.panels

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.expansor.keyboard.R
import com.expansor.keyboard.core.clipboard.ClipItem
import com.expansor.keyboard.core.clipboard.ClipboardStore
import com.expansor.keyboard.core.model.Command
import com.expansor.keyboard.core.store.CommandRepository
import com.expansor.keyboard.core.text.TextSearch
import com.expansor.keyboard.ime.keyboard.KeyboardColors

/**
 * Shared skeleton for the simple list panels (commands, clipboard, tools): a header with a title,
 * an optional search field driven by the keyboard itself, and a scrollable body.
 *
 * The search field is a [TextView], not an `EditText`: a text field inside the IME window cannot
 * receive keystrokes, so panels that need typed text implement [PanelTextSink] and the IME routes
 * the keys here instead of to the target application.
 */
abstract class SimplePanelView(context: Context) : FrameLayout(context), KeyboardPanel {

    protected var onEvent: ((PanelEvent) -> Unit)? = null
    private var colorsProvider: () -> KeyboardColors = { KeyboardColors.dark(com.expansor.keyboard.core.model.AccentPalette.MINT) }

    protected val colors: KeyboardColors get() = colorsProvider()
    protected val density: Float get() = resources.displayMetrics.density

    protected val root: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }
    protected val searchField: TextView = TextView(context)
    protected val body: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(8))
    }
    private val scroll: ScrollView = ScrollView(context).apply {
        isFillViewport = true
        addView(body)
    }

    protected var query: String = ""

    init {
        addView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        root.addView(buildHeader(), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
        root.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun setEventHandler(handler: (PanelEvent) -> Unit) {
        onEvent = handler
    }

    fun setColorsProvider(provider: () -> KeyboardColors) {
        colorsProvider = provider
    }

    /** Builds the header row; subclasses add their title and buttons. */
    protected open fun buildHeader(): View {
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(4), 0)
        }
        val title = TextView(context).apply {
            text = headerTitle()
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        header.addView(title, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val close = TextView(context).apply {
            text = "✕"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            isClickable = true
            contentDescription = context.getString(R.string.panel_close)
            setOnClickListener { onEvent?.invoke(PanelEvent.ClosePanel) }
            setPadding(dp(12), 0, dp(12), 0)
        }
        header.addView(close, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        return header
    }

    protected abstract fun headerTitle(): String

    /** Rebuilds the body; called on open and whenever the query changes. */
    protected abstract fun rebuildBody()

    override val view: View get() = this

    /** Re-applies the palette without resetting what the user was doing (search, query). */
    fun refreshColors() {
        applyColors()
        rebuildBody()
    }

    override fun onOpen() {
        applyColors()
        rebuildBody()
    }

    override fun onClose() {
        query = ""
    }

    protected fun applyColors() {
        val c = colors
        root.setBackgroundColor(c.panelBackground)
        body.setBackgroundColor(c.panelBackground)
        for (i in 0 until root.childCount) {
            ((root.getChildAt(i) as? LinearLayout)?.getChildAt(0) as? TextView)?.setTextColor(c.panelText)
        }
    }

    // ------------------------------------------------------------------ helpers

    protected fun row(text: String, secondary: String? = null, bold: Boolean = false): LinearLayout {
        val c = colors
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isClickable = true
            isFocusable = true
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(c.keyBackground)
            }
        }
        val title = TextView(context).apply {
            this.text = text
            setTextColor(c.panelText)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        row.addView(title)
        if (!secondary.isNullOrBlank()) {
            val sub = TextView(context).apply {
                this.text = secondary
                setTextColor(c.panelSecondary)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12.5f)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            row.addView(sub)
        }
        val lp = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(6)
        row.layoutParams = lp
        return row
    }

    protected fun emptyMessage(message: String): TextView = TextView(context).apply {
        text = message
        setTextColor(colors.panelSecondary)
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(24), dp(16), dp(24))
    }

    protected fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    protected fun replaceBody(views: List<View>) {
        body.removeAllViews()
        for (v in views) body.addView(v)
        body.requestLayout()
    }
}

/** Commands the user can trigger straight from the keyboard. */
class CommandPanelView(
    context: Context,
    private val repository: CommandRepository,
    private val prefixProvider: () -> String
) : SimplePanelView(context), PanelTextSink {

    private var searchActive = false

    /** Shadows of the user's own texts: never shown over a password/e-mail/number field. */
    override val exposesUserData: Boolean get() = true

    override fun headerTitle(): String = context.getString(R.string.panel_commands_title)

    override fun buildHeader(): View {
        val header = super.buildHeader() as LinearLayout
        // Insert the search field before the close button.
        searchField.apply {
            setTextColor(colors.panelText)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            hint = context.getString(R.string.panel_commands_search)
            isClickable = true
            isFocusable = false
            setOnClickListener { activateSearch(true) }
        }
        val lp = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        header.addView(searchField, 1, lp)
        return header
    }

    private fun activateSearch(active: Boolean) {
        searchActive = active
        if (!active) {
            query = ""
            searchField.text = ""
            searchField.hint = context.getString(R.string.panel_commands_search)
        } else {
            searchField.text = ""
            searchField.hint = ""
        }
        rebuildBody()
    }

    override fun onOpen() {
        super.onOpen()
        activateSearch(false)
    }

    override fun rebuildBody() {
        val all = repository.commands.value
        val filtered = if (query.isBlank()) {
            all.sortedWith(
                compareByDescending<Command> { it.favorite }
                    .thenByDescending { it.enabled }
                    .thenBy { it.name.lowercase() }
            )
        } else {
            all.filter { TextSearch.matches(query, it.name, it.trigger, it.body) }
        }
        val views = ArrayList<View>(filtered.size + 2)
        if (filtered.isEmpty()) {
            views.add(emptyMessage(context.getString(R.string.panel_commands_empty)))
            val manage = TextView(context).apply {
                text = context.getString(R.string.panel_commands_manage)
                setTextColor(colors.accent)
                gravity = Gravity.CENTER
                isClickable = true
                setPadding(dp(12), dp(8), dp(12), dp(16))
                setOnClickListener { onEvent?.invoke(PanelEvent.OpenCommandManager) }
            }
            views.add(manage)
        }
        val prefix = prefixProvider()
        for (command in filtered.take(80)) {
            val preview = command.body.replace('\n', ' ').take(70)
            val rowView = row("$prefix${command.trigger}", "${command.displayName} · $preview", bold = command.favorite)
            rowView.isEnabled = command.enabled
            rowView.alpha = if (command.enabled) 1f else 0.45f
            rowView.setOnClickListener {
                if (command.enabled) onEvent?.invoke(PanelEvent.ExpandCommand(command))
            }
            views.add(rowView)
        }
        if (filtered.isNotEmpty()) {
            val manage = TextView(context).apply {
                text = context.getString(R.string.panel_commands_manage)
                setTextColor(colors.accent)
                gravity = Gravity.CENTER
                isClickable = true
                setPadding(dp(12), dp(10), dp(12), dp(16))
                setOnClickListener { onEvent?.invoke(PanelEvent.OpenCommandManager) }
            }
            views.add(manage)
        }
        replaceBody(views)
    }

    // ---- PanelTextSink: the keys belong to the search field while it is active ----

    override val acceptsText: Boolean get() = searchActive

    override fun beginInput(): Boolean {
        if (!searchActive) activateSearch(true)
        return true
    }

    override fun onText(text: String): Boolean {
        if (!searchActive || text.isEmpty()) return false
        query += text
        searchField.text = query
        rebuildBody()
        return true
    }

    override fun onBackspace(): Boolean {
        if (!searchActive) return false
        if (query.isEmpty()) {
            activateSearch(false)
            return true
        }
        query = query.dropLast(1)
        searchField.text = query
        rebuildBody()
        return true
    }

    override fun onEnter(): Boolean {
        if (!searchActive) return false
        activateSearch(false)
        return true
    }

    override fun moveCursor(delta: Int): Boolean = false
}

/** Recently copied texts, kept in memory for this keyboard session only. */
class ClipboardPanelView(
    context: Context,
    private val store: ClipboardStore
) : SimplePanelView(context) {

    override fun headerTitle(): String = context.getString(R.string.panel_clipboard_title)

    override fun buildHeader(): View {
        val header = super.buildHeader() as LinearLayout
        val clear = TextView(context).apply {
            text = context.getString(R.string.panel_clipboard_clear)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            isClickable = true
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener {
                store.clear()
                rebuildBody()
            }
        }
        header.addView(clear, 1, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        return header
    }

    override fun onOpen() {
        // Reading the clipboard is an explicit user action: it only happens when the panel opens.
        // Watching starts here, not when the keyboard appears (docs/PRIVACY.md).
        store.startWatching()
        super.onOpen()
    }

    override fun onClose() {
        store.stopWatching()
        super.onClose()
    }

    override fun rebuildBody() {
        val items = store.items.value
        if (items.isEmpty()) {
            replaceBody(listOf(emptyMessage(context.getString(R.string.panel_clipboard_empty))))
            return
        }
        val views = ArrayList<View>(items.size)
        for (item in items) {
            val preview = item.text.replace('\n', ' ').take(120)
            val rowView = row(preview, context.getString(R.string.panel_clipboard_paste))
            rowView.setOnClickListener { onEvent?.invoke(PanelEvent.InsertText(item.text)) }
            rowView.setOnLongClickListener {
                store.remove(ClipItem(item.text, item.timestamp))
                rebuildBody()
                true
            }
            views.add(rowView)
        }
        replaceBody(views)
    }
}

/** Tools sheet: shortcuts to the features that do not need their own key. */
class ToolsPanelView(
    context: Context,
    private val voiceAvailable: () -> Boolean
) : SimplePanelView(context) {

    private var onVoice: (() -> Unit)? = null

    fun setOnVoice(handler: () -> Unit) {
        onVoice = handler
    }

    override fun headerTitle(): String = context.getString(R.string.panel_tools_title)

    override fun rebuildBody() {
        val entries = mutableListOf<Pair<String, () -> Unit>>()
        entries += context.getString(R.string.panel_tools_commands) to { onEvent?.invoke(PanelEvent.OpenCommandManager) }
        entries += context.getString(R.string.panel_tools_clipboard) to { onEvent?.invoke(PanelEvent.OpenClipboardPanel) }
        entries += context.getString(R.string.panel_tools_emoji) to { onEvent?.invoke(PanelEvent.OpenEmojiPanel) }
        if (voiceAvailable()) {
            entries += context.getString(R.string.panel_tools_voice) to { onVoice?.invoke() ?: onEvent?.invoke(PanelEvent.ClosePanel) }
        }
        entries += context.getString(R.string.panel_tools_settings) to { onEvent?.invoke(PanelEvent.OpenSettings) }
        entries += context.getString(R.string.strip_blur) to { onEvent?.invoke(PanelEvent.HideKeyboard) }

        val views = entries.map { (label, action) ->
            row(label).apply { setOnClickListener { action() } }
        }
        replaceBody(views)
    }

    override fun onOpen() = super.onOpen()
}
