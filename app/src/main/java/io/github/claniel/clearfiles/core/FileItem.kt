package io.github.claniel.clearfiles.core

import java.io.File

/** One entry of a folder listing. Plain data, so the UI never touches the disk while drawing. */
data class FileItem(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    /** Number of visible entries inside a folder, or -1 when unknown or not a folder. */
    val childCount: Int = -1,
) {
    val file: File get() = File(path)
    val isHidden: Boolean get() = name.startsWith(".")
    val extension: String get() = if (isDirectory) "" else extensionOf(name)
    val kind: FileKind get() = if (isDirectory) FileKind.FOLDER else FileKind.of(name)

    companion object {
        fun from(file: File, childCount: Int = -1): FileItem {
            val dir = file.isDirectory
            return FileItem(
                path = file.path,
                name = file.name,
                isDirectory = dir,
                size = if (dir) 0L else file.length(),
                lastModified = file.lastModified(),
                childCount = childCount,
            )
        }
    }
}

/** Lower case extension without the dot, "" when there is none. A leading dot (".bashrc") is not an extension. */
fun extensionOf(name: String): String {
    val dot = name.lastIndexOf('.')
    return if (dot <= 0 || dot == name.length - 1) "" else name.substring(dot + 1).lowercase()
}
