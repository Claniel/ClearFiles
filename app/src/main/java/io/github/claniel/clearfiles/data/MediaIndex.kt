package io.github.claniel.clearfiles.data

import android.content.Context
import android.media.MediaScannerConnection
import java.io.File

/**
 * Tells Android's media index about files we added or removed, so galleries and music apps
 * see the change right away instead of after the next reboot.
 */
object MediaIndex {
    fun update(context: Context, paths: Collection<File>) {
        val list = paths.flatMap { f ->
            if (f.isDirectory) f.walkTopDown().maxDepth(8).map { it.path }.take(5000).toList() else listOf(f.path)
        }.distinct()
        if (list.isEmpty()) return
        MediaScannerConnection.scanFile(context.applicationContext, list.toTypedArray(), null, null)
    }
}
