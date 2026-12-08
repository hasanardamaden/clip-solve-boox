package com.clipsolve.boox

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * Writes the marks into the book PDF in the background.
 *
 * Safety: the book is copied, changed and checked in the app's own folder first; only a file that
 * re-reads correctly is written back. The first time a book is changed, an untouched copy of the
 * original is kept in Android/data/com.clipsolve.boox/files/backups.
 */
class BookSync(
    private val ctx: Context,
    private val store: Store,
    private val onMessage: (String) -> Unit,
) {
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val pending = LinkedHashSet<String>()
    private val run = Runnable {
        val books = synchronized(pending) { pending.toList().also { pending.clear() } }
        for (b in books) exec.execute { write(b) }
    }

    fun request(book: String) {
        synchronized(pending) { pending += book }
        main.removeCallbacks(run)
        main.postDelayed(run, 1200)
    }

    fun flush() {
        main.removeCallbacks(run)
        run.run()
    }

    private fun post(msg: String) = main.post { onMessage(msg) }

    private fun copyIn(uri: Uri, dest: File) {
        ctx.contentResolver.openInputStream(uri)!!.use { input ->
            FileOutputStream(dest).use { input.copyTo(it, 1 shl 16) }
        }
    }

    /** Reads the marks already stored in the PDF (for example from an earlier install). */
    fun readFromPdf(book: String, done: (List<Mark>?) -> Unit) {
        exec.execute {
            val result = try {
                val f = File(ctx.cacheDir, "read.pdf")
                copyIn(Uri.parse(book), f)
                PdfMarks.read(f).also { f.delete() }
            } catch (_: Exception) {
                null
            }
            main.post { done(result) }
        }
    }

    private fun save(work: File, out: File, marks: List<Mark>, incremental: Boolean): Boolean {
        out.delete()
        PDDocument.load(work, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            val want = PdfMarks.expected(marks, doc.numberOfPages)
            if (!PdfMarks.apply(doc, marks)) return false
            FileOutputStream(out).use { os -> if (incremental) doc.saveIncremental(os) else doc.save(os) }
            if (PdfMarks.encodedIn(out) != want) throw IllegalStateException("check failed")
        }
        return true
    }

    private fun write(book: String) {
        val uri = Uri.parse(book)
        val marks = store.marks(book)
        val work = File(ctx.cacheDir, "work.pdf")
        val out = File(ctx.cacheDir, "out.pdf")
        try {
            post("Saving marks into the PDF…")
            copyIn(uri, work)
            backupOnce(book, work)

            val changed = try {
                save(work, out, marks, incremental = true)
            } catch (_: Exception) {
                save(work, out, marks, incremental = false)
            }
            if (!changed) {
                post("")
                return
            }

            BookDoc.replace(book) {
                val os = try {
                    ctx.contentResolver.openOutputStream(uri, "wt")
                } catch (_: Exception) {
                    ctx.contentResolver.openOutputStream(uri, "rwt")
                } ?: throw IllegalStateException("no output")
                os.use { o -> out.inputStream().use { it.copyTo(o, 1 shl 16) } }
            }
            post("Marks saved in the PDF")
        } catch (_: SecurityException) {
            post("This PDF can't be changed here (no write permission). Marks are kept in the app.")
        } catch (e: Exception) {
            post("Couldn't save marks into the PDF (${e.javaClass.simpleName}). Marks are kept in the app.")
        } finally {
            work.delete()
            out.delete()
        }
    }

    private fun backupOnce(book: String, work: File) {
        try {
            val dir = ctx.getExternalFilesDir("backups") ?: return
            dir.mkdirs()
            val name = (store.bookName(book) ?: "book").replace(Regex("[^A-Za-z0-9._ -]"), "_")
            val dest = File(dir, "${name.removeSuffix(".pdf")} (original).pdf")
            if (dest.exists()) return
            if (dir.usableSpace < work.length() * 3) return
            work.copyTo(dest)
        } catch (_: Exception) {
        }
    }
}
