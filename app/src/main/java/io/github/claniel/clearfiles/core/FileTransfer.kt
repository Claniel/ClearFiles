package io.github.claniel.clearfiles.core

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import kotlin.coroutines.CoroutineContext

enum class ConflictChoice { SKIP, REPLACE, KEEP_BOTH }

data class ConflictDecision(val choice: ConflictChoice, val applyToAll: Boolean = false)

/** Asked when a file or folder with the same name is already in the destination. */
fun interface ConflictResolver {
    suspend fun resolve(source: File, existing: File): ConflictDecision
}

data class TransferProgress(
    val bytesDone: Long,
    val bytesTotal: Long,
    val filesDone: Int,
    val filesTotal: Int,
    val currentName: String,
) {
    val fraction: Float
        get() = when {
            bytesTotal > 0 -> (bytesDone.toDouble() / bytesTotal).toFloat().coerceIn(0f, 1f)
            filesTotal > 0 -> (filesDone.toFloat() / filesTotal).coerceIn(0f, 1f)
            else -> 0f
        }
}

enum class FailureReason { INTO_ITSELF, NOT_FOUND, READ_FAILED, WRITE_FAILED, NO_SPACE, DELETE_FAILED }

data class Failure(val path: String, val reason: FailureReason)

data class TransferResult(
    /** Top level items that ended up in the destination. */
    val done: List<File>,
    val skipped: Int,
    val failures: List<Failure>,
)

/** Total bytes, files and folders below a file or folder. */
data class SizeInfo(val bytes: Long = 0, val files: Int = 0, val folders: Int = 0) {
    operator fun plus(o: SizeInfo) = SizeInfo(bytes + o.bytes, files + o.files, folders + o.folders)
}

private fun File.isLink(): Boolean = try {
    Files.isSymbolicLink(toPath())
} catch (_: Exception) {
    false
}

/** Adds up a file or a whole folder tree. Symbolic links are not followed. */
suspend fun measure(file: File): SizeInfo {
    val ctx = currentCoroutineContext()
    if (!file.exists()) return SizeInfo()
    if (!file.isDirectory || file.isLink()) return SizeInfo(bytes = file.length(), files = 1)
    var bytes = 0L
    var files = 0
    var folders = 1
    val stack = ArrayDeque<File>().apply { add(file) }
    while (stack.isNotEmpty()) {
        ctx.ensureActive()
        val children = stack.removeLast().listFiles() ?: continue
        for (child in children) {
            if (child.isDirectory && !child.isLink()) {
                folders++
                stack.add(child)
            } else {
                files++
                bytes += child.length()
            }
        }
    }
    return SizeInfo(bytes, files, folders)
}

/** True when [inner] is [outer] itself or somewhere below it. */
fun isSameOrInside(inner: File, outer: File): Boolean {
    val i = inner.canonicalFile.path
    val o = outer.canonicalFile.path
    return i == o || i.startsWith(o.trimEnd('/') + "/")
}

/**
 * Copies or moves files and folders into a folder.
 *
 * Moves on the same storage are a quick rename. Everything else is copied in chunks, so it can be
 * cancelled at any point; a half written file is removed when that happens. Conflicts are handed
 * to [resolver], and "apply to all" answers are remembered for the rest of the run.
 */
