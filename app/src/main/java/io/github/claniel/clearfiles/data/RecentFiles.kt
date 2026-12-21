package io.github.claniel.clearfiles.data

import android.content.ContentResolver
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import io.github.claniel.clearfiles.core.FileItem
import io.github.claniel.clearfiles.core.showInRecent
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The newest files on the phone, from Android's media index: photos, videos, music, documents
 * and downloads changed in the last few days. Everything stays on the phone; this only asks the
 * index, it never reads file contents.
 */
object RecentFiles {
    const val DAYS = 7
    const val LIMIT = 24

    fun load(context: Context, showHidden: Boolean, days: Int = DAYS, limit: Int = LIMIT): List<FileItem> {
        val since = System.currentTimeMillis() / 1000 - TimeUnit.DAYS.toSeconds(days.toLong())
        @Suppress("DEPRECATION") // DATA is still filled in for apps with all files access.
        val pathColumn = MediaStore.MediaColumns.DATA
        val projection = arrayOf(pathColumn, MediaStore.MediaColumns.DATE_MODIFIED)
        val args = Bundle().apply {
            putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${MediaStore.MediaColumns.DATE_MODIFIED} >= ? AND ${MediaStore.MediaColumns.SIZE} > 0 AND " +
                    "${MediaStore.MediaColumns.MIME_TYPE} IS NOT NULL",
            )
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(since.toString()))
            // Some rows get dropped below (hidden, gone, private); ask for a few more.
            val order = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, order)
                putInt(ContentResolver.QUERY_ARG_LIMIT, limit * 4)
            } else {
                // The media index before Android 11 only knows a limit written into the order.
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "$order LIMIT ${limit * 4}")
            }
        }
        val out = ArrayList<FileItem>()
        val seen = HashSet<String>()
        try {
            context.contentResolver.query(MediaStore.Files.getContentUri("external"), projection, args, null)?.use { c ->
                val pathIndex = c.getColumnIndexOrThrow(pathColumn)
                while (c.moveToNext() && out.size < limit) {
                    val path = c.getString(pathIndex) ?: continue
                    if (!seen.add(path)) continue
                    if (!showInRecent(path, showHidden)) continue
                    val file = File(path)
                    if (!file.isFile) continue
                    out += FileItem.from(file)
                }
            }
        } catch (_: RuntimeException) {
            // The index can be busy or unavailable (rare); recent files are just a shortcut.
        }
        // The index rounds dates to seconds; sort by the real ones.
        return out.sortedByDescending { it.lastModified }
    }
}
