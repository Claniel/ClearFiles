package io.github.claniel.clearfiles.core

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.file.Files

/**
 * Matches file names against what the user typed. Plain text matches anywhere in the name and
 * ignores case; "*" and "?" work as wildcards ("*.pdf", "IMG_20??").
 */
class NameMatcher(query: String) {
    private val text = query.trim()
    private val regex: Regex? = if (text.contains('*') || text.contains('?')) {
        val pattern = buildString {
            text.forEach { c ->
                when (c) {
                    '*' -> append(".*")
                    '?' -> append('.')
                    else -> append(Regex.escape(c.toString()))
                }
            }
        }
        Regex(pattern, RegexOption.IGNORE_CASE)
    } else {
        null
    }

    val isEmpty: Boolean get() = text.isEmpty()

    fun matches(name: String): Boolean = when {
        text.isEmpty() -> false
        regex != null -> regex.matches(name)
        else -> name.contains(text, ignoreCase = true)
    }
}

/**
 * Walks the folder tree below [root] breadth first, so matches close to the top come first.
 * Calls [onMatch] for each hit and stops after [limit] hits. Returns true when the limit was hit.
 */
suspend fun searchTree(
    root: File,
    query: String,
    includeHidden: Boolean,
    limit: Int = 1000,
    onMatch: suspend (File) -> Unit,
): Boolean {
    val ctx = currentCoroutineContext()
    val matcher = NameMatcher(query)
    if (matcher.isEmpty) return false
    var found = 0
    val queue = ArrayDeque<File>().apply { add(root) }
    while (queue.isNotEmpty()) {
        ctx.ensureActive()
        val children = queue.removeFirst().listFiles() ?: continue
        children.sortWith { a, b -> NaturalOrder.compare(a.name, b.name) }
        for (child in children) {
            if (!includeHidden && child.name.startsWith(".")) continue
            if (matcher.matches(child.name)) {
                onMatch(child)
                if (++found >= limit) return true
            }
            if (child.isDirectory && !Files.isSymbolicLink(child.toPath())) queue.add(child)
        }
    }
    return false
}
