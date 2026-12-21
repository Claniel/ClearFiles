package io.github.claniel.clearfiles.ui

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.ui.components.currentLocale
import io.github.claniel.clearfiles.app
import io.github.claniel.clearfiles.core.ConflictChoice
import io.github.claniel.clearfiles.core.ConflictDecision
import io.github.claniel.clearfiles.core.FailureReason
import io.github.claniel.clearfiles.core.formatSize
import io.github.claniel.clearfiles.data.ConflictRequest
import io.github.claniel.clearfiles.data.OperationKind
import io.github.claniel.clearfiles.data.OperationProgress
import io.github.claniel.clearfiles.data.OperationResult
import kotlinx.coroutines.delay
import java.io.File

/** Progress and conflict questions for whatever copy, move or delete is running. */
@Composable
fun OperationDialogs() {
    val operations = LocalContext.current.app.operations
    val progress by operations.progress.collectAsStateWithLifecycle()
    val conflict by operations.conflict.collectAsStateWithLifecycle()

    // Quick jobs finish before the dialog would even be readable; only show it after a moment.
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(progress != null) {
        visible = false
        if (progress != null) {
            delay(350)
            visible = true
        }
    }

    val c = conflict
    if (c != null) {
        ConflictDialog(c, onCancel = operations::cancel)
    } else {
        val p = progress
        if (p != null && visible) ProgressDialog(p, onCancel = operations::cancel)
    }
}

@Composable
private fun ProgressDialog(p: OperationProgress, onCancel: () -> Unit) {
    val locale = currentLocale()
    val title = pluralStringResource(
        when (p.kind) {
            OperationKind.COPY -> R.plurals.copying_items
            OperationKind.MOVE -> R.plurals.moving_items
            OperationKind.DELETE -> R.plurals.deleting_items
        },
        p.itemCount,
        p.itemCount,
    )
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(title) },
        text = {
            Column(Modifier.testTag("progress_dialog")) {
                val fraction = p.fraction
                if (fraction == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(12.dp))
                val detail = when {
                    fraction == null -> stringResource(R.string.progress_counting)
                    p.kind != OperationKind.DELETE && p.bytesTotal > 0 -> stringResource(
                        R.string.progress_bytes,
                        formatSize(p.bytesDone, locale),
                        formatSize(p.bytesTotal, locale),
                    )
                    else -> stringResource(R.string.progress_files, p.filesDone, p.filesTotal)
                }
                Text(detail, style = MaterialTheme.typography.bodyMedium)
                if (p.currentName.isNotEmpty()) {
                    Text(
                        p.currentName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onCancel, modifier = Modifier.testTag("progress_cancel")) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConflictDialog(request: ConflictRequest, onCancel: () -> Unit) {
    val context = LocalContext.current
    val locale = currentLocale()
    var applyToAll by remember(request) { mutableStateOf(false) }
    fun answer(choice: ConflictChoice) = request.reply.complete(ConflictDecision(choice, applyToAll))

    BasicAlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.testTag("conflict_dialog"),
        ) {
            Column(Modifier.padding(24.dp)) {
                Text(stringResource(R.string.conflict_title), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(
                        R.string.conflict_body,
                        request.existing.name,
                        request.existing.parentFile?.name.orEmpty(),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                Describe(stringResource(R.string.conflict_existing), request.existing, context, locale)
                Describe(stringResource(R.string.conflict_new), request.source, context, locale)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = applyToAll, onCheckedChange = { applyToAll = it }, modifier = Modifier.testTag("conflict_all"))
                    Text(stringResource(R.string.conflict_apply_all), style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { answer(ConflictChoice.KEEP_BOTH) }, modifier = Modifier.fillMaxWidth().testTag("conflict_keep_both")) {
                        Text(stringResource(R.string.conflict_keep_both))
                    }
                    FilledTonalButton(onClick = { answer(ConflictChoice.REPLACE) }, modifier = Modifier.fillMaxWidth().testTag("conflict_replace")) {
                        Text(stringResource(R.string.conflict_replace))
                    }
                    OutlinedButton(onClick = { answer(ConflictChoice.SKIP) }, modifier = Modifier.fillMaxWidth().testTag("conflict_skip")) {
                        Text(stringResource(R.string.conflict_skip))
                    }
                    TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.End)) {
                        Text(stringResource(R.string.conflict_stop))
                    }
                }
            }
        }
    }
}

@Composable
private fun Describe(label: String, file: File, context: Context, locale: java.util.Locale) {
    val text = remember(file.path) {
        val date = DateUtils.formatDateTime(
            context,
            file.lastModified(),
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL,
        )
        if (file.isDirectory) date else formatSize(file.length(), locale) + "  ·  " + date
    }
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(76.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The snackbar line shown after a job ends. */
fun operationMessage(context: Context, r: OperationResult): String {
    val res = context.resources
    if (r.cancelled) {
        return context.getString(
            when (r.kind) {
                OperationKind.COPY -> R.string.result_copy_stopped
                OperationKind.MOVE -> R.string.result_move_stopped
                OperationKind.DELETE -> R.string.result_delete_stopped
            },
        )
    }
    val done = res.getQuantityString(
        when (r.kind) {
            OperationKind.COPY -> R.plurals.result_copied
            OperationKind.MOVE -> R.plurals.result_moved
            OperationKind.DELETE -> R.plurals.result_deleted
        },
        r.done,
        r.done,
    )
    val parts = mutableListOf(done)
    if (r.skipped > 0) parts += res.getQuantityString(R.plurals.result_skipped, r.skipped, r.skipped)
    if (r.failures.isNotEmpty()) {
        val reason = context.getString(
            when (r.failures.first().reason) {
                FailureReason.INTO_ITSELF -> R.string.fail_into_itself
                FailureReason.NOT_FOUND -> R.string.fail_not_found
                FailureReason.READ_FAILED -> R.string.fail_read
                FailureReason.WRITE_FAILED -> R.string.fail_write
                FailureReason.NO_SPACE -> R.string.fail_no_space
                FailureReason.DELETE_FAILED -> R.string.fail_delete
            },
        )
        parts += res.getQuantityString(R.plurals.result_failed, r.failures.size, r.failures.size, reason)
    }
    return parts.joinToString(" ")
}