class FileTransfer(
    private val sources: List<File>,
    private val destination: File,
    private val move: Boolean,
    private val resolver: ConflictResolver,
    private val onProgress: (TransferProgress) -> Unit = {},
    private val bufferSize: Int = 256 * 1024,
    private val progressIntervalNanos: Long = 80_000_000L,
) {
    private var rememberedChoice: ConflictChoice? = null
    private val failures = mutableListOf<Failure>()
    private var skipped = 0
    private var bytesDone = 0L
    private var filesDone = 0
    private var totals = SizeInfo()
    private var lastReport = 0L
    private var currentName = ""
    private lateinit var ctx: CoroutineContext

    suspend fun run(): TransferResult {
        ctx = currentCoroutineContext()
        totals = sources.fold(SizeInfo()) { acc, f -> acc + measure(f) }
        report(force = true)

        val done = mutableListOf<File>()
        val free = destination.usableSpace
        if (!move && free > 0 && free < totals.bytes) {
            sources.forEach { failures += Failure(it.path, FailureReason.NO_SPACE) }
            return TransferResult(done, skipped, failures)
        }
        for (source in sources) {
            ctx.ensureActive()
            if (!source.exists()) {
                failures += Failure(source.path, FailureReason.NOT_FOUND)
                continue
            }
            if (source.isDirectory && isSameOrInside(destination, source)) {
                failures += Failure(source.path, FailureReason.INTO_ITSELF)
                continue
            }
            val sameFolder = source.parentFile?.canonicalPath == destination.canonicalPath
            if (sameFolder && move) {
                // Moving something into the folder it is already in changes nothing.
                skipped++
                continue
            }
            val target = if (sameFolder) {
                File(destination, NameRules.uniqueName(destination, source.name, source.isDirectory))
            } else {
                File(destination, source.name)
            }
            transferOne(source, target)?.let { done += it }
        }
        report(force = true)
        return TransferResult(done, skipped, failures)
    }

    /** Returns where the item ended up, or null when it was skipped or failed. */
    private suspend fun transferOne(source: File, wanted: File): File? {
        ctx.ensureActive()
        currentName = source.name
        var target = wanted
        if (target.exists() || target.isLink()) {
            if (source.canonicalPath == target.canonicalPath) {
                skip(source)
                return null
            }
            when (decide(source, target)) {
                ConflictChoice.SKIP -> {
                    skip(source)
                    return null
                }
                ConflictChoice.KEEP_BOTH -> {
                    val parent = target.parentFile ?: destination
                    target = File(parent, NameRules.uniqueName(parent, target.name, source.isDirectory))
                }
                ConflictChoice.REPLACE -> {
                    if (source.isDirectory && target.isDirectory) {
                        // Replacing a folder with a folder merges them; inner conflicts are asked again.
                        return if (mergeInto(source, target)) target else null
                    }
                    if (source.isDirectory || target.isDirectory) {
                        // A file and a folder with the same name: the old one has to go first.
                        if (!target.deleteRecursively()) {
                            failures += Failure(target.path, FailureReason.DELETE_FAILED)
                            skip(source)
                            return null
                        }
                    }
                }
            }
        }

        if (move && !target.exists() && source.renameTo(target)) {
            val info = measure(target)
            bytesDone += info.bytes
            filesDone += info.files
            report()
            return target
        }

        return if (source.isDirectory && !source.isLink()) {
            if (!target.isDirectory && !target.mkdirs()) {
                failures += Failure(target.path, FailureReason.WRITE_FAILED)
                skip(source)
                null
            } else if (copyChildren(source, target)) {
                target.setLastModified(source.lastModified())
                if (move && !source.delete()) failures += Failure(source.path, FailureReason.DELETE_FAILED)
                target
            } else {
                target
            }
        } else {
            if (copyFile(source, target)) {
                if (move && !source.delete()) failures += Failure(source.path, FailureReason.DELETE_FAILED)
                target
            } else {
                null
            }
        }
    }

    private suspend fun mergeInto(source: File, target: File): Boolean {
        val ok = copyChildren(source, target)
        if (ok && move) source.delete()
        return ok
    }

    /** Transfers everything inside [source] into [target]. True when nothing failed or was skipped. */
    private suspend fun copyChildren(source: File, target: File): Boolean {
        val children = source.listFiles()
        if (children == null) {
            failures += Failure(source.path, FailureReason.READ_FAILED)
            return false
        }
        val before = failures.size
        val skippedBefore = skipped
        for (child in children) {
            transferOne(child, File(target, child.name))
        }
        return failures.size == before && skipped == skippedBefore
    }

    private suspend fun decide(source: File, existing: File): ConflictChoice {
        rememberedChoice?.let { return it }
        val decision = resolver.resolve(source, existing)
        if (decision.applyToAll) rememberedChoice = decision.choice
        return decision.choice
    }

    private suspend fun skip(source: File) {
        val info = measure(source)
        skipped++
        bytesDone += info.bytes
        filesDone += info.files
        report()
    }

    /** Copies one file. When the target exists (replace) the copy goes to a temporary file first. */
    private fun copyFile(source: File, target: File): Boolean {
        val replacing = target.exists()
        val out = if (replacing) File(target.parentFile, ".${target.name}.part") else target
        var written = 0L
        try {
            FileInputStream(source).use { input ->
                FileOutputStream(out).use { output ->
                    val buffer = ByteArray(bufferSize)
                    while (true) {
                        ctx.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        written += n
                        bytesDone += n
                        report()
                    }
                    output.fd.sync()
                }
            }
            if (replacing) {
                if (!target.delete() || !out.renameTo(target)) {
                    out.delete()
                    failures += Failure(target.path, FailureReason.WRITE_FAILED)
                    return false
                }
            }
            target.setLastModified(source.lastModified())
            filesDone++
            report()
            return true
        } catch (e: IOException) {
            out.delete()
            bytesDone -= written
            val reason = when {
                e.message?.contains("ENOSPC") == true || e.message?.contains("No space", ignoreCase = true) == true ->
                    FailureReason.NO_SPACE
                e is java.io.FileNotFoundException && !source.canRead() -> FailureReason.READ_FAILED
                else -> FailureReason.WRITE_FAILED
            }
            failures += Failure(source.path, reason)
            return false
        } catch (e: Throwable) {
            // Cancelled (or anything unexpected): never leave half a file behind.
            out.delete()
            throw e
        }
    }

    private fun report(force: Boolean = false) {
        val now = System.nanoTime()
        if (!force && now - lastReport < progressIntervalNanos) return
        lastReport = now
        onProgress(TransferProgress(bytesDone, totals.bytes, filesDone, totals.files, currentName))
    }
}

data class DeleteResult(val deleted: Int, val failures: List<Failure>)

/** Deletes files and whole folders, reporting (done, total) as it goes. */
suspend fun deleteAll(files: List<File>, onProgress: (Int, Int) -> Unit = { _, _ -> }): DeleteResult {
    val ctx = currentCoroutineContext()
    val total = files.sumOf { measure(it).let { s -> s.files + s.folders } }
    var done = 0
    val failures = mutableListOf<Failure>()
    var deleted = 0

    // Children first, then the folder itself. Links are removed, never followed.
    fun deleteTree(f: File): Boolean {
        ctx.ensureActive()
        var ok = true
        if (f.isDirectory && !f.isLink()) {
            f.listFiles()?.forEach { if (!deleteTree(it)) ok = false }
        }
        if (!f.delete() && (f.exists() || f.isLink())) ok = false
        done++
        onProgress(done.coerceAtMost(total), total)
        return ok
    }

    for (file in files) {
        if (deleteTree(file)) deleted++ else failures += Failure(file.path, FailureReason.DELETE_FAILED)
    }
    return DeleteResult(deleted, failures)
}
