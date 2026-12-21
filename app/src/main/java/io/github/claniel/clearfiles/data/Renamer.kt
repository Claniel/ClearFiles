package io.github.claniel.clearfiles.data

import android.content.Context
import io.github.claniel.clearfiles.core.NameResult
import io.github.claniel.clearfiles.core.NameRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Renames [from] to the typed [name] in the same folder, and tells the media index. */
suspend fun renameFile(context: Context, from: File, name: String): NameResult = withContext(Dispatchers.IO) {
    val parent = from.parentFile ?: return@withContext NameResult.Failed
    NameRules.problemIn(parent, name, current = from)?.let { return@withContext NameResult.Invalid(it) }
    val to = File(parent, name.trim())
    if (to.path == from.path) return@withContext NameResult.Done(to)
    val ok = if (to.name.equals(from.name, ignoreCase = true)) {
        // Case only rename on storage that ignores case: go through a temporary name.
        val temp = File(parent, ".${from.name}.renaming")
        from.renameTo(temp) && temp.renameTo(to)
    } else {
        from.renameTo(to)
    }
    if (ok) {
        MediaIndex.update(context, listOf(from, to))
        NameResult.Done(to)
    } else {
        NameResult.Failed
    }
}

/**
 * Checks the typed name for a new ZIP file in [dir] (".zip" is added when missing).
 * Returns the file to create, or what is wrong with the name.
 */
suspend fun zipTarget(dir: File, name: String): NameResult = withContext(Dispatchers.IO) {
    val trimmed = name.trim()
    val full = if (trimmed.endsWith(".zip", ignoreCase = true)) trimmed else "$trimmed.zip"
    NameRules.problemIn(dir, full)?.let { return@withContext NameResult.Invalid(it) }
    NameResult.Done(File(dir, full))
}

/** A free name for a ZIP file made from [files] in [dir]: "Photos.zip", or [fallback] for several. */
fun suggestZipName(dir: File, files: List<File>, fallback: String): String {
    val single = files.singleOrNull()
    val base = when {
        single == null -> fallback
        single.isDirectory -> single.name
        else -> NameRules.splitName(single.name).first.ifBlank { single.name }
    }
    return NameRules.uniqueName(dir, "$base.zip")
}
