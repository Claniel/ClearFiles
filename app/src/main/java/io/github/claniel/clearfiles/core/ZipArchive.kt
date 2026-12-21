package io.github.claniel.clearfiles.core

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.Charset
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.coroutines.CoroutineContext

/** Why an archive could not be extracted or created. */
enum class ArchiveProblem {
    /** An entry would land outside the target folder ("../" or an absolute path): zip slip. */
    UNSAFE_PATH,

    /** It unpacks to far more than it holds, or more than [ZipLimits.maxTotalBytes]: a zip bomb. */
    TOO_BIG,

    /** More entries than [ZipLimits.maxEntries]. */
    TOO_MANY_ENTRIES,

    /** Not a ZIP file, or a damaged one. */
    NOT_A_ZIP,

    /** Uses ZIP encryption, which java.util.zip can't read. */
    ENCRYPTED,
    NO_SPACE,
    READ_FAILED,
    WRITE_FAILED,
}

class ArchiveException(val problem: ArchiveProblem, cause: Throwable? = null) : IOException(problem.name, cause)

/**
 * Limits that keep a hostile archive from filling the phone.
 *
 * [maxRatio] catches zip bombs early: an entry that grows to more than [maxRatio] times its
 * compressed size, and to more than [ratioFloorBytes], is refused. Normal files (photos, documents,
 * even big text logs) stay far below that.
 */
data class ZipLimits(
    val maxTotalBytes: Long = 16L * 1000 * 1000 * 1000,
    val maxEntries: Int = 50_000,
    val maxRatio: Long = 1000,
    val ratioFloorBytes: Long = 10L * 1000 * 1000,
)

private const val BUFFER = 256 * 1024
private const val PROGRESS_NANOS = 80_000_000L

/** Name of the folder "Extract to folder" makes: "Photos.zip" becomes "Photos". */
fun archiveFolderName(zip: File): String {
    val stem = NameRules.splitName(zip.name).first
    return stem.ifBlank { zip.name }
}

/**
 * Checks an entry name and returns its path parts, or null when it must not be extracted:
 * absolute paths ("/etc/x", "C:\x"), any ".." part, and names that are empty after cleaning.
 */
fun safeEntryParts(name: String): List<String>? {
    val normal = name.replace('\\', '/')
    if (normal.startsWith("/")) return null
    if (normal.length >= 2 && normal[1] == ':' && normal[0].isLetter()) return null
    val parts = normal.split('/').filter { it.isNotEmpty() && it != "." }
    if (parts.isEmpty() || parts.any { it == ".." }) return null
    if (parts.any { p -> p.any { it.code < 32 } }) return null
    return parts
}

private fun openZip(zip: File): ZipFile {
    fun open(charset: Charset): ZipFile {
        val z = ZipFile(zip, charset)
        try {
            // Reading every name is what fails for names in the wrong encoding.
            z.entries().asSequence().sumOf { it.name.length }
            return z
        } catch (e: IllegalArgumentException) {
            z.close()
            throw ZipException("bad entry name").apply { initCause(e) }
        }
    }

    // Android 14 and newer refuse "../" and absolute names already here ("Invalid zip entry path").
    fun isUnsafe(e: ZipException) = e.message?.contains("path", ignoreCase = true) == true

    try {
        // Names are UTF-8 in archives from current tools. Older Windows tools wrote them in the
        // DOS code page instead, which UTF-8 rejects; read those with that code page.
        return try {
            open(Charsets.UTF_8)
        } catch (first: ZipException) {
            if (isUnsafe(first)) throw first
            val dos = runCatching { Charset.forName("IBM437") }.getOrDefault(Charsets.ISO_8859_1)
            try {
                open(dos)
            } catch (_: ZipException) {
                throw first
            }
        }
    } catch (e: ZipException) {
        throw ArchiveException(if (isUnsafe(e)) ArchiveProblem.UNSAFE_PATH else ArchiveProblem.NOT_A_ZIP, e)
    } catch (e: IOException) {
        throw ArchiveException(ArchiveProblem.READ_FAILED, e)
    }
}

/**
 * Extracts [zip] into the new folder [into], which must not exist yet.
 *
 * Every entry name is checked before anything is written, so a zip slip archive leaves no trace.
 * Sizes are counted while writing (the sizes in an archive can lie). On any problem or when
 * cancelled, [into] is removed again with everything in it.
 */
