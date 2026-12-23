package com.snapnote.boox

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.SharedMemory
import java.util.concurrent.Executors

/**
 * Screenshots from Capture Core (when it's installed): one screen-capture permission shared by
 * Snap Note and Float AI, so starting one doesn't stop the other's capture and "Start now?" is
 * asked once. Same protocol as Capture Core's CaptureService (and Float AI's CoreClient).
 */
object CoreClient {
    const val PKG = "com.capturecore.app"
    private const val MSG_CAPTURE = 1
    private const val MSG_RESULT = 2
    private const val MSG_WAIT_READY = 3
    private const val MSG_READY = 4

    fun installed(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(PKG, 0)
        true
    } catch (_: Exception) {
        false
    }

    private class Job(
        val since: Long,
        val delay: Long,
        val cb: (Bitmap?, String?) -> Unit,
    ) {
        var askedConsent = false
        var retried = false
        var decoding = false
        var delayNow = delay
    }

    private val decoder = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private var service: Messenger? = null
    private var binding = false
    private val queue = ArrayList<(Messenger?) -> Unit>()
    private val jobs = HashMap<Int, Job>()
    private var nextId = 1

    private val incoming = Messenger(Handler(Looper.getMainLooper(), Handler.Callback { onReply(it); true }))

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, b: IBinder?) {
            binding = false
            service = b?.let { Messenger(it) }
            flush()
        }

        override fun onServiceDisconnected(name: ComponentName?) = lost()
        override fun onBindingDied(name: ComponentName?) = lost()
        override fun onNullBinding(name: ComponentName?) {
            binding = false
            flush()
        }
    }

    /** Capture Core was closed (e.g. by BOOX): connect again and repeat what was waiting, once. */
    private fun lost() {
        service = null
        binding = false
        try { app.unbindService(conn) } catch (_: Throwable) {}
        for (id in jobs.keys.toList()) {
            val j = jobs[id] ?: continue
            if (j.decoding) continue
            if (j.retried) finish(id, null, "gone") else {
                j.retried = true
                j.askedConsent = false
                request(id)
            }
        }
    }

    private fun withService(f: (Messenger?) -> Unit) {
        service?.let { f(it); return }
        queue += f
        if (binding) return
        binding = true
        val ok = try {
            app.bindService(
                Intent().setComponent(ComponentName(PKG, "$PKG.CaptureService")),
                conn,
                Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT,
            )
        } catch (_: Throwable) {
            false
        }
        if (!ok) {
            binding = false
            try { app.unbindService(conn) } catch (_: Throwable) {}
            flush()
        } else {
            main.postDelayed({ if (binding) { binding = false; flush() } }, 8000)
        }
    }

    private fun flush() {
        val q = ArrayList(queue)
        queue.clear()
        val s = service
        for (f in q) f(s)
    }

    /**
     * A screenshot of the whole screen, to [cb] on the main thread: the picture, or null and why
     * ("nocore": Capture Core missing or unreachable, "refused": "Start now?" was declined, other: failed).
     * [since]: uptime when your windows started to hide (only a newer frame is taken, 0 = any);
     * [delayMs]: wait this long first.
     */
    fun capture(ctx: Context, since: Long, delayMs: Long, cb: (Bitmap?, String?) -> Unit) {
        app = ctx.applicationContext
        val id = nextId++
        jobs[id] = Job(since, delayMs, cb)
        main.postDelayed({ finish(id, null, "timeout") }, 120_000)
        request(id)
    }

    private fun request(id: Int) {
        val job = jobs[id] ?: return
        withService { m ->
            if (jobs[id] !== job) return@withService
            if (m == null) {
                finish(id, null, "nocore")
                return@withService
            }
            val msg = Message.obtain(null, MSG_CAPTURE, id, 0)
            msg.data = Bundle().apply {
                putLong("since", job.since)
                putLong("delay", job.delayNow)
            }
            msg.replyTo = incoming
            try {
                m.send(msg)
            } catch (_: Throwable) {
                lost()
            }
        }
    }

    private fun onReply(m: Message) {
        val id = m.arg1
        val job = jobs[id]
        val d = m.data
        d.classLoader = SharedMemory::class.java.classLoader
        if (m.what == MSG_RESULT && d.getBoolean("ok")) {
            @Suppress("DEPRECATION")
            val mem: SharedMemory? = d.getParcelable("mem")
            if (job == null || job.decoding) {
                mem?.close()
                return
            }
            if (mem == null) return finish(id, null, "failed")
            job.decoding = true
            decoder.execute {
                val bmp = toBitmap(mem, d.getInt("w"), d.getInt("h"))
                main.post { finish(id, bmp, if (bmp == null) "failed" else null) }
            }
            return
        }
        if (job == null || job.decoding) return
        when (m.what) {
            MSG_RESULT -> {
                when (val err = d.getString("error")) {
                    "consent" -> if (!job.askedConsent) askConsent(id) else finish(id, null, "refused")
                    else -> finish(id, null, err ?: "failed")
                }
            }
            MSG_READY -> {
                if (d.getBoolean("ok")) {
                    // Capture just started: wait until the question has left the screen.
                    // Keep the original cutoff. The first new frame can arrive before MSG_READY.
                    job.delayNow = 700
                    request(id)
                } else {
                    finish(id, null, "refused")
                }
            }
        }
    }

    /** Capture is off: Capture Core asks "Start now?"; the screenshot follows once it's on. */
    private fun askConsent(id: Int) {
        val job = jobs[id] ?: return
        job.askedConsent = true
        try {
            app.startActivity(
                Intent().setComponent(ComponentName(PKG, "$PKG.ConsentActivity"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Throwable) {
            finish(id, null, "nocore")
            return
        }
        withService { m ->
            if (jobs[id] !== job) return@withService
            if (m == null) {
                finish(id, null, "nocore")
                return@withService
            }
            val msg = Message.obtain(null, MSG_WAIT_READY, id, 0)
            msg.replyTo = incoming
            try { m.send(msg) } catch (_: Throwable) { lost() }
        }
    }

    /** Copy large BOOX frames off the UI thread. Always release the map and descriptor. */
    private fun toBitmap(mem: SharedMemory, w: Int, h: Int): Bitmap? = try {
        mem.use {
            require(w > 0 && h > 0 && w.toLong() * h <= mem.size / 4)
            val buf = mem.mapReadOnly()
            try {
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(buf) }
            } finally {
                SharedMemory.unmap(buf)
            }
        }
    } catch (_: Throwable) {
        null
    }

    private fun finish(id: Int, bmp: Bitmap?, err: String?) {
        val job = jobs.remove(id) ?: return
        try { job.cb(bmp, err) } catch (_: Throwable) {}
    }
}
