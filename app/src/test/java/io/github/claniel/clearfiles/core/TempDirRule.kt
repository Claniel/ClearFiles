package io.github.claniel.clearfiles.core

import org.junit.rules.TemporaryFolder
import java.io.File

/** Small helpers to build folder trees in a temporary folder. */
fun TemporaryFolder.dir(path: String): File = File(root, path).apply { mkdirs() }

fun TemporaryFolder.file(path: String, content: String = path, modified: Long? = null): File =
    File(root, path).apply {
        parentFile?.mkdirs()
        writeText(content)
        if (modified != null) setLastModified(modified)
    }

fun File.tree(): List<String> =
    walkTopDown().filter { it != this }.map { it.relativeTo(this).path + if (it.isDirectory) "/" else "" }.sorted().toList()
