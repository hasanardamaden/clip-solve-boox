package com.clipsolve.boox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import com.onyx.android.sdk.data.note.TouchPoint
import com.onyx.android.sdk.pen.RawInputCallback
import com.onyx.android.sdk.pen.TouchHelper
import com.onyx.android.sdk.pen.data.TouchPointList

/**
 * The solving paper: your background PDF (or a plain grid), the question on top, and your ink.
 *
 * On a BOOX the pen goes through the Onyx SDK, so writing is as fast as in the Notes app.
 * The eraser end of the pen removes whole strokes. Ink is scratch: it is not saved.
 * If the SDK isn't available (not a BOOX), it falls back to normal touch drawing.
 *
 * This view fills the whole screen from (0,0), so screen and view coordinates are the same.
 */
class InkView(ctx: Context, private val store: Store) : View(ctx) {
    var question: Bitmap? = null
        set(v) { field = v; refreshScreen() }

    /** Height of the toolbar that sits over the top of this view. */
    var topInset = 0
        set(v) { field = v; invalidate() }

    private var bg: Bitmap? = null
    private var ink: Bitmap? = null
    private var inkCanvas: Canvas? = null
    private val strokes = ArrayList<FloatArray>()

    private var helper: TouchHelper? = null
    private var sdk = false
    private var resumed = true

    @Volatile private var offX = 0
    @Volatile private var offY = 0
    private val loc = IntArray(2)

    private val strokeWidthPx = 3f
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.BLACK
        strokeWidth = strokeWidthPx
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val grid = Paint().apply { color = 0xFFC8C8C8.toInt(); strokeWidth = 1f }
    private val frame = Paint().apply { style = Paint.Style.STROKE; color = 0xFF555555.toInt(); strokeWidth = 2f }
    private val margin = ctx.dp(20f).toFloat()

    fun setBackgroundBitmap(b: Bitmap?) {
        bg = b
        refreshScreen()
    }

    val usingFastPen get() = sdk

