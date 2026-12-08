package com.snapnote.boox

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.util.Date
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * Saved notes, newest first. Tap one to continue it. To delete: "Select" (or hold a note),
 * tick the ones to remove, "Delete".
 */
class NotesActivity : Activity() {
    private lateinit var grid: GridView
    private lateinit var count: TextView
    private lateinit var empty: TextView
    private lateinit var selectBtn: TextView
    private lateinit var allBtn: TextView
    private lateinit var deleteBtn: TextView

    private var notes: List<Session.Note> = emptyList()
    private val selected = HashSet<String>()
    private var selecting = false
    private var current: String? = null

    private var cols = 3
    private var cellW = 0
    private var thumbH = 0

    private val main = Handler(Looper.getMainLooper())
    private val loader = Executors.newSingleThreadExecutor()
    private val loading = HashSet<String>()
    private val missing = HashSet<String>()
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        selectBtn = button("Select") { setSelecting(!selecting) }
        allBtn = button("Select all") {
            if (selected.size == notes.size) selected.clear() else notes.mapTo(selected) { it.id }
            update()
        }
        deleteBtn = button("Delete") { confirmDelete() }
        count = label("", 16f, bold = true).apply { setPadding(dp(8f), 0, dp(8f), 0) }
        val bar = toolbar(button("‹  Back") { leave() }, selectBtn, allBtn, deleteBtn, count)

        val dm = resources.displayMetrics
        val pad = dp(12f)
        val gap = dp(12f)
        cols = max(2, (dm.widthPixels / dm.density / 210f).toInt())
        cellW = (dm.widthPixels - 2 * pad - (cols - 1) * gap) / cols
        thumbH = cellW * 4 / 3

