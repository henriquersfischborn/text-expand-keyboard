package com.expansor.keyboard.e2e

import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.expansor.keyboard.ExpansorApp
import com.expansor.keyboard.R
import com.expansor.keyboard.core.model.Command
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.debug.TypeTestActivity
import com.expansor.keyboard.ime.ExpansorIme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end tests against the real IME on a device/emulator.
 *
 * They drive the keyboard the way a person does (tapping keys through the accessibility nodes our
 * `ExploreByTouchHelper` publishes) and then read the real `EditText` contents through the debug
 * harness activity, so nothing is mocked: what is asserted is what a user would get.
 *
 * Every description comes from the app's own string resources (`key_desc_*`), never from a
 * hardcoded label: the keyboard speaks the device's language, so the tests must too.
 *
 * Run with:
 *   `adb shell am instrument -w -e class com.expansor.keyboard.e2e.ImeEndToEndTest \
 *      com.expansor.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner`
 * (or `./gradlew connectedDebugAndroidTest`, which reinstalls the app and may drop the IME
 * selection — that is a system behaviour, not a bug; see docs/TEST_REPORT.md).
 */
@RunWith(AndroidJUnit4::class)
class ImeEndToEndTest {

    private lateinit var device: UiDevice
    private val context: Context = ApplicationProvider.getApplicationContext()

    private val imeComponent = "com.expansor.keyboard.debug/com.expansor.keyboard.ime.ExpansorIme"

    @Before
    fun setUp() {
        device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.wakeUp()
        shell("input keyevent 82")
        shell("ime enable $imeComponent")
        shell("ime set $imeComponent")
        awaitImeSelected()
        // Never let a previous run (or a manual session) decide the result: the tests start from
        // the shipped defaults and from an empty command list.
        val container = (context as ExpansorApp).container
        runBlocking { container.settings.write(Settings()) }
        container.commands.commands.value.toList().forEach { container.commands.delete(it.id) }
        launchHarness()
    }

    @After
    fun tearDown() {
        shell("ime set com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME")
    }

    // ------------------------------------------------------------------ typing

    @Test
    fun typesLettersIntoTargetApp() {
        focusField(TypeTestActivity.R_ID_PLAIN)
        typeText("bom")
        // Auto-capitalisation is on by default, so the first letter of the field is upper case.
        assertEquals("Bom", fieldText(TypeTestActivity.R_ID_PLAIN))
    }

    @Test
    fun backspaceDeletesOneCharacter() {
        focusField(TypeTestActivity.R_ID_PLAIN)
        typeText("casa")
        tap(s(R.string.key_desc_backspace))
        val text = fieldText(TypeTestActivity.R_ID_PLAIN)
        assertTrue("expected 'Cas', got '$text'", text.equals("Cas", ignoreCase = true))
    }

    @Test
    fun spaceCommitsWordAndAddsSpace() {
        focusField(TypeTestActivity.R_ID_PLAIN)
        typeText("oi")
        tap(s(R.string.key_desc_space))
        val text = fieldText(TypeTestActivity.R_ID_PLAIN)
        assertTrue("expected the word and a space, got '$text'", text.equals("Oi ", ignoreCase = true))
    }

    @Test
    fun shiftProducesUppercase() {
        focusField(TypeTestActivity.R_ID_PLAIN)
        tap(s(R.string.key_desc_shift))
        tapKey('b')
        val text = fieldText(TypeTestActivity.R_ID_PLAIN)
        assertTrue("expected an uppercase B, got '$text'", text.startsWith("B"))
    }

    @Test
    fun symbolsPageTypesAtSign() {
        focusField(TypeTestActivity.R_ID_PLAIN)
        tap(s(R.string.key_desc_symbols))
        tapKey('@')
        assertEquals("@", fieldText(TypeTestActivity.R_ID_PLAIN))
    }

