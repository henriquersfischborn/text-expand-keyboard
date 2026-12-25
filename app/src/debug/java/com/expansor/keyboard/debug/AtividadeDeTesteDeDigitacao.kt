package com.expansor.keyboard.debug

import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity

/**
 * Tela exclusiva de depuração com campos de texto de todos os tipos relevantes, usada pelos testes
 * instrumentados e útil para verificação manual com `adb`.
 *
 * Ela existe apenas na variante de depuração (`src/debug`), então o APK de release não a contém.
 */
class AtividadeDeTesteDeDigitacao : ComponentActivity() {

    lateinit var campoSimples: EditText
        private set
    lateinit var campoMultilinha: EditText
        private set
    lateinit var campoSenha: EditText
        private set
    lateinit var campoNumerico: EditText
        private set
    lateinit var campoEmail: EditText
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        instancia = this
        val rolagem = ScrollView(this)
        val coluna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        coluna.addView(rotulo("Campo de texto"))
        campoSimples = EditText(this).apply {
            id = ID_CAMPO_SIMPLES
            hint = "Digite aqui"
        }
        coluna.addView(campoSimples)

        coluna.addView(rotulo("Campo multilinha"))
        campoMultilinha = EditText(this).apply {
            id = ID_CAMPO_MULTILINHA
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
        }
        coluna.addView(campoMultilinha)

        coluna.addView(rotulo("Campo de senha (nunca deve sugerir/corrigir/expandir)"))
        campoSenha = EditText(this).apply {
            id = ID_CAMPO_SENHA
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        coluna.addView(campoSenha)

        coluna.addView(rotulo("Campo numérico"))
        campoNumerico = EditText(this).apply {
            id = ID_CAMPO_NUMERO
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        coluna.addView(campoNumerico)

        coluna.addView(rotulo("Campo de e-mail"))
        campoEmail = EditText(this).apply {
            id = ID_CAMPO_EMAIL
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        coluna.addView(campoEmail)

        rolagem.addView(coluna)
        setContentView(rolagem)
    }

    private fun rotulo(texto: String) = TextView(this).apply {
        this.text = texto
        textSize = 13f
        setPadding(0, 24, 0, 6)
    }

    override fun onDestroy() {
        if (instancia === this) instancia = null
        super.onDestroy()
    }

    companion object {
        /**
         * Referência viva para que os testes instrumentados (que rodam no mesmo processo) possam
         * conferir o conteúdo real dos campos em vez de raspar a árvore de acessibilidade.
         */
        @Volatile
        var instancia: AtividadeDeTesteDeDigitacao? = null
            private set

        // Ids estáveis, para os testes não dependerem da hierarquia de views.
        const val ID_CAMPO_SIMPLES = 1001
        const val ID_CAMPO_MULTILINHA = 1002
        const val ID_CAMPO_SENHA = 1003
        const val ID_CAMPO_NUMERO = 1004
        const val ID_CAMPO_EMAIL = 1005
    }
}
