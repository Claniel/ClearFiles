package io.github.claniel.clearfiles.data

import android.content.Context
import io.github.claniel.clearfiles.core.ArchiveException
import io.github.claniel.clearfiles.core.ArchiveProblem
import io.github.claniel.clearfiles.core.ConflictDecision
import io.github.claniel.clearfiles.core.ConflictResolver
import io.github.claniel.clearfiles.core.Failure
import io.github.claniel.clearfiles.core.FileTransfer
import io.github.claniel.clearfiles.core.NameRules
import io.github.claniel.clearfiles.core.TransferProgress
import io.github.claniel.clearfiles.core.archiveFolderName
import io.github.claniel.clearfiles.core.compressToZip
import io.github.claniel.clearfiles.core.deleteAll
import io.github.claniel.clearfiles.core.extractZip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class OperationKind { COPY, MOVE, DELETE, EXTRACT, COMPRESS }

/** Files waiting to be pasted somewhere. */
data class Clip(val files: List<File>, val move: Boolean)

data class OperationProgress(
    val kind: OperationKind,
    val itemCount: Int,
    /** 0..1, or null while the size is still being counted. */
    val fraction: Float?,
    val bytesDone: Long = 0,
    val bytesTotal: Long = 0,
    val filesDone: Int = 0,
    val filesTotal: Int = 0,
    val currentName: String = "",
)

data class ConflictRequest(
    val source: File,
    val existing: File,
    val reply: CompletableDeferred<ConflictDecision?>,
)

data class OperationResult(
    val kind: OperationKind,
    val done: Int,
    val skipped: Int,
    val failures: List<Failure>,
    val cancelled: Boolean,
    /** Why an archive could not be extracted or created. */
    val problem: ArchiveProblem? = null,
    /** The folder or ZIP file that was made, for extract and compress. */
    val output: File? = null,
)

/**
 * Runs copy, move, delete, extract and compress jobs for the whole app, one at a time, so they
 * keep going while the user moves between screens, rotates the phone or leaves the app. Longer
 * jobs also start [TransferService], which keeps the app alive and shows the progress in a
 * notification with a Cancel button.
 */
class FileOperations(private val context: Context, private val scope: CoroutineScope) {
    private val _clip = MutableStateFlow<Clip?>(null)
    val clip: StateFlow<Clip?> = _clip.asStateFlow()

    private val _progress = MutableStateFlow<OperationProgress?>(null)
    val progress: StateFlow<OperationProgress?> = _progress.asStateFlow()

    private val _conflict = MutableStateFlow<ConflictRequest?>(null)
    val conflict: StateFlow<ConflictRequest?> = _conflict.asStateFlow()

    private val _results = MutableSharedFlow<OperationResult>(extraBufferCapacity = 4)
    val results: SharedFlow<OperationResult> = _results.asSharedFlow()

    /** Bumps whenever files changed on disk because of us, so open folders reload. */
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes.asStateFlow()

    private var job: Job? = null
    val isBusy: Boolean get() = job?.isActive == true

    fun setClip(files: List<File>, move: Boolean) {
        _clip.value = if (files.isEmpty()) null else Clip(files, move)
    }

    fun clearClip() {
        _clip.value = null
    }

    fun notifyChanged() {
        _changes.value++
    }

    private val askUser = ConflictResolver { source, existing ->
        val request = ConflictRequest(source, existing, CompletableDeferred())
        _conflict.value = request
        val answer = try {
            request.reply.await()
        } finally {
            _conflict.value = null
        }
        answer ?: throw CancellationException("Stopped at a conflict")
    }

    private fun publish(kind: OperationKind, items: Int, p: TransferProgress) {
        _progress.value = OperationProgress(
            kind, items, p.fraction, p.bytesDone, p.bytesTotal, p.filesDone, p.filesTotal, p.currentName,
        )
    }

    /**
     * Runs one job. [work] returns the result; cancelling turns it into a "stopped" result.
     * The progress is cleared, open folders reload and the result is announced at the end.
     */
    private fun launch(kind: OperationKind, items: Int, work: suspend () -> OperationResult) {
        _progress.value = OperationProgress(kind, items, null)
        val started = scope.launch {
            var result = OperationResult(kind, 0, 0, emptyList(), cancelled = false)
            try {
                result = work()
            } catch (_: CancellationException) {
                result = result.copy(cancelled = true)
            } finally {
                withContext(NonCancellable) {
                    _progress.value = null
                    _conflict.value = null
                    notifyChanged()
                    _results.emit(result)
                }
            }
        }
        job = started
        // Quick jobs end before a notification would be readable; only bring in the service for
        // the ones still running after a moment.
        scope.launch {
            delay(SERVICE_DELAY_MS)
            if (started.isActive) TransferService.start(context)
        }
    }

    fun paste(destination: File) {
        val clip = _clip.value ?: return
        if (isBusy) return
        transfer(clip.files, destination, clip.move)
        _clip.value = null
    }