suspend fun extractZip(
    zip: File,
    into: File,
    limits: ZipLimits = ZipLimits(),
    onProgress: (TransferProgress) -> Unit = {},
): File {
    val ctx = currentCoroutineContext()
    if (into.exists()) throw ArchiveException(ArchiveProblem.WRITE_FAILED)
    openZip(zip).use { archive ->
        // First pass: names, count and the sizes the archive claims.
        val entries = ArrayList<Pair<ZipEntry, List<String>>>()
        var declared = 0L
        var files = 0
        val base = into.canonicalFile
        for (entry in archive.entries()) {
            ctx.ensureActive()
            if (entries.size >= limits.maxEntries) throw ArchiveException(ArchiveProblem.TOO_MANY_ENTRIES)
            val parts = safeEntryParts(entry.name) ?: throw ArchiveException(ArchiveProblem.UNSAFE_PATH)
            val target = File(base, parts.joinToString("/"))
            if (!isSameOrInside(target, base)) throw ArchiveException(ArchiveProblem.UNSAFE_PATH)
            if (!entry.isDirectory) {
                files++
                if (entry.size > 0) declared += entry.size
            }
            entries += entry to parts
        }
        if (declared > limits.maxTotalBytes) throw ArchiveException(ArchiveProblem.TOO_BIG)
        val parent = into.absoluteFile.parentFile ?: throw ArchiveException(ArchiveProblem.WRITE_FAILED)
        val free = parent.usableSpace
        if (free in 1 until declared) throw ArchiveException(ArchiveProblem.NO_SPACE)
        val budget = if (free > 0) minOf(limits.maxTotalBytes, free) else limits.maxTotalBytes

        if (!into.mkdirs()) throw ArchiveException(ArchiveProblem.WRITE_FAILED)
        val writer = EntryWriter(ctx, limits, budget, declared, files, onProgress)
        try {
            for ((entry, parts) in entries) {
                ctx.ensureActive()
                val target = File(into, parts.joinToString("/"))
                if (entry.isDirectory) {
                    if (!target.isDirectory && !target.mkdirs()) throw ArchiveException(ArchiveProblem.WRITE_FAILED)
                } else {
                    writer.write(archive, entry, target)
                }
            }
            // Folder dates last: writing files into a folder changes its date.
            for ((entry, parts) in entries) {
                if (entry.isDirectory && entry.time > 0) File(into, parts.joinToString("/")).setLastModified(entry.time)
            }
            writer.finish()
            return into
        } catch (e: Throwable) {
            into.deleteRecursively()
            throw e
        }
    }
}

private class EntryWriter(
    private val ctx: CoroutineContext,
    private val limits: ZipLimits,
    private val budget: Long,
    private val declared: Long,
    private val files: Int,
    private val onProgress: (TransferProgress) -> Unit,
) {
    private var written = 0L
    private var filesDone = 0
    private var lastReport = 0L
    private val buffer = ByteArray(BUFFER)

    fun write(archive: ZipFile, entry: ZipEntry, target: File) {
        val parent = target.parentFile
        if (parent != null && !parent.isDirectory && !parent.mkdirs()) throw ArchiveException(ArchiveProblem.WRITE_FAILED)
        val compressed = entry.compressedSize.coerceAtLeast(1)
        var entryBytes = 0L
        try {
            archive.getInputStream(entry).use { input ->
                FileOutputStream(target).use { output ->
                    while (true) {
                        ctx.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        entryBytes += n
                        written += n
                        if (written > budget) {
                            throw ArchiveException(if (written > limits.maxTotalBytes) ArchiveProblem.TOO_BIG else ArchiveProblem.NO_SPACE)
                        }
                        if (entryBytes > limits.ratioFloorBytes && entryBytes / compressed > limits.maxRatio) {
                            throw ArchiveException(ArchiveProblem.TOO_BIG)
                        }
                        output.write(buffer, 0, n)
                        report(target.name)
                    }
                }
            }
        } catch (e: ArchiveException) {
            throw e
        } catch (e: ZipException) {
            val encrypted = e.message?.contains("encrypt", ignoreCase = true) == true
            throw ArchiveException(if (encrypted) ArchiveProblem.ENCRYPTED else ArchiveProblem.NOT_A_ZIP, e)
        } catch (e: IOException) {
            val full = e.message?.contains("ENOSPC") == true || e.message?.contains("No space", ignoreCase = true) == true
            throw ArchiveException(if (full) ArchiveProblem.NO_SPACE else ArchiveProblem.WRITE_FAILED, e)
        }
        if (entry.time > 0) target.setLastModified(entry.time)
        filesDone++
        report(target.name)
    }

    fun finish() = report("", force = true)

    private fun report(name: String, force: Boolean = false) {
        val now = System.nanoTime()
        if (!force && now - lastReport < PROGRESS_NANOS) return
        lastReport = now
        onProgress(TransferProgress(written, maxOf(declared, written), filesDone, files, name))
    }
}