    @Test
    fun longPressExposesTheAccentChoices() {
        focusField(TypeTestActivity.R_ID_PLAIN)
        val key = findLetterKey('a')
        assertNotNull("the 'a' key was not found", key)
        val bounds = key!!.visibleBounds
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        // Injected pointer events (not a shell command): the accessibility connection stays free
        // while the finger is "down", which is what lets the popup be read mid-gesture.
        val downTime = android.os.SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(
            downTime, downTime, MotionEvent.ACTION_DOWN,
            bounds.centerX().toFloat(), bounds.centerY().toFloat(), 0
        )
        instrumentation.sendPointerSync(down)
        Thread.sleep(700) // longer than the keyboard's long-press delay
        // Read through the accessibility service itself (UiAutomation), not through UiAutomator's
        // filtered view: this is exactly the tree a screen reader gets while the popup is open.
        val accented = awaitAccentNodeFromA11yService('a')
        val upTime = android.os.SystemClock.uptimeMillis()
        val up = MotionEvent.obtain(
            downTime, upTime, MotionEvent.ACTION_UP,
            bounds.centerX().toFloat(), bounds.centerY().toFloat(), 0
        )
        instrumentation.sendPointerSync(up)
        assertNotNull(
            "the accent popup was not published to accessibility services: a screen reader " +
                "could not reach the variants beyond the default",
            accented
        )
        device.waitForIdle()
    }

