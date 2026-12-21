package io.github.claniel.clearfiles.ui.viewer

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.WrapText
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.app
import io.github.claniel.clearfiles.core.EditCheck
import io.github.claniel.clearfiles.core.EditableText
import io.github.claniel.clearfiles.core.NameResult
import io.github.claniel.clearfiles.core.NameRules
import io.github.claniel.clearfiles.core.TextContent
import io.github.claniel.clearfiles.core.findInLines
import io.github.claniel.clearfiles.core.readEditableText
import io.github.claniel.clearfiles.core.readTextContent
import io.github.claniel.clearfiles.core.writeText
import io.github.claniel.clearfiles.data.FileOpener
import io.github.claniel.clearfiles.data.MediaIndex
import io.github.claniel.clearfiles.ui.browser.NameDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class TextViewerViewModel(application: Application, private val handle: SavedStateHandle) : AndroidViewModel(application) {
    /** Changes after "Save as". */
    var file by mutableStateOf(File(handle.get<String>("path").orEmpty()))
        private set
    private val _content = MutableStateFlow<TextContent?>(null)
    val content: StateFlow<TextContent?> = _content.asStateFlow()

    /** The text being edited; null while just viewing. */
    var editing by mutableStateOf<EditableText?>(null)
        private set
    val editor = TextFieldState()

    init {
        load()
        // Straight into the editor when opened with "Edit as text".
        if (handle.get<Boolean>("edit") == true) viewModelScope.launch { startEditing() }
    }

    private fun load() {
        viewModelScope.launch { _content.value = withContext(Dispatchers.IO) { readTextContent(file) } }
    }

    val canWrite: Boolean get() = file.canWrite()

    /** Opens the editor, or says why it can't. */
    suspend fun startEditing(): EditCheck {
        val check = withContext(Dispatchers.IO) { readEditableText(file) }
        if (check is EditCheck.Ok) {
            editor.edit {
                replace(0, length, check.content.text)
                placeCursorBeforeCharAt(0)
            }
            editing = check.content
            handle["edit"] = true
        }
        return check
    }

    fun isDirty(): Boolean {
        val e = editing ?: return false
        return editor.text.toString() != e.text
    }

    suspend fun save(): Boolean {
        val e = editing ?: return false
        val text = editor.text.toString()
        val ok = withContext(Dispatchers.IO) { writeText(file, text, e.lineEnding, e.bom) }
        if (ok) {
            editing = e.copy(text = text)
            withContext(Dispatchers.IO) { MediaIndex.update(getApplication(), listOf(file)) }
            getApplication<Application>().app.operations.notifyChanged()
        }
        return ok
    }

    suspend fun saveAs(name: String): NameResult = withContext(Dispatchers.IO) {
        val e = editing ?: return@withContext NameResult.Failed
        val parent = file.absoluteFile.parentFile ?: return@withContext NameResult.Failed
        NameRules.problemIn(parent, name)?.let { return@withContext NameResult.Invalid(it) }
        val target = File(parent, name.trim())
        val text = editor.text.toString()
        if (!writeText(target, text, e.lineEnding, e.bom)) return@withContext NameResult.Failed
        withContext(Dispatchers.Main) {
            file = target
            handle["path"] = target.path
            editing = e.copy(text = text)
        }
        MediaIndex.update(getApplication(), listOf(target))
        withContext(Dispatchers.Main) { getApplication<Application>().app.operations.notifyChanged() }
        NameResult.Done(target)
    }

    fun stopEditing() {
        editing = null
        handle["edit"] = false
        load()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextViewerScreen(onBack: () -> Unit, vm: TextViewerViewModel = viewModel()) {
    val context = LocalContext.current
    val content by vm.content.collectAsStateWithLifecycle()
    var wrap by rememberSaveable { mutableStateOf(true) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var current by rememberSaveable { mutableIntStateOf(0) }
    var confirmLeave by remember { mutableStateOf(false) }
    var saveAs by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val editing = vm.editing != null
    val notEditable = stringResource(R.string.editor_not_text)
    val tooBig = stringResource(R.string.editor_too_big)
    val readOnly = stringResource(R.string.editor_read_only)
    val saved = stringResource(R.string.editor_saved)
    val saveFailed = stringResource(R.string.editor_save_failed)

    val lines = (content as? TextContent.Text)?.lines.orEmpty()
    val matches = remember(lines, query, searching) { if (searching) findInLines(lines, query) else emptyList() }
    LaunchedEffect(matches, current) {
        matches.getOrNull(current)?.let { listState.animateScrollToItem(it.first) }
    }

    fun leave() {
        if (editing && vm.isDirty()) confirmLeave = true else if (editing) vm.stopEditing() else onBack()
    }
    BackHandler(enabled = editing || searching) {
        if (searching && !editing) {
            searching = false
            query = ""
        } else {
            leave()
        }
    }

    fun save(then: () -> Unit = {}) {
        scope.launch {
            if (vm.save()) {
                snackbar.showSnackbar(saved)
                then()
            } else {
                snackbar.showSnackbar(saveFailed)
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    if (searching && !editing) {
                        val focus = remember { FocusRequester() }
                        LaunchedEffect(Unit) { focus.requestFocus() }
                        TextField(
                            value = query,
                            onValueChange = {
                                query = it
                                current = 0
                            },
                            placeholder = { Text(stringResource(R.string.text_search_hint)) },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("text_search_field"),
                        )
                    } else {
                        Column {
                            Text(vm.file.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                            if (editing) {
                                Text(
                                    stringResource(R.string.editor_editing),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { if (searching && !editing) { searching = false; query = "" } else leave() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
                actions = {
                    when {
                        editing -> {
                            val dirty by remember { derivedStateOf { vm.isDirty() } }
                            IconButton(onClick = { save() }, enabled = dirty, modifier = Modifier.testTag("editor_save")) {
                                Icon(Icons.Outlined.Save, stringResource(R.string.editor_save))
                            }
                            Box {
                                IconButton(onClick = { menu = true }) {
                                    Icon(Icons.Outlined.MoreVert, stringResource(R.string.action_more))
                                }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.editor_save_as)) },
                                        onClick = {
                                            menu = false
                                            saveAs = true
                                        },
                                        modifier = Modifier.testTag("editor_save_as"),
                                    )
                                }
                            }
                        }
                        searching -> {
                            Text(
                                if (matches.isEmpty()) "0" else stringResource(R.string.viewer_position, current + 1, matches.size),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.testTag("text_search_count"),
                            )
                            IconButton(onClick = { if (matches.isNotEmpty()) current = (current - 1 + matches.size) % matches.size }) {
                                Icon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.text_search_previous))
                            }
                            IconButton(
                                onClick = { if (matches.isNotEmpty()) current = (current + 1) % matches.size },
                                modifier = Modifier.testTag("text_search_next"),
                            ) {
                                Icon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.text_search_next))
                            }
                            IconButton(onClick = { searching = false; query = "" }) {
                                Icon(Icons.Outlined.Close, stringResource(R.string.action_close_search))
                            }
                        }
                        else -> {
                            IconButton(onClick = { searching = true }, modifier = Modifier.testTag("text_search")) {
                                Icon(Icons.Outlined.Search, stringResource(R.string.action_search))
                            }
                            if (content is TextContent.Text) {
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            if (!vm.canWrite) {
                                                snackbar.showSnackbar(readOnly)
                                                return@launch
                                            }
                                            when (vm.startEditing()) {
                                                is EditCheck.Ok -> Unit
                                                EditCheck.TooBig -> snackbar.showSnackbar(tooBig)
                                                else -> snackbar.showSnackbar(notEditable)
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("text_edit"),
                                ) {
                                    Icon(Icons.Outlined.Edit, stringResource(R.string.editor_edit))
                                }
                            }
                            Box {
                                IconButton(onClick = { menu = true }, modifier = Modifier.testTag("text_more")) {
                                    Icon(Icons.Outlined.MoreVert, stringResource(R.string.action_more))
                                }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_wrap_lines)) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.WrapText, null) },
                                        trailingIcon = { Checkbox(checked = wrap, onCheckedChange = null) },
                                        onClick = { wrap = !wrap },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_share)) },
                                        leadingIcon = { Icon(Icons.Outlined.Share, null) },
                                        onClick = {
                                            menu = false
                                            FileOpener.share(context, listOf(vm.file))
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_open_with_other_app)) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                                        onClick = {
                                            menu = false
                                            FileOpener.openWith(context, vm.file, chooser = true)
                                        },
                                        modifier = Modifier.testTag("open_with_other_app"),
                                    )
                                }
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).testTag("text_viewer")) {
            if (editing) {
                Editor(vm.editor, padding.calculateBottomPadding())
            } else {
                when (val c = content) {
                    null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    is TextContent.Binary -> ProblemWithOpenWith(
                        Icons.Outlined.Description,
                        stringResource(R.string.text_binary_title),
                        stringResource(R.string.text_binary_body),
                    ) { FileOpener.openWith(context, vm.file, chooser = true) }
                    is TextContent.Unreadable -> ProblemWithOpenWith(
                        Icons.Outlined.ReportProblem,
                        stringResource(R.string.text_unreadable_title),
                        stringResource(R.string.text_unreadable_body),
                    ) { FileOpener.openWith(context, vm.file, chooser = true) }
                    is TextContent.Text -> TextLines(
                        c,
                        wrap,
                        padding.calculateBottomPadding(),
                        listState,
                        query.takeIf { searching },
                        matches.getOrNull(current),
                    )
                }
            }
        }
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(R.string.editor_unsaved_title)) },
            text = { Text(stringResource(R.string.editor_unsaved_body, vm.file.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLeave = false
                        save { vm.stopEditing() }
                    },
                    modifier = Modifier.testTag("unsaved_save"),
                ) { Text(stringResource(R.string.editor_save)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.action_cancel)) }
                    TextButton(
                        onClick = {
                            confirmLeave = false
                            vm.stopEditing()
                        },
                        modifier = Modifier.testTag("unsaved_discard"),
                    ) { Text(stringResource(R.string.editor_discard)) }
                }
            },
            modifier = Modifier.testTag("unsaved_dialog"),
        )
    }

    if (saveAs) {
        NameDialog(
            title = stringResource(R.string.editor_save_as),
            initial = NameRules.uniqueName(vm.file.absoluteFile.parentFile ?: vm.file, vm.file.name),
            confirmLabel = stringResource(R.string.editor_save),
            isDirectory = false,
            onDismiss = { saveAs = false },
            onConfirm = { name -> vm.saveAs(name).also { if (it is NameResult.Done) scope.launch { snackbar.showSnackbar(saved) } } },
        )
    }
}

