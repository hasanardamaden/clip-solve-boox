package com.snapnote.boox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The writing paper: a page of a PDF you pick. The PDF is copied into the app once, so it is
 * remembered (even if the original is moved or deleted) and your original file is never changed.
 */
object Template {
    private fun file(ctx: Context) = File(ctx.filesDir, "template.pdf")

    fun exists(ctx: Context) = file(ctx).exists()

    /** Copies the PDF in and returns its page count. Throws if it isn't a readable PDF. */
    fun import(ctx: Context, uri: Uri): Int {
        val tmp = File(ctx.filesDir, "template.tmp")
        ctx.contentResolver.openInputStream(uri)?.use { inp ->
            FileOutputStream(tmp).use { inp.copyTo(it) }
        } ?: throw IllegalStateException("Can't open file")
        val pages = try {
            pageCount(tmp)
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
        if (pages < 1) {
            tmp.delete()
            throw IllegalStateException("Empty PDF")
        }
        if (!tmp.renameTo(file(ctx))) {
            tmp.copyTo(file(ctx), overwrite = true)
            tmp.delete()
        }
        return pages
    }

    fun remove(ctx: Context) {
        file(ctx).delete()
    }

    fun pageCount(ctx: Context): Int = try { pageCount(file(ctx)) } catch (_: Throwable) { 0 }

    private fun pageCount(f: File): Int =
        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { it.pageCount }
        }

    /** The page scaled to [width] pixels wide, or null if there's no template. */
    fun render(ctx: Context, page: Int, width: Int): Bitmap? {
        val f = file(ctx)
        if (!f.exists() || width <= 0) return null
        return try {
            ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { r ->
                    r.openPage(page.coerceIn(0, r.pageCount - 1)).use { p ->
                        val s = width / p.width.toFloat()
                        val h = max(1, (p.height * s).roundToInt())
                        val bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        p.render(bmp, null, Matrix().apply { postScale(s, s) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        } catch (_: Throwable) {
            null
        }
    }
}
