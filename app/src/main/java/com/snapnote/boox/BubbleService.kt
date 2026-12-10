package com.snapnote.boox

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.Icon
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import java.nio.ByteBuffer

/**
 * Runs while the bubble is on: shows the floating bubble over other apps ("Display over other
 * apps" permission) and takes the screenshot when you tap it.
 *
 * Screenshots use Android's screen capture: the first tap asks "Start now?", then the same
 * permission is reused (a mirror of the screen is kept ready, only its newest frame is held in
 * memory) until the bubble is switched off or Android stops the capture (e.g. screen locked).
 * Nothing is recorded or saved except the part you cut out.
 */
class BubbleService : Service() {
    companion object {
        @Volatile var instance: BubbleService? = null
            private set

        private const val CHANNEL = "bubble"
        private const val ACTION_STOP = "com.snapnote.boox.STOP"

        fun start(ctx: Context) {
            Store(ctx).bubbleOn = true
            try {
                ctx.startForegroundService(Intent(ctx, BubbleService::class.java))
            } catch (_: Exception) {
                Toast.makeText(ctx, "Couldn't start the bubble", Toast.LENGTH_SHORT).show()
            }
            BubbleTile.update(ctx)
        }

        fun stop(ctx: Context) {
            Store(ctx).bubbleOn = false
            try { ctx.stopService(Intent(ctx, BubbleService::class.java)) } catch (_: Exception) {}
            BubbleTile.update(ctx)
        }
    }

    private lateinit var store: Store
    private lateinit var wm: WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var bubble: Bubble? = null
    private var lp: WindowManager.LayoutParams? = null

    /** True from a tap until the crop screen opens (or the snip fails). */
    private var busy = false

    private var projection: MediaProjection? = null
    private var mirror: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var latest: Image? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        if (goForeground()) instance = this
        BubbleTile.update(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            store.bubbleOn = false
            BubbleTile.update(this)
        }
        if (instance !== this || !store.bubbleOn || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        refreshBubble()
        return START_STICKY
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        removeBubble()
        endCapture()
        BubbleTile.update(this)
        super.onDestroy()
    }

