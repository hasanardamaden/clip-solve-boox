package com.snapnote.boox

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.HorizontalScrollView
import android.widget.ImageView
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

/** Toolbar button showing a symbol; hold it to see its name. */
fun Context.iconButton(kind: Icon.Kind, name: String, onClick: () -> Unit): ImageView = ImageView(this).apply {
    setImageDrawable(Icon(kind))
    background = box(false)
    setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
    minimumWidth = dp(56f)
    minimumHeight = dp(50f)
    setName(name)
    isClickable = true
    setOnClickListener { onClick() }
}

/** Name shown when the button is held (and read by screen readers). */
fun View.setName(name: String) {
    contentDescription = name
    tooltipText = name
}

/** Black button with a white symbol = switched on. */
fun ImageView.setIconOn(on: Boolean) {
    background = context.box(on)
    (drawable as? Icon)?.color = if (on) Color.WHITE else Color.BLACK
}

/** Grey symbol = nothing to do there (e.g. no older note). */
fun ImageView.setIconUsable(usable: Boolean) {
    (drawable as? Icon)?.color = if (usable) Color.BLACK else Color.LTGRAY
}

fun TextView.setOn(on: Boolean) {
    background = context.box(on)
    setTextColor(if (on) Color.WHITE else Color.BLACK)
}

fun Context.label(text: String, sizeSp: Float = 16f, bold: Boolean = false): TextView = TextView(this).apply {
    this.text = text
    textSize = sizeSp
    setTextColor(Color.BLACK)
    if (bold) typeface = Typeface.DEFAULT_BOLD
}

/** A horizontally scrollable row of buttons with a black line under it. */
fun Context.toolbar(vararg items: View): LinearLayout {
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
    val scroll = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(row)
    }
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.WHITE)
        addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(View(this@toolbar).apply { setBackgroundColor(Color.BLACK) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f)))
    }
}

/** Hides the status and navigation bars (swipe from the edge brings them back). */
fun Activity.goFullscreen() {
    try {
        // Reading decorView first creates the window's views if they don't exist yet;
        // window.insetsController crashes (Android 13) when called before that.
        val decor = window.decorView
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            decor.windowInsetsController?.let {
                it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            decor.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        }
    } catch (_: Throwable) {
        // Bars stay visible: harmless.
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
