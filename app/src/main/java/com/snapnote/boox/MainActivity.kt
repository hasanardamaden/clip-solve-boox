package com.snapnote.boox

import android.app.Activity
import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/** Setup and status: switch on the bubble service, add the quick tile, bubble on/off. */
class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var status: TextView
    private lateinit var bubbleButton: TextView
    private lateinit var col: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        val pad = dp(20f)
        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        fun add(v: android.view.View, top: Float = 12f) = col.addView(v, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(top) })

        showCrash()
        add(label("Snap Note", 28f, bold = true), 0f)
        status = label("", 17f, bold = true)
        add(status)

        add(label("1. Turn on “Snap Note bubble” in Accessibility. It shows the bubble and takes the screenshot when you tap it.", 16f), 20f)
        add(button("Open Accessibility settings") {
            open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        add(label("Greyed out or “Restricted setting”? Open App info, tap ⋮ (top right) → “Allow restricted settings”, then try again.", 14f))
        add(button("App info") {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })

        add(label("2. Add the “Snap bubble” quick tile to switch the bubble on and off.", 16f), 20f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(button("Add quick tile") { addTile() })
        } else {
            add(label("Swipe down twice from the top, tap the pencil (edit) and drag “Snap bubble” into your tiles.", 14f))
        }
        add(label("No tile spot in your control center? Use this button instead:", 14f))
        bubbleButton = button("") {
            store.bubbleOn = !store.bubbleOn
            SnapService.instance?.refreshBubble()
            BubbleTile.update(this)
            refresh()
        }
        add(bubbleButton)

        add(label("Using it", 18f, bold = true), 24f)
        add(label(
            "• Tap the bubble: screenshot → drag a box around what you need → write under it.\n" +
                "• ‹ Back returns to the app you were in. Your note stays until the next snip replaces it.\n" +
                "• Hold the bubble: reopen your last note. Drag it to move it.\n" +
                "• Template: pick any PDF (lined, grid…) as the writing paper. It's remembered.\n" +
                "• The pen's eraser end erases strokes. Undo / Clear are in the toolbar.\n" +
                "• If the bubble disappears on its own, turn off app freezing for Snap Note in the BOOX app settings.",
            15f,
        ))
        add(button("Open last note") {
            open(Intent(this, NoteActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }, 20f)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.WHITE)
            addView(col)
        })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val running = SnapService.instance != null
        status.text = if (running) "✓ Bubble service is on" else "✗ Bubble service is off: do step 1"
        bubbleButton.text = if (store.bubbleOn) "Bubble: on  (tap to switch off)" else "Bubble: off  (tap to switch on)"
        bubbleButton.setOn(store.bubbleOn)
    }

    private fun open(i: Intent) {
        try { startActivity(i) } catch (_: Exception) {
            Toast.makeText(this, "Couldn't open that screen", Toast.LENGTH_SHORT).show()
        }
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        try {
            getSystemService(StatusBarManager::class.java)?.requestAddTileService(
                ComponentName(this, BubbleTile::class.java),
                getString(R.string.tile_label),
                Icon.createWithResource(this, R.drawable.ic_tile),
                mainExecutor,
            ) { result ->
                val msg = when (result) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Tile added"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "Tile is already there"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> "Tile not added"
                    else -> "Add it by hand: swipe down, tap edit, drag “Snap bubble” in"
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Add it by hand: swipe down, tap edit, drag “Snap bubble” in", Toast.LENGTH_LONG).show()
        }
    }

    /** If the app crashed last time, show the error with Copy / Dismiss. */
    private fun showCrash() {
        val f = File(filesDir, App.CRASH_FILE)
        if (!f.exists()) return
        val text = try { f.readText() } catch (_: Exception) { return }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(label("Snap Note closed unexpectedly last time:", 16f, bold = true))
        box.addView(label(text.lines().take(8).joinToString("\n"), 12f))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("Copy error") {
            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Snap Note error", text))
            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
        })
        row.addView(button("Dismiss") {
            f.delete()
            col.removeView(box)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8f) })
        box.addView(row)
        col.addView(box)
    }
}
