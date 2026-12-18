package com.modelforphone.qwen35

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

class CaptureFileProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = "image/jpeg"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val file = resolveFile(uri)
        val columns = projection?.map { it }?.toTypedArray()
            ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns).apply {
            val row = Array<Any?>(columns.size) { null }
            columns.forEachIndexed { index, column ->
                when (column) {
                    OpenableColumns.DISPLAY_NAME -> row[index] = file.name
                    OpenableColumns.SIZE -> row[index] = file.length()
                }
            }
            addRow(row)
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val file = resolveFile(uri)
        file.parentFile?.mkdirs()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    private fun resolveFile(uri: Uri): File {
        val name = uri.lastPathSegment
            ?.takeIf { it.isNotBlank() && !it.contains('/') && !it.contains("..") }
            ?: throw FileNotFoundException("Invalid capture uri: " + uri)
        val baseDir = File((context ?: throw FileNotFoundException("No context")).cacheDir, CAPTURE_DIR)
        val basePath = baseDir.canonicalFile
        val filePath = File(baseDir, name).canonicalFile
        if (!filePath.path.startsWith(basePath.path + File.separator)) {
            throw FileNotFoundException("Capture path escapes cache directory")
        }
        return filePath
    }

    companion object {
        const val AUTHORITY = "com.modelforphone.qwen35.capture"
        private const val CAPTURE_DIR = "camera_capture"

        fun createCapture(context: Context): Pair<File, Uri> {
            val dir = File(context.cacheDir, CAPTURE_DIR).apply { mkdirs() }
            val name = "capture_" + System.currentTimeMillis() + ".jpg"
            val file = File(dir, name)
            val uri = Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(name)
                .build()
            return file to uri
        }
    }
}