    private fun goForeground(): Boolean = try {
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Snap bubble", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, MainActivity.settings(this), PendingIntent.FLAG_IMMUTABLE,
        )
        val off = PendingIntent.getService(
            this, 1, Intent(this, BubbleService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle("Snap bubble is on")
            .setContentText("Tap the bubble to snip the screen.")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_tile), "Turn off", off).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, n)
        }
        true
    } catch (_: Throwable) {
        false
    }

    // ---------- bubble ----------

    /** Shows the bubble unless one of this app's screens is open or a snip is in progress. */
    fun refreshBubble() {
        main.post {
            if (instance !== this) return@post
            if (!busy && !App.appVisible && Settings.canDrawOverlays(this)) showBubble() else removeBubble()
        }
    }

    private fun showBubble() {
        if (bubble != null) return
        val b = Bubble(this, object : Bubble.Listener {
            override fun onTap() = snap()
            override fun onHold() = openNote()
            override fun onDrag(dx: Int, dy: Int) {
                val p = lp ?: return
                val v = bubble ?: return
                p.x += dx
                p.y += dy
                clamp(p)
                try { wm.updateViewLayout(v, p) } catch (_: Exception) {}
            }
            override fun onDragEnd() {
                val p = lp ?: return
                store.bubbleX = p.x
                store.bubbleY = p.y
            }
        })
        val p = WindowManager.LayoutParams(
            b.size, b.size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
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

    private fun openNote() {
        if (Session.currentId(this) == null) {
            Toast.makeText(this, "No notes yet: tap the bubble to snip one", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(
                Intent(this, NoteActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        } catch (_: Exception) {
        }
    }

    // ---------- snip ----------

    private fun snap() {
        if (busy) return
        busy = true
        val since = android.os.SystemClock.uptimeMillis()
        removeBubble()
        // Capture Core installed: it holds the one screen capture for Snap Note and Float AI.
        if (projection == null && CoreClient.installed(this)) {
            CoreClient.capture(this, since, 300) { bmp, err ->
                if (instance !== this) return@capture
                when {
                    bmp != null -> deliver(bmp)
                    err == "nocore" -> ownCapture() // unreachable: capture ourselves
                    err == "refused" -> failed("Screen capture wasn't allowed")
                    else -> failed("Couldn't take a screenshot. Try again.")
                }
            }
            return
        }
        ownCapture()
    }

    /** Without Capture Core: Snap Note's own screen capture. */
    private fun ownCapture() {
        if (projection == null) {
            try {
                startActivity(Intent(this, ProjectionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
                failed("Couldn't ask for screen capture")
            }
            return
        }
        // Give the screen a moment to redraw without the bubble.
        main.postDelayed({ grab() }, 400)
    }

    /** The answer to Android's "Start now?" question (from [ProjectionActivity]). */
    fun onPermission(code: Int, data: Intent?) {
        val p = try {
            if (code == Activity.RESULT_OK && data != null) {
                getSystemService(MediaProjectionManager::class.java)?.getMediaProjection(code, data)
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
        if (p == null) {
            failed("Screen capture wasn't allowed")
            return
        }
        projection = p
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                main.post { if (projection === p) endCapture() }
            }
        }, main)
        if (!startMirror()) {
            failed("Couldn't start screen capture")
            return
        }
        // Wait until the question has gone from the screen.
        main.postDelayed({ grab() }, 900)
    }

    private fun screen(): IntArray {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        return intArrayOf(dm.widthPixels, dm.heightPixels, dm.densityDpi)
    }

    /** Keeps only the newest frame of the screen mirror. */
    private fun newReader(w: Int, h: Int): ImageReader =
        ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3).apply {
            setOnImageAvailableListener({ r ->
                val img = try { r.acquireLatestImage() } catch (_: Throwable) { null } ?: return@setOnImageAvailableListener
                if (r !== reader) {
                    img.close()
                    return@setOnImageAvailableListener
                }
                latest?.close()
                latest = img
            }, main)
        }

    private fun startMirror(): Boolean {
        val p = projection ?: return false
        val (w, h, dpi) = screen()
        val r = newReader(w, h)
        reader = r
        return try {
            mirror = p.createVirtualDisplay(
                "snapnote", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, main,
            )
            true
        } catch (_: Throwable) {
            endCapture()
            false
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Screen turned: resize the mirror, keep the bubble on screen.
        val d = mirror
        val old = reader
        if (d != null && old != null) {
            val (w, h, dpi) = screen()
            if (w != old.width || h != old.height) {
                latest?.close()
                latest = null
                val r = newReader(w, h)
                reader = r
                try {
                    d.resize(w, h, dpi)
                    d.surface = r.surface
                    old.close()
                } catch (_: Throwable) {
                    endCapture()
                }
            }
        }
        val b = bubble
        val p = lp
        if (b != null && p != null) {
            clamp(p)
            try { wm.updateViewLayout(b, p) } catch (_: Exception) {}
        }
    }

    private fun endCapture() {
        val p = projection
        projection = null
        try { latest?.close() } catch (_: Throwable) {}
        latest = null
        try { mirror?.release() } catch (_: Throwable) {}
        mirror = null
        try { reader?.close() } catch (_: Throwable) {}
        reader = null
        try { p?.stop() } catch (_: Throwable) {}
    }

    private fun grab() {
        val img = latest
        val bmp = try { img?.let { toBitmap(it) } } catch (_: Throwable) { null }
        if (bmp == null) {
            failed(if (projection == null) "Screen capture stopped: tap the bubble again" else "Couldn't take a screenshot")
            return
        }
        deliver(bmp)
    }

    /** Screenshot taken: on to the crop screen. */
    private fun deliver(bmp: Bitmap) {
        busy = true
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

    private fun failed(msg: String) {
        busy = false
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        refreshBubble()
    }

    private fun toBitmap(img: Image): Bitmap {
        val w = img.width
        val h = img.height
        val plane = img.planes[0]
        val src = plane.buffer
        val rowStride = plane.rowStride
        val rowBytes = w * plane.pixelStride
        val out = ByteBuffer.allocate(w * h * 4)
        val row = ByteArray(rowBytes)
        for (y in 0 until h) {
            src.position(y * rowStride)
            src.get(row, 0, rowBytes)
            out.put(row)
        }
        out.rewind()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(out)
        return bmp
    }
}

/** Invisible screen that only shows Android's "Start now?" screen-capture question. */
class ProjectionActivity : Activity() {
    private var answered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val ask = try {
            if (Build.VERSION.SDK_INT >= 34) {
                // Whole screen only (no "single app" choice).
                mpm?.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            } else {
                mpm?.createScreenCaptureIntent()
            }
        } catch (_: Throwable) {
            null
        }
        if (ask == null) {
            answer(RESULT_CANCELED, null)
            return
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(ask, 1)
        } catch (_: Exception) {
            answer(RESULT_CANCELED, null)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        answer(resultCode, data)
    }

    private fun answer(code: Int, data: Intent?) {
        if (!answered) {
            answered = true
            BubbleService.instance?.onPermission(code, data)
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        // Closed without an answer: let the bubble come back.
        if (!answered) {
            answered = true
            BubbleService.instance?.onPermission(RESULT_CANCELED, null)
        }
        super.onDestroy()
    }
}
