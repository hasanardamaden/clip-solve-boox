package com.snapnote.boox

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick settings tile: switches the bubble on and off. Opens setup if the bubble service isn't on yet. */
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

    override fun onClick() {
        super.onClick()
        val svc = SnapService.instance
        if (svc == null) {
            openSetup()
            return
        }
        val store = Store(this)
        store.bubbleOn = !store.bubbleOn
        svc.refreshBubble()
        render()
    }

    private fun render() {
        val t = qsTile ?: return
        val running = SnapService.instance != null
        val on = running && Store(this).bubbleOn
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = getString(R.string.tile_label)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            t.subtitle = when {
                !running -> "Tap to set up"
                on -> "On"
                else -> "Off"
            }
        }
        t.updateTile()
    }

    private fun openSetup() {
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(i)
            }
        } catch (_: Exception) {
        }
    }
}
