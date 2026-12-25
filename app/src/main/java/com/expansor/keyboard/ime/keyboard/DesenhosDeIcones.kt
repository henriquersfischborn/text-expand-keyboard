package com.expansor.keyboard.ime.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF

/**
 * Conjunto de ícones original desenhado com caminhos.
 *
 * Usar caminhos em vez de assets de bitmap/vetor mantém o APK pequeno, evita uma busca de drawable
 * por tecla em tempo de execução e permite que cada ícone acompanhe a cor do tema atual e a
 * espessura do traço.
 *
 * Exceção única e deliberada: o backspace usa uma imagem (`ic_tecla_backspace`, 1,2 KB) porque o
 * desenho foi escolhido pelo dono do projeto e reproduzi-lo em caminhos seria adivinhar o traço. A
 * imagem entra tingida com a cor do tema, então continua acompanhando claro/escuro. O caminho
 * antigo permanece como fallback para quem não passar a imagem (a barra de ferramentas).
 */
object DesenhosDeIcones {

    fun desenhar(
        canvas: Canvas,
        icone: IconeDeTecla,
        limites: RectF,
        cor: Int,
        tinta: Paint,
        imagemDoBackspace: Bitmap? = null
    ) {
        if (icone == IconeDeTecla.BACKSPACE && imagemDoBackspace != null) {
            desenharImagem(canvas, imagemDoBackspace, limites, cor, tinta)
            return
        }
        val size = minOf(limites.width(), limites.height())
        val cx = limites.centerX()
        val cy = limites.centerY()
        // Cada ícone é desenhado numa grade 24x24 e escalado para a tecla.
        val s = size / 24f
        tinta.reset()
        tinta.isAntiAlias = true
        tinta.color = cor
        tinta.strokeWidth = 2.1f * s
        tinta.strokeCap = Paint.Cap.ROUND
        tinta.strokeJoin = Paint.Join.ROUND
        tinta.style = Paint.Style.STROKE
        tinta.pathEffect = null

        val path = Path()
        fun p(x: Float, y: Float) = Pair(cx + (x - 12f) * s, cy + (y - 12f) * s)

        when (icone) {
            IconeDeTecla.SHIFT -> {
                val (x0, y0) = p(4f, 13f)
                val (x1, y1) = p(12f, 5f)
                val (x2, y2) = p(20f, 13f)
                val (x3, y3) = p(16f, 13f)
                val (x4, y4) = p(16f, 19f)
                val (x5, y5) = p(8f, 19f)
                val (x6, y6) = p(8f, 13f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                path.lineTo(x2, y2)
                path.lineTo(x3, y3)
                path.lineTo(x4, y4)
                path.lineTo(x5, y5)
                path.lineTo(x6, y6)
                path.close()
                canvas.drawPath(path, tinta)
            }

            IconeDeTecla.SHIFT_FILLED -> {
                tinta.style = Paint.Style.FILL
                val (x0, y0) = p(4f, 13f)
                val (x1, y1) = p(12f, 5f)
                val (x2, y2) = p(20f, 13f)
                val (x3, y3) = p(16f, 13f)
                val (x4, y4) = p(16f, 19f)
                val (x5, y5) = p(8f, 19f)
                val (x6, y6) = p(8f, 13f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                path.lineTo(x2, y2)
                path.lineTo(x3, y3)
                path.lineTo(x4, y4)
                path.lineTo(x5, y5)
                path.lineTo(x6, y6)
                path.close()
                canvas.drawPath(path, tinta)
            }

            /**
             * A trava de maiúsculas: a mesma seta preenchida do shift de um caractere, com uma barra
             * embaixo. É o desenho do teclado de referência, e a barra é a única coisa que distingue
             * "uma letra maiúscula" de "tudo maiúsculo" — sem ela os dois estados ficavam idênticos
             * na tela e o usuário não tinha como saber em qual estava (BUG-054).
             */
            IconeDeTecla.SHIFT_LOCKED -> {
                tinta.style = Paint.Style.FILL
                val (x0, y0) = p(4f, 12.5f)
                val (x1, y1) = p(12f, 4.5f)
                val (x2, y2) = p(20f, 12.5f)
                val (x3, y3) = p(16f, 12.5f)
                val (x4, y4) = p(16f, 18f)
                val (x5, y5) = p(8f, 18f)
                val (x6, y6) = p(8f, 12.5f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                path.lineTo(x2, y2)
                path.lineTo(x3, y3)
                path.lineTo(x4, y4)
                path.lineTo(x5, y5)
                path.lineTo(x6, y6)
                path.close()
                canvas.drawPath(path, tinta)
                val (xa, ya) = p(7f, 21f)
                val (xb, yb) = p(17f, 21f)
                path.reset()
                path.moveTo(xa, ya)
                path.lineTo(xb, yb)
                tinta.style = Paint.Style.STROKE
                canvas.drawPath(path, tinta)
            }

            IconeDeTecla.BACKSPACE -> {
                val (ax, ay) = p(8.5f, 6.5f)
                val (bx, by) = p(20f, 6.5f)
                val (cx2, cy2) = p(20f, 17.5f)
                val (dx, dy) = p(8.5f, 17.5f)
                val (ex, ey) = p(3.5f, 12f)
                path.moveTo(ax, ay)
                path.lineTo(bx, by)
                path.lineTo(cx2, cy2)
                path.lineTo(dx, dy)
                path.close()
                canvas.drawPath(path, tinta)
                // o xis
                val (c1x, c1y) = p(11.5f, 9.8f)
                val (c2x, c2y) = p(16.5f, 14.2f)
                val (c3x, c3y) = p(16.5f, 9.8f)
                val (c4x, c4y) = p(11.5f, 14.2f)
                path.reset()
                path.moveTo(c1x, c1y)
                path.lineTo(c2x, c2y)
                path.moveTo(c3x, c3y)
                path.lineTo(c4x, c4y)
                canvas.drawPath(path, tinta)
            }

            IconeDeTecla.ENTER -> {
                // "↵": uma linha que desce do canto superior direito e vira para a esquerda numa seta.
                val (startX, startY) = p(17.5f, 5.5f)
                val (cornerX, cornerY) = p(17.5f, 12.5f)
                val (endX, _) = p(8.5f, 12.5f)
                path.moveTo(startX, startY)
                path.lineTo(cornerX, cornerY)
                path.lineTo(endX, cornerY)
                canvas.drawPath(path, tinta)
                // Cabeça da seta, desenhada como um triângulo preenchido para continuar legível em tamanhos pequenos.
                val head = Path()
                val (hx, hy) = p(10.5f, 9.2f)
                val (tx, ty) = p(6.2f, 12.5f)
                val (bx, by) = p(10.5f, 15.8f)
                head.moveTo(hx, hy)
                head.lineTo(tx, ty)
                head.lineTo(bx, by)
                head.close()
                tinta.style = Paint.Style.FILL
                canvas.drawPath(head, tinta)
            }

            IconeDeTecla.EMOJI -> {
                canvas.drawCircle(cx, cy, 8.2f * s, tinta)
                val (lx, ly) = p(9f, 10f)
                val (rx, ry) = p(15f, 10f)
                tinta.style = Paint.Style.FILL
                canvas.drawCircle(lx, ly, 1.15f * s, tinta)
                canvas.drawCircle(rx, ry, 1.15f * s, tinta)
                tinta.style = Paint.Style.STROKE
                path.reset()
                val (m0x, m0y) = p(8.5f, 14.2f)
                val (m1x, m1y) = p(12f, 17f)
                val (m2x, m2y) = p(15.5f, 14.2f)
                path.moveTo(m0x, m0y)
                path.quadTo(m1x, m1y, m2x, m2y)
                canvas.drawPath(path, tinta)
            }

            IconeDeTecla.COMMANDS -> {
                // "/" dentro de um quadrado arredondado: o prefixo de comando.
                val r = RectF(cx - 8.5f * s, cy - 8.5f * s, cx + 8.5f * s, cy + 8.5f * s)
                canvas.drawRoundRect(r, 3f * s, 3f * s, tinta)
                path.reset()
                val (x0, y0) = p(14.5f, 7.5f)
                val (x1, y1) = p(9.5f, 16.5f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                canvas.drawPath(path, tinta)
            }

            IconeDeTecla.CLIPBOARD -> {
                val r = RectF(cx - 7f * s, cy - 7.5f * s, cx + 7f * s, cy + 8f * s)
                canvas.drawRoundRect(r, 2f * s, 2f * s, tinta)
                val tab = RectF(cx - 3.5f * s, cy - 9.5f * s, cx + 3.5f * s, cy - 6f * s)
                canvas.drawRoundRect(tab, 1.4f * s, 1.4f * s, tinta)
                path.reset()
                val (x0, y0) = p(9f, 10.5f)
                val (x1, y1) = p(15f, 10.5f)
                val (x2, y2) = p(9f, 14f)
                val (x3, y3) = p(15f, 14f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                path.moveTo(x2, y2)
                path.lineTo(x3, y3)
                canvas.drawPath(path, tinta)
            }

            IconeDeTecla.SETTINGS -> {
                // Uma engrenagem de verdade: anel + oito dentes + furo central.
                val ringRadius = 6.1f * s
                tinta.style = Paint.Style.STROKE
                canvas.drawCircle(cx, cy, ringRadius, tinta)
                tinta.style = Paint.Style.FILL
                val toothWidth = 2.6f * s
                val toothHeight = 2.4f * s
                val toothDistance = 7.6f * s
                for (i in 0 until 8) {
                    canvas.save()
                    canvas.rotate(i * 45f, cx, cy)
                    val tooth = RectF(
                        cx - toothWidth / 2,
                        cy - toothDistance - toothHeight / 2,
                        cx + toothWidth / 2,
                        cy - toothDistance + toothHeight / 2
                    )
                    canvas.drawRoundRect(tooth, 0.8f * s, 0.8f * s, tinta)
                    canvas.restore()
                }
                tinta.style = Paint.Style.STROKE
                canvas.drawCircle(cx, cy, 1.9f * s, tinta)
            }

            IconeDeTecla.LANGUAGE -> {
                canvas.drawCircle(cx, cy, 8.2f * s, tinta)
                val oval = RectF(cx - 4f * s, cy - 8.2f * s, cx + 4f * s, cy + 8.2f * s)
                canvas.drawOval(oval, tinta)
                path.reset()
                val (x0, y0) = p(3.9f, 12f)
                val (x1, y1) = p(20.1f, 12f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                val (x2, y2) = p(4.6f, 8.2f)
                val (x3, y3) = p(19.4f, 8.2f)
                val (x4, y4) = p(4.6f, 15.8f)
                val (x5, y5) = p(19.4f, 15.8f)
                val arc1 = Path().apply {
                    moveTo(x2, y2)
                    quadTo(cx, cy - 2.2f * s, x3, y3)
                }
                val arc2 = Path().apply {
                    moveTo(x4, y4)
                    quadTo(cx, cy + 2.2f * s, x5, y5)
                }
                canvas.drawPath(arc1, tinta)
                canvas.drawPath(arc2, tinta)
            }

            IconeDeTecla.UNDO -> {
                path.reset()
                val (x0, y0) = p(6.5f, 10f)
                val (x1, y1) = p(14f, 10f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                val arc = RectF(cx - 8.5f * s, cy - 6f * s, cx + 8.5f * s, cy + 9f * s)
                canvas.drawArc(arc, 200f, 140f, false, tinta)
                val (h0x, h0y) = p(6.2f, 6.4f)
                val (h1x, h1y) = p(6.5f, 10.2f)
                val (h2x, h2y) = p(10.2f, 9.6f)
                path.reset()
                path.moveTo(h0x, h0y)
                path.lineTo(h1x, h1y)
                path.lineTo(h2x, h2y)
                canvas.drawPath(path, tinta)
            }

            IconeDeTecla.CHEVRON_LEFT -> {
                path.reset()
                val (x0, y0) = p(14.5f, 6.5f)
                val (x1, y1) = p(8f, 12f)
                val (x2, y2) = p(14.5f, 17.5f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                path.lineTo(x2, y2)
                canvas.drawPath(path, tinta)
            }

            IconeDeTecla.CHEVRON_RIGHT -> {
                path.reset()
                val (x0, y0) = p(9.5f, 6.5f)
                val (x1, y1) = p(16f, 12f)
                val (x2, y2) = p(9.5f, 17.5f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                path.lineTo(x2, y2)
                canvas.drawPath(path, tinta)
            }

            IconeDeTecla.TOOLS -> {
                path.reset()
                for (y in listOf(7f, 12f, 17f)) {
                    val (x0, y0) = p(5f, y)
                    val (x1, y1) = p(19f, y)
                    path.moveTo(x0, y0)
                    path.lineTo(x1, y1)
                }
                canvas.drawPath(path, tinta)
                tinta.style = Paint.Style.FILL
                canvas.drawCircle(p(9f, 7f).first, p(9f, 7f).second, 1.9f * s, tinta)
                canvas.drawCircle(p(15f, 12f).first, p(15f, 12f).second, 1.9f * s, tinta)
                canvas.drawCircle(p(8f, 17f).first, p(8f, 17f).second, 1.9f * s, tinta)
            }

            IconeDeTecla.SEARCH -> {
                canvas.drawCircle(cx - 1.5f * s, cy - 1.5f * s, 5.8f * s, tinta)
                path.reset()
                val (x0, y0) = p(15.6f, 15.6f)
                val (x1, y1) = p(20f, 20f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                canvas.drawPath(path, tinta)
            }

            IconeDeTecla.SEND -> {
                path.reset()
                val (x0, y0) = p(4f, 12f)
                val (x1, y1) = p(20f, 4.5f)
                val (x2, y2) = p(14f, 19.5f)
                val (x3, y3) = p(11.5f, 12.8f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                path.lineTo(x2, y2)
                path.lineTo(x3, y3)
                path.close()
                canvas.drawPath(path, tinta)
            }

            IconeDeTecla.DONE -> {
                path.reset()
                val (x0, y0) = p(5f, 12.5f)
                val (x1, y1) = p(10f, 17.5f)
                val (x2, y2) = p(19.5f, 7f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                path.lineTo(x2, y2)
                canvas.drawPath(path, tinta)
            }

            IconeDeTecla.NEXT -> {
                path.reset()
                val (x0, y0) = p(4.5f, 12f)
                val (x1, y1) = p(18f, 12f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                val (h0x, h0y) = p(13f, 6.8f)
                val (h1x, h1y) = p(18.4f, 12f)
                val (h2x, h2y) = p(13f, 17.2f)
                path.moveTo(h0x, h0y)
                path.lineTo(h1x, h1y)
                path.lineTo(h2x, h2y)
                canvas.drawPath(path, tinta)
            }

            IconeDeTecla.GRID -> {
                tinta.style = Paint.Style.FILL
                val size = 6.2f * s
                val radius = 1.6f * s
                for (dx in listOf(-1f, 1f)) {
                    for (dy in listOf(-1f, 1f)) {
                        val cxr = cx + dx * (size / 2 + 1.1f * s)
                        val cyr = cy + dy * (size / 2 + 1.1f * s)
                        val r = RectF(cxr - size / 2, cyr - size / 2, cxr + size / 2, cyr + size / 2)
                        canvas.drawRoundRect(r, radius, radius, tinta)
                    }
                }
            }

            IconeDeTecla.APP -> {
                // A marca do Expansor: uma tecla cujas linhas de texto crescem para a direita.
                val r = RectF(cx - 8.2f * s, cy - 8.2f * s, cx + 8.2f * s, cy + 8.2f * s)
                canvas.drawRoundRect(r, 3.2f * s, 3.2f * s, tinta)
                tinta.style = Paint.Style.FILL
                canvas.drawRect(cx - 5f * s, cy - 4.2f * s, cx + 0.2f * s, cy - 2.6f * s, tinta)
                canvas.drawRect(cx - 5f * s, cy - 1.2f * s, cx + 4.8f * s, cy + 0.4f * s, tinta)
                canvas.drawRect(cx - 5f * s, cy + 1.8f * s, cx - 1.2f * s, cy + 3.4f * s, tinta)
            }

            IconeDeTecla.GO -> {
                canvas.drawCircle(cx, cy, 8.2f * s, tinta)
                path.reset()
                val (x0, y0) = p(8f, 12f)
                val (x1, y1) = p(15.5f, 12f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                val (h0x, h0y) = p(12.2f, 8.9f)
                val (h1x, h1y) = p(15.6f, 12f)
                val (h2x, h2y) = p(12.2f, 15.1f)
                path.moveTo(h0x, h0y)
                path.lineTo(h1x, h1y)
                path.lineTo(h2x, h2y)
                canvas.drawPath(path, tinta)
            }
        }
    }

    /**
     * Desenha a imagem do backspace dentro de [limites], tingida com [cor].
     *
     * A imagem é branca com alfa: o filtro de cor pinta só os pixels opacos, preservando o
     * antialias das bordas. Quadrada, centrada e limitada pelo menor lado — a mesma métrica dos
     * ícones desenhados por caminho, para a tecla não mudar de tamanho ao trocar a arte.
     */
    private fun desenharImagem(
        canvas: Canvas,
        imagem: Bitmap,
        limites: RectF,
        cor: Int,
        tinta: Paint
    ) {
        val lado = minOf(limites.width(), limites.height())
        val alvo = RectF(
            limites.centerX() - lado / 2f,
            limites.centerY() - lado / 2f,
            limites.centerX() + lado / 2f,
            limites.centerY() + lado / 2f
        )
        tinta.reset()
        tinta.isAntiAlias = true
        tinta.isFilterBitmap = true
        tinta.colorFilter = PorterDuffColorFilter(cor, PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(imagem, null, alvo, tinta)
        // A tinta é reaproveitada pelos outros ícones: deixar o filtro aqui tingiria a próxima tecla.
        tinta.colorFilter = null
    }
}
