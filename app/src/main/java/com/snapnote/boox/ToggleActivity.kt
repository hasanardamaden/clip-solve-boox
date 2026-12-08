package com.snapnote.boox

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast

/**
 * No screen: switches the bubble on or off and closes at once.
 * Used by the quick tile and by the "Snap bubble" app icon (for control centers that only take apps).
 */
class ToggleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when {
            !Settings.canDrawOverlays(this) -> {
                Toast.makeText(this, "Allow “display over other apps” first", Toast.LENGTH_LONG).show()
                try { startActivity(Intent(this, MainActivity::class.java)) } catch (_: Exception) {}
            }
            Store(this).bubbleOn && BubbleService.instance != null -> {
                BubbleService.stop(this)
                Toast.makeText(this, "Bubble off", Toast.LENGTH_SHORT).show()
            }
            else -> {
                BubbleService.start(this)
                Toast.makeText(this, "Bubble on", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
