package com.snapnote.boox

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * Your clip on top, writing space below. "‹ Back" returns to the app you were in.
 * Every note is saved; "Notes" lists them to reopen or delete.
 */
class NoteActivity : Activity() {
    companion object {
        private const val REQ_PDF = 10
        private const val FLOAT_AI = "com.floatai.app"
        /** Float AI: ask in the background (its window stays hidden; its bubble shows ✓ when answered). */
        private const val FLOAT_AI_QUICK = "com.floatai.app.extra.QUICK"
        /** Float AI tells where its windows are (rects: int[] l,t,r,b…; covering: its window is open). */
        private const val FLOAT_WINDOWS = "com.floatai.app.action.WINDOWS"
        private const val FLOAT_WINDOWS_REQUEST = "com.floatai.app.action.WINDOWS_REQUEST"
    }

    private lateinit var ink: InkView
    /** The note shown here (folder name in files/notes). */
    private lateinit var noteId: String
    /** Deleted in the Notes list while this screen was underneath: close without saving. */
    private var gone = false
    private lateinit var store: Store
    private lateinit var tplButton: ImageView
    private lateinit var prevButton: ImageView
    private lateinit var nextButton: ImageView
    private lateinit var posLabel: TextView
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var tplWidth = 0
    private var tplLoad = 0
    private val lastInk = Rect()
    private val lastBar = Rect()
    private var dirty = false
    private val autosave = Runnable { save() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        val id = Session.currentId(this)
        if (id == null) {
            Toast.makeText(this, "No notes yet: tap the bubble to snip one", Toast.LENGTH_SHORT).show()
            gone = true
            finish()
            return
        }
        noteId = id

        ink = InkView(this, store)
        ink.clip = Session.loadClip(this, id)
        ink.setStrokes(Session.loadInk(this, id))
        ink.onInkChanged = {
            // Schedule from the first change, so continuous writing also gets checkpoints.
            if (!dirty && !gone) {
                dirty = true
                main.postDelayed(autosave, 1500)
            }
        }

        tplButton = iconButton(Icon.Kind.TEMPLATE, templateLabel()) { templateMenu() }
        // Fast pen = Onyx SDK. If it ever crashes, the app switches it off; this turns it back on.
        val penButton = iconButton(Icon.Kind.PEN, if (store.fastPen) "Fast pen: on" else "Fast pen: off") {
            save()
            store.fastPen = !store.fastPen
            recreate()
        }
        penButton.setIconOn(store.fastPen)
        prevButton = iconButton(Icon.Kind.PREV, "Older note") { step(-1) }
        nextButton = iconButton(Icon.Kind.NEXT, "Newer note") { step(+1) }
        posLabel = label("", 15f, bold = true).apply { setPadding(dp(2f), 0, dp(2f), 0) }
        updatePosition()
        // Symbols; hold one to see its name.
        val bar = toolbar(
            iconButton(Icon.Kind.BACK, "Back to your app") { done() },
            prevButton,
            posLabel,
            nextButton,
            iconButton(Icon.Kind.NOTES, "All notes") { openNotes() },
            iconButton(Icon.Kind.ASK_AI, "Ask AI") { askAi(quick = false) },
            iconButton(Icon.Kind.QUICK_AI, "Quick AI (in the background)") { askAi(quick = true) },
            iconButton(Icon.Kind.UNDO, "Undo") { ink.undo() },
            iconButton(Icon.Kind.CLEAR, "Clear the writing") { ink.clear() },
            tplButton,
            penButton,
            iconButton(Icon.Kind.DELETE, "Delete this note") { deleteNote() },
            iconButton(Icon.Kind.SETTINGS, "Settings") { openSettings() },
        )

        val frame = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        frame.addView(ink, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        setContentView(frame)
        goFullscreen()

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
        if (!Template.exists(this)) return "Template: none (blank paper)"
        val n = Template.pageCount(this)
        val name = store.templateName ?: "PDF"
        return if (n > 1) "Template: $name, page ${store.templatePage + 1}/$n" else "Template: $name"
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
            tplButton.setName(templateLabel())
            loadTemplate()
        }
        // The fast pen would draw over the menu: pause it while the menu is open.
        ink.pauseDrawing()
        AlertDialog.Builder(this)
            .setTitle(store.templateName?.let { "Template: $it" } ?: "Template")
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setOnDismissListener { if (!isFinishing && hasWindowFocus() && !floatCovering) ink.resumeDrawing() }
            .show()
    }

