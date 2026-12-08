package com.snapnote.boox

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import java.nio.ByteBuffer

/**
 * Screenshots on Android 9-10, where an accessibility service can't take them:
 * Android asks once "start recording?", then the bubble reuses that permission until the bubble
 * is switched off. On Android 11+ none of this is used.
 */
object Projection {
    @Volatile var mp: MediaProjection? = null
    private var pending: ((Bitmap?) -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())

    fun capture(ctx: Context, done: (Bitmap?) -> Unit) {
        val p = mp
        if (p != null) {
            grab(ctx, p, done)
            return
        }
        pending = done
        try {
            ctx.startActivity(Intent(ctx, ProjectionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            granted(ctx, null)
        }
    }

    /** Permission answered: [p] is null if you said no. */
    fun granted(ctx: Context, p: MediaProjection?) {
        mp = p
        val done = pending ?: return
        pending = null
        if (p == null) {
            done(null)
            return
        }
        // Wait until the permission dialog is gone from the screen.
        val app = ctx.applicationContext
        main.postDelayed({ grab(app, p, done) }, 700)
    }

    private fun grab(ctx: Context, p: MediaProjection, done: (Bitmap?) -> Unit) {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
        val w = dm.widthPixels
        val h = dm.heightPixels
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        var vd: VirtualDisplay? = null
        var finished = false
        fun finish(b: Bitmap?) {
            if (finished) return
            finished = true
            try { vd?.release() } catch (_: Throwable) {}
            try { reader.close() } catch (_: Throwable) {}
            done(b)
        }
        reader.setOnImageAvailableListener({ r ->
            val img = try { r.acquireLatestImage() } catch (_: Throwable) { null } ?: return@setOnImageAvailableListener
            val b = try { toBitmap(img, w, h) } catch (_: Throwable) { null } finally { img.close() }
            finish(b)
        }, main)
        try {
            vd = p.createVirtualDisplay(
                "snapnote", w, h, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, main,
            )
        } catch (_: Throwable) {
            mp = null // permission no longer valid: ask again next time
            finish(null)
            return
        }
        main.postDelayed({ finish(null) }, 4000)
    }

    private fun toBitmap(img: Image, w: Int, h: Int): Bitmap {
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

/** Invisible screen that only shows Android's "start recording?" question. */
class ProjectionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val i = getSystemService(MediaProjectionManager::class.java)?.createScreenCaptureIntent()
                ?: throw IllegalStateException("No screen capture")
            @Suppress("DEPRECATION")
            startActivityForResult(i, 1)
        } catch (_: Exception) {
            Projection.granted(this, null)
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK && data != null) {
            ProjectionService.start(this, resultCode, data)
        } else {
            Projection.granted(this, null)
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}

/** Android 10 only allows screen recording from a foreground service; this is it. */
class ProjectionService : Service() {
    companion object {
        fun start(ctx: Context, code: Int, data: Intent) {
            val i = Intent(ctx, ProjectionService::class.java).putExtra("code", code).putExtra("data", data)
            ctx.startForegroundService(i)
        }

        fun stop(ctx: Context) {
            try { ctx.stopService(Intent(ctx, ProjectionService::class.java)) } catch (_: Exception) {}
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(NotificationChannel("snap", "Snap bubble", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "snap")
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle("Snap bubble is ready")
            .setContentText("Switch the bubble off to stop screen capture.")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, n)
        }

        val code = intent?.getIntExtra("code", 0) ?: 0
        @Suppress("DEPRECATION")
        val data: Intent? = intent?.getParcelableExtra("data")
        val p = try {
            if (data == null) null
            else getSystemService(MediaProjectionManager::class.java)?.getMediaProjection(code, data)
        } catch (_: Throwable) {
            null
        }
        p?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                if (Projection.mp === p) Projection.mp = null
                stopSelf()
            }
        }, Handler(Looper.getMainLooper()))
        Projection.granted(this, p)
        if (p == null) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        val p = Projection.mp
        Projection.mp = null
        try { p?.stop() } catch (_: Throwable) {}
        super.onDestroy()
    }
}
