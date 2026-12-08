package com.snapnote.boox

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Shows the screenshot: drag a box (pen or finger) around the part you need. */
class CropActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shot = Session.capture
        if (shot == null) {
            finish()
            return
        }
        goFullscreen()

        val crop = CropView(this, shot) { r -> use(shot, r) }
        val bar = toolbar(
            button("✕  Cancel") { cancel() },
            button("Whole screen") { use(shot, Rect(0, 0, shot.width, shot.height)) },
            label("Drag a box around what you need", 15f).apply { setPadding(dp(6f), 0, dp(6f), 0) },
        )
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(crop, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        })
    }

    override fun onResume() {
        super.onResume()
        goFullscreen()
    }

    private fun use(shot: Bitmap, r: Rect) {
        val clip = Bitmap.createBitmap(shot, r.left, r.top, r.width(), r.height())
        Session.capture = null
        Session.startNew(this, clip)
        startActivity(Intent(this, NoteActivity::class.java))
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun cancel() {
        Session.capture = null
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = cancel()
}

/** The screenshot, fitted to the space; reports the dragged box in screenshot pixels. */
@SuppressLint("ViewConstructor")
class CropView(ctx: Context, private val shot: Bitmap, private val onPick: (Rect) -> Unit) : View(ctx) {
    private val dst = RectF()
    private var scale = 1f
    private var sel: RectF? = null
    private var sx = 0f
    private var sy = 0f

    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val frame = Paint().apply { style = Paint.Style.STROKE; color = Color.BLACK; strokeWidth = 2f }
    // White under black dashes, so the box shows on dark and light pages alike.
    private val selUnder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Color.WHITE; strokeWidth = 7f
    }
    private val selOver = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Color.BLACK; strokeWidth = 3f
        pathEffect = DashPathEffect(floatArrayOf(16f, 10f), 0f)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        scale = min(w / shot.width.toFloat(), h / shot.height.toFloat())
        val bw = shot.width * scale
        val bh = shot.height * scale
        val l = (w - bw) / 2f
        val t = (h - bh) / 2f
        dst.set(l, t, l + bw, t + bh)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.WHITE)
        c.drawBitmap(shot, null, dst, smooth)
        c.drawRect(dst, frame)
        sel?.let {
            c.drawRect(it, selUnder)
            c.drawRect(it, selOver)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x.coerceIn(dst.left, dst.right)
        val y = e.y.coerceIn(dst.top, dst.bottom)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                sx = x; sy = y; sel = null
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                sel = null; invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount > 1) return true
                sel = RectF(min(sx, x), min(sy, y), max(sx, x), max(sy, y))
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val s = sel
                if (s != null && s.width() > 24 && s.height() > 24) {
                    val l = ((s.left - dst.left) / scale).roundToInt().coerceIn(0, shot.width - 1)
                    val t = ((s.top - dst.top) / scale).roundToInt().coerceIn(0, shot.height - 1)
                    val r = ((s.right - dst.left) / scale).roundToInt().coerceIn(l + 1, shot.width)
                    val b = ((s.bottom - dst.top) / scale).roundToInt().coerceIn(t + 1, shot.height)
                    onPick(Rect(l, t, r, b))
                } else {
                    sel = null
                    invalidate()
                }
            }
        }
        return true
    }
}
