package io.github.claniel.clearfiles.data

import android.content.Context
import io.github.claniel.clearfiles.core.ConflictDecision
import io.github.claniel.clearfiles.core.Failure
import io.github.claniel.clearfiles.core.FileTransfer
import io.github.claniel.clearfiles.core.deleteAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class OperationKind { COPY, MOVE, DELETE }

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
)

/**
 * Runs copy, move and delete jobs for the whole app, one at a time, so they keep going while
 * the user moves between screens or rotates the phone.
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

    fun paste(destination: File) {
        val clip = _clip.value ?: return
        if (isBusy) return
        val kind = if (clip.move) OperationKind.MOVE else OperationKind.COPY
        _progress.value = OperationProgress(kind, clip.files.size, null)
        job = scope.launch {
            var result = OperationResult(kind, 0, 0, emptyList(), cancelled = false)
            try {
                val transfer = FileTransfer(
                    sources = clip.files,
                    destination = destination,
                    move = clip.move,
                    resolver = { source, existing ->
                        val request = ConflictRequest(source, existing, CompletableDeferred())
                        _conflict.value = request
                        val answer = try {
                            request.reply.await()
                        } finally {
                            _conflict.value = null
                        }
                        answer ?: throw CancellationException("Stopped at a conflict")
                    },
                    onProgress = { p ->
                        _progress.value = OperationProgress(
                            kind, clip.files.size, p.fraction, p.bytesDone, p.bytesTotal, p.filesDone, p.filesTotal, p.currentName,
                        )
                    },
                )
                val r = withContext(Dispatchers.IO) { transfer.run() }
                result = OperationResult(kind, r.done.size, r.skipped, r.failures, cancelled = false)
                withContext(Dispatchers.IO) {
                    MediaIndex.update(context, r.done + if (clip.move) clip.files else emptyList())
                }
                _clip.value = null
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
    }

    fun delete(files: List<File>) {
        if (files.isEmpty() || isBusy) return
        _progress.value = OperationProgress(OperationKind.DELETE, files.size, null)
        job = scope.launch {
            var result = OperationResult(OperationKind.DELETE, 0, 0, emptyList(), cancelled = false)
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
                result = OperationResult(OperationKind.DELETE, r.deleted, 0, r.failures, cancelled = false)
            } catch (_: CancellationException) {
                result = result.copy(cancelled = true)
            } finally {
                withContext(NonCancellable) {
                    withContext(Dispatchers.IO) { MediaIndex.update(context, indexed) }
                    _progress.value = null
                    notifyChanged()
                    _results.emit(result)
                }
            }
        }
    }

    fun cancel() {
        _conflict.value?.reply?.complete(null)
        job?.cancel()
    }
}
