package com.snapnote.boox

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/** The floating bubble: tap = snip, hold = reopen the last note, drag = move. */
@SuppressLint("ViewConstructor")
class Bubble(ctx: Context, private val listener: Listener) : View(ctx) {
    interface Listener {
        fun onTap()
        fun onHold()
        fun onDrag(dx: Int, dy: Int)
        fun onDragEnd()
    }

    val size = ctx.dp(58f)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = ctx.dp(2f).toFloat()
    }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = ctx.dp(3f).toFloat()
        strokeCap = Paint.Cap.SQUARE
    }

    override fun onDraw(c: Canvas) {
        val r = width / 2f
        c.drawCircle(r, r, r, fill)
        c.drawCircle(r, r, r - ring.strokeWidth * 1.5f, ring)
        // Crop marks.
        val w = width.toFloat()
        fun p(vararg xy: Float) = Path().apply {
            moveTo(xy[0] * w, xy[1] * w)
            var i = 2
            while (i < xy.size) { lineTo(xy[i] * w, xy[i + 1] * w); i += 2 }
        }
        c.drawPath(p(0.40f, 0.26f, 0.40f, 0.60f, 0.74f, 0.60f), mark)
        c.drawPath(p(0.26f, 0.40f, 0.60f, 0.40f, 0.60f, 0.74f), mark)
    }

    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var held = false
    private val hold = Runnable {
        if (!dragging) {
            held = true
            listener.onHold()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY
                lastX = e.rawX; lastY = e.rawY
                dragging = false
                held = false
                postDelayed(hold, 600)
            }
            MotionEvent.ACTION_MOVE -> {
                if (held) return true
                if (!dragging && (abs(e.rawX - downX) > size / 5 || abs(e.rawY - downY) > size / 5)) {
                    dragging = true
                    removeCallbacks(hold)
                }
                if (dragging) {
                    listener.onDrag((e.rawX - lastX).toInt(), (e.rawY - lastY).toInt())
                    lastX += (e.rawX - lastX).toInt()
                    lastY += (e.rawY - lastY).toInt()
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(hold)
                when {
                    dragging -> listener.onDragEnd()
                    !held -> listener.onTap()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold)
                if (dragging) listener.onDragEnd()
            }
        }
        return true
    }
}
