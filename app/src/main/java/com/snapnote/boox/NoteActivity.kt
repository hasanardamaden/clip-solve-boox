package com.snapnote.boox

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * Your clip on top, writing space below. "‹ Back" returns to the app you were in.
 * The note stays until your next snip replaces it.
 */
class NoteActivity : Activity() {
    companion object {
        private const val REQ_PDF = 10
    }

    private lateinit var ink: InkView
    private lateinit var store: Store
    private lateinit var tplButton: TextView
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var tplWidth = 0
    private var tplLoad = 0
    private val lastInk = Rect()
    private val lastBar = Rect()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        goFullscreen()

        ink = InkView(this, store)
        ink.clip = Session.loadClip(this)
        ink.setStrokes(Session.loadInk(this))

        tplButton = button(templateLabel()) { templateMenu() }
        // Fast pen = Onyx SDK. If it ever crashes, the app switches it off; this turns it back on.
        val penButton = button(if (store.fastPen) "Fast pen: on" else "Fast pen: off") {
            Session.saveInk(this, ink.strokes)
            store.fastPen = !store.fastPen
            recreate()
        }
        val bar = toolbar(
            button("‹  Back") { done() },
            button("Undo") { ink.undo() },
            button("Clear") { ink.clear() },
            tplButton,
            penButton,
        )

        val frame = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        frame.addView(ink, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        setContentView(frame)

        // Whenever the layout settles or changes: place the clip under the toolbar,
        // (re)connect the fast pen with the toolbar excluded, and size the template.
        val relayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            ink.post {
                ink.topInset = bar.height
                val r = Rect()
                val ir = Rect()
                bar.getGlobalVisibleRect(r)
                ink.getGlobalVisibleRect(ir)
                // Only reconnect the pen when the areas really changed (each reconnect flashes the screen).
                if (r != lastBar || ir != lastInk) {
                    lastBar.set(r)
                    lastInk.set(ir)
                    ink.configure(r)
                }
                if (ink.width != tplWidth) loadTemplate()
            }
        }
        bar.addOnLayoutChangeListener(relayout)
        ink.addOnLayoutChangeListener(relayout)
    }

    // ---------- template ----------

    private fun templateLabel(): String {
        if (!Template.exists(this)) return "Template"
        val n = Template.pageCount(this)
        return if (n > 1) "Template · p${store.templatePage + 1}/$n" else "Template ✓"
    }

    private fun loadTemplate() {
        val w = ink.width
        if (w <= 0) return
        tplWidth = w
        val page = store.templatePage
        val job = ++tplLoad
        bg {
            val bmp = Template.render(applicationContext, page, w)
            main.post { if (job == tplLoad && !isDestroyed) ink.template = bmp }
        }
    }

    private fun templateMenu() {
        val has = Template.exists(this)
        val pages = if (has) Template.pageCount(this) else 0
        val items = ArrayList<Pair<String, () -> Unit>>()
        items += (if (has) "Choose another PDF…" else "Choose a PDF…") to { pickPdf() }
        if (pages > 1) {
            items += "Next page" to { setPage((store.templatePage + 1) % pages) }
            items += "Previous page" to { setPage((store.templatePage - 1 + pages) % pages) }
        }
        if (has) items += "No template (blank)" to {
            Template.remove(this)
            store.templateName = null
            store.templatePage = 0
            tplButton.text = templateLabel()
            loadTemplate()
        }
        // The fast pen would draw over the menu: pause it while the menu is open.
        ink.pauseDrawing()
        AlertDialog.Builder(this)
            .setTitle(store.templateName?.let { "Template: $it" } ?: "Template")
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setOnDismissListener { if (!isFinishing && hasWindowFocus()) ink.resumeDrawing() }
            .show()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            goFullscreen()
            ink.resumeDrawing()
        }
    }

    private fun setPage(p: Int) {
        store.templatePage = p
        tplButton.text = templateLabel()
        loadTemplate()
    }

    private fun pickPdf() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, REQ_PDF)
        } catch (_: Exception) {
            Toast.makeText(this, "No file picker found", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PDF || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val name = displayName(uri)
        bg {
            val ok = try { Template.import(applicationContext, uri); true } catch (_: Throwable) { false }
            main.post {
                if (isDestroyed) return@post
                if (ok) {
                    store.templateName = name
                    store.templatePage = 0
                    tplButton.text = templateLabel()
                    loadTemplate()
                } else {
                    Toast.makeText(this, "Couldn't open that PDF", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun bg(work: () -> Unit) {
        try { exec.execute(work) } catch (_: Exception) {}
    }

    // ---------- leaving ----------

    private fun done() {
        Session.saveInk(this, ink.strokes)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = done()

    override fun onResume() {
        super.onResume()
        goFullscreen()
        ink.resumeDrawing()
    }

    override fun onPause() {
        ink.pauseDrawing()
        Session.saveInk(this, ink.strokes)
        super.onPause()
    }

    override fun onDestroy() {
        exec.shutdown()
        super.onDestroy()
    }
}
