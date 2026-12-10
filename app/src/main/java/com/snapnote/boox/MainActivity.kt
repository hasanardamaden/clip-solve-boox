package com.snapnote.boox

import android.app.Activity
import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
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

/**
 * Setup and status: overlay permission, quick tile, bubble on/off.
 * Opening the app goes straight to the latest note once setup is done; the note's
 * Settings button (and the bubble's notification) open this screen.
 */
class MainActivity : Activity() {
    companion object {
        private const val EXTRA_SETTINGS = "settings"
        fun settings(ctx: Context): Intent = Intent(ctx, MainActivity::class.java).putExtra(EXTRA_SETTINGS, true)
    }

    private lateinit var store: Store
    private lateinit var status: TextView
    private lateinit var bubbleButton: TextView
    private lateinit var col: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        // App icon: straight to the latest note (unless setup isn't done, or there's a crash to show).
        if (savedInstanceState == null && !intent.getBooleanExtra(EXTRA_SETTINGS, false) &&
            Settings.canDrawOverlays(this) && !File(filesDir, App.CRASH_FILE).exists() &&
            Session.currentId(this) != null
        ) {
            try {
                startActivity(Intent(this, NoteActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finish()
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
                return
            } catch (_: Exception) {
            }
        }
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
        add(label(appVersion() + "  ·  no Accessibility needed", 14f), 2f)
        status = label("", 17f, bold = true)
        add(status)

        add(label("1. Allow Snap Note to display over other apps, so the bubble can float over them.", 16f), 20f)
        add(button("Allow display over other apps") {
            open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })

        add(label("2. Add the “Snap bubble” quick tile to switch the bubble on and off.", 16f), 20f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(button("Add quick tile") { addTile() })
        } else {
            add(label("Swipe down twice from the top, tap the pencil (edit) and drag “Snap bubble” into your tiles.", 14f))
        }
        add(label("No tile spot in your BOOX control center? Add the “Snap bubble” app there instead: it also just switches the bubble on/off. Or use this button:", 14f))
        bubbleButton = button("") {
            when {
                !Settings.canDrawOverlays(this) -> Toast.makeText(this, "Do step 1 first", Toast.LENGTH_SHORT).show()
                store.bubbleOn && BubbleService.instance != null -> BubbleService.stop(this)
                else -> BubbleService.start(this)
            }
            refresh()
        }
        add(bubbleButton)

        add(label("Using it", 18f, bold = true), 24f)
        add(label(
            "• Tap the bubble: screenshot → drag a box around what you need → write under it.\n" +
                "• The first tap asks to start screen capture: tap “Start now”. Only the part you cut out is kept.\n" +
                "• With the Capture Core app installed, Snap Note and Float AI share one screen capture: “Start now?” is asked once instead of every time you switch between them.\n" +
                "• ‹ Back returns to the app you were in. Every note is saved; a new snip starts a new note.\n" +
                "• Opening Snap Note shows your latest note; its gear (settings) button brings you here. The arrows switch to the older / newer note; the bin deletes the open note. Hold any toolbar symbol to see its name.\n" +
                "• Notes (in the note's toolbar, or below): all saved notes. Tap one to continue it. To delete: Select (or hold a note), tick them, Delete.\n" +
                "• Ask AI: sends the cut-out and your whole note (with your writing) to Float AI, which adds the prompt chosen in its Settings → “Pictures shared to Float AI”.\n" +
                "• Quick AI: the same, but in the background: Float AI's window stays closed (its bubble starts if needed) and shows ✓ when the answer is ready.\n" +
                "• Hold the bubble: reopen your last note. Drag it to move it.\n" +
                "• Swipe with your finger to scroll down; at the end a new page is added. The pen only writes.\n" +
                "• Template: pick any PDF (lined, grid…) as the writing paper. Every page uses it. It's remembered.\n" +
                "• The pen's eraser end erases strokes. Undo / Clear are in the toolbar.\n" +
                "• If the bubble disappears on its own, turn off app freezing for Snap Note in the BOOX app settings. Do the same for Float AI, so Ask AI / Quick AI can reach it directly.",
            15f,
        ))
        add(button("Open last note") {
            if (Session.currentId(this) == null) {
                Toast.makeText(this, "No notes yet: tap the bubble to snip one", Toast.LENGTH_SHORT).show()
            } else {
                open(Intent(this, NoteActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
        }, 20f)
        add(button("Saved notes") {
            open(Intent(this, NotesActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        })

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
        val allowed = Settings.canDrawOverlays(this)
        status.text = if (allowed) "✓ Ready: switch the bubble on with the tile or the button below" else "✗ Do step 1 first"
        val on = allowed && store.bubbleOn
        bubbleButton.text = if (on) "Bubble: on  (tap to switch off)" else "Bubble: off  (tap to switch on)"
        bubbleButton.setOn(on)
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
