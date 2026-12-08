package com.clipsolve.boox

import android.app.Application
import android.content.Context
import android.os.Build
import com.onyx.android.sdk.base.utils.ResManager
import com.onyx.android.sdk.rx.RxManager
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

class App : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // Must run before any Onyx SDK class loads, or the pen SDK silently gets no events.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                HiddenApiBypass.setHiddenApiExemptions("")
            } catch (_: Throwable) {
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        installCrashReporter()
        BookDoc.app = applicationContext
        // The Onyx pen SDK runs its work through these; without them it crashes on first use.
        try { RxManager.Builder.initAppContext(this) } catch (_: Throwable) {}
        try { ResManager.init(this) } catch (_: Throwable) {}
    }

    /**
     * If the app ever crashes, keep the error so the next launch can show it (with a Copy button).
     * If it crashed while the fast pen was running, switch the fast pen off so the app stays usable.
     */
    private fun installCrashReporter() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val sw = StringWriter()
                error.printStackTrace(PrintWriter(sw))
                val text = buildString {
                    append("Clip & Solve ").append(BuildInfo.VERSION).append('\n')
                    append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                    append(", Android ").append(Build.VERSION.RELEASE).append('\n')
                    append("Thread: ").append(thread.name).append('\n')
                    append(sw.toString().take(12000))
                }
                File(filesDir, CRASH_FILE).writeText(text)
                val sp = getSharedPreferences("clipsolve", MODE_PRIVATE)
                if (sp.getBoolean("penRunning", false)) {
                    sp.edit().putBoolean("fastPen", false).putBoolean("penRunning", false).commit()
                }
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }

    companion object {
        const val CRASH_FILE = "last-crash.txt"
    }
}

object BuildInfo {
    const val VERSION = "1.1"
}
