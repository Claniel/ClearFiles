package io.github.claniel.clearfiles.ui.viewer

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.WrapText
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.core.TextContent
import io.github.claniel.clearfiles.core.readTextContent
import io.github.claniel.clearfiles.data.FileOpener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.material.icons.outlined.Description

class TextViewerViewModel(application: Application, handle: SavedStateHandle) : AndroidViewModel(application) {
    val file = File(handle.get<String>("path").orEmpty())
    private val _content = MutableStateFlow<TextContent?>(null)
    val content: StateFlow<TextContent?> = _content.asStateFlow()

    init {
        viewModelScope.launch { _content.value = withContext(Dispatchers.IO) { readTextContent(file) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextViewerScreen(onBack: () -> Unit, vm: TextViewerViewModel = viewModel()) {
    val context = LocalContext.current
    val content by vm.content.collectAsStateWithLifecycle()
    var wrap by rememberSaveable { mutableStateOf(true) }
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
                    IconToggleButton(checked = wrap, onCheckedChange = { wrap = it }) {
                        Icon(Icons.AutoMirrored.Filled.WrapText, stringResource(R.string.action_wrap_lines))
                    }
                    IconButton(onClick = { FileOpener.share(context, listOf(vm.file)) }) {
                        Icon(Icons.Outlined.Share, stringResource(R.string.action_share))
                    }
                    IconButton(onClick = { FileOpener.openWith(context, vm.file, chooser = true) }) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.action_open_with))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).testTag("text_viewer")) {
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
                is TextContent.Text -> TextLines(c, wrap, padding.calculateBottomPadding())
            }
        }
    }
}

@Composable
private fun TextLines(content: TextContent.Text, wrap: Boolean, bottom: androidx.compose.ui.unit.Dp) {
    val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp)
    val numberStyle = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), textAlign = TextAlign.End)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val digits = content.lines.size.toString().length
    val numberWidth = with(density) { measurer.measure("0".repeat(digits), numberStyle).size.width.toDp() } + 4.dp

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
                        Text(line, style = style, softWrap = wrap)
                    }
                }
            }
        }
    }
}
