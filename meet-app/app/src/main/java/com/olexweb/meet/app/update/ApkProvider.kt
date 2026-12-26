package com.olexweb.meet.app.update

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/** Hands the downloaded update (and nothing else) to Android's installer, read-only. Direct build only. */
class ApkProvider : ContentProvider() {
    override fun onCreate() = true
    private fun file(u: Uri): File {
        val c = context ?: throw FileNotFoundException()
        if (Updater.FILE != u.lastPathSegment) throw FileNotFoundException()
        val f = Updater.file(c); if (!f.isFile) throw FileNotFoundException(); return f
    }
    override fun openFile(u: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException()
        return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(u: Uri, cols: Array<out String>?, sel: String?, args: Array<out String>?, order: String?): Cursor {
        val c = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
        runCatching { val f = file(u); c.addRow(arrayOf<Any>(Updater.FILE, f.length())) }
        return c
    }
    override fun getType(u: Uri) = "application/vnd.android.package-archive"
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
