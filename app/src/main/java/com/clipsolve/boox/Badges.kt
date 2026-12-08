package com.clipsolve.boox

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * The marks drawn around a question: a box, plus a round badge on its top-right corner.
 * Solved = black badge with a tick, Couldn't solve = black badge with a cross,
 * Look again = white badge with a circular arrow (and a dashed box).
 * The same shapes are used on screen and inside the PDF.
 */
object Badges {
    /** Badge radius as a fraction of the page width. */
    const val RATIO = 0.022f

    /** Symbol strokes in unit coordinates around the badge centre (radius 1, y pointing down). */
    fun symbol(s: Status): List<List<Pair<Float, Float>>> = when (s) {
        Status.SOLVED -> listOf(listOf(-0.45f to 0.02f, -0.13f to 0.34f, 0.47f to -0.33f))
        Status.FAILED -> listOf(
            listOf(-0.36f to -0.36f, 0.36f to 0.36f),
            listOf(0.36f to -0.36f, -0.36f to 0.36f),
        )
        Status.REVIEW -> {
            val arc = mutableListOf<Pair<Float, Float>>()
            val start = -240.0
            val sweep = 300.0
            val n = 14
            for (i in 0..n) {
                val a = (start + sweep * i / n) * PI / 180
                arc += (0.5 * cos(a)).toFloat() to (0.5 * sin(a)).toFloat()
            }
            // Arrow head at the end of the arc, pointing along its direction.
            val a = (start + sweep) * PI / 180
            val ex = (0.5 * cos(a)).toFloat()
            val ey = (0.5 * sin(a)).toFloat()
            val tx = -sin(a)
            val ty = cos(a)
            fun head(deg: Double): Pair<Float, Float> {
                val r = deg * PI / 180
                val bx = -tx * cos(r) + ty * sin(r)
                val by = -tx * sin(r) - ty * cos(r)
                return (ex + 0.3 * bx).toFloat() to (ey + 0.3 * by).toFloat()
            }
            listOf(arc, listOf(head(35.0), ex to ey, head(-35.0)))
        }
    }

    fun draw(c: Canvas, box: RectF, s: Status, radius: Float) {
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0xFF000000.toInt()
            strokeWidth = max(2f, radius * 0.12f)
            if (s == Status.REVIEW) pathEffect = DashPathEffect(floatArrayOf(radius * 0.6f, radius * 0.45f), 0f)
        }
        c.drawRect(box, line)

        val cx = box.right
        val cy = box.top
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = if (s == Status.REVIEW) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        }
        c.drawCircle(cx, cy, radius, fill)
        if (s == Status.REVIEW) {
            c.drawCircle(cx, cy, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = 0xFF000000.toInt()
                strokeWidth = max(2f, radius * 0.12f)
            })
        }
        val sym = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = if (s == Status.REVIEW) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            strokeWidth = max(2f, radius * 0.18f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        for (stroke in symbol(s)) {
            val p = Path()
            stroke.forEachIndexed { i, (ux, uy) ->
                val x = cx + ux * radius
                val y = cy + uy * radius
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            c.drawPath(p, sym)
        }
    }
}
