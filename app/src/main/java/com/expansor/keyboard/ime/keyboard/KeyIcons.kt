package com.expansor.keyboard.ime.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * Original icon set drawn with paths.
 *
 * Using paths instead of bitmap/vector assets keeps the APK small, avoids a drawable lookup per
 * key at runtime and lets every icon follow the current theme colour and stroke width.
 */
object KeyIcons {

    fun draw(canvas: Canvas, icon: KeyIcon, bounds: RectF, color: Int, paint: Paint) {
        val size = minOf(bounds.width(), bounds.height())
        val cx = bounds.centerX()
        val cy = bounds.centerY()
        // Every icon is authored on a 24x24 grid and scaled to the key.
        val s = size / 24f
        paint.reset()
        paint.isAntiAlias = true
        paint.color = color
        paint.strokeWidth = 2.1f * s
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.style = Paint.Style.STROKE
        paint.pathEffect = null

        val path = Path()
        fun p(x: Float, y: Float) = Pair(cx + (x - 12f) * s, cy + (y - 12f) * s)

        when (icon) {
            KeyIcon.SHIFT -> {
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
                canvas.drawPath(path, paint)
            }

            KeyIcon.SHIFT_FILLED -> {
                paint.style = Paint.Style.FILL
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
                canvas.drawPath(path, paint)
            }

            KeyIcon.BACKSPACE -> {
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
                canvas.drawPath(path, paint)
                // the cross
                val (c1x, c1y) = p(11.5f, 9.8f)
                val (c2x, c2y) = p(16.5f, 14.2f)
                val (c3x, c3y) = p(16.5f, 9.8f)
                val (c4x, c4y) = p(11.5f, 14.2f)
                path.reset()
                path.moveTo(c1x, c1y)
                path.lineTo(c2x, c2y)
                path.moveTo(c3x, c3y)
                path.lineTo(c4x, c4y)
                canvas.drawPath(path, paint)
            }

            KeyIcon.ENTER -> {
                // "↵": a line coming down from the top right, turning left into an arrow.
                val (startX, startY) = p(17.5f, 5.5f)
                val (cornerX, cornerY) = p(17.5f, 12.5f)
                val (endX, _) = p(8.5f, 12.5f)
                path.moveTo(startX, startY)
                path.lineTo(cornerX, cornerY)
                path.lineTo(endX, cornerY)
                canvas.drawPath(path, paint)
                // Arrow head, drawn as a filled triangle so it stays legible at small sizes.
                val head = Path()
                val (hx, hy) = p(10.5f, 9.2f)
                val (tx, ty) = p(6.2f, 12.5f)
                val (bx, by) = p(10.5f, 15.8f)
                head.moveTo(hx, hy)
                head.lineTo(tx, ty)
                head.lineTo(bx, by)
                head.close()
                paint.style = Paint.Style.FILL
                canvas.drawPath(head, paint)
            }

            KeyIcon.EMOJI -> {
                canvas.drawCircle(cx, cy, 8.2f * s, paint)
                val (lx, ly) = p(9f, 10f)
                val (rx, ry) = p(15f, 10f)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(lx, ly, 1.15f * s, paint)
                canvas.drawCircle(rx, ry, 1.15f * s, paint)
                paint.style = Paint.Style.STROKE
                path.reset()
                val (m0x, m0y) = p(8.5f, 14.2f)
                val (m1x, m1y) = p(12f, 17f)
                val (m2x, m2y) = p(15.5f, 14.2f)
                path.moveTo(m0x, m0y)
                path.quadTo(m1x, m1y, m2x, m2y)
                canvas.drawPath(path, paint)
            }

            KeyIcon.COMMANDS -> {
                // "/" inside a rounded square: the command prefix.
                val r = RectF(cx - 8.5f * s, cy - 8.5f * s, cx + 8.5f * s, cy + 8.5f * s)
                canvas.drawRoundRect(r, 3f * s, 3f * s, paint)
                path.reset()
                val (x0, y0) = p(14.5f, 7.5f)
                val (x1, y1) = p(9.5f, 16.5f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                canvas.drawPath(path, paint)
            }

            KeyIcon.CLIPBOARD -> {
                val r = RectF(cx - 7f * s, cy - 7.5f * s, cx + 7f * s, cy + 8f * s)
                canvas.drawRoundRect(r, 2f * s, 2f * s, paint)
                val tab = RectF(cx - 3.5f * s, cy - 9.5f * s, cx + 3.5f * s, cy - 6f * s)
                canvas.drawRoundRect(tab, 1.4f * s, 1.4f * s, paint)
                path.reset()
                val (x0, y0) = p(9f, 10.5f)
                val (x1, y1) = p(15f, 10.5f)
                val (x2, y2) = p(9f, 14f)
                val (x3, y3) = p(15f, 14f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                path.moveTo(x2, y2)
                path.lineTo(x3, y3)
                canvas.drawPath(path, paint)
            }

            KeyIcon.SETTINGS -> {
                // A real cog: ring + eight teeth + centre hole.
                val ringRadius = 6.1f * s
                paint.style = Paint.Style.STROKE
                canvas.drawCircle(cx, cy, ringRadius, paint)
                paint.style = Paint.Style.FILL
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
                    canvas.drawRoundRect(tooth, 0.8f * s, 0.8f * s, paint)
                    canvas.restore()
                }
                paint.style = Paint.Style.STROKE
                canvas.drawCircle(cx, cy, 1.9f * s, paint)
            }

            KeyIcon.LANGUAGE -> {
                canvas.drawCircle(cx, cy, 8.2f * s, paint)
                val oval = RectF(cx - 4f * s, cy - 8.2f * s, cx + 4f * s, cy + 8.2f * s)
                canvas.drawOval(oval, paint)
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
                canvas.drawPath(arc1, paint)
                canvas.drawPath(arc2, paint)
            }

            KeyIcon.MIC -> {
                val capsule = RectF(cx - 3.2f * s, cy - 9f * s, cx + 3.2f * s, cy + 1.5f * s)
                canvas.drawRoundRect(capsule, 3.2f * s, 3.2f * s, paint)
                path.reset()
                val (x0, y0) = p(7f, 10.5f)
                val (x1, y1) = p(17f, 10.5f)
                path.moveTo(x0, y0)
                path.quadTo(cx, cy + 7.5f * s, x1, y1)
                canvas.drawPath(path, paint)
                val (sx, sy) = p(12f, 18f)
                val (sx2, sy2) = p(12f, 20.5f)
                path.reset()
                path.moveTo(sx, sy)
                path.lineTo(sx2, sy2)
                canvas.drawPath(path, paint)
            }

            KeyIcon.UNDO -> {
                path.reset()
                val (x0, y0) = p(6.5f, 10f)
                val (x1, y1) = p(14f, 10f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                val arc = RectF(cx - 8.5f * s, cy - 6f * s, cx + 8.5f * s, cy + 9f * s)
                canvas.drawArc(arc, 200f, 140f, false, paint)
                val (h0x, h0y) = p(6.2f, 6.4f)
                val (h1x, h1y) = p(6.5f, 10.2f)
                val (h2x, h2y) = p(10.2f, 9.6f)
                path.reset()
                path.moveTo(h0x, h0y)
                path.lineTo(h1x, h1y)
                path.lineTo(h2x, h2y)
                canvas.drawPath(path, paint)
            }

            KeyIcon.CHEVRON_LEFT -> {
                path.reset()
                val (x0, y0) = p(14.5f, 6.5f)
                val (x1, y1) = p(8f, 12f)
                val (x2, y2) = p(14.5f, 17.5f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                path.lineTo(x2, y2)
                canvas.drawPath(path, paint)
            }

            KeyIcon.CHEVRON_RIGHT -> {
                path.reset()
                val (x0, y0) = p(9.5f, 6.5f)
                val (x1, y1) = p(16f, 12f)
                val (x2, y2) = p(9.5f, 17.5f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                path.lineTo(x2, y2)
                canvas.drawPath(path, paint)
            }

            KeyIcon.TOOLS -> {
                path.reset()
                for (y in listOf(7f, 12f, 17f)) {
                    val (x0, y0) = p(5f, y)
                    val (x1, y1) = p(19f, y)
                    path.moveTo(x0, y0)
                    path.lineTo(x1, y1)
                }
                canvas.drawPath(path, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(p(9f, 7f).first, p(9f, 7f).second, 1.9f * s, paint)
                canvas.drawCircle(p(15f, 12f).first, p(15f, 12f).second, 1.9f * s, paint)
                canvas.drawCircle(p(8f, 17f).first, p(8f, 17f).second, 1.9f * s, paint)
            }

            KeyIcon.SEARCH -> {
                canvas.drawCircle(cx - 1.5f * s, cy - 1.5f * s, 5.8f * s, paint)
                path.reset()
                val (x0, y0) = p(15.6f, 15.6f)
                val (x1, y1) = p(20f, 20f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                canvas.drawPath(path, paint)
            }

            KeyIcon.SEND -> {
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
                canvas.drawPath(path, paint)
            }

            KeyIcon.DONE -> {
                path.reset()
                val (x0, y0) = p(5f, 12.5f)
                val (x1, y1) = p(10f, 17.5f)
                val (x2, y2) = p(19.5f, 7f)
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                path.lineTo(x2, y2)
                canvas.drawPath(path, paint)
            }

            KeyIcon.NEXT -> {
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
                canvas.drawPath(path, paint)
            }

            KeyIcon.GRID -> {
                paint.style = Paint.Style.FILL
                val size = 6.2f * s
                val radius = 1.6f * s
                for (dx in listOf(-1f, 1f)) {
                    for (dy in listOf(-1f, 1f)) {
                        val cxr = cx + dx * (size / 2 + 1.1f * s)
                        val cyr = cy + dy * (size / 2 + 1.1f * s)
                        val r = RectF(cxr - size / 2, cyr - size / 2, cxr + size / 2, cyr + size / 2)
                        canvas.drawRoundRect(r, radius, radius, paint)
                    }
                }
            }

            KeyIcon.APP -> {
                // The Expansor mark: a key cap whose text lines grow to the right.
                val r = RectF(cx - 8.2f * s, cy - 8.2f * s, cx + 8.2f * s, cy + 8.2f * s)
                canvas.drawRoundRect(r, 3.2f * s, 3.2f * s, paint)
                paint.style = Paint.Style.FILL
                canvas.drawRect(cx - 5f * s, cy - 4.2f * s, cx + 0.2f * s, cy - 2.6f * s, paint)
                canvas.drawRect(cx - 5f * s, cy - 1.2f * s, cx + 4.8f * s, cy + 0.4f * s, paint)
                canvas.drawRect(cx - 5f * s, cy + 1.8f * s, cx - 1.2f * s, cy + 3.4f * s, paint)
            }

            KeyIcon.GO -> {
                canvas.drawCircle(cx, cy, 8.2f * s, paint)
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
                canvas.drawPath(path, paint)
            }
        }
    }
}
