package com.clipsolve.boox

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

fun Context.dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

private fun Context.box(filled: Boolean) = GradientDrawable().apply {
    setColor(if (filled) Color.BLACK else Color.WHITE)
    setStroke(dp(2f), Color.BLACK)
    cornerRadius = dp(8f).toFloat()
}

/** Big, high-contrast button that reads well on e-ink. */
fun Context.button(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
    text = label
    textSize = 17f
    typeface = Typeface.DEFAULT_BOLD
    gravity = Gravity.CENTER
    setTextColor(Color.BLACK)
    background = box(false)
    minHeight = dp(50f)
    minimumHeight = dp(50f)
    setPadding(dp(14f), dp(6f), dp(14f), dp(6f))
    isClickable = true
    setOnClickListener { onClick() }
}

fun TextView.setOn(on: Boolean) {
    background = context.box(on)
    setTextColor(if (on) Color.WHITE else Color.BLACK)
}

/** A horizontally scrollable row of buttons. */
fun Context.toolbar(vararg items: View): HorizontalScrollView {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
    }
    for (v in items) {
        row.addView(v, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { marginEnd = dp(8f) })
    }
    return HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        setBackgroundColor(Color.WHITE)
        addView(row)
    }
}

fun Context.displayName(uri: Uri): String {
    try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val name = c.getString(0)
                if (!name.isNullOrBlank()) return name
            }
        }
    } catch (_: Exception) {
    }
    return uri.lastPathSegment ?: "PDF"
}
