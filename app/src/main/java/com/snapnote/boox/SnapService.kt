package com.snapnote.boox

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/**
 * Runs while "Snap Note bubble" is on in Accessibility settings.
 * Shows the floating bubble over other apps and takes the screenshot when you tap it
 * (Android 11+: directly; Android 9-10: through screen recording, see [Projection]).
 * It reads nothing from the screen except the screenshot you ask for.
 */
class SnapService : AccessibilityService() {
    companion object {
        @Volatile var instance: SnapService? = null
            private set
    }

    private lateinit var store: Store
    private lateinit var wm: WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var bubble: Bubble? = null
    private var lp: WindowManager.LayoutParams? = null

    /** True from a tap until the crop screen opens (or the screenshot fails). */
    private var busy = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        store = Store(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        instance = this
        refreshBubble()
        BubbleTile.update(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        removeBubble()
        if (instance === this) instance = null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) ProjectionService.stop(this)
        BubbleTile.update(this)
    }

    /** Shows the bubble if it's switched on and none of this app's screens is open; hides it otherwise. */
    fun refreshBubble() {
        main.post {
            if (instance !== this) return@post
            if (store.bubbleOn && !App.appVisible && !busy) showBubble() else removeBubble()
            if (!store.bubbleOn && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) ProjectionService.stop(this)
        }
    }

    private fun showBubble() {
        if (bubble != null) return
        val b = Bubble(this, object : Bubble.Listener {
            override fun onTap() = snap()
            override fun onHold() = openNote()
            override fun onDrag(dx: Int, dy: Int) {
                val p = lp ?: return
                p.x += dx
                p.y += dy
                clamp(p)
                try { wm.updateViewLayout(bubble, p) } catch (_: Exception) {}
            }
            override fun onDragEnd() {
                val p = lp ?: return
                store.bubbleX = p.x
                store.bubbleY = p.y
            }
        })
        val p = WindowManager.LayoutParams(
            b.size, b.size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        )
        p.gravity = Gravity.TOP or Gravity.START
        val dm = resources.displayMetrics
        p.x = store.bubbleX.takeIf { it >= 0 } ?: (dm.widthPixels - b.size - dp(12f))
        p.y = store.bubbleY.takeIf { it >= 0 } ?: (dm.heightPixels / 3)
        clamp(p)
        try {
            wm.addView(b, p)
            bubble = b
            lp = p
        } catch (_: Exception) {
        }
    }

    private fun clamp(p: WindowManager.LayoutParams) {
        val dm = resources.displayMetrics
        p.x = p.x.coerceIn(0, maxOf(0, dm.widthPixels - p.width))
        p.y = p.y.coerceIn(0, maxOf(0, dm.heightPixels - p.height))
    }

    private fun removeBubble() {
        val b = bubble ?: return
        bubble = null
        try { wm.removeView(b) } catch (_: Exception) {}
    }

    // ---------- snip ----------

    private fun snap() {
        if (busy) return
        busy = true
        removeBubble()
        // Give the screen a moment to redraw without the bubble.
        main.postDelayed({ capture() }, 250)
    }

    /** Called again by [Projection] once screen recording is allowed (Android 9-10). */
    fun capture() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    val buffer = result.hardwareBuffer
                    val bmp = try {
                        val hw = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                        val soft = hw?.copy(Bitmap.Config.ARGB_8888, false)
                        hw?.recycle()
                        soft
                    } catch (_: Throwable) {
                        null
                    } finally {
                        try { buffer.close() } catch (_: Throwable) {}
                    }
                    captured(bmp, "Couldn't read the screenshot")
                }

                override fun onFailure(errorCode: Int) {
                    captured(null, when (errorCode) {
                        AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "Too fast, tap the bubble again"
                        AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "Screenshots aren't allowed for Snap Note"
                        6 -> "This app blocks screenshots" // ERROR_TAKE_SCREENSHOT_SECURE_WINDOW (Android 14)
                        else -> "Couldn't take a screenshot ($errorCode)"
                    })
                }
            })
        } else {
            Projection.capture(this) { captured(it, "Couldn't take a screenshot") }
        }
    }

    private fun captured(bmp: Bitmap?, error: String) {
        if (bmp == null) {
            busy = false
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
            refreshBubble()
            return
        }
        Session.capture = bmp
        try {
            startActivity(
                Intent(this, CropActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        } catch (_: Exception) {
        }
        // The crop screen is opening; it keeps the bubble hidden while it's on screen.
        main.postDelayed({
            busy = false
            refreshBubble()
        }, 1500)
    }

    private fun openNote() {
        try {
            startActivity(
                Intent(this, NoteActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        } catch (_: Exception) {
        }
    }
}
