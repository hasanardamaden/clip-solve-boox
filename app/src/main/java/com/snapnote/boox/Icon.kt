package com.snapnote.boox

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Toolbar symbols, drawn as plain black lines (sharp on e-ink, no font or emoji needed). */
class Icon(private val kind: Kind) : Drawable() {
    enum class Kind { BACK, PREV, NEXT, NOTES, ASK_AI, QUICK_AI, UNDO, CLEAR, TEMPLATE, PEN, DELETE, SETTINGS }

    var color: Int = Color.BLACK
        set(v) { field = v; invalidateSelf() }

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 2f
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        textSize = 7.5f
    }

    /** Drawn on a 24 × 24 grid, scaled to the bounds. */
    override fun draw(c: Canvas) {
        val b = bounds
        val s = min(b.width(), b.height()) / 24f
        if (s <= 0f) return
        line.color = color
        fill.color = color
        text.color = color
        c.save()
        c.translate(b.left + (b.width() - 24 * s) / 2f, b.top + (b.height() - 24 * s) / 2f)
        c.scale(s, s)
        when (kind) {
            Kind.BACK -> {
                c.drawLine(19f, 12f, 5f, 12f, line)
                poly(c, 11f, 6f, 5f, 12f, 11f, 18f)
            }
            Kind.PREV -> poly(c, 15f, 5f, 8f, 12f, 15f, 19f)
            Kind.NEXT -> poly(c, 9f, 5f, 16f, 12f, 9f, 19f)
            Kind.NOTES -> {
                c.drawRoundRect(RectF(4f, 4f, 11f, 11f), 1.5f, 1.5f, line)
                c.drawRoundRect(RectF(13f, 4f, 20f, 11f), 1.5f, 1.5f, line)
                c.drawRoundRect(RectF(4f, 13f, 11f, 20f), 1.5f, 1.5f, line)
                c.drawRoundRect(RectF(13f, 13f, 20f, 20f), 1.5f, 1.5f, line)
            }
            Kind.ASK_AI -> {
                speechBubble(c)
                c.drawText("AI", 12f, 13.4f, text)
            }
            Kind.QUICK_AI -> {
                speechBubble(c)
                c.drawPath(Path().apply {
                    moveTo(13f, 5f); lineTo(8f, 11.5f); lineTo(11.5f, 11.5f)
                    lineTo(10.5f, 16f); lineTo(16f, 9.5f); lineTo(12.5f, 9.5f); close()
                }, fill)
            }
            Kind.UNDO -> {
                c.drawPath(Path().apply {
                    moveTo(4f, 9f); lineTo(14.5f, 9f)
                    arcTo(RectF(9f, 9f, 20f, 20f), -90f, 180f)
                    lineTo(10f, 20f)
                }, line)
                poly(c, 8f, 5f, 4f, 9f, 8f, 13f)
            }
            Kind.CLEAR -> { // eraser
                c.drawPath(Path().apply {
                    moveTo(14.5f, 3.5f); lineTo(20.5f, 9.5f); lineTo(11f, 19f); lineTo(5f, 13f); close()
                }, line)
                c.drawPath(Path().apply {
                    moveTo(10.7f, 7.3f); lineTo(16.7f, 13.3f); lineTo(11f, 19f); lineTo(5f, 13f); close()
                }, fill)
                c.drawLine(12f, 21f, 21f, 21f, line)
            }
            Kind.TEMPLATE -> { // lined page
                c.drawRoundRect(RectF(5f, 3f, 19f, 21f), 1.5f, 1.5f, line)
                for (y in floatArrayOf(8f, 12f, 16f)) c.drawLine(8f, y, 16f, y, line)
            }
            Kind.PEN -> {
                c.drawPath(Path().apply {
                    moveTo(4f, 20f); lineTo(5f, 15f); lineTo(16f, 4f); lineTo(20f, 8f); lineTo(9f, 19f); close()
                }, line)
                c.drawLine(13.5f, 6.5f, 17.5f, 10.5f, line)
            }
            Kind.DELETE -> { // bin
                c.drawLine(4f, 6f, 20f, 6f, line)
                poly(c, 9f, 6f, 9f, 3.5f, 15f, 3.5f, 15f, 6f)
                poly(c, 6f, 6f, 7f, 21f, 17f, 21f, 18f, 6f)
                c.drawLine(10f, 10f, 10f, 17f, line)
                c.drawLine(14f, 10f, 14f, 17f, line)
            }
            Kind.SETTINGS -> { // gear
                val p = Path()
                for (k in 0 until 8) {
                    val a = k * 45.0
                    for ((da, r) in listOf(-18.0 to 7.0, -10.0 to 9.6, 10.0 to 9.6, 18.0 to 7.0)) {
                        val rad = Math.toRadians(a + da)
                        val x = (12 + r * cos(rad)).toFloat()
                        val y = (12 + r * sin(rad)).toFloat()
                        if (k == 0 && da == -18.0) p.moveTo(x, y) else p.lineTo(x, y)
                    }
                }
                p.close()
                c.drawPath(p, line)
                c.drawCircle(12f, 12f, 3f, line)
            }
        }
        c.restore()
    }

    private fun speechBubble(c: Canvas) {
        c.drawPath(Path().apply {
            addRoundRect(RectF(3f, 3.5f, 21f, 17.5f), 3f, 3f, Path.Direction.CW)
        }, line)
        poly(c, 8f, 17.5f, 7f, 21.5f, 12.5f, 17.5f)
    }

    /** Open polyline through x,y pairs. */
    private fun poly(c: Canvas, vararg xy: Float) {
        val p = Path()
        p.moveTo(xy[0], xy[1])
        var i = 2
        while (i + 1 < xy.size) { p.lineTo(xy[i], xy[i + 1]); i += 2 }
        c.drawPath(p, line)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
