package com.expansor.keyboard.e2e

import android.content.Context
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.expansor.keyboard.debug.TypeTestActivity
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Diagnostic test: prints the accessibility tree of every window while the Expansor keyboard is
 * showing. Not an assertion test — it exists so the accessibility state of the IME window can be
 * inspected from the command line (see docs/ACCESSIBILITY_VALIDATION.md).
 *
 *   adb shell am instrument -w -e class com.expansor.keyboard.e2e.A11yProbeTest \
 *     com.expansor.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner
 */
@RunWith(AndroidJUnit4::class)
class A11yProbeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun dumpWindowTree() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)

        val intent = Intent(context, TypeTestActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        context.startActivity(intent)
        device.waitForIdle()
        // Tapping the field is what actually brings the IME window up.
        device.wait(Until.findObject(By.clazz("android.widget.EditText")), 3_000)?.click()
        device.wait(Until.hasObject(By.pkg("com.expansor.keyboard.debug")), 5_000)
        device.waitForIdle()
        Thread.sleep(1500)

        val automation = instrumentation.uiAutomation
        val windows = automation.windows
        Log.i(TAG, "window count = ${windows.size}")
        for (window in windows) {
            val root = try {
                window.root
            } catch (t: Throwable) {
                Log.i(TAG, "window type=${window.type} root unavailable: $t")
                null
            } ?: continue
            Log.i(TAG, "── window type=${window.type} active=${window.isActive} focused=${window.isFocused}")
            printNode(root, 0)
        }

        val active = automation.rootInActiveWindow
        Log.i(TAG, "active root = ${active?.packageName}/${active?.className} children=${active?.childCount}")

        Log.i(TAG, "UiDevice By.desc('Tecla b') = ${device.findObject(By.desc("Tecla b"))}")
        Log.i(TAG, "UiDevice By.descContains('Tecla') = ${device.findObjects(By.descContains("Tecla")).size}")
    }

    @Test
    fun tapRegionProbe() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        device.wakeUp()
        instrumentation.uiAutomation.executeShellCommand(
            "ime set com.expansor.keyboard.debug/com.expansor.keyboard.ime.ExpansorIme"
        )
        Thread.sleep(1000)
        val intent = Intent(context, TypeTestActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        context.startActivity(intent)
        device.waitForIdle()
        device.wait(Until.findObject(By.clazz("android.widget.EditText")), 3_000)?.click()
        Thread.sleep(2000)

        for (window in instrumentation.uiAutomation.windows) {
            Log.i(TAG, "window type=${window.type} bounds=${window.root?.let { n -> android.graphics.Rect().also { n.getBoundsInScreen(it) } }}")
        }
        // Tap inside the suggestion strip, then the toolbar, then a key row.
        for (y in listOf(1480, 1530, 1620, 1700, 1900, 2100)) {
            Log.i(TAG, "tapping y=$y")
            device.click(540, y)
            Thread.sleep(400)
        }
    }

    @Test
    fun clickPathProbe() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        device.wakeUp()
        instrumentation.uiAutomation.executeShellCommand(
            "ime set com.expansor.keyboard.debug/com.expansor.keyboard.ime.ExpansorIme"
        )
        Thread.sleep(1000)

        val intent = Intent(context, TypeTestActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        context.startActivity(intent)
        device.waitForIdle()
        device.wait(Until.findObject(By.clazz("android.widget.EditText")), 3_000)?.click()
        Thread.sleep(1500)

        val keyA = device.wait(
            Until.findObject(By.desc(context.getString(com.expansor.keyboard.R.string.key_desc_char, "a"))),
            3_000
        )
        Log.i(TAG, "keyA = $keyA bounds=${keyA?.visibleBounds} center=${keyA?.visibleCenter}")
        keyA?.click()
        Thread.sleep(800)
        Log.i(TAG, "after node.click() field='${fieldText()}'")

        val center = keyA?.visibleCenter
        if (center != null) {
            device.click(center.x, center.y)
            Thread.sleep(800)
            Log.i(TAG, "after device.click() field='${fieldText()}'")
        }
    }

    private fun fieldText(): String {
        var text = ""
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            text = TypeTestActivity.instance?.plainField?.text?.toString() ?: "<no activity>"
        }
        return text
    }

    private fun printNode(node: AccessibilityNodeInfo, depth: Int) {
        if (depth > MAX_DEPTH) return
        val indent = "  ".repeat(depth)
        val bounds = android.graphics.Rect().also { node.getBoundsInScreen(it) }
        val desc = node.contentDescription?.toString()?.take(40).orEmpty()
        Log.i(TAG, "$indent${node.className} pkg=${node.packageName} desc='$desc' bounds=$bounds visible=${node.isVisibleToUser} children=${node.childCount}")
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            printNode(child, depth + 1)
        }
    }

    private companion object {
        const val TAG = "A11YPROBE"
        const val MAX_DEPTH = 14
    }
}
