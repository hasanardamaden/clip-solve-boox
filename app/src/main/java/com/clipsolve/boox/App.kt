package com.clipsolve.boox

import android.app.Application
import android.content.Context
import android.os.Build
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import org.lsposed.hiddenapibypass.HiddenApiBypass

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
        PDFBoxResourceLoader.init(applicationContext)
        BookDoc.app = applicationContext
    }
}
