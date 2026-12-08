package com.clipsolve.boox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Shows one book page. Drag (pen or finger) to draw a box around a question; tap a marked box to
 * reopen it; a quick sideways finger swipe turns the page.
 */
class PageView(ctx: Context) : View(ctx) {
    interface Listener {
        fun onSelect(l: Float, t: Float, r: Float, b: Float)
        fun onTapMark(m: Mark)
        fun onFlip(dir: Int)
        fun onSized()
    }

    var listener: Listener? = null
    var marks: List<Mark> = emptyList()
        set(v) { field = v; invalidate() }
    var emptyText = "Tap “Open book” to choose your book PDF."
        set(v) { field = v; invalidate() }

    private var bmp: Bitmap? = null
    private val dst = RectF()
    private var sel: RectF? = null
    private var sx = 0f
    private var sy = 0f
    private var st = 0L
    private var tool = MotionEvent.TOOL_TYPE_UNKNOWN
    private var moved = false

    private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.BLACK
        strokeWidth = 3f
        pathEffect = DashPathEffect(floatArrayOf(16f, 10f), 0f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.DKGRAY
        textSize = 20f * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
    }

    val hasPage get() = bmp != null

    fun setPage(b: Bitmap?) {
        bmp = b
        layoutDst()
        invalidate()
    }

    private fun layoutDst() {
        val b = bmp
        if (b == null) {
            dst.setEmpty(); return
        }
        val l = (width - b.width) / 2f
        val t = (height - b.height) / 2f
        dst.set(l, t, l + b.width, t + b.height)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        layoutDst()
        listener?.onSized()
    }

    private fun boxOf(m: Mark) = RectF(
        dst.left + m.l * dst.width(), dst.top + m.t * dst.height(),
        dst.left + m.r * dst.width(), dst.top + m.b * dst.height(),
    )

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.WHITE)
        val b = bmp
        if (b == null) {
            c.drawText(emptyText, width / 2f, height / 2f, textPaint)
            return
        }
        c.drawBitmap(b, null, dst, null)
        val radius = dst.width() * Badges.RATIO
        for (m in marks) Badges.draw(c, boxOf(m), m.status, radius)
        sel?.let { c.drawRect(it, selPaint) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (bmp == null) return true
        val x = e.x
        val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                sx = x; sy = y; st = e.eventTime; moved = false; sel = null
                tool = e.getToolType(0)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                sel = null; moved = true; invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount > 1) return true
                if (!moved && hypot(x - sx, y - sy) > 14f) moved = true
                if (moved) {
                    sel = RectF(
                        max(dst.left, min(sx, x)), max(dst.top, min(sy, y)),
                        min(dst.right, max(sx, x)), min(dst.bottom, max(sy, y)),
                    )
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val dx = x - sx
                val dy = y - sy
                val quick = e.eventTime - st < 350
                val s = sel
                sel = null
                invalidate()
                if (tool == MotionEvent.TOOL_TYPE_FINGER && quick && abs(dx) > width * 0.18f && abs(dy) < abs(dx) * 0.5f) {
                    listener?.onFlip(if (dx < 0) 1 else -1)
                } else if (s != null && s.width() > 24 && s.height() > 24) {
                    listener?.onSelect(
                        (s.left - dst.left) / dst.width(), (s.top - dst.top) / dst.height(),
                        (s.right - dst.left) / dst.width(), (s.bottom - dst.top) / dst.height(),
                    )
                } else if (!moved) {
                    val radius = dst.width() * Badges.RATIO
                    val hit = marks.lastOrNull { m ->
                        val r = boxOf(m)
                        r.contains(x, y) || hypot(x - r.right, y - r.top) < radius * 1.6f
                    }
                    if (hit != null) listener?.onTapMark(hit)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                sel = null; invalidate()
            }
        }
        return true
    }
}
