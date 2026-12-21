package com.expansor.keyboard.core.clipboard

import android.content.ClipboardManager
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One clipboard entry kept in memory while the keyboard is on screen. */
data class ClipItem(
    val text: String,
    val timestamp: Long
)

/**
 * Clipboard history for the keyboard's clipboard panel.
 *
 * Privacy policy (deliberate, documented in PRIVACY.md):
 *  * the clipboard is read **only while the keyboard is visible** and only when the user asks
 *    for the panel — never in the background, never on a timer;
 *  * entries live **in memory only** and disappear when the keyboard process dies;
 *  * the newest entry is never duplicated, and the list is capped at [MAX_ITEMS];
 *  * nothing is written to disk, logged or sent anywhere.
 */
class ClipboardStore(private val context: Context) {

    private val _items = MutableStateFlow<List<ClipItem>>(emptyList())
    val items: StateFlow<List<ClipItem>> = _items.asStateFlow()

    private var watcher: ClipboardManager.OnPrimaryClipChangedListener? = null
    private val clipboard: ClipboardManager? =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    /** Starts listening for copies made while the keyboard is visible. */
    fun startWatching() {
        val cm = clipboard ?: return
        if (watcher != null) return
        val listener = ClipboardManager.OnPrimaryClipChangedListener { captureCurrent() }
        watcher = listener
        runCatching { cm.addPrimaryClipChangedListener(listener) }
        captureCurrent()
    }

    fun stopWatching() {
        val listener = watcher ?: return
        watcher = null
        runCatching { clipboard?.removePrimaryClipChangedListener(listener) }
    }

    /** Reads the current primary clip, if the platform lets us. */
    fun captureCurrent() {
        val cm = clipboard ?: return
        val clip = runCatching { cm.primaryClip }.getOrNull() ?: return
        if (clip.itemCount == 0) return
        val text = runCatching { clip.getItemAt(0)?.coerceToText(context)?.toString() }.getOrNull()
        if (text.isNullOrBlank()) return
        if (text.length > MAX_TEXT_LENGTH) return
        add(text)
    }

    private fun add(text: String) {
        val current = _items.value
        if (current.firstOrNull()?.text == text) return
        val next = buildList {
            add(ClipItem(text, System.currentTimeMillis()))
            current.filterNot { it.text == text }.take(MAX_ITEMS - 1).forEach { add(it) }
        }
        _items.value = next
    }

    /** Manual entry: lets the user pin something they copied before opening the keyboard. */
    fun addManual(text: String) {
        if (text.isBlank()) return
        add(text)
    }

    fun clear() {
        _items.value = emptyList()
    }

    fun remove(item: ClipItem) {
        _items.value = _items.value.filterNot { it.timestamp == item.timestamp && it.text == item.text }
    }

    companion object {
        const val MAX_ITEMS = 20
        private const val MAX_TEXT_LENGTH = 4000
    }
}
