package io.github.claniel.clearfiles.ui.viewer

import android.app.Application
import android.graphics.BitmapFactory
import android.util.Xml
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.core.docs.DocBlock
import io.github.claniel.clearfiles.core.docs.DocContent
import io.github.claniel.clearfiles.core.docs.DocException
import io.github.claniel.clearfiles.core.docs.DocFormat
import io.github.claniel.clearfiles.core.docs.DocProblem
import io.github.claniel.clearfiles.core.docs.DocumentReader
import io.github.claniel.clearfiles.core.docs.Sheet
import io.github.claniel.clearfiles.core.docs.XmlParserFactory
import io.github.claniel.clearfiles.core.docs.columnName
import io.github.claniel.clearfiles.data.FileOpener
import io.github.claniel.clearfiles.ui.browser.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface DocState {
    data object Loading : DocState
    data class Ready(val content: DocContent) : DocState
    data class Failed(val problem: DocProblem) : DocState
}

class DocumentViewModel(application: Application, handle: SavedStateHandle) : AndroidViewModel(application) {
    val file = File(handle.get<String>("path").orEmpty())
    private val _state = MutableStateFlow<DocState>(DocState.Loading)
    val state: StateFlow<DocState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = withContext(Dispatchers.IO) {
                try {
                    // The platform parser: it never loads anything from outside the file.
                    DocState.Ready(DocumentReader.read(file, XmlParserFactory { Xml.newPullParser() }))
                } catch (e: DocException) {
                    DocState.Failed(e.problem)
                } catch (_: OutOfMemoryError) {
                    DocState.Failed(DocProblem.TOO_BIG)
                }
            }
        }
    }

    val isTable: Boolean get() = DocumentReader.formatOf(file.name).let { it == DocFormat.CSV || it == DocFormat.TSV }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentScreen(onBack: () -> Unit, onEditAsText: (File) -> Unit, vm: DocumentViewModel = viewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(vm.file.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (vm.isTable && vm.file.canWrite()) {
                        IconButton(onClick = { onEditAsText(vm.file) }, modifier = Modifier.testTag("edit_as_text")) {
                            Icon(Icons.Outlined.Edit, stringResource(R.string.doc_edit_as_text))
                        }
                    }
                    IconButton(
                        onClick = { FileOpener.openWith(context, vm.file, chooser = true) },
                        modifier = Modifier.testTag("open_with_other_app"),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.action_open_with_other_app))
                    }
                },
            )
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .testTag("document_viewer"),
        ) {
            when (val s = state) {
                DocState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is DocState.Failed -> {
                    val (icon, title, body) = when (s.problem) {
                        DocProblem.NOT_SUPPORTED -> Triple(Icons.Outlined.Description, R.string.doc_old_title, R.string.doc_old_body)
                        DocProblem.PROTECTED -> Triple(Icons.Outlined.Lock, R.string.doc_protected_title, R.string.doc_protected_body)
                        DocProblem.TOO_BIG -> Triple(Icons.Outlined.ReportProblem, R.string.doc_too_big_title, R.string.doc_too_big_body)
                        DocProblem.UNSAFE -> Triple(Icons.Outlined.ReportProblem, R.string.doc_unsafe_title, R.string.doc_unsafe_body)
                        DocProblem.DAMAGED, DocProblem.UNREADABLE ->
                            Triple(Icons.Outlined.ReportProblem, R.string.doc_broken_title, R.string.doc_broken_body)
                    }
                    Box(Modifier.testTag("doc_problem").fillMaxSize()) {
                        ProblemWithOpenWith(icon, stringResource(title), stringResource(body)) {
                            FileOpener.openWith(context, vm.file, chooser = true)
                        }
                    }
                }
                is DocState.Ready -> when (val c = s.content) {
                    is DocContent.Text -> DocumentBlocks(vm.file, c, padding.calculateBottomPadding())
                    is DocContent.Workbook -> Workbook(c, padding.calculateBottomPadding())
                }
            }
        }
    }
}

@Composable
private fun CutNotice() {
    Text(
        stringResource(R.string.doc_truncated),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("doc_truncated"),
    )
}

@Composable
private fun DocumentBlocks(file: File, doc: DocContent.Text, bottom: Dp) {
    Column(Modifier.fillMaxSize()) {
        if (doc.truncated) CutNotice()
        if (doc.blocks.isEmpty()) {
            Message(Icons.Outlined.Description, stringResource(R.string.doc_empty), "")
            return@Column
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = bottom + 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize().testTag("doc_blocks"),
        ) {
            itemsIndexed(doc.blocks) { _, block ->
                when (block) {
                    is DocBlock.Paragraph -> ParagraphView(block)
                    is DocBlock.Table -> TableView(block.rows)
                    is DocBlock.Image -> Picture(file, block.entry)
                    is DocBlock.SlideStart -> SlideHeader(block.number)
                }
            }
        }
    }
}

private fun annotated(p: DocBlock.Paragraph): AnnotatedString = buildAnnotatedString {
    for (run in p.runs) {
        val style = SpanStyle(
            fontWeight = if (run.bold) FontWeight.Bold else null,
            fontStyle = if (run.italic) FontStyle.Italic else null,
            textDecoration = if (run.underline) TextDecoration.Underline else null,
        )
        pushStyle(style)
        append(run.text)
        pop()
    }
}

