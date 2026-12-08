package com.snapnote.boox

import android.content.Context

/** The app's small settings. */
class Store(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("snapnote", Context.MODE_PRIVATE)

    /** Bubble switched on (quick tile or the app's button). */
    var bubbleOn: Boolean
        get() = sp.getBoolean("bubbleOn", false)
        set(v) = sp.edit().putBoolean("bubbleOn", v).apply()

    /** Where you last left the bubble (-1 = not moved yet). */
    var bubbleX: Int
        get() = sp.getInt("bubbleX", -1)
        set(v) = sp.edit().putInt("bubbleX", v).apply()
    var bubbleY: Int
        get() = sp.getInt("bubbleY", -1)
        set(v) = sp.edit().putInt("bubbleY", v).apply()

    /** Use the Onyx fast pen. Switched off automatically if it ever crashes. */
    var fastPen: Boolean
        get() = sp.getBoolean("fastPen", true)
        set(v) { sp.edit().putBoolean("fastPen", v).commit() }

    /** True while the fast pen is running, so a crash can be blamed on it. */
    var penRunning: Boolean
        get() = sp.getBoolean("penRunning", false)
        set(v) { sp.edit().putBoolean("penRunning", v).commit() }

    /** Name of the template PDF you picked (the file itself is copied into the app). */
    var templateName: String?
        get() = sp.getString("templateName", null)
        set(v) = sp.edit().putString("templateName", v).apply()

    /** The note that's open (or was open last): its folder name in files/notes. */
    var currentNote: String?
        get() = sp.getString("currentNote", null)
        set(v) { sp.edit().putString("currentNote", v).commit() }

    /** Which page of the template PDF is used (0-based). */
    var templatePage: Int
        get() = sp.getInt("templatePage", 0)
        set(v) = sp.edit().putInt("templatePage", v).apply()
}
