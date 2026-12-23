package com.snapnote.boox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * Saved notes: each snip is a note in its own folder (files/notes/<created millis>/) with
 * clip.png (the cut-out), ink.bin (your writing) and thumb.png (for the Notes list).
 * Notes are kept until you delete them in the Notes list.
 */
object Session {
    /** Full screenshot waiting to be cropped (memory only, handed from the bubble to the crop screen). */
    @Volatile var capture: Bitmap? = null

    /** The open note's cut-out, kept in memory (a new one is written to disk in the background). */
    @Volatile private var clip: Bitmap? = null
    @Volatile private var clipId: String? = null

    /** All disk writes and deletes run here, in order. */
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var migrated = false

    class Note(val id: String, val dir: File) {
        val created: Long get() = id.toLongOrNull() ?: dir.lastModified()
        val thumb: File get() = File(dir, "thumb.png")
        val clipFile: File get() = File(dir, "clip.png")
    }

    private fun root(ctx: Context): File {
        migrate(ctx)
        return File(ctx.filesDir, "notes")
    }

    private fun dir(ctx: Context, id: String) = File(root(ctx), id)

    fun exists(ctx: Context, id: String) = dir(ctx, id).isDirectory

    /** Newest first. */
    fun list(ctx: Context): List<Note> =
        root(ctx).listFiles()?.filter { it.isDirectory }?.map { Note(it.name, it) }
            ?.sortedByDescending { it.created } ?: emptyList()

    /** The note that's open (or was open last); the newest if that one was deleted; null if there are none. */
    fun currentId(ctx: Context): String? {
        val store = Store(ctx)
        store.currentNote?.let { if (exists(ctx, it)) return it }
        return list(ctx).firstOrNull()?.id?.also { store.currentNote = it }
    }

    fun open(ctx: Context, id: String) {
        Store(ctx).currentNote = id
    }

    /** A new snip becomes a new note (older notes stay saved). Returns its id. */
    fun startNew(ctx: Context, bmp: Bitmap): String {
        val app = ctx.applicationContext
        var t = System.currentTimeMillis()
        while (dir(app, t.toString()).exists()) t++
        val id = t.toString()
        val d = dir(app, id)
        d.mkdirs()
        clip = bmp
        clipId = id
        Store(app).currentNote = id
        io.execute { writePng(bmp, d, "clip.png") }
        return id
    }

    fun loadClip(ctx: Context, id: String): Bitmap? {
        if (clipId == id) clip?.let { return it }
        val f = File(dir(ctx, id), "clip.png")
        if (!f.exists()) return null
        val b = try { BitmapFactory.decodeFile(f.path) } catch (_: Throwable) { null } ?: return null
        clip = b
        clipId = id
        return b
    }

    // Only the main thread touches this map. A quick Prev → Next must see the latest
    // writing even if a previous thumbnail or ink file is still being written.
    private val pendingInk = mutableMapOf<String, List<FloatArray>>()

    fun saveInk(ctx: Context, id: String, strokes: List<FloatArray>) {
        val app = ctx.applicationContext
        val d = dir(app, id)
        // Completed strokes never change, only their membership in the list does.
        val snapshot = ArrayList(strokes)
        pendingInk[id] = snapshot
        io.execute {
            val ok = !d.isDirectory || InkFile.save(d, snapshot)
            main.post {
                if (pendingInk[id] !== snapshot) return@post
                if (ok) pendingInk.remove(id)
                else Toast.makeText(app, "Couldn’t save writing. Check free storage.", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun loadInk(ctx: Context, id: String): List<FloatArray> {
        pendingInk[id]?.let { return it }
        return try {
            InkFile.load(dir(ctx, id))
        } catch (_: Exception) {
            Toast.makeText(ctx, "Couldn’t read the saved writing.", Toast.LENGTH_LONG).show()
            emptyList()
        }
    }

    /** Small picture of the note for the Notes list (the bitmap is recycled afterwards). */
    fun saveThumb(ctx: Context, id: String, bmp: Bitmap) {
        val d = dir(ctx, id)
        io.execute {
            writePng(bmp, d, "thumb.png")
            bmp.recycle()
        }
    }

    /** Deletes the notes, then runs [done] on the main thread. */
    fun delete(ctx: Context, ids: Collection<String>, done: () -> Unit) {
        val app = ctx.applicationContext
        val gone = ids.toSet()
        for (id in gone) pendingInk.remove(id)
        if (clipId in gone) {
            clipId = null
            clip = null
        }
        io.execute {
            for (id in gone) if (id.isNotEmpty()) try { dir(app, id).deleteRecursively() } catch (_: Throwable) {}
            main.post(done)
        }
    }

    private fun writePng(bmp: Bitmap, d: File, name: String) {
        if (!d.isDirectory) return
        try {
            val tmp = File(d, "$name.tmp")
            FileOutputStream(tmp).use { check(bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            if (!tmp.renameTo(File(d, name))) tmp.delete()
        } catch (_: Throwable) {
        }
    }

    /** Versions before the Notes list kept one note as files/clip.png + files/ink.bin: keep it as a saved note. */
    private fun migrate(ctx: Context) {
        if (migrated) return
        synchronized(this) {
            if (migrated) return
            val fd = ctx.filesDir
            val oldClip = File(fd, "clip.png")
            val oldInk = File(fd, "ink.bin")
            if (oldClip.exists() || oldInk.exists()) {
                val t = (if (oldClip.exists()) oldClip.lastModified() else oldInk.lastModified())
                    .takeIf { it > 0 } ?: System.currentTimeMillis()
                val d = File(File(fd, "notes"), t.toString())
                d.mkdirs()
                oldClip.renameTo(File(d, "clip.png"))
                oldInk.renameTo(File(d, "ink.bin"))
                Store(ctx).currentNote = t.toString()
            }
            File(fd, "clip.tmp").delete()
            File(fd, "ink.tmp").delete()
            migrated = true
        }
    }
}