@Composable
private fun ParagraphView(p: DocBlock.Paragraph) {
    val style: TextStyle = when (p.heading) {
        1 -> MaterialTheme.typography.headlineSmall
        2 -> MaterialTheme.typography.titleLarge
        3 -> MaterialTheme.typography.titleMedium
        in 4..6 -> MaterialTheme.typography.titleSmall
        else -> MaterialTheme.typography.bodyLarge
    }
    val text = annotated(p)
    if (p.listLevel >= 0) {
        Row(Modifier.padding(start = (16 * p.listLevel).dp)) {
            Text(p.marker, style = style, modifier = Modifier.widthIn(min = 28.dp).padding(end = 6.dp))
            SelectionContainer { Text(text, style = style) }
        }
    } else {
        SelectionContainer {
            Text(
                text,
                style = style,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (p.heading > 0) 8.dp else 0.dp)
                    .then(if (p.heading > 0) Modifier.testTag("doc_heading") else Modifier),
            )
        }
    }
}

@Composable
private fun SlideHeader(number: Int) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp).testTag("slide_header")) {
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.doc_slide, number),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

private val CELL_WIDTH = 140.dp

@Composable
private fun TableView(rows: List<List<String>>) {
    val columns = rows.maxOfOrNull { it.size } ?: 0
    if (columns == 0) return
    val line = MaterialTheme.colorScheme.outlineVariant
    Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("doc_table")) {
        Column(Modifier.border(1.dp, line)) {
            rows.forEachIndexed { r, row ->
                Row(
                    Modifier
                        .height(IntrinsicSize.Min)
                        .then(if (r == 0) Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh) else Modifier),
                ) {
                    for (c in 0 until columns) {
                        Text(
                            row.getOrElse(c) { "" },
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .width(CELL_WIDTH)
                                .fillMaxHeight()
                                .border(0.5.dp, line)
                                .padding(8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Picture(file: File, entry: String) {
    val picture by produceState<ImageBitmap?>(null, file, entry) {
        value = withContext(Dispatchers.IO) {
            val bytes = DocumentReader.readPicture(file, entry) ?: return@withContext null
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?.asImageBitmap()
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }
    val p = picture ?: return
    Image(
        p,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 480.dp)
            .testTag("doc_picture"),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Workbook(book: DocContent.Workbook, bottom: Dp) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val index = selected.coerceIn(0, book.sheets.lastIndex)
    Column(Modifier.fillMaxSize()) {
        if (book.sheets.size > 1) {
            PrimaryScrollableTabRow(selectedTabIndex = index, edgePadding = 8.dp, modifier = Modifier.testTag("sheet_tabs")) {
                book.sheets.forEachIndexed { i, sheet ->
                    Tab(
                        selected = i == index,
                        onClick = { selected = i },
                        text = { Text(sheet.name.ifBlank { (i + 1).toString() }, maxLines = 1) },
                        modifier = Modifier.testTag("sheet_tab:${sheet.name}"),
                    )
                }
            }
        }
        val sheet = book.sheets[index]
        if (sheet.truncated) CutNotice()
        SheetGrid(sheet, bottom)
    }
}

private val GRID_CELL = 112.dp
private val ROW_HEADER = 48.dp
private val NUMBER = Regex("""^[-+]?[\d.,\s\u00a0]*\d[\d.,\s\u00a0]*%?$""")

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SheetGrid(sheet: Sheet, bottom: Dp) {
    val columns = sheet.columnCount
    if (columns == 0) {
        Message(Icons.Outlined.Description, stringResource(R.string.doc_sheet_empty), "")
        return
    }
    val line = MaterialTheme.colorScheme.outlineVariant
    val headerBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val headerStyle = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val cellStyle = MaterialTheme.typography.bodySmall
    LazyColumn(
        contentPadding = PaddingValues(bottom = bottom + 24.dp),
        modifier = Modifier
            .fillMaxSize()
            .horizontalScroll(rememberScrollState())
            .testTag("sheet_grid"),
    ) {
        stickyHeader {
            Row(Modifier.background(headerBg)) {
                Box(Modifier.width(ROW_HEADER).border(0.5.dp, line))
                for (c in 0 until columns) {
                    Text(
                        columnName(c),
                        style = headerStyle,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(GRID_CELL).border(0.5.dp, line).padding(vertical = 4.dp),
                    )
                }
            }
        }
        itemsIndexed(sheet.rows) { r, row ->
            Row(Modifier.height(IntrinsicSize.Min)) {
                Text(
                    (r + 1).toString(),
                    style = headerStyle,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .width(ROW_HEADER)
                        .fillMaxHeight()
                        .background(headerBg)
                        .border(0.5.dp, line)
                        .padding(vertical = 6.dp),
                )
                for (c in 0 until columns) {
                    val value = row.getOrElse(c) { "" }
                    Text(
                        value,
                        style = cellStyle,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = if (NUMBER.matches(value)) TextAlign.End else TextAlign.Start,
                        modifier = Modifier
                            .width(GRID_CELL)
                            .fillMaxHeight()
                            .border(0.5.dp, line)
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                            .then(if (r == 0 && c == 0) Modifier.testTag("cell_A1") else Modifier),
                    )
                }
            }
        }
    }
}
