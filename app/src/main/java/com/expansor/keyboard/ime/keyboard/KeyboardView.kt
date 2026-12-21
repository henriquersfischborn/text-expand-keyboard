package com.expansor.keyboard.ime.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.util.SparseArray
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import com.expansor.keyboard.R
import kotlin.math.abs

/**
 * The keyboard surface: one custom [View] that draws the whole key grid and owns every touch.
 *
 * Why a single view instead of one View per key: a keystroke must cost nothing but a redraw of
 * cheap shapes. No view hierarchy means no layout pass, no allocation per key and no
 * per-child touch dispatch — which is what keeps a fast typist from ever losing characters.
 *
 * Accessibility is *not* lost in the process: [ExploreByTouchHelper] publishes one virtual node
 * per key, so TalkBack can focus, read and activate every key, and UiAutomator can find keys by
 * their content description.
 */
class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    interface Listener {
        /** A character (or short text) was typed. */
        fun onText(text: String)

        /** A function key was pressed. */
        fun onSpecial(code: SpecialKey)

        /** The space bar was dragged; move the caret by [delta] characters. */
        fun onCursorMove(delta: Int)

        /** A key was pressed (press feedback is decided by the IME settings). */
        fun onPressFeedback(isFunctionKey: Boolean, isRepeat: Boolean)
    }

    // ------------------------------------------------------------------ configuration

    var listener: Listener? = null

    var colors: KeyboardColors = KeyboardColors.light(com.expansor.keyboard.core.model.AccentPalette.MINT)
        set(value) {
            field = value
            invalidate()
        }

    var mode: KeyboardMode = KeyboardMode.ALPHA
        private set

    var shifted: Boolean = false
        private set

    var capsLock: Boolean = false
        private set

    var numberRow: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            rebuild()
        }
    var emailField: Boolean = false
    var uriField: Boolean = false

    /** Settings → "Emojis": false removes the emoji key from the bottom row. */
    var emojiKeyEnabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            rebuild()
        }
    var enterKey: KeyDef = KeyboardLayouts.enterKey(null)
        set(value) {
            field = value
            if (mode == KeyboardMode.ALPHA || mode == KeyboardMode.SYMBOLS_1 ||
                mode == KeyboardMode.SYMBOLS_2 || mode == KeyboardMode.NUMERIC
            ) {
                rebuild()
            }
        }

    var showKeyPreview: Boolean = true
    var showKeyBorders: Boolean = true

    /** Dim the keyboard when a panel is open (the keys stay visible but not touchable). */
    var interactive: Boolean = true
        set(value) {
            field = value
            if (!value) clearPresses()
            invalidate()
        }

    // ------------------------------------------------------------------ geometry

    private var metrics: KeyboardMetrics = KeyboardMetrics.compute(1, 1, 4, resources.displayMetrics.density)
    private var rowKeys: List<List<KeyDef>> = emptyList()
    private val placed = ArrayList<PlacedKey>(64)

    private class PlacedKey(
        val rect: RectF,
        val key: KeyDef,
        val row: Int,
        val index: Int
    )

    private val density: Float get() = resources.displayMetrics.density

    // Paints reused across frames (no allocation in onDraw).
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val popupPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tmpRect = RectF()

    // ------------------------------------------------------------------ press state

    private class PointerState(
        val id: Int,
        val keyIndex: Int,
        val downX: Float,
        val downY: Float
    ) {
        var cancelled = false
        var longPressFired = false
        var repeatStarted = false
        var cursorMode = false
        var cursorAccum = 0f
        var lastCursorX = 0f
    }

    private val pointers = SparseArray<PointerState>()

    /** The pointer currently driving the popup (long-press accents), or -1. */
    private var popupPointerId = -1

    /** True when the popup was opened by a screen reader instead of a finger. */
    private var popupOpenedForA11y = false
    private var popupItems: List<String> = emptyList()
    private var popupSelected = -1
    private val popupRect = RectF()
    private val popupKeyRect = RectF()

    /** Simple key preview (magnified label above the pressed key). */
    private var previewKeyIndex = -1
    private val previewRect = RectF()

    private val longPressRunnables = SparseArray<Runnable>()
    private val repeatRunnables = SparseArray<Runnable>()

    init {
        isClickable = true
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        rebuild()
    }

    // ------------------------------------------------------------------ public API

    /** Sets the layout mode; keeps shift state consistent with the mode. */
    fun setMode(newMode: KeyboardMode) {
        if (mode == newMode) return
        mode = newMode
        if (newMode != KeyboardMode.ALPHA) {
            shifted = false
            capsLock = false
        }
        rebuild()
    }

    fun setShift(shiftedNow: Boolean, capsNow: Boolean) {
        if (shifted == shiftedNow && capsLock == capsNow) return
        val labelsWereShifted = shifted || capsLock
        shifted = shiftedNow
        capsLock = capsNow
        val labelsAreShifted = shifted || capsLock
        // The labels themselves come from the layout (`KeyboardLayouts.alpha(shifted = …)`), so a
        // case change has to regenerate the grid. Invalidate alone left every key lowercase while
        // shift was on — and the next letter came out uppercase, silently.
        if (labelsWereShifted != labelsAreShifted) rebuild() else invalidate()
        keyTouchHelper.invalidateRoot()
    }

    fun requestLayoutRebuild() = rebuild()

    /** Returns the current keys as (index, description) — used by tests and diagnostics. */
    fun keyDescriptions(): List<String> = placed.map { describeKey(it.key) }

    // ------------------------------------------------------------------ layout

    private fun rebuild() {
        rowKeys = KeyboardLayouts.layout(
            mode = mode,
            shifted = shifted,
            numberRow = numberRow && mode == KeyboardMode.ALPHA,
            emailField = emailField,
            uriField = uriField,
            enterKey = enterKey,
            emojiKey = emojiKeyEnabled
        )
        computeGeometry()
        invalidate()
        if (ViewCompat.isAttachedToWindow(this)) keyTouchHelper.invalidateRoot()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeGeometry()
    }

    private fun computeGeometry() {
        val w = width
        val h = height
        if (w <= 0 || h <= 0 || rowKeys.isEmpty()) return
        metrics = KeyboardMetrics.compute(w, h, rowKeys.size, density)
        placed.clear()
        val rowCount = rowKeys.size
        for (rowIndex in 0 until rowCount) {
            val row = rowKeys[rowIndex]
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(0.0001f)
            val available = w - 2 * metrics.sidePad - metrics.gap * (row.size - 1)
            if (available <= 0f) continue
            val unit = available / totalWeight
            var x = metrics.sidePad
            val top = metrics.topPad + rowIndex * (metrics.rowHeight + metrics.rowGap)
            for ((col, key) in row.withIndex()) {
                val keyWidth = unit * key.weight
                val rect = RectF(x, top, x + keyWidth, top + metrics.rowHeight)
                placed.add(PlacedKey(rect, key, rowIndex, col))
                x += keyWidth + metrics.gap
            }
        }
    }

    // ------------------------------------------------------------------ drawing

    override fun onDraw(canvas: Canvas) {
        // Background
        canvas.drawColor(colors.surface)
        for (i in placed.indices) {
            drawKey(canvas, placed[i], i)
        }
        drawPreview(canvas)
        drawPopup(canvas)
    }

    private fun drawKey(canvas: Canvas, pk: PlacedKey, index: Int) {
        val key = pk.key
        if (key.style == KeyStyle.SPACER) return
        val pressed = isPressed(index)
        val bg = when (key.style) {
            KeyStyle.CHARACTER, KeyStyle.SPACE -> if (pressed) colors.keyPressed else colors.keyBackground
            KeyStyle.ACTION -> if (pressed) colors.actionKeyPressed else colors.actionKeyBackground
            KeyStyle.FUNCTION -> if (pressed) colors.functionKeyPressed else colors.functionKeyBackground
            KeyStyle.SPACER -> colors.surface
        }
        keyPaint.style = Paint.Style.FILL
        keyPaint.color = bg
        canvas.drawRoundRect(pk.rect, metrics.cornerRadius, metrics.cornerRadius, keyPaint)

        if (showKeyBorders && !colors.isDark && key.style != KeyStyle.ACTION) {
            keyPaint.style = Paint.Style.STROKE
            keyPaint.strokeWidth = 1f * density
            keyPaint.color = colors.keyBorder
            tmpRect.set(pk.rect)
            tmpRect.inset(0.5f * density, 0.5f * density)
            canvas.drawRoundRect(tmpRect, metrics.cornerRadius, metrics.cornerRadius, keyPaint)
        }

        val labelColor = when (key.style) {
            KeyStyle.ACTION -> colors.actionKeyLabel
            KeyStyle.FUNCTION -> colors.functionLabel
            else -> colors.label
        }

        if (key.icon != null && key.label.isEmpty()) {
            val icon = key.icon
            val size = minOf(pk.rect.width(), pk.rect.height()) * 0.44f
            tmpRect.set(
                pk.rect.centerX() - size / 2,
                pk.rect.centerY() - size / 2,
                pk.rect.centerX() + size / 2,
                pk.rect.centerY() + size / 2
            )
            KeyIcons.draw(canvas, iconFor(icon), tmpRect, labelColor, iconPaint)
            return
        }

        if (key.icon != null && key.label.isNotEmpty()) {
            val icon = key.icon
            // Icon + short label (enter key with an action).
            val iconSize = pk.rect.height() * 0.38f
            tmpRect.set(
                pk.rect.centerX() - iconSize / 2,
                pk.rect.centerY() - iconSize * 0.95f,
                pk.rect.centerX() + iconSize / 2,
                pk.rect.centerY() + iconSize * 0.05f
            )
            KeyIcons.draw(canvas, iconFor(icon), tmpRect, labelColor, iconPaint)
            textPaint.color = labelColor
            textPaint.textSize = metrics.hintTextSize
            textPaint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            canvas.drawText(
                key.label,
                pk.rect.centerX(),
                pk.rect.centerY() + iconSize * 0.05f + metrics.hintTextSize,
                textPaint
            )
            return
        }

        if (key.style == KeyStyle.SPACE) {
            // The space bar carries the language hint instead of a useless "espaço" label.
            textPaint.color = colors.hintLabel
            textPaint.textSize = metrics.hintTextSize
            textPaint.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            val textY = pk.rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2
            canvas.drawText(spaceLabel, pk.rect.centerX(), textY, textPaint)
            return
        }

        textPaint.color = labelColor
        textPaint.textSize = when (key.style) {
            KeyStyle.CHARACTER -> metrics.labelTextSize
            else -> metrics.functionLabelTextSize
        }
        textPaint.typeface = if (key.style == KeyStyle.CHARACTER) {
            android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        } else {
            android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        }
        val textY = pk.rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2
        canvas.drawText(key.label, pk.rect.centerX(), textY, textPaint)
    }

    /** Shift key shows the filled icon when caps lock is engaged. */
    private fun iconFor(icon: KeyIcon): KeyIcon = if (icon == KeyIcon.SHIFT && capsLock) KeyIcon.SHIFT_FILLED else icon

    private fun drawPreview(canvas: Canvas) {
        if (!showKeyPreview || previewKeyIndex < 0) return
        val pk = placed.getOrNull(previewKeyIndex) ?: return
        if (pk.key.style != KeyStyle.CHARACTER) return
        keyPaint.style = Paint.Style.FILL
        keyPaint.color = colors.popupBackground
        canvas.drawRoundRect(previewRect, metrics.cornerRadius * 1.2f, metrics.cornerRadius * 1.2f, keyPaint)
        textPaint.color = colors.popupLabel
        textPaint.textSize = metrics.labelTextSize * 1.45f
        textPaint.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        val y = previewRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2
        canvas.drawText(pk.key.label, previewRect.centerX(), y, textPaint)
    }

    private fun drawPopup(canvas: Canvas) {
        if (popupItems.isEmpty()) return
        // A popup opened through accessibility has no pointer of its own.
        if (popupPointerId < 0 && !popupOpenedForA11y) return
        keyPaint.style = Paint.Style.FILL
        keyPaint.color = colors.popupBackground
        canvas.drawRoundRect(popupRect, metrics.cornerRadius, metrics.cornerRadius, keyPaint)
        keyPaint.style = Paint.Style.STROKE
        keyPaint.strokeWidth = 1f * density
        keyPaint.color = colors.keyBorder
        canvas.drawRoundRect(popupRect, metrics.cornerRadius, metrics.cornerRadius, keyPaint)

        val itemWidth = popupRect.width() / popupItems.size.coerceAtLeast(1)
        for (i in popupItems.indices) {
            val left = popupRect.left + i * itemWidth
            if (i == popupSelected) {
                keyPaint.style = Paint.Style.FILL
                keyPaint.color = colors.popupSelected
                tmpRect.set(
                    left + 1.5f * density,
                    popupRect.top + 1.5f * density,
                    left + itemWidth - 1.5f * density,
                    popupRect.bottom - 1.5f * density
                )
                canvas.drawRoundRect(tmpRect, metrics.cornerRadius * 0.8f, metrics.cornerRadius * 0.8f, keyPaint)
            }
            textPaint.color = if (i == popupSelected) colors.onAccent else colors.popupLabel
            textPaint.textSize = metrics.labelTextSize * 1.05f
            textPaint.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            val y = popupRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2
            canvas.drawText(popupItems[i], left + itemWidth / 2, y, textPaint)
        }
    }

    private fun isPressed(index: Int): Boolean {
        for (i in 0 until pointers.size()) {
            val p = pointers.valueAt(i)
            if (p.keyIndex == index && !p.cancelled) return true
        }
        return false
    }

    // ------------------------------------------------------------------ touch

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                handlePointerDown(event, 0)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                handlePointerDown(event, event.actionIndex)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                handleMove(event)
                return true
            }
            MotionEvent.ACTION_UP -> {
                resolvePointerUp(event.getPointerId(0))
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                resolvePointerUp(event.getPointerId(event.actionIndex))
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                clearPresses()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handlePointerDown(event: MotionEvent, index: Int) {
        val x = event.getX(index)
        val y = event.getY(index)
        // The accent popup is drawn over the top row: a touch that lands on it (a second finger)
        // must never type the key hidden underneath.
        if (popupItems.isNotEmpty() && popupRect.contains(x, y)) return
        // A touch anywhere else dismisses a popup a screen reader opened.
        if (popupOpenedForA11y) closePopup()
        val id = event.getPointerId(index)
        val keyIndex = keyIndexAt(x, y)
        if (keyIndex < 0) return
        val state = PointerState(id, keyIndex, x, y)
        pointers.put(id, state)
        val key = placed[keyIndex].key
        if (key.style == KeyStyle.CHARACTER || key.style == KeyStyle.SPACE) {
            previewKeyIndex = keyIndex
            computePreviewRect(keyIndex)
        }
        listener?.onPressFeedback(key.style != KeyStyle.CHARACTER, false)

        if (key.alternates.isNotEmpty()) {
            val runnable = Runnable { fireLongPress(id) }
            longPressRunnables.put(id, runnable)
            postDelayed(runnable, LONG_PRESS_DELAY_MS)
        } else if (key.action == KeyAction.Special(SpecialKey.BACKSPACE)) {
            val runnable = object : Runnable {
                private var repeats = 0
                override fun run() {
                    val st = pointers.get(id) ?: return
                    if (st.cancelled) return
                    val k = placed.getOrNull(st.keyIndex)?.key ?: return
                    if (k.action != KeyAction.Special(SpecialKey.BACKSPACE)) return
                    // Bounded on purpose: a lost UP/CANCEL can never turn into an endless delete.
                    if (++repeats > MAX_REPEATS) return
                    st.repeatStarted = true
                    listener?.onSpecial(SpecialKey.BACKSPACE)
                    listener?.onPressFeedback(true, true)
                    postDelayed(this, REPEAT_INTERVAL_MS)
                }
            }
            repeatRunnables.put(id, runnable)
            postDelayed(runnable, REPEAT_START_DELAY_MS)
        } else if (key.action == KeyAction.Special(SpecialKey.SPACE)) {
            // Long-press on the space bar switches the language (standard Android gesture).
            val runnable = Runnable { fireLongPress(id) }
            longPressRunnables.put(id, runnable)
            postDelayed(runnable, LONG_PRESS_DELAY_MS)
        }
        invalidate()
    }

    private fun handleMove(event: MotionEvent) {
        if (pointers.size() == 0) return
        for (i in 0 until event.pointerCount) {
            val id = event.getPointerId(i)
            val state = pointers.get(id) ?: continue
            if (state.cancelled) continue
            val x = event.getX(i)
            val y = event.getY(i)
            val pk = placed.getOrNull(state.keyIndex) ?: continue

            if (popupPointerId == id && popupItems.isNotEmpty()) {
                // Drag inside the accent popup to pick a character. A tiny tremor of the finger
                // must not change the selection, or releasing without moving picked a vowel
                // variant instead of the letter itself.
                if (abs(x - state.downX) > POPUP_DRIFT_DP * density) {
                    val itemWidth = popupRect.width() / popupItems.size.coerceAtLeast(1)
                    val idx = ((x - popupRect.left) / itemWidth).toInt()
                    popupSelected = idx.coerceIn(0, popupItems.size - 1)
                    invalidate()
                }
                continue
            }

            if (pk.key.action == KeyAction.Special(SpecialKey.SPACE) && spaceCursorEnabled) {
                if (!state.cursorMode) {
                    if (abs(x - state.downX) > CURSOR_TRIGGER_DP * density) {
                        state.cursorMode = true
                        state.lastCursorX = x
                        // Leaving the key cancels the space; only caret movement happens now.
                        previewKeyIndex = -1
                    }
                } else {
                    val dx = x - state.lastCursorX
                    val step = CURSOR_STEP_DP * density
                    if (abs(dx) >= step) {
                        val moves = (dx / step).toInt()
                        state.lastCursorX += moves * step
                        listener?.onCursorMove(moves)
                    }
                }
                invalidate()
                continue
            }

            if (state.longPressFired) continue
            // Slide off the key: cancel the press (Gboard behaviour).
            if (!pk.rect.contains(x, y)) {
                val slack = 0.55f * pk.rect.height()
                val outside = RectF(pk.rect)
                outside.inset(-slack, -slack)
                if (!outside.contains(x, y)) {
                    state.cancelled = true
                    if (previewKeyIndex == state.keyIndex) previewKeyIndex = -1
                    cancelRepeatFor(state.id)
                    invalidate()
                }
            }
        }
    }

    private fun resolvePointerUp(id: Int) {
        val state = pointers.get(id) ?: return
        pointers.remove(id)
        cancelRepeatFor(id)
        val longPress = longPressRunnables.get(id)
        if (longPress != null) {
            removeCallbacks(longPress)
            longPressRunnables.remove(id)
        }
        previewKeyIndex = -1

        val pk = placed.getOrNull(state.keyIndex)
        if (pk == null || state.cancelled) {
            clearPopupIfNeeded(id)
            invalidate()
            return
        }

        if (popupPointerId == id && popupItems.isNotEmpty()) {
            val selected = popupSelected
            val text = if (selected in popupItems.indices) popupItems[selected] else null
            clearPopupIfNeeded(id)
            if (text != null && text != pk.key.label) {
                listener?.onText(text)
            } else {
                // Released without picking an accent: behave like a normal tap of the base key.
                commitKey(pk.key)
            }
            invalidate()
            return
        }

        if (state.cursorMode) {
            // The gesture was a caret move; the space itself is not inserted.
            invalidate()
            return
        }
        // The auto-repeat already deleted the characters: committing the key again on release
        // deleted one more than the user asked for.
        if (state.repeatStarted && pk.key.action == KeyAction.Special(SpecialKey.BACKSPACE)) {
            invalidate()
            return
        }
        commitKey(pk.key)
        invalidate()
    }

    private fun cancelRepeatFor(id: Int) {
        val runnable = repeatRunnables.get(id) ?: return
        removeCallbacks(runnable)
        repeatRunnables.remove(id)
    }

    private fun clearPopupIfNeeded(id: Int) {
        if (popupPointerId == id) {
            closePopup()
        }
    }

    private fun closePopup() {
        popupPointerId = -1
        popupOpenedForA11y = false
        popupItems = emptyList()
        popupSelected = -1
        keyTouchHelper.invalidateRoot()
    }

    /** Index of the accent-popup item under (x, y), or -1 when the point is outside the popup. */
    private fun popupItemIndexAt(x: Float, y: Float): Int {
        if (popupItems.isEmpty()) return -1
        if (!popupRect.contains(x, y)) return -1
        val itemWidth = popupRect.width() / popupItems.size.coerceAtLeast(1)
        return ((x - popupRect.left) / itemWidth).toInt().coerceIn(0, popupItems.lastIndex)
    }

    /** Bounds of the accent-popup item [index], in this view's coordinates. */
    private fun popupItemRect(index: Int, out: RectF) {
        val count = popupItems.size.coerceAtLeast(1)
        val itemWidth = popupRect.width() / count
        out.set(
            popupRect.left + index * itemWidth,
            popupRect.top,
            popupRect.left + (index + 1) * itemWidth,
            popupRect.bottom
        )
    }

    private fun commitKey(key: KeyDef) {
        when (val action = key.action) {
            is KeyAction.Text -> listener?.onText(action.value)
            is KeyAction.Special -> listener?.onSpecial(action.code)
        }
    }

    private fun fireLongPress(id: Int) {
        val state = pointers.get(id) ?: return
        val pk = placed.getOrNull(state.keyIndex) ?: return
        val action = pk.key.action
        if (pk.key.alternates.isEmpty()) {
            if (action == KeyAction.Special(SpecialKey.SPACE)) {
                state.longPressFired = true
                // A long press on the space bar must not also insert a space.
                state.cancelled = true
                previewKeyIndex = -1
                listener?.onSpecial(SpecialKey.LANGUAGE)
                invalidate()
            }
            return
        }
        state.longPressFired = true
        popupPointerId = id
        popupItems = pk.key.alternates
        popupSelected = -1
        popupKeyRect.set(pk.rect)
        computePopupRect()
        previewKeyIndex = -1
        invalidate()
        keyTouchHelper.invalidateRoot()
    }

    private fun computePreviewRect(keyIndex: Int) {
        val pk = placed.getOrNull(keyIndex) ?: return
        val w = (pk.rect.width() * 1.08f).coerceAtMost(metrics.width * 0.22f)
        val h = (pk.rect.height() * 1.45f).coerceAtMost(metrics.rowHeight * 1.5f)
        val cx = pk.rect.centerX()
        val bottom = pk.rect.top - 4f * density
        var top = bottom - h
        if (top < 0f) top = pk.rect.top
        previewRect.set(
            (cx - w / 2).coerceIn(0f, metrics.width - w),
            top,
            (cx - w / 2).coerceIn(0f, metrics.width - w) + w,
            top + h
        )
    }

    private fun computePopupRect() {
        val itemWidth = popupKeyRect.width()
        val totalWidth = (itemWidth * popupItems.size).coerceAtMost(metrics.width - 2 * metrics.sidePad)
        val w = totalWidth
        var left = popupKeyRect.centerX() - w / 2
        left = left.coerceIn(metrics.sidePad, metrics.width - metrics.sidePad - w)
        val h = popupKeyRect.height() * 1.2f
        var top = popupKeyRect.top - h - 3f * density
        if (top < 0f) top = popupKeyRect.top
        popupRect.set(left, top, left + w, top + h)
    }

    private fun clearPresses() {
        pointers.clear()
        for (i in 0 until longPressRunnables.size()) removeCallbacks(longPressRunnables.valueAt(i))
        for (i in 0 until repeatRunnables.size()) removeCallbacks(repeatRunnables.valueAt(i))
        longPressRunnables.clear()
        repeatRunnables.clear()
        previewKeyIndex = -1
        popupPointerId = -1
        popupOpenedForA11y = false
        popupItems = emptyList()
        popupSelected = -1
        invalidate()
    }

    // ------------------------------------------------------------------ hit testing

    /**
     * Index of the key under (x, y), or -1. Linear over ~45 keys: nanoseconds.
     *
     * The drawn rect is what the eye sees; the *touch* rect is that rect grown by half a gap on
     * every side, so a tap that lands on the seam between two keys still resolves to one of them
     * (there is no dead pixel between keys, like on the reference keyboard). Spacers — the
     * invisible insets of the ASDFGHJKL row — stay untouchable.
     */
    private fun keyIndexAt(x: Float, y: Float): Int {
        val halfGap = metrics.gap / 2f
        val halfRowGap = metrics.rowGap / 2f
        for (i in placed.indices) {
            val rect = placed[i].rect
            if (x >= rect.left - halfGap && x <= rect.right + halfGap &&
                y >= rect.top - halfRowGap && y <= rect.bottom + halfRowGap
            ) {
                if (placed[i].key.style == KeyStyle.SPACER) return -1
                return i
            }
        }
        return -1
    }

    // ------------------------------------------------------------------ configuration hooks

    /** Language is shown on the space bar; the IME sets it. */
    var spaceLabel: String = "português"
        set(value) {
            field = value
            invalidate()
        }

    var spaceCursorEnabled: Boolean = true

    // ------------------------------------------------------------------ accessibility

    private val keyTouchHelper = object : ExploreByTouchHelper(this) {
        override fun getVirtualViewAt(x: Float, y: Float): Int {
            // The accent popup sits on top of the keys, so it is hit-tested first.
            val popupIndex = popupItemIndexAt(x, y)
            if (popupIndex >= 0) return POPUP_ID_BASE + popupIndex
            val idx = keyIndexAt(x, y)
            return if (idx >= 0) idx else HOST_ID
        }

        override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
            // While the accent popup is open it is the only thing worth reaching with a screen
            // reader: the keys underneath are covered by it.
            if (popupItems.isNotEmpty()) {
                for (i in popupItems.indices) virtualViewIds.add(POPUP_ID_BASE + i)
                return
            }
            for (i in placed.indices) {
                if (placed[i].key.style != KeyStyle.SPACER) virtualViewIds.add(i)
            }
        }

        override fun onPopulateNodeForVirtualView(virtualViewId: Int, node: AccessibilityNodeInfoCompat) {
            if (virtualViewId >= POPUP_ID_BASE) {
                populatePopupNode(virtualViewId - POPUP_ID_BASE, node)
                return
            }
            val pk = placed.getOrNull(virtualViewId)
            if (pk == null) {
                node.contentDescription = ""
                node.setBoundsInParent(Rect(0, 0, 1, 1))
                return
            }
            node.contentDescription = describeKey(pk.key)
            node.className = "android.widget.Button"
            node.isClickable = true
            node.isFocusable = true
            node.isEnabled = interactive
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            // Long click opens the accent choices (and the language switch on the space bar):
            // both were reachable only by a physical gesture before.
            if (pk.key.alternates.isNotEmpty() || isLanguageKey(pk.key)) {
                node.addAction(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK)
            }
            if (pk.key.action == KeyAction.Special(SpecialKey.SHIFT)) {
                node.isCheckable = true
                node.isChecked = capsLock
                node.isSelected = shifted || capsLock
            }
            val r = Rect()
            pk.rect.round(r)
            node.setBoundsInParent(r)
        }

        private fun isLanguageKey(key: KeyDef): Boolean =
            key.action == KeyAction.Special(SpecialKey.SPACE)

        private fun populatePopupNode(index: Int, node: AccessibilityNodeInfoCompat) {
            val item = popupItems.getOrNull(index)
            if (item == null) {
                node.contentDescription = ""
                node.setBoundsInParent(Rect(0, 0, 1, 1))
                return
            }
            val r = RectF()
            popupItemRect(index, r)
            val bounds = Rect()
            r.round(bounds)
            node.contentDescription = item
            node.className = "android.widget.Button"
            node.isClickable = true
            node.isFocusable = true
            node.isEnabled = interactive
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            node.setBoundsInParent(bounds)
        }

        override fun onPerformActionForVirtualView(virtualViewId: Int, action: Int, arguments: android.os.Bundle?): Boolean {
            if (virtualViewId >= POPUP_ID_BASE) {
                if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
                val item = popupItems.getOrNull(virtualViewId - POPUP_ID_BASE) ?: return false
                closePopup()
                listener?.onText(item)
                sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_CLICKED)
                invalidate()
                invalidateRoot()
                return true
            }
            val pk = placed.getOrNull(virtualViewId) ?: return false
            return when (action) {
                AccessibilityNodeInfoCompat.ACTION_CLICK -> {
                    commitKey(pk.key)
                    sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_CLICKED)
                    true
                }
                AccessibilityNodeInfoCompat.ACTION_LONG_CLICK -> {
                    when {
                        pk.key.alternates.isNotEmpty() -> {
                            // Same popup a finger gets: every alternate is reachable, not just
                            // the first one.
                            openPopupForAccessibility(pk)
                            sendEventForVirtualView(
                                virtualViewId,
                                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
                            )
                            true
                        }
                        isLanguageKey(pk.key) -> {
                            listener?.onSpecial(SpecialKey.LANGUAGE)
                            true
                        }
                        else -> false
                    }
                }
                else -> false
            }
        }

        private fun openPopupForAccessibility(pk: PlacedKey) {
            popupPointerId = -1
            popupOpenedForA11y = true
            popupItems = pk.key.alternates
            popupSelected = -1
            popupKeyRect.set(pk.rect)
            computePopupRect()
            previewKeyIndex = -1
            invalidate()
            invalidateRoot()
        }
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        keyTouchHelper.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    /** Runs after [keyTouchHelper] is initialised (initialisers run in declaration order). */
    init {
        ViewCompat.setAccessibilityDelegate(this, keyTouchHelper)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        keyTouchHelper.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    /** Human-readable description used by TalkBack and by the UI tests. */
    private fun describeKey(key: KeyDef): String = when (val action = key.action) {
        is KeyAction.Text -> context.getString(R.string.key_desc_char, key.label)
        is KeyAction.Special -> when (action.code) {
            SpecialKey.SHIFT -> if (capsLock) context.getString(R.string.key_desc_caps)
            else context.getString(R.string.key_desc_shift)
            SpecialKey.BACKSPACE -> context.getString(R.string.key_desc_backspace)
            SpecialKey.ENTER -> context.getString(R.string.key_desc_enter)
            SpecialKey.SPACE -> context.getString(R.string.key_desc_space)
            SpecialKey.ALPHA -> context.getString(R.string.key_desc_letters)
            SpecialKey.SYMBOLS_PAGE_1 -> context.getString(R.string.key_desc_symbols)
            SpecialKey.SYMBOLS_PAGE_2 -> context.getString(R.string.key_desc_more_symbols)
            SpecialKey.NUMERIC_PAD -> context.getString(R.string.key_desc_numbers)
            SpecialKey.CURSOR_LEFT -> context.getString(R.string.key_desc_cursor_left)
            SpecialKey.CURSOR_RIGHT -> context.getString(R.string.key_desc_cursor_right)
            SpecialKey.EMOJI -> context.getString(R.string.key_desc_emoji)
            SpecialKey.LANGUAGE -> context.getString(R.string.key_desc_language)
            SpecialKey.COMMANDS -> context.getString(R.string.key_desc_commands)
            SpecialKey.CLIPBOARD -> context.getString(R.string.key_desc_clipboard)
            SpecialKey.TOOLS -> context.getString(R.string.key_desc_tools)
            SpecialKey.VOICE -> context.getString(R.string.key_desc_voice)
            SpecialKey.UNDO_CORRECTION -> context.getString(R.string.key_desc_undo)
            SpecialKey.NONE -> ""
        }
    }

    /** Exposed for UiAutomator: the pixel rect of the key whose description contains [needle]. */
    fun findKeyBounds(needle: String): Rect? {
        val origin = locationOnScreen()
        for (i in placed.indices) {
            if (describeKey(placed[i].key).contains(needle, ignoreCase = true)) {
                val r = Rect()
                placed[i].rect.round(r)
                r.offset(origin.first, origin.second)
                return r
            }
        }
        return null
    }

    private fun locationOnScreen(): Pair<Int, Int> {
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        return loc[0] to loc[1]
    }

    companion object {
        private const val LONG_PRESS_DELAY_MS = 380L
        private const val REPEAT_START_DELAY_MS = 420L
        private const val REPEAT_INTERVAL_MS = 55L
        private const val CURSOR_TRIGGER_DP = 14f
        private const val CURSOR_STEP_DP = 9f

        /** How far a finger must travel before the accent popup selection follows it. */
        private const val POPUP_DRIFT_DP = 6f

        /** Upper bound on backspace auto-repeat (55 ms each ≈ 11 s of holding). */
        private const val MAX_REPEATS = 200

        /** Virtual-view ids at or above this belong to the accent popup, not to a key. */
        private const val POPUP_ID_BASE = 100_000
    }
}
