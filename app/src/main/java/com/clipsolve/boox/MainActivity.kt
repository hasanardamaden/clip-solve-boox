package com.clipsolve.boox

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/** The book screen: read the PDF, draw a box around a question, see the marks. */
class MainActivity : Activity(), PageView.Listener {
    companion object {
        private const val REQ_BOOK = 1
        private const val REQ_BG = 2
        private const val REQ_SOLVE = 3
    }

    private lateinit var store: Store
    private lateinit var sync: BookSync
    private lateinit var pageView: PageView
    private lateinit var info: TextView
    private lateinit var pageLabel: TextView

    private val render = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var renderSeq = 0

    private var book: String? = null
    private var page = 0
    private var marks = mutableListOf<Mark>()
    private var syncMsg = ""
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BookDoc.app = applicationContext
        store = Store(this)
        sync = BookSync(this, store) { msg -> syncMsg = msg; updateInfo() }
        window.decorView.setBackgroundColor(Color.WHITE)

        pageLabel = button("– / –") { jumpDialog() }
        val bar = toolbar(
            button("Open book") { pickPdf(REQ_BOOK, write = true) },
            button("Background") { pickPdf(REQ_BG, write = false) },
            button("  ‹  ") { go(-1) },
            pageLabel,
            button("  ›  ") { go(1) },
        )
        info = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.BLACK)
            setPadding(dp(14f), 0, dp(14f), dp(8f))
        }
        pageView = PageView(this).also { it.listener = this }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(info, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(View(this@MainActivity).apply { setBackgroundColor(Color.BLACK) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f)))
            addView(pageView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(root)

        val last = store.lastBook
        if (last != null) openBook(last) else updateInfo()
    }

    // ---------- book ----------

    private fun pickPdf(req: Int, write: Boolean) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
            var flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            if (write) flags = flags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            addFlags(flags)
        }
        try {
            startActivityForResult(i, req)
        } catch (_: Exception) {
            syncMsg = "No file picker found on this device."
            updateInfo()
        }
    }

    private fun openBook(b: String) {
        try {
            BookDoc.open(b)
        } catch (_: Exception) {
            book = null
            pageView.setPage(null)
            syncMsg = "Couldn't open the last book. Tap Open book to pick it again."
            updateInfo()
            return
        }
        book = b
        store.lastBook = b
        page = store.lastPage(b).coerceIn(0, maxOf(0, BookDoc.pageCount - 1))
        marks = store.marks(b)
        syncMsg = ""
        renderPage()
        updateInfo()

        // Marks already inside the PDF (from before, or another install) are shown too.
        sync.readFromPdf(b) { fromPdf ->
            if (book != b || fromPdf == null) return@readFromPdf
            val local = store.marks(b)
            val merged = LinkedHashMap<String, Mark>()
            fromPdf.forEach { merged[it.id] = it }
            local.forEach { merged[it.id] = it }
            val pdfCodes = fromPdf.map { PdfMarks.encode(it) }.toSet()
            val needsWrite = local.any { PdfMarks.encode(it) !in pdfCodes }
            marks = merged.values.toMutableList()
            store.saveMarks(b, marks)
            pageView.marks = marks.filter { it.page == page }
            if (needsWrite) sync.request(b)
        }
    }

    private fun renderPage() {
        val b = book ?: return
        val w = pageView.width
        val h = pageView.height
        pageLabel.text = "${page + 1} / ${BookDoc.pageCount}"
        pageView.marks = marks.filter { it.page == page }
        store.setLastPage(b, page)
        if (w == 0 || h == 0) return
        val seq = ++renderSeq
        val p = page
        render.execute {
            val bmp: Bitmap? = try {
                BookDoc.renderFit(b, p, w, h)
            } catch (_: Exception) {
                null
            }
            main.post {
                if (seq == renderSeq) {
                    if (bmp == null) pageView.emptyText = "This page couldn't be shown."
                    pageView.setPage(bmp)
                }
            }
        }
    }

    private fun go(delta: Int) {
        if (book == null) return
        val n = (page + delta).coerceIn(0, maxOf(0, BookDoc.pageCount - 1))
        if (n != page) {
            page = n
            renderPage()
        }
    }

    private fun jumpDialog() {
        if (book == null) return
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "1 – ${BookDoc.pageCount}"
            textSize = 20f
        }
        AlertDialog.Builder(this)
            .setTitle("Go to page")
            .setView(input)
            .setPositiveButton("Go") { _, _ ->
                input.text.toString().toIntOrNull()?.let { go(it - 1 - page) }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun updateInfo() {
        val b = book
        val parts = mutableListOf<String>()
        parts += if (b == null) "No book open" else (store.bookName(b) ?: "Book")
        parts += "Background: " + (store.backgroundName ?: "plain grid")
        if (syncMsg.isNotEmpty()) parts += syncMsg
        else if (b != null) parts += "Drag a box around a question · tap a marked box to reopen it · swipe sideways to turn pages"
        info.text = parts.joinToString("  ·  ")
    }

    // ---------- PageView.Listener ----------

    override fun onSized() = renderPage()

    override fun onFlip(dir: Int) = go(dir)

    override fun onSelect(l: Float, t: Float, r: Float, b: Float) = openSolve(null, page, l, t, r, b, null)

    override fun onTapMark(m: Mark) = openSolve(m.id, m.page, m.l, m.t, m.r, m.b, m.status)

    private fun openSolve(id: String?, p: Int, l: Float, t: Float, r: Float, b: Float, status: Status?) {
        val bk = book ?: return
        if (busy) return
        busy = true
        render.execute {
            val f = File(cacheDir, "question.png")
            val ok = try {
                val dm = resources.displayMetrics
                val bmp = BookDoc.renderRegion(
                    bk, p, l, t, r, b,
                    screenW = dm.widthPixels,
                    maxW = dm.widthPixels - dp(48f),
                    maxH = (dm.heightPixels * 0.42f).toInt(),
                )
                FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                true
            } catch (_: Exception) {
                false
            }
            main.post {
                busy = false
                if (!ok) {
                    syncMsg = "Couldn't cut out that question."
                    updateInfo()
                    return@post
                }
                val i = Intent(this, SolveActivity::class.java)
                    .putExtra("book", bk).putExtra("page", p)
                    .putExtra("l", l).putExtra("t", t).putExtra("r", r).putExtra("b", b)
                    .putExtra("id", id).putExtra("status", status?.code)
                    .putExtra("q", f.absolutePath)
                startActivityForResult(i, REQ_SOLVE)
            }
        }
    }

    // ---------- results ----------

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            REQ_BOOK -> {
                val uri = data.data ?: return
                var canWrite = true
                try {
                    contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                } catch (_: Exception) {
                    canWrite = false
                    try {
                        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } catch (_: Exception) {
                    }
                }
                val key = uri.toString()
                store.setBookName(key, displayName(uri))
                openBook(key)
                if (!canWrite) {
                    syncMsg = "This file can only be read, so marks stay in the app."
                    updateInfo()
                }
            }
            REQ_BG -> {
                val uri = data.data ?: return
                try {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Exception) {
                }
                store.background = uri.toString()
                store.backgroundName = displayName(uri)
                updateInfo()
            }
            REQ_SOLVE -> {
                val b = data.getStringExtra("book") ?: return
                val p = data.getIntExtra("page", 0)
                val id = data.getStringExtra("id")
                val status = Status.of(data.getStringExtra("status"))
                val all = store.marks(b)
                val before = all.map { PdfMarks.encode(it) }.toSet()
                if (id != null) all.removeAll { it.id == id }
                if (status != null) {
                    all += Mark(
                        id ?: newMarkId(), p,
                        data.getFloatExtra("l", 0f), data.getFloatExtra("t", 0f),
                        data.getFloatExtra("r", 0f), data.getFloatExtra("b", 0f), status,
                    )
                }
                if (all.map { PdfMarks.encode(it) }.toSet() == before) return
                store.saveMarks(b, all)
                if (b == book) {
                    marks = all
                    pageView.marks = marks.filter { it.page == page }
                }
                sync.request(b)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        sync.flush()
    }
}

