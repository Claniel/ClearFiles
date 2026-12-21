package io.github.claniel.clearfiles.core

import java.io.File

object FileLister {
    /** Above this many entries we skip counting what is inside each sub folder, to stay fast. */
    private const val COUNT_LIMIT = 3000

    /**
     * Reads a folder. Returns null when the folder cannot be read at all (no permission, or a
     * folder Android keeps private such as Android/data).
     */
    fun list(dir: File, showHidden: Boolean): List<FileItem>? {
        val files = dir.listFiles() ?: return null
        val visible = if (showHidden) files.asList() else files.filter { !it.name.startsWith(".") }
        val countChildren = visible.size <= COUNT_LIMIT
        return visible.map { f ->
            val count = if (countChildren && f.isDirectory) countVisible(f, showHidden) else -1
            FileItem.from(f, count)
        }
    }

    private fun countVisible(dir: File, showHidden: Boolean): Int {
        val names = dir.list() ?: return -1
        return if (showHidden) names.size else names.count { !it.startsWith(".") }
    }
}
