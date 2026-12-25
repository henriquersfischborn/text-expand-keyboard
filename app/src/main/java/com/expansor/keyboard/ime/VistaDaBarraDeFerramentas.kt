package com.expansor.keyboard.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.expansor.keyboard.R
import com.expansor.keyboard.VersaoDoApp
import com.expansor.keyboard.ime.keyboard.CoresDoTeclado
import com.expansor.keyboard.ime.keyboard.DesenhosDeIcones
import com.expansor.keyboard.ime.keyboard.IconeDeTecla

/**
 * A barra de ferramentas de cinco posições acima das teclas: comandos, aplicativo de gestão,
 * configurações, cópias e o número da versão, espaçados por igual ao longo da largura.
 *
 * A quinta posição era o microfone da digitação por voz. Com a voz fora do teclado, o lugar ficou
 * com a versão instalada: é a resposta à pergunta que se faz olhando para a barra depois de
 * instalar um APK novo — "o que está aqui é a versão que eu acabei de instalar?".
 *
 * Os quatro ícones fazem algo de verdade quando tocados. O número da versão, não: ele informa, e
 * por isso não é clicável nem se anuncia como botão ao leitor de tela.
 */
class VistaDaBarraDeFerramentas(context: Context) : LinearLayout(context) {

    interface Ouvinte {
        fun aoAbrirComandos()
        fun aoAbrirAplicativo()
        fun aoAbrirConfiguracoes()
        fun aoAbrirCopias()
    }

    var ouvinte: Ouvinte? = null

    private val botaoDeComandos = BotaoDaBarra(context, IconeDeTecla.GRID, R.string.key_desc_commands)
    private val botaoDoAplicativo = BotaoDaBarra(context, IconeDeTecla.APP, R.string.key_desc_open_app)
    private val botaoDeConfiguracoes = BotaoDaBarra(context, IconeDeTecla.SETTINGS, R.string.key_desc_settings)
    private val botaoDeCopias = BotaoDaBarra(context, IconeDeTecla.CLIPBOARD, R.string.key_desc_clipboard)

    private val rotuloDaVersao = TextView(context).apply {
        gravity = Gravity.CENTER
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        typeface = Typeface.DEFAULT_BOLD
        // 10 sp é o maior tamanho em que "1.0.1" cabe na quinta parte da largura num aparelho de
        // 390 dpi sem encostar no ícone da área de transferência.
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        text = VersaoDoApp.numero
        contentDescription = context.getString(R.string.toolbar_version_desc, VersaoDoApp.numero)
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val parametros = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        addView(botaoDeComandos, LayoutParams(parametros))
        addView(botaoDoAplicativo, LayoutParams(parametros))
        addView(botaoDeConfiguracoes, LayoutParams(parametros))
        addView(botaoDeCopias, LayoutParams(parametros))
        addView(rotuloDaVersao, LayoutParams(parametros))

        botaoDeComandos.setOnClickListener { ouvinte?.aoAbrirComandos() }
        botaoDoAplicativo.setOnClickListener { ouvinte?.aoAbrirAplicativo() }
        botaoDeConfiguracoes.setOnClickListener { ouvinte?.aoAbrirConfiguracoes() }
        botaoDeCopias.setOnClickListener { ouvinte?.aoAbrirCopias() }
    }

    fun vincular(cores: CoresDoTeclado, mostrarCopias: Boolean, mostrarComandos: Boolean) {
        setBackgroundColor(cores.superficie)
        val cor = cores.textoDaFaixa
        for (botao in listOf(botaoDeComandos, botaoDoAplicativo, botaoDeConfiguracoes, botaoDeCopias)) {
            botao.cor = cor
        }
        rotuloDaVersao.setTextColor(cor)
        botaoDeCopias.visibility = if (mostrarCopias) VISIBLE else GONE
        botaoDeComandos.visibility = if (mostrarComandos) VISIBLE else GONE
    }

    /** Um botão de ícone espaçado por igual. */
    private class BotaoDaBarra(context: Context, icone: IconeDeTecla, descricao: Int) : View(context) {

        private val iconeDaTecla = icone
        private val tinta = Paint(Paint.ANTI_ALIAS_FLAG)
        private val limites = android.graphics.RectF()

        var cor: Int = 0xFFC9C9D4.toInt()
            set(valor) {
                field = valor
                invalidate()
            }

        init {
            isClickable = true
            isFocusable = true
            contentDescription = context.getString(descricao)
        }

        override fun onDraw(canvas: Canvas) {
            // Os ícones de referência têm ~16 dp de altura dentro de uma barra de 34 dp (medido:
            // 31 px @ 2x).
            val tamanho = minOf(width * 0.55f, height * 0.48f)
            limites.set(
                (width - tamanho) / 2,
                (height - tamanho) / 2,
                (width + tamanho) / 2,
                (height + tamanho) / 2
            )
            DesenhosDeIcones.desenhar(canvas, iconeDaTecla, limites, if (isPressed) 0xFFFFFFFF.toInt() else cor, tinta)
        }

        override fun setPressed(pressed: Boolean) {
            super.setPressed(pressed)
            invalidate()
        }
    }
}
