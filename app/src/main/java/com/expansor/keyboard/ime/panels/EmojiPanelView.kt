package com.expansor.keyboard.ime.panels

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.OverScroller
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import com.expansor.keyboard.R
import com.expansor.keyboard.core.emoji.EmojiCategory
import com.expansor.keyboard.core.emoji.EmojiLoadState
import com.expansor.keyboard.core.emoji.EmojiRepository
import com.expansor.keyboard.core.model.AccentPalette
import com.expansor.keyboard.core.text.TextSearch
import com.expansor.keyboard.ime.keyboard.KeyboardColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * The emoji panel: a search field, the category tabs and an emoji grid that lives inside the IME
 * window.
 *
 * The search field is a [TextView], never an `EditText`: a text field inside the IME window has
 * no input method of its own and would never receive a keystroke. The field is driven
 * exclusively through [PanelTextSink] — the IME keeps the keyboard visible and routes every key
 * here while [acceptsText] is true, so what the user types to filter emoji can never leak into
 * the target application.
 *
 * Layout, top to bottom: the search field (with the close action), the category tabs, and a
 * canvas-drawn grid of 8 columns. The grid draws only the visible rows — no child view per
 * emoji — so scrolling a thousand glyphs costs one `onDraw` of a dozen text runs.
 *
 * The catalogue itself lives in [EmojiRepository]: it parses `assets/emoji/emojis.json` once, off
 * the main thread, and the panel only observes [EmojiRepository.state].
 */
