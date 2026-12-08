package com.snapnote.boox

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick settings tile: switches the bubble on and off. Opens setup only if the overlay permission is missing. */
class BubbleTile : TileService() {
    companion object {
        fun update(ctx: Context) {
            try {
                requestListeningState(ctx, ComponentName(ctx, BubbleTile::class.java))
            } catch (_: Exception) {
            }
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    /**
     * Switches the bubble on/off right away and closes the panel so you see it.
     * (Goes through the invisible [ToggleActivity]: starting the bubble from a screen always works,
     * and opening a screen is what lets a tile close the panel.)
     */
    override fun onClick() {
        super.onClick()
        if (!Settings.canDrawOverlays(this)) {
            open(Intent(this, MainActivity::class.java))
            return
        }
        open(Intent(this, ToggleActivity::class.java))
        render()
    }

    private fun render() {
        val t = qsTile ?: return
        val allowed = Settings.canDrawOverlays(this)
        val on = allowed && Store(this).bubbleOn
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = getString(R.string.tile_label)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            t.subtitle = when {
                !allowed -> "Tap to set up"
                on -> "On"
                else -> "Off"
            }
        }
        t.updateTile()
    }

    private fun open(intent: Intent) {
        val i = intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(i)
            }
        } catch (_: Exception) {
            // Couldn't open a screen: switch it directly.
            if (Settings.canDrawOverlays(this)) {
                if (Store(this).bubbleOn && BubbleService.instance != null) BubbleService.stop(this) else BubbleService.start(this)
            }
        }
    }
}
