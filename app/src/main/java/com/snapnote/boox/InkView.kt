package com.snapnote.boox

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.onyx.android.sdk.data.note.TouchPoint
import com.onyx.android.sdk.pen.RawInputCallback
import com.onyx.android.sdk.pen.TouchHelper
import com.onyx.android.sdk.pen.data.TouchPointList
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * The note: your clip at the top, then writing pages (your template PDF page, repeated) that go
 * on as far as you scroll. Swipe with a finger to scroll; reaching the end adds a new page.
 * The pen writes everywhere, also over the clip.
 *
 * On a BOOX the pen goes through the Onyx SDK, so writing is as fast as in the Notes app.
 * The eraser end of the pen removes whole strokes. Without the SDK the pen draws through normal
 * touch events (fingers always scroll).
 *
 * Strokes are stored in document coordinates: screen y + [scroll]. The view fills the screen
 * from (0,0), so screen and view coordinates are the same.
 */
@SuppressLint("ViewConstructor")
class InkView(ctx: Context, private val store: Store) : View(ctx) {
    var clip: Bitmap? = null
        set(v) { field = v; layoutClip(); ensurePages(); redrawInk(); refreshScreen() }

    /** One template page, already scaled to this view's width; one per writing page. */
    var template: Bitmap? = null
        set(v) { field = v; ensurePages(); redrawInk(); refreshScreen() }

    /** Height of the toolbar that sits over the top of this view. */
    var topInset = 0
        set(v) { if (field != v) { field = v; layoutClip(); ensurePages(); redrawInk(); invalidate() } }

    /** Clip position in document coordinates. */
    private val clipRect = RectF()
    private val clipOnScreen = RectF()
    /** Where the first writing page starts (document y). */
    private var blankTop = 0f

    /** How far the note is scrolled down, in pixels. */
    @Volatile private var scroll = 0f
    /** Writing pages that exist so far (grows when you scroll past the end). */
    private var pages = 1

    private var ink: Bitmap? = null
    private var inkCanvas: Canvas? = null
    val strokes = ArrayList<FloatArray>()
    var onInkChanged: (() -> Unit)? = null
    // Finished strokes are immutable. Reuse their bounds when scrolling and erasing long notes.
    private val bounds = java.util.IdentityHashMap<FloatArray, RectF>()
    @Volatile private var noteGeneration = 0

    private fun boundsOf(s: FloatArray): RectF = bounds.getOrPut(s) {
        val r = RectF(s[0], s[1], s[0], s[1])
        var i = 2
        while (i < s.size) {
            r.union(s[i], s[i + 1])
            i += 2
        }
        r
    }

    private var helper: TouchHelper? = null
    private var sdk = false
    private var resumed = true

    @Volatile private var offX = 0
    @Volatile private var offY = 0
    private val loc = IntArray(2)
    /** Screen areas the pen leaves alone: the toolbar, and Float AI's bubble / answer note. */
    private val toolbarArea = Rect()
    private var floatAreas: List<Rect> = emptyList()