class EmojiPanelView(
    context: Context,
    private val repository: EmojiRepository,
    private val colorsProvider: () -> KeyboardColors = { KeyboardColors.dark(AccentPalette.MINT) }
) : LinearLayout(context), KeyboardPanel, PanelTextSink {

    private var onEvent: ((PanelEvent) -> Unit)? = null

    private val colors: KeyboardColors get() = colorsProvider()
    private val density: Float get() = resources.displayMetrics.density

    private val searchField = TextView(context)
    private val chipsScroll = HorizontalScrollView(context)
    private val chipsRow = LinearLayout(context)
    private val grid = EmojiGridView(context)

    /** Tabs as they currently exist: the "Recentes" tab is implicit and comes first. */
    private var tabs: List<EmojiCategory> = emptyList()

    /** 0 = "Recentes", 1..[tabs].size = `tabs[index - 1]`. */
    private var selectedTab: Int = RECENTS_TAB

    /** Until something is picked, the panel opens on Recents when it has history. */
    private var openOnRecentsPending = true

    /** True while the keyboard's keys belong to the search field (see [acceptsText]). */
    private var searchMode = false

    /** The filter typed so far. Survives Enter: the results stay on screen. */
    private var query = ""

    /** True when the grid must show [query]'s results instead of the selected tab. */
    private var showingResults = false

    /** Debounces the filter: the field shows every character at once, the grid follows. */
    private val searchTick = Runnable { applySearch() }

    /** Collects the load state; only alive while the panel is open. */
    private val panelScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateJob: Job? = null

    init {
        orientation = VERTICAL
        addView(buildHeader(), LayoutParams(LayoutParams.MATCH_PARENT, dp(HEADER_DP)))
        chipsScroll.isHorizontalScrollBarEnabled = false
        chipsScroll.addView(
            chipsRow,
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
        )
        addView(chipsScroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(CHIPS_DP)))
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    // ------------------------------------------------------------------ public API

    fun setOnEvent(handler: (PanelEvent) -> Unit) {
        onEvent = handler
    }

    override val view: View get() = this

    /** Re-reads the theme; call it when the palette changes while the panel is open. */
    fun refreshColors() {
        applyColors()
        rebuildChips()
        refreshSearchField()
        grid.invalidate()
    }

    // ------------------------------------------------------------------ lifecycle

    override fun onOpen() {
        searchMode = false
        removeCallbacks(searchTick)
        query = ""
        showingResults = false
        selectedTab = RECENTS_TAB
        openOnRecentsPending = true
        tabs = repository.categories()
        applyColors()
        rebuildChips()
        refreshSearchField()

        stateJob?.cancel()
        stateJob = panelScope.launch {
            repository.state.collect { onLoadState(it) }
        }
        // Idempotent and cheap: it starts the background parse the first time only.
        repository.preload()
        onLoadState(repository.state.value)
    }

    override fun onClose() {
        stateJob?.cancel()
        stateJob = null
        searchMode = false
        removeCallbacks(searchTick)
        query = ""
        showingResults = false
        grid.glyphs = emptyList()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stateJob?.cancel()
        stateJob = null
    }

    // ------------------------------------------------------------------ load state

    private fun onLoadState(state: EmojiLoadState) {
        tabs = if (state is EmojiLoadState.Ready) repository.categories() else emptyList()
        if (selectedTab != RECENTS_TAB && selectedTab > tabs.size) selectedTab = RECENTS_TAB
        if (openOnRecentsPending && state is EmojiLoadState.Ready) {
            openOnRecentsPending = false
            selectedTab = if (repository.recents().isEmpty() || tabs.isEmpty()) {
                if (tabs.isEmpty()) RECENTS_TAB else FIRST_CATEGORY_TAB
            } else {
                RECENTS_TAB
            }
        }
        rebuildChips()
        updateGrid()
    }

    // ------------------------------------------------------------------ header

    private fun buildHeader(): View {
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(2), dp(2), dp(2))
        }
        searchField.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            isSingleLine = true
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(8), 0)
            setOnClickListener { activateSearch() }
            // Never a focus target: this view exists only to *show* what the sink receives.
            isFocusable = false
            isFocusableInTouchMode = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        header.addView(searchField, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

        val close = TextView(context).apply {
            text = "✕"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            contentDescription = context.getString(R.string.panel_close)
            setOnClickListener { onEvent?.invoke(PanelEvent.ClosePanel) }
            isFocusable = false
            setPadding(dp(10), 0, dp(10), 0)
        }
        header.addView(close, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        return header
    }

    private fun rebuildChips() {
        chipsRow.removeAllViews()
        chipsRow.setPadding(dp(4), dp(2), dp(4), dp(2))
        addChip(
            context.getString(R.string.emoji_cat_recents),
            active = selectedTab == RECENTS_TAB
        ) { selectTab(RECENTS_TAB) }
        for ((index, category) in tabs.withIndex()) {
            addChip(labelOf(category), active = selectedTab == index + 1) {
                selectTab(index + 1)
            }
        }
    }

    /**
     * The tab label comes from our strings, not from the asset: the asset's `label` is a single
     * pt-BR string, while the panel has to follow the keyboard's UI language.
     */
    private fun labelOf(category: EmojiCategory): String {
        val id = TextSearch.normalize(category.id)
        val resId = when (id) {
            "carinhas", "faces", "smileys" -> R.string.emoji_cat_faces
            "pessoas", "people", "gestos", "hands" -> R.string.emoji_cat_people
            "animais", "animals", "natureza", "nature" -> R.string.emoji_cat_nature
            "comidas", "food", "bebidas" -> R.string.emoji_cat_food
            "atividades", "activity", "esportes" -> R.string.emoji_cat_activity
            "viagem", "travel", "lugares", "places" -> R.string.emoji_cat_travel
            "objetos", "objects" -> R.string.emoji_cat_objects
            "simbolos", "symbols" -> R.string.emoji_cat_symbols
            "bandeiras", "flags" -> R.string.emoji_cat_flags
            else -> 0
        }
        return if (resId != 0) context.getString(resId) else category.label.ifEmpty { category.id }
    }

    private fun addChip(label: String, active: Boolean, onClick: () -> Unit) {
        val c = colors
        val chip = TextView(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(if (active) c.accent else c.panelSecondary)
            typeface = Typeface.create(
                if (active) "sans-serif-medium" else "sans-serif",
                Typeface.NORMAL
            )
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = roundedBackground(
                fill = if (active) withAlpha(c.accent, 0.16f) else Color.TRANSPARENT,
                stroke = if (active) withAlpha(c.accent, 0.35f) else 0
            )
            setOnClickListener { onClick() }
            isClickable = true
        }
        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        lp.rightMargin = dp(4)
        lp.gravity = Gravity.CENTER_VERTICAL
        chipsRow.addView(chip, lp)
    }

    // ------------------------------------------------------------------ search field

    private fun activateSearch() {
        searchMode = true
        showingResults = query.isNotEmpty()
        refreshSearchField()
        if (showingResults) updateGrid()
    }

    /** Leaves the search; the grid falls back to the selected tab. */
    private fun leaveSearch(clearQuery: Boolean) {
        searchMode = false
        removeCallbacks(searchTick)
        if (clearQuery) query = ""
        showingResults = query.isNotEmpty()
        refreshSearchField()
        updateGrid()
    }

    /**
     * The field shows the query plus a caret while the keys belong to it. The caret is a plain
     * character on purpose: there is no editor here to place a real cursor.
     */
    private fun refreshSearchField() {
        val c = colors
        val hint = context.getString(R.string.emoji_search_hint)
        searchField.hint = if (searchMode) "" else hint
        searchField.text = when {
            searchMode -> visibleQuery() + CARET
            query.isNotEmpty() -> visibleQuery()
            else -> ""
        }
        searchField.setTextColor(if (searchMode) c.panelText else c.panelSecondary)
        searchField.setHintTextColor(c.panelSecondary)
        searchField.background = roundedBackground(
            fill = if (searchMode) withAlpha(c.accent, 0.10f) else 0,
            stroke = if (searchMode) c.accent else withAlpha(c.keyBorder, 0.75f),
            strokeWidthDp = if (searchMode) 1.4f else 1f
        )
        searchField.contentDescription = if (query.isEmpty()) hint else query
    }

    /**
     * The tail of the query, so the caret never scrolls out of the field: the field is a single
     * line and a long filter would otherwise hide the character the user just typed.
     */
    private fun visibleQuery(): String =
        if (query.length <= MAX_FIELD_CHARS) query else ELLIPSIS + query.takeLast(MAX_FIELD_CHARS)

    private fun scheduleSearch() {
        removeCallbacks(searchTick)
        postDelayed(searchTick, SEARCH_DEBOUNCE_MS)
    }

    private fun applySearch() {
        showingResults = query.isNotEmpty()
        updateGrid()
    }

    // ------------------------------------------------------------------ grid contents

    private fun selectTab(tab: Int) {
        // Tapping a tab hands the keys back to the application.
        selectedTab = tab
        openOnRecentsPending = false
        searchMode = false
        removeCallbacks(searchTick)
        query = ""
        showingResults = false
        rebuildChips()
        refreshSearchField()
        updateGrid()
        grid.scrollToTop()
    }

    private fun updateGrid() {
        val state = repository.state.value
        if (state !is EmojiLoadState.Ready) {
            grid.glyphs = emptyList()
            grid.emptyMessage = when (state) {
                is EmojiLoadState.Failed -> context.getString(R.string.emoji_empty_failed)
                else -> context.getString(R.string.emoji_empty_loading)
            }
            return
        }
        when {
            showingResults && query.isNotEmpty() -> {
                grid.glyphs = repository.search(query)
                grid.emptyMessage = context.getString(R.string.emoji_empty_search)
            }
            selectedTab == RECENTS_TAB -> {
                grid.glyphs = repository.recents()
                grid.emptyMessage = context.getString(R.string.emoji_empty_recents)
            }
            else -> {
                val category = tabs.getOrNull(selectedTab - FIRST_CATEGORY_TAB)
                grid.glyphs = category?.emojis?.map { it.emoji } ?: emptyList()
                grid.emptyMessage = ""
            }
        }
    }

    private fun pickEmoji(glyph: String) {
        // The emoji goes to the document; the panel stays open so a series needs one open.
        searchMode = false
        removeCallbacks(searchTick)
        refreshSearchField()
        repository.recordRecent(glyph)
        openOnRecentsPending = false
        if (!showingResults && selectedTab == RECENTS_TAB) updateGrid() // recents reorder live
        onEvent?.invoke(PanelEvent.InsertText(glyph, keepPanelOpen = true))
    }

    /** TalkBack reads the emoji's name from the catalogue instead of the bare glyph. */
    private fun describe(glyph: String): String {
        val name = repository.entryOf(glyph)?.name.orEmpty()
        return if (name.isEmpty()) glyph else context.getString(R.string.emoji_insert_desc, name)
    }

    private fun applyColors() {
        val c = colors
        setBackgroundColor(c.panelBackground)
        chipsScroll.setBackgroundColor(c.panelBackground)
        grid.invalidate()
    }

    // ------------------------------------------------------------------ PanelTextSink

    /** True only while the search field owns the keys: the IME asks this on every keystroke. */
    override val acceptsText: Boolean get() = searchMode

    /**
     * The first letter typed while the grid is showing is meant for the search field: the keys
     * are visible underneath this panel, so they must never fall through to the application.
     */
    override fun beginInput(): Boolean {
        if (searchMode) return true
        activateSearch()
        return true
    }

    override fun onText(text: String): Boolean {
        if (!searchMode || text.isEmpty()) return false
        query += text
        showingResults = true
        refreshSearchField()
        scheduleSearch()
        return true
    }

    override fun onBackspace(): Boolean {
        if (!searchMode) return false
        removeCallbacks(searchTick)
        if (query.isEmpty()) {
            // Nothing to erase: leave the search and give the grid back.
            leaveSearch(clearQuery = false)
            return true
        }
        query = query.dropLast(1)
        if (query.isEmpty()) {
            leaveSearch(clearQuery = false)
        } else {
            showingResults = true
            refreshSearchField()
            updateGrid()
        }
        return true
    }

    override fun onEnter(): Boolean {
        if (!searchMode) return false
        removeCallbacks(searchTick)
        searchMode = false
        showingResults = query.isNotEmpty()
        refreshSearchField()
        updateGrid() // the results stay on screen until a tab is picked
        return true
    }

    override fun moveCursor(delta: Int): Boolean = false

    // ------------------------------------------------------------------ helpers

    private fun roundedBackground(
        fill: Int,
        stroke: Int,
        strokeWidthDp: Float = 1f
    ): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(9).toFloat()
        setColor(fill)
        if (Color.alpha(stroke) != 0) setStroke(dp(strokeWidthDp).coerceAtLeast(1), stroke)
    }

    private fun withAlpha(color: Int, fraction: Float): Int = Color.argb(
        (255 * fraction).toInt().coerceIn(0, 255),
        Color.red(color),
        Color.green(color),
        Color.blue(color)
    )

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    private fun dp(value: Float): Int = (value * density + 0.5f).toInt()

    // ------------------------------------------------------------------ the grid

    /**
     * Canvas grid of emoji: 8 columns, square cells, internal scrolling with fling and a
     * long-press preview.
     *
     * It is a single [View] for the same reason [com.expansor.keyboard.ime.keyboard.KeyboardView]
     * is one: hundreds of child views would cost a layout pass and a draw node each, and the
     * grid has to stay responsive under a fast thumb.
     */
    private inner class EmojiGridView(context: Context) : View(context) {

        var glyphs: List<String> = emptyList()
            set(value) {
                field = value
                scroller.forceFinished(true)
                scrollTo(0, 0)
                pressedIndex = -1
                previewIndex = -1
                invalidateGrid()
            }

        var emptyMessage: String = ""
            set(value) {
                field = value
                invalidate()
            }

        private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        private val cellRect = RectF()
        private val paintRect = RectF()

        private val scroller = OverScroller(context)
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
        private val maxFlingVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity

        private var pressedIndex = -1
        private var previewIndex = -1
        private var downX = 0f
        private var downY = 0f
        private var lastY = 0f
        private var scrolling = false
        private var velocityTracker: VelocityTracker? = null

        private val longPressRunnable = Runnable { startPreview() }

        private val viewDensity: Float get() = resources.displayMetrics.density
        private val sidePad: Float get() = SIDE_PAD_DP * viewDensity

        private val touchHelper = object : ExploreByTouchHelper(this@EmojiGridView) {
            override fun getVirtualViewAt(x: Float, y: Float): Int {
                val index = indexAt(x, y)
                return if (index >= 0) index else HOST_ID
            }

            override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
                if (glyphs.isEmpty()) return
                val cell = cellSize()
                if (cell <= 0f) return
                val firstRow = max(0, (scrollY / cell).toInt())
                val lastRow = min(rowCount() - 1, ((scrollY + height) / cell).toInt())
                for (row in firstRow..lastRow) {
                    for (column in 0 until COLUMNS) {
                        val index = row * COLUMNS + column
                        if (index < glyphs.size) virtualViewIds.add(index)
                    }
                }
            }

            override fun onPopulateNodeForVirtualView(
                virtualViewId: Int,
                node: AccessibilityNodeInfoCompat
            ) {
                val glyph = glyphs.getOrNull(virtualViewId)
                if (glyph == null) {
                    node.contentDescription = ""
                    node.setBoundsInParent(Rect(0, 0, 1, 1))
                    return
                }
                node.contentDescription = describe(glyph)
                node.className = "android.widget.Button"
                node.isClickable = true
                node.isFocusable = true
                node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
                cellBounds(virtualViewId, cellRect)
                val bounds = Rect()
                cellRect.round(bounds)
                bounds.offset(0, -scrollY)
                node.setBoundsInParent(bounds)
            }

            override fun onPerformActionForVirtualView(
                virtualViewId: Int,
                action: Int,
                arguments: Bundle?
            ): Boolean {
                if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
                pickAt(virtualViewId)
                sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_CLICKED)
                return true
            }
        }

        override fun onFocusChanged(
            gainFocus: Boolean,
            direction: Int,
            previouslyFocusedRect: Rect?
        ) {
            super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
            touchHelper.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        }

        override fun dispatchHoverEvent(event: MotionEvent): Boolean =
            touchHelper.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        init {
            isClickable = true
            isFocusable = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            ViewCompat.setAccessibilityDelegate(this, touchHelper)
        }

        // ---------------------------------------------------------- geometry

        private fun cellSize(): Float {
            val available = width - 2 * sidePad
            return if (available <= 0f) 0f else available / COLUMNS
        }

        private fun rowCount(): Int {
            if (glyphs.isEmpty()) return 0
            return ceil(glyphs.size / COLUMNS.toFloat()).toInt()
        }

        private fun contentHeight(): Int = (rowCount() * cellSize()).toInt()

        private fun cellBounds(index: Int, out: RectF) {
            val cell = cellSize()
            val row = index / COLUMNS
            val column = index % COLUMNS
            val left = sidePad + column * cell
            val top = row * cell
            out.set(left, top, left + cell, top + cell)
        }

        /** Index of the cell under the touch, taking the scroll offset into account. */
        private fun indexAt(x: Float, y: Float): Int {
            val cell = cellSize()
            if (cell <= 0f) return -1
            val contentY = y + scrollY
            if (contentY < 0f) return -1
            val column = ((x - sidePad) / cell).toInt()
            if (column < 0 || column >= COLUMNS) return -1
            val row = (contentY / cell).toInt()
            val index = row * COLUMNS + column
            return if (index in glyphs.indices) index else -1
        }

        override fun computeVerticalScrollRange(): Int = contentHeight()

        override fun computeVerticalScrollExtent(): Int = height

        override fun computeVerticalScrollOffset(): Int = scrollY

        fun scrollToTop() {
            scroller.forceFinished(true)
            scrollTo(0, 0)
            invalidate()
        }

        private fun maxScroll(): Int = max(0, contentHeight() - height)

        private fun clampScroll() {
            val limit = maxScroll()
            if (scrollY > limit) scrollTo(0, limit)
            if (scrollY < 0) scrollTo(0, 0)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            clampScroll()
        }

        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
            super.onScrollChanged(l, t, oldl, oldt)
            touchHelper.invalidateRoot()
        }

        // ---------------------------------------------------------- drawing

        override fun onDraw(canvas: Canvas) {
            val c = colors
            val cell = cellSize()
            if (cell <= 0f) return
            if (glyphs.isEmpty()) {
                drawEmpty(canvas, c)
                return
            }
            val firstRow = max(0, (scrollY / cell).toInt())
            val lastRow = min(rowCount() - 1, ((scrollY + height) / cell).toInt())
            glyphPaint.textSize = cell * GLYPH_RATIO
            val baseline = -(glyphPaint.ascent() + glyphPaint.descent()) / 2f
            for (row in firstRow..lastRow) {
                for (column in 0 until COLUMNS) {
                    val index = row * COLUMNS + column
                    if (index >= glyphs.size) break
                    cellBounds(index, cellRect)
                    if (index == pressedIndex) {
                        cellPaint.reset()
                        cellPaint.isAntiAlias = true
                        cellPaint.color = c.keyPressed
                        val inset = 2f * viewDensity
                        paintRect.set(
                            cellRect.left + inset,
                            cellRect.top + inset,
                            cellRect.right - inset,
                            cellRect.bottom - inset
                        )
                        canvas.drawRoundRect(paintRect, cell * 0.18f, cell * 0.18f, cellPaint)
                    }
                    glyphPaint.color = c.panelText
                    canvas.drawText(
                        glyphs[index],
                        cellRect.centerX(),
                        cellRect.centerY() + baseline,
                        glyphPaint
                    )
                }
            }
            drawPreview(canvas, c, cell)
        }

        private fun drawEmpty(canvas: Canvas, c: KeyboardColors) {
            if (emptyMessage.isEmpty()) return
            emptyPaint.color = c.panelSecondary
            emptyPaint.textSize = 13.5f * viewDensity
            canvas.drawText(
                emptyMessage,
                width / 2f,
                height / 2f - (emptyPaint.ascent() + emptyPaint.descent()) / 2f,
                emptyPaint
            )
        }

        private fun drawPreview(canvas: Canvas, c: KeyboardColors, cell: Float) {
            if (previewIndex < 0) return
            val glyph = glyphs.getOrNull(previewIndex) ?: return
            val size = cell * PREVIEW_RATIO
            cellBounds(previewIndex, cellRect)
            var left = cellRect.centerX() - size / 2f
            left = left.coerceIn(sidePad, (width - sidePad - size).coerceAtLeast(sidePad))
            // Prefer above the finger, but never outside the visible strip.
            var top = cellRect.top - size - 3f * viewDensity
            if (top < scrollY) top = cellRect.top
            val maxTop = scrollY + height - size
            if (maxTop > scrollY && top > maxTop) top = maxTop
            paintRect.set(left, top, left + size, top + size)

            cellPaint.reset()
            cellPaint.isAntiAlias = true
            cellPaint.style = Paint.Style.FILL
            cellPaint.color = c.popupBackground
            canvas.drawRoundRect(paintRect, cell * 0.22f, cell * 0.22f, cellPaint)
            cellPaint.style = Paint.Style.STROKE
            cellPaint.strokeWidth = 1f * viewDensity
            cellPaint.color = c.keyBorder
            canvas.drawRoundRect(paintRect, cell * 0.22f, cell * 0.22f, cellPaint)

            glyphPaint.textSize = size * GLYPH_RATIO
            val baseline = -(glyphPaint.ascent() + glyphPaint.descent()) / 2f
            canvas.drawText(glyph, paintRect.centerX(), paintRect.centerY() + baseline, glyphPaint)
        }

        override fun computeScroll() {
            if (scroller.computeScrollOffset()) {
                scrollTo(0, scroller.currY)
                postInvalidateOnAnimation()
            }
        }

        private fun invalidateGrid() {
            invalidate()
            if (isAttachedToWindow) touchHelper.invalidateRoot()
        }

        // ---------------------------------------------------------- touch

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    scroller.forceFinished(true)
                    velocityTracker?.recycle()
                    velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                    downX = event.x
                    downY = event.y
                    lastY = event.y
                    scrolling = false
                    previewIndex = -1
                    pressedIndex = indexAt(event.x, event.y)
                    if (pressedIndex >= 0) postDelayed(longPressRunnable, LONG_PRESS_DELAY_MS)
                    invalidate()
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    velocityTracker?.addMovement(event)
                    val dy = event.y - downY
                    if (!scrolling && abs(dy) > touchSlop && abs(dy) > abs(event.x - downX)) {
                        scrolling = true
                        cancelPress()
                    }
                    if (scrolling) {
                        scrollTo(0, (scrollY + (lastY - event.y)).toInt())
                        clampScroll()
                        lastY = event.y
                        invalidate()
                    }
                    return true
                }

                MotionEvent.ACTION_POINTER_UP -> {
                    return true
                }

                MotionEvent.ACTION_UP -> {
                    removeCallbacks(longPressRunnable)
                    velocityTracker?.let { tracker ->
                        tracker.addMovement(event)
                        tracker.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
                        val vy = tracker.yVelocity
                        if (scrolling && abs(vy) > minFlingVelocity) fling(vy)
                    }
                    velocityTracker?.recycle()
                    velocityTracker = null
                    val previewed = previewIndex
                    val tapped = if (scrolling) -1 else pressedIndex
                    pressedIndex = -1
                    previewIndex = -1
                    if (previewed >= 0) pickAt(previewed) else if (tapped >= 0) pickAt(tapped)
                    invalidate()
                    return true
                }

                MotionEvent.ACTION_CANCEL -> {
                    cancelPress()
                    velocityTracker?.recycle()
                    velocityTracker = null
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        private fun cancelPress() {
            removeCallbacks(longPressRunnable)
            if (pressedIndex >= 0) pressedIndex = -1
            if (previewIndex >= 0) previewIndex = -1
            invalidate()
        }

        private fun startPreview() {
            if (scrolling || pressedIndex < 0) return
            previewIndex = pressedIndex
            pressedIndex = -1
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            invalidate()
        }

        private fun fling(velocityY: Float) {
            val limit = maxScroll()
            if (limit <= 0) return
            scroller.fling(0, scrollY, 0, velocityY.toInt(), 0, 0, 0, limit)
            postInvalidateOnAnimation()
        }

        private fun pickAt(index: Int) {
            val glyph = glyphs.getOrNull(index) ?: return
            pickEmoji(glyph)
        }
    }

    private companion object {
        const val COLUMNS = 8
        const val SIDE_PAD_DP = 4f
        const val GLYPH_RATIO = 0.62f
        const val PREVIEW_RATIO = 2.2f
        const val HEADER_DP = 38
        const val CHIPS_DP = 34
        const val RECENTS_TAB = 0
        const val FIRST_CATEGORY_TAB = 1
        const val LONG_PRESS_DELAY_MS = 380L
        const val SEARCH_DEBOUNCE_MS = 120L
        const val CARET = "|"
        const val ELLIPSIS = "…"
        const val MAX_FIELD_CHARS = 32
    }
}