    /**
     * Another window on top took the focus (Float AI's window, a menu, the notification shade):
     * pause the fast pen so writing there doesn't land in the note; resume when it's back.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (gone) return
        if (hasFocus) {
            goFullscreen()
            if (!floatCovering) ink.resumeDrawing()
            ink.redraw()
        } else {
            ink.pauseDrawing()
        }
    }

    private fun setPage(p: Int) {
        store.templatePage = p
        tplButton.setName(templateLabel())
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
                    tplButton.setName(templateLabel())
                    loadTemplate()
                } else {
                    Toast.makeText(this, "Couldn't open that PDF", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // ---------- Ask AI: send the cut-out and the whole note to Float AI ----------

    private var exporting = false

    /** [quick]: Float AI asks in the background instead of opening its window. */
    private fun askAi(quick: Boolean) {
        if (exporting || gone) return
        val id = noteId
        val clip = Session.loadClip(this, id)
        val export = ink.prepareExport()
        if (clip == null && export == null) {
            Toast.makeText(this, "Nothing to send yet", Toast.LENGTH_SHORT).show()
            return
        }
        exporting = true
        save()
        Toast.makeText(this, if (quick) "Asking Float AI in the background…" else "Sending to Float AI…", Toast.LENGTH_SHORT).show()
        val dir = ShareProvider.dir(this)
        val files = ArrayList<File>()
        // A previous receiver may still be reading. Never reuse a URI for a different note.
        val prefix = java.util.UUID.randomUUID().toString() + "-"
        fun abort() {
            exporting = false
            bg { files.forEach { it.delete() } }
            if (!isDestroyed && !isFinishing) {
                Toast.makeText(this, "Note export interrupted. Nothing sent.", Toast.LENGTH_SHORT).show()
            }
        }
        fun next(i: Int) {
            if (isDestroyed || isFinishing || gone || noteId != id) {
                abort()
                return
            }
            if (export == null || i >= export.count) {
                exporting = false
                send(files, quick)
                return
            }
            val bitmap = try { export.render(i) } catch (_: Throwable) { null }
            if (bitmap == null) {
                abort()
                return
            }
            bg {
                val name = "note" + (if (export.count > 1) "-part" + (i + 1) else "") + ".png"
                val file = File(dir, prefix + (i + 2) + "-" + name)
                val ok = savePng(bitmap, file)
                bitmap.recycle()
                main.post {
                    if (ok) { files.add(file); next(i + 1) } else abort()
                }
            }
        }
        bg {
            val cutoff = System.currentTimeMillis() - 30 * 60 * 1000L
            dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
            val file = File(dir, prefix + "1-snip.png")
            val ok = clip == null || savePng(clip, file)
            main.post {
                if (ok) {
                    if (clip != null) files.add(file)
                    next(0)
                } else abort()
            }
        }
    }

