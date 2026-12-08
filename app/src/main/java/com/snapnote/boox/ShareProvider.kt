package com.snapnote.boox

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/** Lends the images made by "Ask AI" (cache/share) read-only to the app they're sent to. */
class ShareProvider : ContentProvider() {
    companion object {
        const val AUTHORITY = "com.snapnote.boox.share"

        fun dir(ctx: Context): File = File(ctx.cacheDir, "share").apply { mkdirs() }

        fun uriFor(f: File): Uri = Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(f.name).build()
    }

    private fun fileFor(uri: Uri): File {
        val name = uri.lastPathSegment
        if (name == null || name.contains('/') || name.contains("..")) throw FileNotFoundException()
        val f = File(dir(context ?: throw FileNotFoundException()), name)
        if (!f.exists()) throw FileNotFoundException(name)
        return f
    }

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.MODE_READ_ONLY)

    override fun getType(uri: Uri): String = "image/png"

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor? =
        try {
            val f = fileFor(uri)
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf<Any>(f.name, f.length())) }
        } catch (_: FileNotFoundException) {
            null
        }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}
