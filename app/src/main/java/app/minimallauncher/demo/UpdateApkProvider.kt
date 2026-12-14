package app.minimallauncher.demo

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

/** Provides the verified APK to Android's installer through a temporary read grant. */
class UpdateApkProvider : ContentProvider() {
    companion object {
        private const val APK_NAME = "Launcher-update.apk"
        private const val APK_TYPE = "application/vnd.android.package-archive"

        internal fun file(context: Context) = File(context.cacheDir, APK_NAME)

        internal fun uri(context: Context): Uri =
            Uri.Builder().scheme("content").authority("${context.packageName}.update").appendPath(APK_NAME).build()
    }

    override fun onCreate() = true

    override fun getType(uri: Uri): String? = if (uri == uri(requireNotNull(context))) APK_TYPE else null

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val context = requireNotNull(context)
        if (mode != "r" || uri != uri(context)) throw FileNotFoundException()
        return ParcelFileDescriptor.open(file(context), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val context = requireNotNull(context)
        if (uri != uri(context)) return null
        val columns = projection?.filter { it == OpenableColumns.DISPLAY_NAME || it == OpenableColumns.SIZE }
            ?: listOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns.toTypedArray(), 1).apply {
            val apk = file(context)
            if (apk.isFile) addRow(columns.map { if (it == OpenableColumns.DISPLAY_NAME) APK_NAME else apk.length() })
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
}
