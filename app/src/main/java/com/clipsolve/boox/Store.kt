package com.clipsolve.boox

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class Status(val code: String, val label: String) {
    SOLVED("solved", "Solved"),
    FAILED("failed", "Couldn't solve"),
    REVIEW("review", "Look again");

    companion object {
        fun of(code: String?): Status? = values().firstOrNull { it.code == code }
    }
}

/** A marked question: page index (0-based) and the box as fractions of the page (0..1, top-left origin). */
data class Mark(
    val id: String,
    val page: Int,
    val l: Float,
    val t: Float,
    val r: Float,
    val b: Float,
    val status: Status,
)

fun newMarkId(): String =
    "m" + System.currentTimeMillis().toString(36) + (1000 + (Math.random() * 8999).toInt()).toString(36)

/** Small key-value store for the app's own settings and a copy of the marks. */
class Store(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("clipsolve", Context.MODE_PRIVATE)

    var lastBook: String?
        get() = sp.getString("lastBook", null)
        set(v) = sp.edit().putString("lastBook", v).apply()

    /** Use the Onyx fast pen. Switched off automatically if it ever crashes. */
    var fastPen: Boolean
        get() = sp.getBoolean("fastPen", true)
        set(v) { sp.edit().putBoolean("fastPen", v).commit() }

    /** True while the fast pen is running, so a crash can be blamed on it. */
    var penRunning: Boolean
        get() = sp.getBoolean("penRunning", false)
        set(v) { sp.edit().putBoolean("penRunning", v).commit() }

    var background: String?
        get() = sp.getString("background", null)
        set(v) = sp.edit().putString("background", v).apply()

    var backgroundName: String?
        get() = sp.getString("backgroundName", null)
        set(v) = sp.edit().putString("backgroundName", v).apply()

    fun bookName(book: String): String? = sp.getString("name:$book", null)
    fun setBookName(book: String, name: String) = sp.edit().putString("name:$book", name).apply()

    fun lastPage(book: String): Int = sp.getInt("page:$book", 0)
    fun setLastPage(book: String, page: Int) = sp.edit().putInt("page:$book", page).apply()

    fun marks(book: String): MutableList<Mark> {
        val out = mutableListOf<Mark>()
        try {
            val arr = JSONArray(sp.getString("marks:$book", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val s = Status.of(o.optString("s")) ?: continue
                out += Mark(
                    o.getString("id"), o.getInt("p"),
                    o.getDouble("l").toFloat(), o.getDouble("t").toFloat(),
                    o.getDouble("r").toFloat(), o.getDouble("b").toFloat(), s,
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun saveMarks(book: String, marks: List<Mark>) {
        val arr = JSONArray()
        for (m in marks) {
            arr.put(
                JSONObject().put("id", m.id).put("p", m.page)
                    .put("l", m.l.toDouble()).put("t", m.t.toDouble())
                    .put("r", m.r.toDouble()).put("b", m.b.toDouble())
                    .put("s", m.status.code),
            )
        }
        sp.edit().putString("marks:$book", arr.toString()).apply()
    }
}
