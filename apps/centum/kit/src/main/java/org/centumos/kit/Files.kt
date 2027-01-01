package org.centumos.kit

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException

/**
 * Lends single files of an app to another app. Nothing is open by itself: every file needs a grant together with the intent,
 * and Android checks that a grant for reading is not used for writing. New files cannot be made from outside.
 * The manifest of the app names the provider with the authority "<package>.files".
 */
class Files : ContentProvider() {
    override fun onCreate() = true

    private fun file(uri: Uri): File {
        val root = context!!.filesDir.canonicalFile
        val file = File(root, uri.path.orEmpty()).canonicalFile
        // A name with ".." must not lead out of the folder.
        if (!file.path.startsWith(root.path + File.separator) || !file.isFile) throw FileNotFoundException(uri.toString())
        return file
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.parseMode(mode))
    }

    override fun query(uri: Uri, columns: Array<String>?, where: String?, arguments: Array<String>?, order: String?): Cursor {
        val file = file(uri)
        val names = columns ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(names, 1).apply {
            addRow(names.map { if (it == OpenableColumns.DISPLAY_NAME) file.name else if (it == OpenableColumns.SIZE) file.length() else null })
        }
    }

    override fun getType(uri: Uri) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(uri.path.orEmpty().substringAfterLast('.').lowercase()) ?: "application/octet-stream"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, where: String?, arguments: Array<String>?) = 0
    override fun delete(uri: Uri, where: String?, arguments: Array<String>?) = 0

    companion object {
        /** [file] lies somewhere in the files folder of the app. */
        fun uri(context: Context, file: File): Uri =
            Uri.Builder().scheme("content").authority(context.packageName + ".files").path(file.relativeTo(context.filesDir).invariantSeparatorsPath).build()
    }
}