    /** Looks for one accent variant of [letter] in the accessibility tree of every window. */
    private fun awaitAccentNodeFromA11yService(letter: Char): String? {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < deadline) {
            for (window in automation.windows) {
                val root = try {
                    window.root
                } catch (_: Throwable) {
                    null
                } ?: continue
                findAccentIn(root, letter)?.let { return it }
            }
            Thread.sleep(100)
        }
        return null
    }

    private fun findAccentIn(node: AccessibilityNodeInfo, letter: Char): String? {
        val label = node.contentDescription?.toString() ?: node.text?.toString()
        if (label != null && label.length == 1 && baseLetterOf(label[0]) == letter) return label
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findAccentIn(child, letter)?.let { return it }
        }
        return null
    }

    /** `a` for `ã`, `á`, `À`…: the letter without its diacritics, or null for a plain letter. */
    private fun baseLetterOf(c: Char): Char? {
        if (c in 'a'..'z' || c in 'A'..'Z') return null
        val base = java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD)
            .firstOrNull() ?: return null
        return base.lowercaseChar().takeIf { it in 'a'..'z' }
    }

    // ------------------------------------------------------------------ panels

    @Test
    fun emojiPanelInsertsAnEmoji() {
        focusField(TypeTestActivity.R_ID_PLAIN)
        assertTrue("the emoji key was not found", tap(s(R.string.key_desc_emoji)))
        // The panel sits above the keys, which stay on screen so its search can be typed: the
        // emoji cells are the buttons described as "Inserir …", never the letter keys.
        val emoji = awaitEmojiCell()
        assertNotNull("the emoji grid published no accessible cells", emoji)
        emoji!!.click()
        device.waitForIdle()
        val text = fieldText(TypeTestActivity.R_ID_PLAIN)
        assertTrue("an emoji should have been inserted, got '$text'", text.isNotEmpty())
        // An emoji is a single code point outside the BMP: two UTF-16 units.
        assertTrue(
            "expected a surrogate pair in '$text'",
            text.codePointCount(0, text.length) < text.length
        )
    }

    /**
     * The defect the accessibility review called a blocker: the emoji panel's search field is fed
     * by the keyboard itself (`PanelTextSink`), so the keys must stay usable while the panel is
     * open — and what is typed into the search must never reach the application.
     */
    @Test
    fun emojiSearchIsTypableAndNeverLeaksIntoTheApp() {
        focusField(TypeTestActivity.R_ID_PLAIN)
        assertTrue("the emoji key was not found", tap(s(R.string.key_desc_emoji)))
        assertTrue("the search field was not found", tap(s(R.string.emoji_search_hint)))
        device.waitForIdle()
        assertEquals("opening the search must not type into the app", "", fieldText(TypeTestActivity.R_ID_PLAIN))

        // Letters go to the panel's filter, not to the document.
        tap(s(R.string.key_desc_char, "a"))
        tap(s(R.string.key_desc_char, "m"))
        tap(s(R.string.key_desc_char, "o"))
        device.waitForIdle()
        assertEquals(
            "typing in the emoji search leaked into the application",
            "",
            fieldText(TypeTestActivity.R_ID_PLAIN)
        )

        val emoji = awaitEmojiCell()
        assertNotNull("the search returned no emoji", emoji)
        emoji!!.click()
        device.waitForIdle()
        val text = fieldText(TypeTestActivity.R_ID_PLAIN)
        assertTrue(
            "picking from the search results must insert exactly the emoji, got '$text'",
            text.codePointCount(0, text.length) < text.length && text.trim().length <= 4
        )
    }

    private fun awaitEmojiCell(): UiObject2? {
        // "Inserir %1$s" without an argument leaves just the verb: keys are described as
        // "Tecla …", so this cannot match one of them.
        val marker = s(R.string.emoji_insert_desc, "").trim()
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            val cell = device.findObjects(By.clazz("android.widget.Button"))
                .firstOrNull { it.contentDescription?.contains(marker) == true }
            if (cell != null) return cell
            Thread.sleep(150)
        }
        return null
    }

    // ------------------------------------------------------------------ autocorrect

    @Test
    fun autocorrectRestoresAccents() {
        focusField(TypeTestActivity.R_ID_PLAIN)
        awaitLexiconReady()
        typeText("nao")
        // The word is committed by the space key, which is where autocorrection happens.
        tap(s(R.string.key_desc_space))
        val text = fieldText(TypeTestActivity.R_ID_PLAIN).trim()
        // Auto-capitalisation makes the first letter upper case; the accent is what matters.
        assertTrue("expected 'não', got '$text'", text.equals("não", ignoreCase = true))
    }

    @Test
    fun secureFieldDoesNotSuggestOrCorrect() {
        focusField(TypeTestActivity.R_ID_PASSWORD)
        awaitLexiconReady()
        typeText("nao", TypeTestActivity.R_ID_PASSWORD)
        tap(s(R.string.key_desc_space))
        // Nothing is corrected and nothing is capitalised in a password field.
        assertEquals("nao ", fieldText(TypeTestActivity.R_ID_PASSWORD))
    }

    @Test
    fun numericFieldStartsInNumericLayout() {
        focusField(TypeTestActivity.R_ID_NUMBER)
        val key = device.wait(Until.findObject(By.desc(s(R.string.key_desc_char, "7"))), 3_000)
        assertNotNull("numeric layout not shown", key)
    }

    // ------------------------------------------------------------------ commands

    @Test
    fun typedCommandExpandsAfterConfirmation() {
        val container = (context as ExpansorApp).container
        container.commands.add(
            Command(
                id = "e2e-bomdia",
                trigger = "bomdia",
                name = "Bom dia",
                body = "Bom dia! Tudo bem?",
                confirmBeforeExpand = true
            )
        )
        focusField(TypeTestActivity.R_ID_PLAIN)
        typeCommand("bomdia")
        assertEquals("/bomdia", fieldText(TypeTestActivity.R_ID_PLAIN))
        tapCommandChip()
        device.waitForIdle()
        assertEquals("Bom dia! Tudo bem?", fieldText(TypeTestActivity.R_ID_PLAIN))
    }

    @Test
    fun cancellingACommandKeepsTheTypedText() {
        val container = (context as ExpansorApp).container
        container.commands.add(
            Command(
                id = "e2e-cancel",
                trigger = "cancelar",
                name = "Cancelar",
                body = "texto que não deve aparecer",
                confirmBeforeExpand = true
            )
        )
        focusField(TypeTestActivity.R_ID_PLAIN)
        typeCommand("cancelar")
        tap(s(R.string.key_desc_backspace))
        device.waitForIdle()
        val text = fieldText(TypeTestActivity.R_ID_PLAIN)
        assertTrue("text should be preserved, got '$text'", text.contains("cancelar") || text.contains("cancel"))
    }

    @Test
    fun commandWithVariablesAsksForThemBeforeInserting() {
        val container = (context as ExpansorApp).container
        container.commands.add(
            Command(
                id = "e2e-var",
                trigger = "ola",
                name = "Olá",
                body = "Olá, {{nome}}!",
                confirmBeforeExpand = true
            )
        )
        focusField(TypeTestActivity.R_ID_PLAIN)
        typeCommand("ola")
        tapCommandChip()
        device.waitForIdle()
        // The variable form is shown; the token must NOT have been replaced yet.
        assertEquals("/ola", fieldText(TypeTestActivity.R_ID_PLAIN))
        // These keys go to the form, not to the field, so their effect cannot be verified here.
        // The keys are addressed by the letter they show, so the value is typed in lower case.
        typeText("ana", verify = false)
        tap(s(R.string.variables_confirm))
        device.waitForIdle()
        assertEquals("Olá, ana!", fieldText(TypeTestActivity.R_ID_PLAIN))
    }

    // ------------------------------------------------------------------ helpers

    /** A string from the keyboard's own resources, so the tests follow the device language. */
    private fun s(id: Int, vararg args: Any): String =
        if (args.isEmpty()) context.getString(id) else context.getString(id, *args)

    private fun expandChip(trigger: String): String =
        s(R.string.strip_expand_command) + " " + (context as ExpansorApp).container.settings.current.commandPrefix + trigger

    /** Screen bounds of our own IME window. */
    private fun imeWindowBounds(): android.graphics.Rect {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        for (window in automation.windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue
            val root = runCatching { window.root }.getOrNull() ?: continue
            if (root.packageName?.toString() != context.packageName) continue
            val rect = android.graphics.Rect()
            root.getBoundsInScreen(rect)
            return rect
        }
        throw AssertionError("the Expansor keyboard window was not found")
    }

    /**
     * Taps the pending-command chip.
     *
     * The chip is the only visible chip while a command is waiting (suggestions are suppressed
     * during command typing), it takes the whole width of the strip, and the strip is the first
     * band of the IME window — so its centre is stable geometry, which is more reliable here than
     * hunting for the node in a strip that is re-rendered on every keystroke.
     */
    private fun tapCommandChip() {
        val window = imeWindowBounds()
        val stripHeightPx = (30 * context.resources.displayMetrics.density).toInt()
        device.click(window.centerX(), window.top + stripHeightPx / 2)
        device.waitForIdle()
    }

    private fun launchHarness() {
        val intent = Intent(context, TypeTestActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        context.startActivity(intent)
        device.wait(Until.hasObject(By.pkg(context.packageName).depth(0)), 5_000)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    /** Waits until the system really has Expansor as the current IME. */
    private fun awaitImeSelected() {
        val deadline = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < deadline) {
            val current = AndroidSettings.Secure.getString(
                context.contentResolver,
                AndroidSettings.Secure.DEFAULT_INPUT_METHOD
            )
            if (current == imeComponent) return
            Thread.sleep(100)
        }
        throw AssertionError("the system did not switch to $imeComponent in time")
    }

    /** Waits until our own IME window is on screen *and* it has an editor bound. */
    private fun awaitImeWindow(timeoutMs: Long = 8_000) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val showing = try {
                automation.windows.any { window ->
                    window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                        runCatching { window.root?.packageName?.toString() }.getOrNull() == context.packageName
                }
            } catch (_: Throwable) {
                false
            }
            // Keys pressed before the service has an InputConnection are dropped by design, so
            // "the keyboard is on screen" is not enough: wait for the editor to be bound too.
            val bound = ExpansorIme.instanceForTests?.hasLiveEditorForTests() == true
            if (showing && bound) {
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                return
            }
            Thread.sleep(50)
        }
        throw AssertionError("the Expansor keyboard never became ready")
    }

    private fun focusField(id: Int) {
        val index = when (id) {
            TypeTestActivity.R_ID_MULTILINE -> 1
            TypeTestActivity.R_ID_PASSWORD -> 2
            TypeTestActivity.R_ID_NUMBER -> 3
            TypeTestActivity.R_ID_EMAIL -> 4
            else -> 0
        }
        val activity = TypeTestActivity.instance ?: run {
            launchHarness()
            TypeTestActivity.instance
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val field = when (id) {
                TypeTestActivity.R_ID_PASSWORD -> activity?.passwordField
                TypeTestActivity.R_ID_NUMBER -> activity?.numberField
                TypeTestActivity.R_ID_EMAIL -> activity?.emailField
                TypeTestActivity.R_ID_MULTILINE -> activity?.multilineField
                else -> activity?.plainField
            }
            field?.text?.clear()
        }
        // The harness lists one EditText per field, in this order: plain, multiline,
        // password, number, e-mail. Tapping it is what brings the keyboard up.
        val fields = device.findObjects(By.clazz("android.widget.EditText"))
        assertTrue("expected at least ${index + 1} text fields, found ${fields.size}", fields.size > index)
        fields[index].click()
        awaitImeWindow()
    }

    private fun fieldText(id: Int): String {
        var text = ""
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val activity = TypeTestActivity.instance ?: return@runOnMainSync
            text = when (id) {
                TypeTestActivity.R_ID_PASSWORD -> activity.passwordField.text.toString()
                TypeTestActivity.R_ID_NUMBER -> activity.numberField.text.toString()
                TypeTestActivity.R_ID_EMAIL -> activity.emailField.text.toString()
                TypeTestActivity.R_ID_MULTILINE -> activity.multilineField.text.toString()
                else -> activity.plainField.text.toString()
            }
        }
        return text
    }

    /**
     * Types [text] one key at a time, checking that each key really landed. A synthetic tap can
     * be swallowed while the IME window is re-laying out; a user's tap cannot, so the test
     * retries instead of asserting on a lost injection.
     */
    private fun typeText(text: String, fieldId: Int = TypeTestActivity.R_ID_PLAIN, verify: Boolean = true) {
        for (c in text) {
            val before = if (verify) fieldText(fieldId).length else 0
            tapKey(c)
            if (verify && fieldText(fieldId).length == before) {
                Thread.sleep(150)
                tapKey(c)
            }
        }
        device.waitForIdle()
    }

    /** Types `/command`: switches to the symbols page for the slash, then back to letters. */
    private fun typeCommand(trigger: String) {
        tap(s(R.string.key_desc_symbols))
        tapKey('/')
        tap(s(R.string.key_desc_letters))
        typeText(trigger)
        device.waitForIdle()
    }

    private fun tapKey(c: Char) {
        // The keys carry the casing the layout is drawn with: with auto-capitalisation or shift
        // on, the key for 'b' is described as "Tecla B". Both spellings are tried.
        val variants = listOf(c.toString(), c.lowercaseChar().toString(), c.uppercaseChar().toString())
            .distinct()
            .map { s(R.string.key_desc_char, it) }
        for (description in variants) {
            if (tap(description)) return
        }
        // Some characters only exist on the symbols page.
        tap(s(R.string.key_desc_symbols))
        for (description in variants) {
            if (tap(description)) {
                tap(s(R.string.key_desc_letters))
                return
            }
        }
        tap(s(R.string.key_desc_letters))
    }

    /** Finds a letter key whichever case the current layout draws it in. */
    private fun findLetterKey(c: Char): UiObject2? {
        for (label in listOf(c.lowercaseChar().toString(), c.uppercaseChar().toString()).distinct()) {
            val node = device.wait(Until.findObject(By.desc(s(R.string.key_desc_char, label))), 2_000)
            if (node != null) return node
        }
        return null
    }

    /**
     * Taps by accessibility description, falling back to visible text: panel buttons are plain
     * `TextView`s (their label *is* the text), while the keys publish a description.
     */
    private fun tap(description: String): Boolean {
        val node = device.wait(Until.findObject(By.desc(description)), 700)
            ?: device.wait(Until.findObject(By.text(description)), 1_500)
            ?: return false
        node.click()
        device.waitForIdle()
        return true
    }

    private fun awaitLexiconReady() {
        val container = (context as ExpansorApp).container
        val deadline = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < deadline) {
            if (container.lexicon.isReady(container.settings.current.primaryLanguage)) return
            Thread.sleep(150)
        }
    }

    private fun shell(command: String) {
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).executeShellCommand(command)
    }
}