    private fun savePng(b: Bitmap, f: File): Boolean {
        val ok = try {
            FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (_: Throwable) {
            false
        }
        if (!ok) f.delete()
        return ok
    }

    private fun send(files: List<File>, quick: Boolean) {
        if (files.isEmpty()) {
            Toast.makeText(this, "Couldn't make the images", Toast.LENGTH_SHORT).show()
            return
        }
        val uris = ArrayList(files.map { ShareProvider.uriFor(it) })
        val share = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/png"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            clipData = ClipData.newRawUri("", uris[0]).also { cd -> uris.drop(1).forEach { cd.addItem(ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        // Float AI reads this; other apps ignore it. Also kept for the fallback list below,
        // so picking Float AI there still asks in the background.
        share.putExtra(FLOAT_AI_QUICK, quick)
        try {
            // Straight to Float AI's share screen.
            startActivity(Intent(share).setClassName(FLOAT_AI, "$FLOAT_AI.ShareActivity"))
        } catch (e: Exception) {
            // Float AI missing, too old, or frozen by BOOX (frozen apps can't be opened directly,
            // but the system's "send to" list can still reach them).
            val why = if (e is ActivityNotFoundException) "not found" else e.javaClass.simpleName
            Toast.makeText(
                this,
                "Couldn't open Float AI directly ($why). Pick Float AI in the list. " +
                    "If BOOX freezes it, turn freezing off for Float AI.",
                Toast.LENGTH_LONG,
            ).show()
            try { startActivity(Intent.createChooser(share, "Send to")) } catch (_: Exception) {}
        }
    }

    private fun bg(work: () -> Unit) {
        try { exec.execute(work) } catch (_: Exception) {}
    }

    // ---------- leaving ----------

    private fun save() {
        main.removeCallbacks(autosave)
        if (dirty && !gone) Session.saveInk(this, noteId, ink.strokes)
        dirty = false
    }

    /** Thumbnail for the Notes list. */
    private fun saveThumb() {
        if (gone) return
        val b = try { ink.renderThumb(dp(240f)) } catch (_: Throwable) { null } ?: return
        Session.saveThumb(this, noteId, b)
    }

    // ---------- older / newer note ----------

    /** Saved notes, oldest first, and where this one is among them. */
    private fun position(): Pair<List<Session.Note>, Int> {
        val notes = Session.list(this).asReversed()
        return notes to notes.indexOfFirst { it.id == noteId }
    }

    private fun updatePosition() {
        val (notes, i) = position()
        posLabel.text = if (i >= 0) "${i + 1} / ${notes.size}" else ""
        prevButton.setIconUsable(i > 0)
        nextButton.setIconUsable(i in 0 until notes.size - 1)
    }

    /** -1: the older note, +1: the newer one. Switches in place (no flashing restart of the pen). */
    private fun step(dir: Int) {
        val (notes, i) = position()
        val j = i + dir
        if (i < 0 || j !in notes.indices) {
            Toast.makeText(this, if (dir < 0) "This is your oldest note" else "This is your newest note", Toast.LENGTH_SHORT).show()
            return
        }
        save()
        saveThumb()
        val id = notes[j].id
        noteId = id
        Session.open(this, id)
        ink.load(Session.loadClip(this, id), Session.loadInk(this, id))
        updatePosition()
    }

    /** Deletes the open note (after asking), then shows the newer one (or the older one; none left: closes). */
    private fun deleteNote() {
        ink.pauseDrawing()
        AlertDialog.Builder(this)
            .setTitle("Delete this note?")
            .setMessage("The cut-out and your writing are removed for good.")
            .setPositiveButton("Delete") { _, _ ->
                val (notes, i) = position()
                val show = notes.getOrNull(i + 1)?.id ?: notes.getOrNull(i - 1)?.id
                val old = noteId
                main.removeCallbacks(autosave)
                dirty = false
                gone = true // nothing more is saved into it
                Session.delete(this, listOf(old)) {
                    if (isDestroyed) return@delete
                    Toast.makeText(this, "Note deleted", Toast.LENGTH_SHORT).show()
                    if (show == null) {
                        finish()
                        @Suppress("DEPRECATION")
                        overridePendingTransition(0, 0)
                        return@delete
                    }
                    gone = false
                    noteId = show
                    Session.open(this, show)
                    ink.load(Session.loadClip(this, show), Session.loadInk(this, show))
                    updatePosition()
                    if (hasWindowFocus() && !floatCovering) ink.resumeDrawing()
                }
            }
            .setNegativeButton("Cancel", null)
            .setOnDismissListener { if (!gone && !isFinishing && hasWindowFocus() && !floatCovering) ink.resumeDrawing() }
            .show()
    }

    private fun openSettings() {
        save()
        try { startActivity(MainActivity.settings(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    private fun openNotes() {
        save()
        startActivity(Intent(this, NotesActivity::class.java))
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun done() {
        save()
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = done()

    override fun onResume() {
        super.onResume()
        if (gone) return
        if (!Session.exists(this, noteId)) {
            // Deleted in the Notes list.
            gone = true
            ink.pauseDrawing()
            finish()
            return
        }
        goFullscreen()
        updatePosition()
        if (!floatCovering) ink.resumeDrawing()
        listenToFloatAi(true)
    }

    override fun onPause() {
        listenToFloatAi(false)
        if (!gone) {
            ink.pauseDrawing()
            save()
            saveThumb()
        }
        super.onPause()
    }

    // ---------- Float AI's windows: keep the fast pen off them ----------
    // The fast pen takes the pen over the whole note area, even where another app's window is on
    // top: a pen tap on Float AI's bubble would never reach it. So Float AI tells us where its
    // bubble and answer note are (left to it) and when its window or crop screen is open (pen paused).

    private var floatCovering = false
    private var floatRects: List<Rect> = emptyList()
    private var floatListening = false

    private val floatReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action != FLOAT_WINDOWS) return
            main.removeCallbacks(floatSilent)
            val a = i.getIntArrayExtra("rects") ?: IntArray(0)
            val pad = dp(10f) // a little room around them for the pen
            val rects = (0 until a.size / 4).map { k ->
                Rect(a[4 * k] - pad, a[4 * k + 1] - pad, a[4 * k + 2] + pad, a[4 * k + 3] + pad)
            }
            setFloat(i.getBooleanExtra("covering", false), rects)
        }
    }

    /** Float AI didn't answer: it isn't running, so nothing of it is on screen. */
    private val floatSilent = Runnable { setFloat(false, emptyList()) }

    /** While Float AI's window is open, check now and then that it's still there. */
    private val floatCheck = Runnable { askFloatAi() }

    private fun listenToFloatAi(on: Boolean) {
        if (on == floatListening) return
        floatListening = on
        if (on) {
            val f = IntentFilter(FLOAT_WINDOWS)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(floatReceiver, f, Context.RECEIVER_EXPORTED)
            else registerReceiver(floatReceiver, f)
            askFloatAi()
        } else {
            try { unregisterReceiver(floatReceiver) } catch (_: Throwable) {}
            main.removeCallbacks(floatSilent)
            main.removeCallbacks(floatCheck)
        }
    }

    private fun askFloatAi() {
        main.removeCallbacks(floatSilent)
        main.postDelayed(floatSilent, 2000)
        try { sendBroadcast(Intent(FLOAT_WINDOWS_REQUEST).setPackage(FLOAT_AI)) } catch (_: Throwable) {}
    }

    private fun setFloat(covering: Boolean, rects: List<Rect>) {
        if (rects != floatRects) {
            floatRects = rects
            ink.setFloatExcludes(rects)
        }
        if (covering != floatCovering) {
            floatCovering = covering
            if (covering) ink.pauseDrawing()
            else if (!gone && !isFinishing && hasWindowFocus()) ink.resumeDrawing()
        }
        main.removeCallbacks(floatCheck)
        if (covering && floatListening) main.postDelayed(floatCheck, 5000)
    }

    override fun onDestroy() {
        main.removeCallbacks(autosave)
        exec.shutdown()
        super.onDestroy()
    }
}
