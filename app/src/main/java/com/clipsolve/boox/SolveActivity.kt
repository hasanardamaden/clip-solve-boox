package com.clipsolve.boox

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * The solving page: question on top of your background, fast pen, and three marks.
 * "‹ Next question" goes back to the book (and saves the mark you picked, if any).
 */
class SolveActivity : Activity() {
    companion object {
        private const val REQ_BG = 10
    }

    private lateinit var ink: InkView
    private lateinit var bar: View
    private lateinit var store: Store
    private var status: Status? = null
    private val statusButtons = LinkedHashMap<Status, TextView>()
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var bgW = 0
    private var bgH = 0
    private val lastInk = Rect()
    private val lastBar = Rect()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        goFullscreen()

        ink = InkView(this, store)
        status = Status.of(intent.getStringExtra("status"))

        val next = button("‹  Next question") { done() }
        for (s in listOf(Status.FAILED, Status.REVIEW, Status.SOLVED)) {
            statusButtons[s] = button(s.label) {
                status = if (status == s) null else s
                showStatus()
            }
        }
        val clear = button("Clear") { ink.clear() }
        val bgButton = button("Background") { pickBackground() }
        // Fast pen = Onyx SDK. If it ever crashes, the app switches it off; this turns it back on.
        val penButton = button(if (store.fastPen) "Fast pen: on" else "Fast pen: off") {
            store.fastPen = !store.fastPen
            recreate()
        }

        bar = toolbar(next, *statusButtons.values.toTypedArray(), clear, bgButton, penButton)
        val barWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(View(this@SolveActivity).apply { setBackgroundColor(Color.BLACK) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f)))
        }

        val frame = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        frame.addView(ink, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.addView(barWrap, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        setContentView(frame)
        showStatus()

        intent.getStringExtra("q")?.let { path ->
            try { ink.question = BitmapFactory.decodeFile(path) } catch (_: Exception) {}
        }

        // Whenever the layout settles or changes: place the question under the toolbar,
        // (re)connect the fast pen with the toolbar excluded, and size the background.
        val relayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            ink.post {
                ink.topInset = barWrap.height
                val r = Rect()
                val ir = Rect()
                barWrap.getGlobalVisibleRect(r)
                ink.getGlobalVisibleRect(ir)
                // Only reconnect the pen when the areas really changed (each reconnect flashes the screen).
                if (r != lastBar || ir != lastInk) {
                    lastBar.set(r)
                    lastInk.set(ir)
                    ink.configure(r)
                }
                if (ink.width != bgW || ink.height != bgH) loadBackground()
            }
        }
        barWrap.addOnLayoutChangeListener(relayout)
        ink.addOnLayoutChangeListener(relayout)
    }

    private fun goFullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        }
    }

    private fun showStatus() {
        for ((s, b) in statusButtons) b.setOn(s == status)
    }

    private fun loadBackground() {
        val w = ink.width
        val h = ink.height
        if (w <= 0 || h <= 0) return
        bgW = w
        bgH = h
        val src = store.background ?: run { ink.setBackgroundBitmap(null); return }
        exec.execute {
            val bmp: Bitmap? = try {
                contentResolver.openFileDescriptor(Uri.parse(src), "r")?.use { pfd ->
                    PdfRenderer(pfd).use { r ->
                        r.openPage(0).use { p ->
                            // Fill the screen width (and height), keeping the grid's proportions.
                            val s = max(w / p.width.toFloat(), h / p.height.toFloat())
                            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            b.eraseColor(Color.WHITE)
                            p.render(b, null, Matrix().apply { postScale(s, s) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            b
                        }
                    }
                }
            } catch (_: Throwable) {
                null
            }
            main.post { ink.setBackgroundBitmap(bmp) }
        }
    }

    private fun pickBackground() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try { startActivityForResult(i, REQ_BG) } catch (_: Exception) {}
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_BG || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
        }
        store.background = uri.toString()
        store.backgroundName = displayName(uri)
        bgW = 0
        loadBackground()
    }

    private fun done() {
        val out = Intent()
        intent.extras?.let { out.putExtras(it) }
        out.putExtra("status", status?.code)
        setResult(RESULT_OK, out)
        finish()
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
        super.onPause()
    }

    override fun onDestroy() {
        exec.shutdown()
        super.onDestroy()
    }
}