@Composable
private fun Editor(state: TextFieldState, bottom: Dp) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BasicTextField(
        state = state,
        textStyle = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurface,
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottom + 24.dp)
            .focusRequester(focus)
            .testTag("text_editor"),
    )
}

@Composable
private fun TextLines(
    content: TextContent.Text,
    wrap: Boolean,
    bottom: Dp,
    listState: androidx.compose.foundation.lazy.LazyListState,
    query: String?,
    currentMatch: Pair<Int, Int>?,
) {
    val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp)
    val numberStyle = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), textAlign = TextAlign.End)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val digits = content.lines.size.toString().length
    val numberWidth = with(density) { measurer.measure("0".repeat(digits), numberStyle).size.width.toDp() } + 4.dp
    val highlight = MaterialTheme.colorScheme.tertiaryContainer
    val strong = MaterialTheme.colorScheme.tertiary
    val onStrong = MaterialTheme.colorScheme.onTertiary

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewport = maxWidth
        val hScroll = rememberScrollState()
        Column(Modifier.fillMaxSize()) {
            if (content.truncated) {
                Text(
                    stringResource(R.string.text_truncated),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 8.dp, bottom = bottom + 24.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (wrap) Modifier else Modifier.horizontalScroll(hScroll))
                    .testTag("text_lines"),
            ) {
                itemsIndexed(content.lines) { index, line ->
                    Row(
                        Modifier
                            .then(if (wrap) Modifier.fillMaxWidth() else Modifier.widthIn(min = viewport))
                            .padding(end = 12.dp),
                    ) {
                        Text(
                            (index + 1).toString(),
                            style = numberStyle,
                            modifier = Modifier.width(numberWidth + 12.dp).padding(end = 12.dp),
                        )
                        if (query.isNullOrEmpty() || !line.contains(query, ignoreCase = true)) {
                            Text(line, style = style, softWrap = wrap)
                        } else {
                            val text = buildAnnotatedString {
                                append(line)
                                var from = 0
                                while (true) {
                                    val at = line.indexOf(query, from, ignoreCase = true)
                                    if (at < 0) break
                                    val isCurrent = currentMatch == (index to at)
                                    addStyle(
                                        SpanStyle(
                                            background = if (isCurrent) strong else highlight,
                                            color = if (isCurrent) onStrong else Color.Unspecified,
                                        ),
                                        at,
                                        at + query.length,
                                    )
                                    from = at + query.length
                                }
                            }
                            Text(text, style = style, softWrap = wrap, modifier = Modifier.testTag("match_line"))
                        }
                    }
                }
            }
        }
    }
}