    /**
     * Copies or moves [files] into [destination], also from one storage to another (a move across
     * storage is a copy and then a delete; the original stays if the copy fails).
     */
    fun transfer(files: List<File>, destination: File, move: Boolean) {
        if (files.isEmpty() || isBusy) return
        val kind = if (move) OperationKind.MOVE else OperationKind.COPY
        launch(kind, files.size) {
            val transfer = FileTransfer(
                sources = files,
                destination = destination,
                move = move,
                resolver = askUser,
                onProgress = { publish(kind, files.size, it) },
            )
            val r = withContext(Dispatchers.IO) { transfer.run() }
            withContext(Dispatchers.IO) {
                MediaIndex.update(context, r.done + if (move) files else emptyList())
            }
            OperationResult(kind, r.done.size, r.skipped, r.failures, cancelled = false)
        }
    }

    fun delete(files: List<File>) {
        if (files.isEmpty() || isBusy) return
        launch(OperationKind.DELETE, files.size) {
            // Remember what is inside first, so the media index can forget those files afterwards.
            val indexed = withContext(Dispatchers.IO) {
                files.flatMap { f -> if (f.isDirectory) f.walkTopDown().take(5000).toList() else listOf(f) }
            }
            try {
                val r = withContext(Dispatchers.IO) {
                    deleteAll(files) { done, total ->
                        _progress.value = OperationProgress(
                            OperationKind.DELETE, files.size,
                            if (total > 0) done.toFloat() / total else null,
                            filesDone = done, filesTotal = total,
                        )
                    }
                }
                OperationResult(OperationKind.DELETE, r.deleted, 0, r.failures, cancelled = false)
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { MediaIndex.update(context, indexed) }
            }
        }
    }

    /**
     * Extracts a ZIP file. Everything is unpacked into a hidden work folder first, so a half done
     * job never shows up as a real folder. "Extract to folder" then renames it to the name of the
     * archive (or keeps the name of the one folder inside). "Extract here" moves its contents up instead, so name clashes with what is already
     * there get the usual skip / replace / keep both question.
     */
    fun extract(zip: File, here: Boolean) {
        if (isBusy) return
        val parent = zip.absoluteFile.parentFile ?: return
        launch(OperationKind.EXTRACT, 1) {
            val name = archiveFolderName(zip)
            val work = File(parent, NameRules.uniqueName(parent, ".$name.extracting", isDirectory = true))
            try {
                withContext(Dispatchers.IO) {
                    extractZip(zip, work) { publish(OperationKind.EXTRACT, 1, it) }
                }
                if (here) {
                    val inside = work.listFiles()?.toList().orEmpty()
                    val transfer = FileTransfer(
                        sources = inside,
                        destination = parent,
                        move = true,
                        resolver = askUser,
                        onProgress = { publish(OperationKind.EXTRACT, 1, it) },
                    )
                    val r = withContext(Dispatchers.IO) { transfer.run() }
                    withContext(Dispatchers.IO) { MediaIndex.update(context, r.done) }
                    OperationResult(OperationKind.EXTRACT, r.done.size, r.skipped, r.failures, cancelled = false)
                } else {
                    val target = withContext(Dispatchers.IO) {
                        // An archive that holds just one folder gives that folder, not a folder in a folder.
                        val source = work.listFiles()?.singleOrNull()?.takeIf { it.isDirectory } ?: work
                        val wanted = if (source == work) name else source.name
                        val folder = File(parent, NameRules.uniqueName(parent, wanted, isDirectory = true))
                        if (!source.renameTo(folder)) throw ArchiveException(ArchiveProblem.WRITE_FAILED)
                        MediaIndex.update(context, listOf(folder))
                        folder
                    }
                    OperationResult(OperationKind.EXTRACT, 1, 0, emptyList(), cancelled = false, output = target)
                }
            } catch (e: ArchiveException) {
                OperationResult(OperationKind.EXTRACT, 0, 0, emptyList(), cancelled = false, problem = e.problem)
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { if (work.exists()) work.deleteRecursively() }
            }
        }
    }

    /** Packs files and folders from one folder into a new ZIP file [target]. */
    fun compress(files: List<File>, target: File) {
        if (files.isEmpty() || isBusy) return
        launch(OperationKind.COMPRESS, files.size) {
            try {
                withContext(Dispatchers.IO) {
                    compressToZip(files, target) { publish(OperationKind.COMPRESS, files.size, it) }
                    MediaIndex.update(context, listOf(target))
                }
                OperationResult(OperationKind.COMPRESS, files.size, 0, emptyList(), cancelled = false, output = target)
            } catch (e: ArchiveException) {
                OperationResult(OperationKind.COMPRESS, 0, 0, emptyList(), cancelled = false, problem = e.problem)
            }
        }
    }

    fun cancel() {
        _conflict.value?.reply?.complete(null)
        job?.cancel()
    }

    companion object {
        const val SERVICE_DELAY_MS = 400L
    }
}