    private val strokeWidthPx = 3f
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.BLACK
        strokeWidth = strokeWidthPx
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val frame = Paint().apply { style = Paint.Style.STROKE; color = 0xFF555555.toInt(); strokeWidth = 2f }
    private val pageBreak = Paint().apply {
        style = Paint.Style.STROKE
        color = 0xFF999999.toInt()
        strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(12f, 10f), 0f)
    }
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val margin = ctx.dp(12f).toFloat()

    /** Shows another note: its cut-out and writing, scrolled to the top. */
    fun load(newClip: Bitmap?, list: List<FloatArray>) {
        noteGeneration++
        cur = null
        bounds.clear()
        strokes.clear()
        strokes.addAll(list)
        pages = 1
        scroll = 0f
        clip = newClip // lays out, adds pages, redraws
    }

    fun setStrokes(list: List<FloatArray>) {
        noteGeneration++
        cur = null
        bounds.clear()
        strokes.clear()
        strokes.addAll(list)
        ensurePages()
        redrawInk()
        refreshScreen()
    }

    // ---------- layout & pages ----------

    /** Clip centred under the toolbar, never enlarged, at most ~55% of the screen height. */
    private fun layoutClip() {
        val b = clip
        if (b == null || width <= 0 || height <= 0) {
            clipRect.setEmpty()
            blankTop = topInset.toFloat()
            return
        }
        val maxW = width - 2 * margin
        val maxH = (height - topInset) * 0.55f
        val s = min(1f, min(maxW / b.width, maxH / b.height))
        val w = b.width * s
        val h = b.height * s
        val l = (width - w) / 2f
        val t = topInset + margin
        clipRect.set(l, t, l + w, t + h)
        blankTop = clipRect.bottom + margin
    }

    /** Height of one writing page: the template page, or one screen without a template. */
    private fun pageH(): Float {
        val t = template
        if (t != null && t.height > 0) return t.height.toFloat()
        return max(1f, (height - topInset).toFloat())
    }

    private fun docBottom() = blankTop + pageH() * pages
    private fun maxScroll() = max(0f, docBottom() - height)

    /** Enough pages for all the writing and to fill the screen; keeps the scroll in range. */
    private fun ensurePages() {
        if (height <= 0) return
        val ph = pageH()
        var maxY = 0f
        for (s in strokes) maxY = max(maxY, boundsOf(s).bottom)
        var need = 1
        if (maxY > blankTop) need = ((maxY - blankTop) / ph).toInt() + 1
        need = max(need, ceil((height - blankTop) / ph).toInt())
        pages = max(pages, need)
        scroll = scroll.coerceIn(0f, maxScroll())
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w <= 0 || h <= 0) return
        ink = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { inkCanvas = Canvas(it) }
        layoutClip()
        ensurePages()
        redrawInk()
    }

    // ---------- drawing ----------

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.WHITE)
        drawPaper(c, scroll, height, breaks = true)
        ink?.let { c.drawBitmap(it, 0f, 0f, null) }
    }

    /** The template pages (and page breaks) and the clip, with document y [top] at canvas y 0. */
    private fun drawPaper(c: Canvas, top: Float, h: Int, breaks: Boolean) {
        val ph = pageH()
        val pageTop = blankTop - top // canvas y of the first writing page
        // First page that reaches the canvas.
        val first = max(0, ((0f - pageTop) / ph).toInt())
        val t = template
        if (t != null && t.height > 0) {
            c.save()
            c.clipRect(0f, max(0f, pageTop), width.toFloat(), h.toFloat())
            var k = first
            while (k < pages) {
                val y = pageTop + k * ph
                if (y > h) break
                c.drawBitmap(t, 0f, y, null)
                k++
            }
            c.restore()
        }
        if (breaks) {
            var k = max(1, first)
            while (k < pages) {
                val y = pageTop + k * ph
                if (y > h) break
                if (y >= 0) c.drawLine(0f, y, width.toFloat(), y, pageBreak)
                k++
            }
        }
        clip?.let {
            clipOnScreen.set(clipRect)
            clipOnScreen.offset(0f, -top)
            if (clipOnScreen.bottom > 0 && clipOnScreen.top < h) {
                c.drawBitmap(it, null, clipOnScreen, smooth)
                c.drawRect(clipOnScreen.left - 1, clipOnScreen.top - 1, clipOnScreen.right + 1, clipOnScreen.bottom + 1, frame)
            }
        }
    }

    // ---------- export (Ask AI) ----------

    /** Stable ink and page boundaries for one share, even while the user keeps writing. */
    class Export(val count: Int, val render: (Int) -> Bitmap?)

    private fun writingBottom(): Float {
        var bottom = if (clip != null) clipRect.bottom else blankTop
        for (s in strokes) bottom = max(bottom, boundsOf(s).bottom)
        return bottom + 2 * margin
    }

    fun prepareExport(): Export? {
        if (strokes.isEmpty() || width <= 0 || height <= topInset) return null
        val start = topInset.toFloat()
        val end = writingBottom()
        val sliceH = height - topInset
        val generation = noteGeneration
        val w = width
        val paper = template
        val snapshot = ArrayList(strokes)
        val count = min(8, max(1, ceil((end - start) / sliceH).toInt()))
        return Export(count) { i ->
            if (generation != noteGeneration || w != width || paper !== template ||
                start != topInset.toFloat() || sliceH != height - topInset) return@Export null
            val y0 = start + i * sliceH
            val h = max(1, min(sliceH.toFloat(), end - y0).toInt())
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            c.drawColor(Color.WHITE)
            drawPaper(c, y0, h, breaks = false)
            c.translate(0f, -y0)
            for (s in snapshot) if (visible(s, y0, h)) drawStroke(c, s)
            b
        }
    }

    /**
     * Small picture of the note's top (cut-out and the start of the writing), [tw] pixels wide,
     * at most 4:3 tall, for the Notes list. Null before the first layout.
     */
    fun renderThumb(tw: Int): Bitmap? {
        if (width <= 0 || height <= 0 || tw <= 0) return null
        val exportTop = topInset.toFloat()
        val h = min(min(height - exportTop, writingBottom() - exportTop), width * 4f / 3f).coerceAtLeast(1f)
        val s = tw.toFloat() / width
        val b = Bitmap.createBitmap(tw, max(1, (h * s).toInt()), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.WHITE)
        c.scale(s, s)
        drawPaper(c, exportTop, h.toInt(), breaks = false)
        c.translate(0f, -exportTop)
        for (st in strokes) if (visible(st, exportTop, h.toInt())) drawStroke(c, st)
        return b
    }

    fun redraw() = refreshScreen()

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

    private fun visible(s: FloatArray, top: Float, h: Int): Boolean {
        val r = boundsOf(s)
        return r.top <= top + h + strokeWidthPx && r.bottom >= top - strokeWidthPx
    }

    /** Re-renders the visible strokes into the ink layer (after scrolling, erasing, undo…). */
    private fun redrawInk() {
        val b = ink ?: return
        b.eraseColor(Color.TRANSPARENT)
        val c = inkCanvas ?: return
        c.save()
        c.translate(0f, -scroll)
        for (s in strokes) if (visible(s, scroll, height)) drawStroke(c, s)
        c.restore()
    }

    private fun addStroke(s: FloatArray) {
        strokes += s
        onInkChanged?.invoke()
        inkCanvas?.let {
            it.save()
            it.translate(0f, -scroll)
            drawStroke(it, s)
            it.restore()
        }
        invalidate()
    }

    private fun eraseAlong(pts: FloatArray) {
        val r2 = 20f * 20f
        if (pts.size < 2) return
        val area = RectF(pts[0], pts[1], pts[0], pts[1])
        for (i in 2 until pts.size step 2) area.union(pts[i], pts[i + 1])
        area.inset(-20f, -20f)
        val gone = strokes.removeAll { s ->
            val box = boundsOf(s)
            if (box.right < area.left || box.left > area.right ||
                box.bottom < area.top || box.top > area.bottom) return@removeAll false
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
            if (hit) bounds.remove(s)
            hit
        }
        if (gone) {
            onInkChanged?.invoke()
            redrawInk()
            refreshScreen()
        }
    }

    fun undo() {
        if (strokes.isEmpty()) return
        bounds.remove(strokes.removeAt(strokes.size - 1))
        onInkChanged?.invoke()
        redrawInk()
        refreshScreen()
    }

    /** Removes all writing and the extra pages. */
    fun clear() {
        noteGeneration++
        cur = null
        bounds.clear()
        strokes.clear()
        onInkChanged?.invoke()
        pages = 1
        scroll = 0f
        ensurePages()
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
                try { if (resumed && !scrolling && h === helper) h.setRawDrawingRenderEnabled(true) } catch (_: Throwable) {}
            }, 120)
        } else {
            invalidate()
        }
    }

    // ---------- finger scrolling ----------

    private var scrolling = false
    private var downY = 0f
    private var lastY = 0f
    private val slop = ctx.dp(8f)

    private fun scrollTouch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = e.y
                lastY = e.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount > 1) return
                if (!scrolling && abs(e.y - downY) > slop) {
                    scrolling = true
                    lastY = e.y
                    // Keep the fast-pen layer out of the way while the page moves.
                    try {
                        helper?.setRawDrawingRenderEnabled(false)
                        helper?.setRawDrawingEnabled(false)
                    } catch (_: Throwable) {}
                }
                if (scrolling) {
                    scrollDoc(lastY - e.y)
                    lastY = e.y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (scrolling) {
                    scrolling = false
                    redrawInk()
                    invalidate()
                    val h = helper
                    postDelayed({
                        try {
                            if (resumed && !scrolling && h != null && h === helper) {
                                h.setRawDrawingEnabled(true)
                                h.setRawDrawingRenderEnabled(true)
                            }
                        } catch (_: Throwable) {}
                    }, 150)
                }
            }
        }
    }

    private fun scrollDoc(dy: Float) {
        var target = scroll + dy
        // Past the end: add a new page with the same template.
        if (target > maxScroll() && dy > 0) {
            pages++
        }
        target = target.coerceIn(0f, maxScroll())
        if (target == scroll) return
        scroll = target
        redrawInk()
        invalidate()
    }

    // ---------- Onyx fast pen ----------

    private fun toLocal(list: TouchPointList): FloatArray {
        val pts = list.points ?: return FloatArray(0)
        val out = FloatArray(pts.size * 2)
        var i = 0
        val left = offX
        val top = offY
        val offset = scroll
        for (p in pts) {
            if (p == null) continue
            out[i++] = p.x - left
            out[i++] = p.y - top + offset
        }
        return if (i == out.size) out else out.copyOf(i)
    }

    // The SDK can pass null points and calls these on its own thread: never let one throw.
    private val callback = object : RawInputCallback() {
        override fun onBeginRawDrawing(b: Boolean, p: TouchPoint?) {}
        override fun onEndRawDrawing(b: Boolean, p: TouchPoint?) {}
        override fun onRawDrawingTouchPointMoveReceived(p: TouchPoint?) {}
        override fun onRawDrawingTouchPointListReceived(list: TouchPointList?) {
            try {
                val generation = noteGeneration
                val s = toLocal(list ?: return)
                if (s.isNotEmpty()) post { if (resumed && generation == noteGeneration) addStroke(s) }
            } catch (_: Throwable) {
            }
        }

        override fun onBeginRawErasing(b: Boolean, p: TouchPoint?) {}
        override fun onEndRawErasing(b: Boolean, p: TouchPoint?) {}
        override fun onRawErasingTouchPointMoveReceived(p: TouchPoint?) {}
        override fun onRawErasingTouchPointListReceived(list: TouchPointList?) {
            try {
                val generation = noteGeneration
                val s = toLocal(list ?: return)
                if (s.isNotEmpty()) post { if (resumed && generation == noteGeneration) eraseAlong(s) }
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Sets up (or updates) the fast pen for this view's area, minus [exclude] (the toolbar) and a
     * thin strip at the bottom for the system gesture. Order of calls: bind the view, set the
     * area, open, enable.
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
        val limit = Rect(0, 0, width, height - context.dp(24f))
        toolbarArea.set(exclude)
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
            h.setExcludeRect(excludes())
            h.openRawDrawing()
            try { h.setStrokeWidth(strokeWidthPx) } catch (_: Throwable) {}
            h.setRawDrawingRenderEnabled(true)
            h.setRawDrawingEnabled(resumed && !scrolling)
            sdk = true
        } catch (_: Throwable) {
            try { helper?.closeRawDrawing() } catch (_: Throwable) {}
            helper = null
            sdk = false
            store.penRunning = false
        }
    }

    /** The areas the pen leaves alone, in this view's coordinates. */
    private fun excludes(): MutableList<Rect> =
        (listOf(toolbarArea) + floatAreas).map { Rect(it).apply { offset(-offX, -offY) } }.toMutableList()

    /** Float AI's bubble / answer note came, moved or went (screen coordinates): leave those spots to it. */
    fun setFloatExcludes(rects: List<Rect>) {
        floatAreas = rects.map { Rect(it) }
        val h = helper ?: return
        try {
            h.setRawDrawingEnabled(false)
            h.setExcludeRect(excludes())
            h.setRawDrawingEnabled(resumed && !scrolling)
        } catch (_: Throwable) {
        }
    }

    fun resumeDrawing() {
        resumed = true
        if (helper != null) store.penRunning = true
        if (!scrolling) try {
            helper?.setRawDrawingEnabled(true)
            helper?.setRawDrawingRenderEnabled(true)
        } catch (_: Throwable) {}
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

    // ---------- touch: fingers scroll; the pen draws when the fast pen isn't running ----------

    private var cur: ArrayList<Float>? = null
    private var erasing = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val tool = e.getToolType(0)
        val isPen = tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER
        if (!isPen) {
            scrollTouch(e)
            return true
        }
        if (sdk) return true // the Onyx SDK handles the pen
        val x = e.x
        val y = e.y + scroll
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                erasing = tool == MotionEvent.TOOL_TYPE_ERASER ||
                    (e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
                cur = arrayListOf(x, y)
            }
            MotionEvent.ACTION_MOVE -> {
                val c = cur ?: return true
                val start = c.size
                for (h in 0 until e.historySize) { c += e.getHistoricalX(h); c += e.getHistoricalY(h) + scroll }
                c += x; c += y
                if (erasing) {
                    eraseAlong(c.subList(maxOf(0, start - 2), c.size).toFloatArray())
                } else {
                    val canvas = inkCanvas
                    if (canvas != null) {
                        var i = maxOf(2, start)
                        while (i < c.size - 1) {
                            canvas.drawLine(c[i - 2], c[i - 1] - scroll, c[i], c[i + 1] - scroll, pen); i += 2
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
                    onInkChanged?.invoke()
                    redrawInk()
                    invalidate()
                }
            }
        }
        return true
    }
}
