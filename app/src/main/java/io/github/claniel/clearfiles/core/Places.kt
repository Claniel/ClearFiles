package io.github.claniel.clearfiles.core

import java.io.File

/**
 * True for Android/data and Android/obb on a storage volume, and everything inside them.
 * Since Android 11 only the app a folder there belongs to can see into it; no file manager can.
 */
fun isAppPrivateArea(dir: File, volumeRoot: File): Boolean {
    val root = volumeRoot.path.trimEnd('/')
    val path = dir.path.trimEnd('/')
    if (path != root && !path.startsWith("$root/")) return false
    val parts = path.removePrefix(root).split('/').filter { it.isNotEmpty() }
    return parts.size >= 2 &&
        parts[0].equals("Android", ignoreCase = true) &&
        (parts[1].equals("data", ignoreCase = true) || parts[1].equals("obb", ignoreCase = true))
}

/** True when the file or any folder on its path is hidden (its name starts with a dot). */
fun isInHiddenPlace(path: String): Boolean =
    path.split('/').any { it.length > 1 && it.startsWith(".") }

/** Recent files skip hidden files (unless shown), half written copies and app private folders. */
fun showInRecent(path: String, showHidden: Boolean): Boolean {
    val name = path.substringAfterLast('/')
    if (name.endsWith(".part") || name.endsWith(".renaming")) return false
    if (path.contains("/Android/data/") || path.contains("/Android/obb/")) return false
    if (!showHidden && isInHiddenPlace(path)) return false
    return true
}

/** Result of creating or renaming something from a name the user typed. */
sealed interface NameResult {
    data class Done(val file: File) : NameResult
    data class Invalid(val problem: NameProblem) : NameResult
    data object Failed : NameResult
}
