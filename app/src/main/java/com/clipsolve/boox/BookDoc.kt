package com.clipsolve.boox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The open book PDF, read-only, rendered with Android's built-in PDF renderer.
 * All access is locked, so the PDF writer can close it, write the file and reopen it safely.
 */
object BookDoc {
    lateinit var app: Context

    private val lock = Any()
    private var uri: String? = null
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null

    @Volatile
    var pageCount = 0
        private set

    fun open(book: String) = synchronized(lock) {
        closeLocked()
        uri = book
        openLocked()
    }

    private fun openLocked() {
        val u = uri ?: return
        val p = app.contentResolver.openFileDescriptor(Uri.parse(u), "r")
            ?: throw IllegalStateException("Can't open file")
        pfd = p
        val r = PdfRenderer(p)
        renderer = r
        pageCount = r.pageCount
    }

    private fun closeLocked() {
        try { renderer?.close() } catch (_: Exception) {}
        try { pfd?.close() } catch (_: Exception) {}
        renderer = null
        pfd = null
    }

    private fun ensure(book: String): PdfRenderer {
        if (uri != book || renderer == null) {
            closeLocked()
            uri = book
            openLocked()
        }
        return renderer!!
    }

    /** Whole page, as large as fits inside [w] x [h]. */
    fun renderFit(book: String, index: Int, w: Int, h: Int): Bitmap = synchronized(lock) {
        ensure(book).openPage(index).use { page ->
            val s = min(w / page.width.toFloat(), h / page.height.toFloat())
            val bw = max(1, (page.width * s).roundToInt())
            val bh = max(1, (page.height * s).roundToInt())
            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            val m = Matrix().apply { postScale(s, s) }
            page.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        }
    }

    /**
     * Just the selected question, sharp. Shown at the size it would have if the page filled the
     * screen width, shrunk if it would take more than [maxH] pixels of height or [maxW] of width.
     */
    fun renderRegion(
        book: String, index: Int, l: Float, t: Float, r: Float, b: Float,
        screenW: Int, maxW: Int, maxH: Int,
    ): Bitmap = synchronized(lock) {
        ensure(book).openPage(index).use { page ->
            val pw = page.width.toFloat()
            val ph = page.height.toFloat()
            var s = screenW / pw
            val qw = (r - l) * pw
            val qh = (b - t) * ph
            if (qw * s > maxW) s = maxW / qw
            if (qh * s > maxH) s = maxH / qh
            val bw = max(1, (qw * s).roundToInt())
            val bh = max(1, (qh * s).roundToInt())
            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            val m = Matrix().apply {
                postScale(s, s)
                postTranslate(-l * pw * s, -t * ph * s)
            }
            page.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        }
    }

    /** Runs [block] (which rewrites the book file) with the renderer closed, then reopens it. */
    fun <T> replace(book: String, block: () -> T): T = synchronized(lock) {
        val mine = uri == book
        if (mine) closeLocked()
        try {
            block()
        } finally {
            if (mine) try { openLocked() } catch (_: Exception) {}
        }
    }
}
