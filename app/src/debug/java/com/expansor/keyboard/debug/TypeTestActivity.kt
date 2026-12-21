package com.expansor.keyboard.debug

import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity

/**
 * Debug-only screen with text fields of every relevant kind, used by the instrumented tests and
 * handy for manual verification with `adb`.
 *
 * It exists only in the debug variant (`src/debug`), so the release APK does not contain it.
 */
class TypeTestActivity : ComponentActivity() {

    lateinit var plainField: EditText
        private set
    lateinit var multilineField: EditText
        private set
    lateinit var passwordField: EditText
        private set
    lateinit var numberField: EditText
        private set
    lateinit var emailField: EditText
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        instance = this
        val scroll = ScrollView(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        column.addView(label("Campo de texto"))
        plainField = EditText(this).apply {
            id = R_ID_PLAIN
            hint = "Digite aqui"
        }
        column.addView(plainField)

        column.addView(label("Campo multilinha"))
        multilineField = EditText(this).apply {
            id = R_ID_MULTILINE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
        }
        column.addView(multilineField)

        column.addView(label("Campo de senha (nunca deve sugerir/corrigir/expandir)"))
        passwordField = EditText(this).apply {
            id = R_ID_PASSWORD
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        column.addView(passwordField)

        column.addView(label("Campo numérico"))
        numberField = EditText(this).apply {
            id = R_ID_NUMBER
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        column.addView(numberField)

        column.addView(label("Campo de e-mail"))
        emailField = EditText(this).apply {
            id = R_ID_EMAIL
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        column.addView(emailField)

        scroll.addView(column)
        setContentView(scroll)
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        textSize = 13f
        setPadding(0, 24, 0, 6)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        /**
         * Live reference so instrumented tests (which run in the same process) can assert on the
         * real field contents instead of scraping the accessibility tree.
         */
        @Volatile
        var instance: TypeTestActivity? = null
            private set

        // Stable ids so the tests do not depend on the view hierarchy.
        const val R_ID_PLAIN = 1001
        const val R_ID_MULTILINE = 1002
        const val R_ID_PASSWORD = 1003
        const val R_ID_NUMBER = 1004
        const val R_ID_EMAIL = 1005
    }
}