private fun File.isLink(): Boolean = try {
    Files.isSymbolicLink(toPath())
} catch (_: Exception) {
    false
}

/**
 * Packs [sources] (files and whole folders, all from one folder) into the new ZIP file [target].
 * The archive is written next to the target under a temporary name and only renamed when it is
 * complete; when cancelled or failing, nothing is left behind. Symbolic links to folders are not
 * followed.
 */
suspend fun compressToZip(
    sources: List<File>,
    target: File,
    onProgress: (TransferProgress) -> Unit = {},
): File {
    val ctx = currentCoroutineContext()
    if (target.exists()) throw ArchiveException(ArchiveProblem.WRITE_FAILED)
    val totals = sources.fold(SizeInfo()) { acc, f -> acc + measure(f) }
    val dir = target.absoluteFile.parentFile ?: throw ArchiveException(ArchiveProblem.WRITE_FAILED)
    val free = dir.usableSpace
    if (free in 1 until totals.bytes / 2) throw ArchiveException(ArchiveProblem.NO_SPACE)

    val part = File(dir, ".${target.name}.part")
    var bytesDone = 0L
    var filesDone = 0
    var lastReport = 0L
    val buffer = ByteArray(BUFFER)
    fun report(name: String, force: Boolean = false) {
        val now = System.nanoTime()
        if (!force && now - lastReport < PROGRESS_NANOS) return
        lastReport = now
        onProgress(TransferProgress(bytesDone, totals.bytes, filesDone, totals.files, name))
    }

    try {
        ZipOutputStream(FileOutputStream(part).buffered(BUFFER)).use { out ->
            fun addFile(file: File, name: String) {
                val entry = ZipEntry(name).apply { time = file.lastModified() }
                out.putNextEntry(entry)
                try {
                    FileInputStream(file).use { input ->
                        while (true) {
                            ctx.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            bytesDone += n
                            report(file.name)
                        }
                    }
                } catch (e: java.io.FileNotFoundException) {
                    throw ArchiveException(ArchiveProblem.READ_FAILED, e)
                }
                out.closeEntry()
                filesDone++
                report(file.name)
            }

            fun addTree(root: File, prefix: String) {
                // Folders are written as "name/" entries, so empty folders survive the round trip.
                out.putNextEntry(ZipEntry("$prefix/").apply { time = root.lastModified() })
                out.closeEntry()
                val stack = ArrayDeque<Pair<File, String>>().apply { add(root to prefix) }
                while (stack.isNotEmpty()) {
                    ctx.ensureActive()
                    val (folder, path) = stack.removeLast()
                    val children = folder.listFiles() ?: throw ArchiveException(ArchiveProblem.READ_FAILED)
                    for (child in children.sortedBy { it.name }) {
                        if (child.path == part.path) continue
                        val childPath = "$path/${child.name}"
                        if (child.isDirectory && !child.isLink()) {
                            out.putNextEntry(ZipEntry("$childPath/").apply { time = child.lastModified() })
                            out.closeEntry()
                            stack.add(child to childPath)
                        } else if (child.isFile) {
                            addFile(child, childPath)
                        }
                    }
                }
            }

            for (source in sources) {
                ctx.ensureActive()
                when {
                    !source.exists() -> throw ArchiveException(ArchiveProblem.READ_FAILED)
                    source.isDirectory && !source.isLink() -> addTree(source, source.name)
                    else -> addFile(source, source.name)
                }
            }
        }
        if (!part.renameTo(target)) throw ArchiveException(ArchiveProblem.WRITE_FAILED)
        report("", force = true)
        return target
    } catch (e: ArchiveException) {
        part.delete()
        throw e
    } catch (e: IOException) {
        part.delete()
        val full = e.message?.contains("ENOSPC") == true || e.message?.contains("No space", ignoreCase = true) == true
        throw ArchiveException(if (full) ArchiveProblem.NO_SPACE else ArchiveProblem.WRITE_FAILED, e)
    } catch (e: Throwable) {
        part.delete()
        throw e
    }
}