    // ---------- drawing ----------

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w <= 0 || h <= 0) return
        ink = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { inkCanvas = Canvas(it) }
        redrawInk()
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.WHITE)
        val b = bg
        if (b != null) c.drawBitmap(b, 0f, 0f, null) else drawGrid(c)
        question?.let {
            val x = margin
            val y = topInset + margin
            c.drawBitmap(it, x, y, null)
            c.drawRect(x - 1, y - 1, x + it.width + 1, y + it.height + 1, frame)
        }
        ink?.let { c.drawBitmap(it, 0f, 0f, null) }
    }

    private fun drawGrid(c: Canvas) {
        val step = resources.displayMetrics.xdpi / 25.4f * 5f // 5 mm squares
        var x = 0f
        while (x < width) { c.drawLine(x, 0f, x, height.toFloat(), grid); x += step }
        var y = topInset.toFloat()
        while (y < height) { c.drawLine(0f, y, width.toFloat(), y, grid); y += step }
    }

    private fun drawStroke(c: Canvas, s: FloatArray) {
        if (s.size < 2) return
        if (s.size < 4) {
            c.drawPoint(s[0], s[1], pen); return
        }
        val p = Path()
        p.moveTo(s[0], s[1])
        var i = 2
        while (i < s.size - 2) {
            p.quadTo(s[i], s[i + 1], (s[i] + s[i + 2]) / 2, (s[i + 1] + s[i + 3]) / 2)
            i += 2
        }
        p.lineTo(s[s.size - 2], s[s.size - 1])
        c.drawPath(p, pen)
    }

    private fun redrawInk() {
        val b = ink ?: return
        b.eraseColor(Color.TRANSPARENT)
        val c = inkCanvas ?: return
        for (s in strokes) drawStroke(c, s)
    }

    private fun addStroke(s: FloatArray) {
        strokes += s
        inkCanvas?.let { drawStroke(it, s) }
        invalidate()
    }

    private fun eraseAlong(pts: FloatArray) {
        val r2 = 20f * 20f
        val gone = strokes.removeAll { s ->
            var hit = false
            var i = 0
            outer@ while (i < pts.size - 1) {
                var j = 0
                while (j < s.size - 1) {
                    val dx = s[j] - pts[i]
                    val dy = s[j + 1] - pts[i + 1]
                    if (dx * dx + dy * dy < r2) { hit = true; break@outer }
                    j += 2
                }
                i += 2
            }
            hit
        }
        if (gone) {
            redrawInk()
            refreshScreen()
        }
    }

    fun clear() {
        strokes.clear()
        redrawInk()
        refreshScreen()
    }

    /** Repaints and clears what the fast-pen layer drew on top of the screen. */
    private fun refreshScreen() {
        val h = helper
        if (h != null && sdk) {
            try { h.setRawDrawingRenderEnabled(false) } catch (_: Throwable) {}
            invalidate()
            postDelayed({
                try { if (resumed) h.setRawDrawingRenderEnabled(true) } catch (_: Throwable) {}
            }, 120)
        } else {
            invalidate()
        }
    }

    // ---------- Onyx fast pen ----------

    private fun toLocal(list: TouchPointList): FloatArray {
        val pts = list.points ?: return FloatArray(0)
        val out = ArrayList<Float>(pts.size * 2)
        for (p in pts) {
            if (p == null) continue
            out += p.x - offX
            out += p.y - offY
        }
        return out.toFloatArray()
    }

    // The SDK can pass null points and calls these on its own thread: never let one throw.
    private val callback = object : RawInputCallback() {
        override fun onBeginRawDrawing(b: Boolean, p: TouchPoint?) {}
        override fun onEndRawDrawing(b: Boolean, p: TouchPoint?) {}
        override fun onRawDrawingTouchPointMoveReceived(p: TouchPoint?) {}
        override fun onRawDrawingTouchPointListReceived(list: TouchPointList?) {
            try {
                val s = toLocal(list ?: return)
                if (s.isNotEmpty()) post { addStroke(s) }
            } catch (_: Throwable) {
            }
        }

        override fun onBeginRawErasing(b: Boolean, p: TouchPoint?) {}
        override fun onEndRawErasing(b: Boolean, p: TouchPoint?) {}
        override fun onRawErasingTouchPointMoveReceived(p: TouchPoint?) {}
        override fun onRawErasingTouchPointListReceived(list: TouchPointList?) {
            try {
                val s = toLocal(list ?: return)
                if (s.isNotEmpty()) post { eraseAlong(s) }
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Sets up (or updates) the fast pen for this view's area, minus [exclude] (the toolbar) and a
     * thin strip at the bottom for the system gesture. Same order of calls as the Notable app:
     * bind the view, set the area, open, enable.
     */
    fun configure(exclude: Rect) {
        if (!store.fastPen) {
            sdk = false
            return
        }
        if (width <= 0 || height <= 0) return
        getLocationOnScreen(loc)
        offX = loc[0]
        offY = loc[1]
        // The view starts at the top-left of the screen, so view and screen coordinates match.
        val limit = Rect(0, 0, width, height - context.dp(24f))
        val ex = Rect(exclude).apply { offset(-offX, -offY) }
        try {
            store.penRunning = true
            val existing = helper
            val h: TouchHelper
            if (existing == null) {
                h = TouchHelper.create(this, callback)
                helper = h
            } else {
                h = existing
                h.setRawDrawingEnabled(false)
                h.closeRawDrawing()
                h.bindHostView(this, callback)
            }
            h.setLimitRect(mutableListOf(limit))
            h.setExcludeRect(mutableListOf(ex))
            h.openRawDrawing()
            try { h.setStrokeWidth(strokeWidthPx) } catch (_: Throwable) {}
            h.setRawDrawingRenderEnabled(true)
            h.setRawDrawingEnabled(resumed)
            sdk = true
        } catch (_: Throwable) {
            try { helper?.closeRawDrawing() } catch (_: Throwable) {}
            helper = null
            sdk = false
            store.penRunning = false
        }
    }

    fun resumeDrawing() {
        resumed = true
        if (helper != null) store.penRunning = true
        try { helper?.setRawDrawingEnabled(true) } catch (_: Throwable) {}
    }

    fun pauseDrawing() {
        resumed = false
        try { helper?.setRawDrawingEnabled(false) } catch (_: Throwable) {}
        store.penRunning = false
    }

    override fun onDetachedFromWindow() {
        try {
            helper?.setRawDrawingEnabled(false)
            helper?.closeRawDrawing()
        } catch (_: Throwable) {
        }
        helper = null
        sdk = false
        store.penRunning = false
        super.onDetachedFromWindow()
    }

    // ---------- fallback: normal touch drawing (non-BOOX devices) ----------

    private var cur: ArrayList<Float>? = null
    private var erasing = false

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (sdk) return true // the SDK handles the pen; ignore fingers on the paper
        if (e.y < topInset) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                erasing = e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER ||
                    (e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
                cur = arrayListOf(e.x, e.y)
            }
            MotionEvent.ACTION_MOVE -> {
                val c = cur ?: return true
                val start = c.size
                for (h in 0 until e.historySize) { c += e.getHistoricalX(h); c += e.getHistoricalY(h) }
                c += e.x; c += e.y
                if (erasing) {
                    eraseAlong(c.subList(maxOf(0, start - 2), c.size).toFloatArray())
                } else {
                    val canvas = inkCanvas
                    if (canvas != null) {
                        var i = maxOf(2, start)
                        while (i < c.size - 1) {
                            canvas.drawLine(c[i - 2], c[i - 1], c[i], c[i + 1], pen); i += 2
                        }
                    }
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val c = cur
                cur = null
                if (c != null && !erasing) {
                    strokes += c.toFloatArray()
                    redrawInk()
                    invalidate()
                }
            }
        }
        return true
    }
}
