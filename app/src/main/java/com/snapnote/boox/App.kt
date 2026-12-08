package com.snapnote.boox

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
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
                HiddenApiBypass.addHiddenApiExemptions("")
            } catch (_: Throwable) {
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        installCrashReporter()
        // The Onyx pen SDK runs its work through these; without them it crashes on first use.
        try { RxManager.Builder.initAppContext(this) } catch (_: Throwable) {}
        try { ResManager.init(this) } catch (_: Throwable) {}

        // The bubble hides while any of this app's screens is open, and comes back when you leave.
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) {
                started++
                BubbleService.instance?.refreshBubble()
            }

            override fun onActivityStopped(a: Activity) {
                started = maxOf(0, started - 1)
                BubbleService.instance?.refreshBubble()
            }

            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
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
                    append("Snap Note ").append(appVersion()).append('\n')
                    append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                    append(", Android ").append(Build.VERSION.RELEASE).append('\n')
                    append("Thread: ").append(thread.name).append('\n')
                    append(sw.toString().take(12000))
                }
                File(filesDir, CRASH_FILE).writeText(text)
                val store = Store(this)
                if (store.penRunning) {
                    store.fastPen = false
                    store.penRunning = false
                }
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }

    companion object {
        const val CRASH_FILE = "last-crash.txt"

        @Volatile private var started = 0

        /** True while one of this app's screens is on screen. */
        val appVisible get() = started > 0
    }
}

/** "build N": the GitHub build this APK came from. */
fun Context.appVersion(): String =
    try { packageManager.getPackageInfo(packageName, 0).versionName ?: "?" } catch (_: Exception) { "?" }
