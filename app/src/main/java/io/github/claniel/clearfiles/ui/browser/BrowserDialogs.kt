package io.github.claniel.clearfiles.ui.browser

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.ui.components.currentLocale
import io.github.claniel.clearfiles.core.FileItem
import io.github.claniel.clearfiles.core.FileKind
import io.github.claniel.clearfiles.core.NameProblem
import io.github.claniel.clearfiles.core.NameResult
import io.github.claniel.clearfiles.core.NameRules
import io.github.claniel.clearfiles.core.SizeInfo
import io.github.claniel.clearfiles.core.archiveFolderName
import io.github.claniel.clearfiles.core.formatSize
import io.github.claniel.clearfiles.core.measure
import io.github.claniel.clearfiles.data.FileOpener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun nameProblemText(problem: NameProblem): String = stringResource(
    when (problem) {
        NameProblem.EMPTY -> R.string.name_empty
        NameProblem.TOO_LONG -> R.string.name_too_long
        NameProblem.INVALID_CHARACTER -> R.string.name_invalid_char
        NameProblem.RESERVED -> R.string.name_reserved
        NameProblem.ALREADY_EXISTS -> R.string.name_exists
    },
)

/** Asks for a name (new folder or rename). The name part is preselected, the extension is not. */
@Composable
fun NameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    isDirectory: Boolean,
    onDismiss: () -> Unit,
    onConfirm: suspend (String) -> NameResult,
) {
    val stemLength = remember(initial) { NameRules.splitName(initial, isDirectory).first.length }
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, stemLength))) }
    var problem by remember { mutableStateOf<NameProblem?>(null) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    fun submit() {
        if (busy) return
        val local = NameRules.problem(value.text)
        if (local != null) {
            problem = local
            return
        }
        busy = true
        scope.launch {
            when (val r = onConfirm(value.text)) {
                is NameResult.Done -> onDismiss()
                is NameResult.Invalid -> problem = r.problem
                NameResult.Failed -> failed = true
            }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = {
                    // The keyboard also reports cursor and composing changes; only a real edit
                    // clears the message, or it could vanish right after it appears.
                    if (it.text != value.text) {
                        problem = null
                        failed = false
                    }
                    value = it
                },
                singleLine = true,
                label = { Text(stringResource(R.string.label_name)) },
                isError = problem != null || failed,
                supportingText = {
                    when {
                        problem != null -> Text(nameProblemText(problem!!))
                        failed -> Text(stringResource(R.string.name_failed))
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("name_field"),
            )
        },
        confirmButton = {
            TextButton(onClick = ::submit, enabled = !busy, modifier = Modifier.testTag("name_confirm")) {
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
fun DeleteDialog(items: List<FileItem>, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val single = items.singleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (single != null) stringResource(R.string.delete_one_title, single.name)
                else pluralStringResource(R.plurals.delete_many_title, items.size, items.size),
            )
        },
        text = {
            Text(
                stringResource(
                    if (items.any { it.isDirectory }) R.string.delete_body_folders else R.string.delete_body,
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("delete_confirm")) {
                Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
fun InfoDialog(item: FileItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val locale = currentLocale()
    val sizeInfo by produceState<SizeInfo?>(null, item.path) {
        value = withContext(Dispatchers.IO) { measure(item.file) }
    }
    val dimensions by produceState<String?>(null, item.path) {
        if (item.kind == FileKind.IMAGE) {
            value = withContext(Dispatchers.IO) {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(item.path, o)
                if (o.outWidth > 0) "${o.outWidth} × ${o.outHeight}" else null
            }
        }
    }
    val size = sizeInfo
    val sizeText = when {
        size == null -> stringResource(R.string.info_calculating)
        item.isDirectory && size.folders <= 1 -> stringResource(
            R.string.info_folder_size_files,
            formatSize(size.bytes, locale),
            pluralStringResource(R.plurals.file_count, size.files, size.files),
        )
        item.isDirectory -> stringResource(
            R.string.info_folder_size,
            formatSize(size.bytes, locale),
            pluralStringResource(R.plurals.file_count, size.files, size.files),
            pluralStringResource(R.plurals.folder_count, size.folders - 1, size.folders - 1),
        )
        else -> pluralStringResource(R.plurals.info_file_size, if (size.bytes == 1L) 1 else 2, formatSize(size.bytes, locale), size.bytes)
    }
    val modified = remember(item.lastModified) {
        DateUtils.formatDateTime(
            context,
            item.lastModified,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR,
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.name) },
        text = {
            SelectionContainer {
                Column(Modifier.verticalScroll(rememberScrollState()).testTag("info_dialog")) {
                    InfoRow(stringResource(R.string.info_type), if (item.isDirectory) stringResource(R.string.kind_folder) else FileOpener.mimeType(item.file))
                    InfoRow(stringResource(R.string.info_size), sizeText)
                    dimensions?.let { InfoRow(stringResource(R.string.info_dimensions), it) }
                    InfoRow(stringResource(R.string.info_modified), modified)
                    InfoRow(stringResource(R.string.info_path), item.path)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Shown when a ZIP file is tapped: extract it, or hand it to another app. */
@Composable
fun ZipChoiceDialog(
    item: FileItem,
    onExtractHere: () -> Unit,
    onExtractToFolder: () -> Unit,
    onOpenWith: () -> Unit,
    onDismiss: () -> Unit,
) {
    val folder = remember(item.path) { archiveFolderName(item.file) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.FolderZip, contentDescription = null) },
        title = { Text(item.name) },
        text = {
            Column(Modifier.testTag("zip_dialog")) {
                Text(stringResource(R.string.zip_dialog_body))
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onExtractToFolder,
                    modifier = Modifier.fillMaxWidth().testTag("zip_extract_folder"),
                ) { Text(stringResource(R.string.action_extract_to_named, folder), maxLines = 1) }
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(
                    onClick = onExtractHere,
                    modifier = Modifier.fillMaxWidth().testTag("zip_extract_here"),
                ) { Text(stringResource(R.string.action_extract_here)) }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenWith,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.action_open_with)) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
