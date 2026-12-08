package com.snapnote.boox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * The one current note: the cut-out screenshot and your writing under it.
 * Both are kept in the app's own storage until the next snip replaces them.
 */
object Session {
    /** Full screenshot waiting to be cropped (memory only, handed from the bubble to the crop screen). */
    @Volatile var capture: Bitmap? = null

    @Volatile private var clip: Bitmap? = null
    private val io = Executors.newSingleThreadExecutor()

    private fun clipFile(ctx: Context) = File(ctx.filesDir, "clip.png")
    private fun inkFile(ctx: Context) = File(ctx.filesDir, "ink.bin")

    /** A new snip: the old clip and the old writing are deleted. */
    fun startNew(ctx: Context, bmp: Bitmap) {
        val app = ctx.applicationContext
        clip = bmp
        inkFile(app).delete()
        clipFile(app).delete()
        io.execute {
            try {
                val tmp = File(app.filesDir, "clip.tmp")
                FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                // Only keep it if this is still the current clip.
                if (clip === bmp) tmp.renameTo(clipFile(app)) else tmp.delete()
            } catch (_: Throwable) {
            }
        }
    }

    fun loadClip(ctx: Context): Bitmap? {
        clip?.let { return it }
        val f = clipFile(ctx)
        if (!f.exists()) return null
        return try { BitmapFactory.decodeFile(f.path) } catch (_: Throwable) { null }?.also { clip = it }
    }

    fun saveInk(ctx: Context, strokes: List<FloatArray>) {
        try {
            val tmp = File(ctx.filesDir, "ink.tmp")
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmp))).use { out ->
                out.writeInt(strokes.size)
                for (s in strokes) {
                    out.writeInt(s.size)
                    for (v in s) out.writeFloat(v)
                }
            }
            tmp.renameTo(inkFile(ctx))
        } catch (_: Throwable) {
        }
    }

    fun loadInk(ctx: Context): List<FloatArray> {
        val f = inkFile(ctx)
        if (!f.exists()) return emptyList()
        return try {
            DataInputStream(BufferedInputStream(FileInputStream(f))).use { inp ->
                val n = inp.readInt()
                List(n) { FloatArray(inp.readInt()) { inp.readFloat() } }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }
}