        grid = GridView(this).apply {
            numColumns = cols
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            horizontalSpacing = gap
            verticalSpacing = gap
            setPadding(pad, pad, pad, pad)
            clipToPadding = false
            setSelector(ColorDrawable(Color.TRANSPARENT))
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = true
            adapter = Adapter()
            setOnItemClickListener { _, _, pos, _ -> onTap(pos) }
            setOnItemLongClickListener { _, _, pos, _ ->
                if (!selecting) setSelecting(true)
                toggle(pos)
                true
            }
        }
        empty = label("No saved notes yet.\nTap the bubble to snip one.", 18f).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
        }

        val body = FrameLayout(this)
        body.addView(grid, FrameLayout.LayoutParams(-1, -1))
        body.addView(empty, FrameLayout.LayoutParams(-1, -1))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            addView(bar, LinearLayout.LayoutParams(-1, -2))
            addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        setContentView(root)
        goFullscreen()
    }

    override fun onResume() {
        super.onResume()
        goFullscreen()
        reload()
    }

    private fun reload() {
        notes = Session.list(this)
        current = Store(this).currentNote
        val ids = notes.mapTo(HashSet()) { it.id }
        selected.retainAll(ids)
        if (notes.isEmpty()) selecting = false
        update()
    }

    private fun update() {
        empty.visibility = if (notes.isEmpty()) View.VISIBLE else View.GONE
        count.text = when {
            selecting -> "${selected.size} selected"
            notes.size == 1 -> "1 note"
            else -> "${notes.size} notes"
        }
        selectBtn.text = if (selecting) "Cancel" else "Select"
        selectBtn.visibility = if (notes.isEmpty()) View.GONE else View.VISIBLE
        allBtn.visibility = if (selecting) View.VISIBLE else View.GONE
        allBtn.text = if (selecting && selected.size == notes.size) "Select none" else "Select all"
        deleteBtn.visibility = if (selecting) View.VISIBLE else View.GONE
        deleteBtn.text = if (selected.isEmpty()) "Delete" else "Delete (${selected.size})"
        deleteBtn.setOn(selected.isNotEmpty())
        (grid.adapter as BaseAdapter).notifyDataSetChanged()
    }

    private fun setSelecting(on: Boolean) {
        selecting = on
        if (!on) selected.clear()
        update()
    }

    private fun toggle(pos: Int) {
        val id = notes.getOrNull(pos)?.id ?: return
        if (!selected.remove(id)) selected.add(id)
        update()
    }

    private fun onTap(pos: Int) {
        if (selecting) {
            toggle(pos)
            return
        }
        val n = notes.getOrNull(pos) ?: return
        Session.open(this, n.id)
        // Replaces the note screen underneath (if any) with this note.
        startActivity(Intent(this, NoteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun confirmDelete() {
        if (selected.isEmpty()) {
            toast("Tap the notes to delete first")
            return
        }
        val ids = selected.toList()
        AlertDialog.Builder(this)
            .setTitle(if (ids.size == 1) "Delete this note?" else "Delete ${ids.size} notes?")
            .setMessage("The cut-out and your writing are removed for good.")
            .setPositiveButton("Delete") { _, _ ->
                for (id in ids) cache.remove(id)
                Session.delete(this, ids) {
                    if (isDestroyed) return@delete
                    selecting = false
                    selected.clear()
                    reload()
                    toast(if (ids.size == 1) "Note deleted" else "${ids.size} notes deleted")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun toast(s: String) = android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show()

    private fun leave() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (selecting) setSelecting(false) else leave()
    }

    override fun onDestroy() {
        loader.shutdownNow()
        cache.evictAll()
        super.onDestroy()
    }

    // ---------- the grid ----------

    private fun dateLabel(t: Long): String {
        val time = DateFormat.getTimeFormat(this).format(Date(t))
        return when {
            DateUtils.isToday(t) -> "Today, $time"
            DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS) -> "Yesterday, $time"
            else -> DateUtils.formatDateTime(this, t, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY) + ", $time"
        }
    }

    private class Holder(val card: LinearLayout, val img: ImageView, val date: TextView, val tag: TextView) {
        var id: String? = null
    }

    private fun card(selected: Boolean) = GradientDrawable().apply {
        setColor(Color.WHITE)
        setStroke(dp(if (selected) 6f else 2f), Color.BLACK)
        cornerRadius = dp(8f).toFloat()
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = notes.size
        override fun getItem(pos: Int) = notes[pos]
        override fun getItemId(pos: Int) = pos.toLong()

        override fun getView(pos: Int, convert: View?, parent: ViewGroup?): View {
            val h = (convert?.tag as? Holder) ?: newHolder()
            val n = notes[pos]
            h.id = n.id
            val sel = n.id in selected
            h.card.background = card(sel)
            h.date.text = dateLabel(n.created)
            h.tag.visibility = if (sel || (!selecting && n.id == current)) View.VISIBLE else View.GONE
            h.tag.text = if (sel) "✓ Selected" else "Open last"
            h.tag.setOn(sel)
            val bmp = cache.get(n.id)
            h.img.setImageBitmap(bmp)
            if (bmp == null) loadThumb(n)
            return h.card
        }

        private fun newHolder(): Holder {
            val img = ImageView(this@NotesActivity).apply {
                scaleType = ImageView.ScaleType.FIT_START
                setBackgroundColor(Color.WHITE)
            }
            val date = label("", 15f, bold = true).apply { setPadding(dp(4f), dp(6f), dp(4f), 0) }
            val tag = label("", 14f, bold = true).apply {
                setPadding(dp(8f), dp(2f), dp(8f), dp(2f))
                gravity = Gravity.CENTER
            }
            val card = LinearLayout(this@NotesActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
                layoutParams = AbsListView.LayoutParams(-1, -2)
                addView(img, LinearLayout.LayoutParams(-1, thumbH))
                addView(date, LinearLayout.LayoutParams(-1, -2))
                addView(tag, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4f) })
            }
            return Holder(card, img, date, tag).also { card.tag = it }
        }
    }

    /** Decodes the note's thumbnail (or, for notes without one yet, its cut-out) off the main thread. */
    private fun loadThumb(n: Session.Note) {
        if (n.id in missing || !loading.add(n.id)) return
        val target = max(1, cellW)
        try {
            loader.execute {
                val f = if (n.thumb.exists()) n.thumb else n.clipFile
                val b = decode(f, target)
                main.post {
                    loading.remove(n.id)
                    if (isDestroyed) return@post
                    if (b == null) {
                        missing += n.id
                        return@post
                    }
                    cache.put(n.id, b)
                    // Fill just that card, without redrawing the whole grid (less e-ink flashing).
                    for (i in 0 until grid.childCount) {
                        val h = grid.getChildAt(i).tag as? Holder ?: continue
                        if (h.id == n.id) h.img.setImageBitmap(b)
                    }
                }
            }
        } catch (_: Exception) {
            loading.remove(n.id)
        }
    }

    private fun decode(f: File, w: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var s = 1
        while (o.outWidth / (s * 2) >= w) s *= 2
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply {
            inSampleSize = s
            inPreferredConfig = Bitmap.Config.RGB_565
        })
    } catch (_: Throwable) {
        null
    }
}
