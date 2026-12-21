package io.github.claniel.clearfiles.ui.viewer

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.data.FileOpener
import io.github.claniel.clearfiles.ui.browser.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.IOException

/** An open PDF. Android's PdfRenderer can only work on one page at a time, hence the lock. */
class PdfDocument(file: File) : Closeable {
    private val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = try {
        PdfRenderer(fd)
    } catch (e: Exception) {
        fd.close()
        throw e
    }
    private val lock = Mutex()
    private var closed = false
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    val pageCount: Int = renderer.pageCount
    val pageSizes: List<IntSize> = (0 until pageCount).map { i -> renderer.openPage(i).use { IntSize(it.width, it.height) } }

    fun cached(index: Int, width: Int): Bitmap? = cache.get("$index:$width")

    suspend fun render(index: Int, width: Int): Bitmap? = withContext(Dispatchers.IO) {
        cached(index, width)?.let { return@withContext it }
        lock.withLock {
            if (closed) return@withLock null
            renderer.openPage(index).use { page ->
                val height = (width.toLong() * page.height / page.width.coerceAtLeast(1)).toInt().coerceAtLeast(1)
                val bitmap = createBitmap(width, height)
                bitmap.eraseColor(AndroidColor.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                cache.put("$index:$width", bitmap)
                bitmap
            }
        }
    }

    override fun close() {
        runBlocking {
            lock.withLock {
                if (!closed) {
                    closed = true
                    cache.evictAll()
                    renderer.close()
                    fd.close()
                }
            }
        }
    }
}

sealed interface PdfState {
    data object Loading : PdfState
    data object Locked : PdfState
    data object Broken : PdfState
    data class Ready(val doc: PdfDocument) : PdfState
}

class PdfViewerViewModel(application: Application, handle: SavedStateHandle) : AndroidViewModel(application) {
    val file = File(handle.get<String>("path").orEmpty())
    private val _state = MutableStateFlow<PdfState>(PdfState.Loading)
    val state: StateFlow<PdfState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = withContext(Dispatchers.IO) {
                try {
                    PdfState.Ready(PdfDocument(file))
                } catch (_: SecurityException) {
                    PdfState.Locked
                } catch (_: IOException) {
                    PdfState.Broken
                } catch (_: RuntimeException) {
                    PdfState.Broken
                }
            }
        }
    }

    override fun onCleared() {
        (_state.value as? PdfState.Ready)?.doc?.close()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(onBack: () -> Unit, vm: PdfViewerViewModel = viewModel()) {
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
        Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).testTag("pdf_viewer")) {
            when (val s = state) {
                PdfState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                PdfState.Locked -> ProblemWithOpenWith(
                    Icons.Outlined.Lock,
                    stringResource(R.string.pdf_locked_title),
                    stringResource(R.string.pdf_locked_body),
                ) { FileOpener.openWith(context, vm.file, chooser = true) }
                PdfState.Broken -> ProblemWithOpenWith(
                    Icons.Outlined.ReportProblem,
                    stringResource(R.string.pdf_broken_title),
                    stringResource(R.string.pdf_broken_body),
                ) { FileOpener.openWith(context, vm.file, chooser = true) }
                is PdfState.Ready -> PdfPages(s.doc)
            }
        }
    }
}

@Composable
private fun PdfPages(doc: PdfDocument) {
    val listState = rememberLazyListState()
    val zoom = remember { ZoomState(maxScale = 5f) }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .zoomable(zoom, onVerticalOverflow = { dy -> listState.dispatchRawDelta(-dy / zoom.scale) }),
    ) {
        // Render a bit sharper than the screen so text stays crisp when zooming in a little.
        val renderWidth = (constraints.maxWidth * 1.5f).toInt().coerceIn(600, 2048)
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 72.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().zoomGraphics(zoom),
        ) {
            items(doc.pageCount) { index -> PdfPage(doc, index, renderWidth) }
        }
        val page by remember { derivedStateOf { listState.firstVisibleItemIndex + 1 } }
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.85f),
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp),
        ) {
            Text(
                stringResource(R.string.pdf_page_of, page, doc.pageCount),
                color = MaterialTheme.colorScheme.inverseOnSurface,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("pdf_page_indicator"),
            )
        }
    }
}

@Composable
private fun PdfPage(doc: PdfDocument, index: Int, width: Int) {
    val size = doc.pageSizes[index]
    val ratio = if (size.height > 0) size.width.toFloat() / size.height else 0.707f
    val bitmap by produceState(doc.cached(index, width), index, width) {
        if (value == null) value = doc.render(index, width)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(ratio)
            .shadow(2.dp, RoundedCornerShape(4.dp))
            .background(Color.White),
        contentAlignment = Alignment.Center,
    ) {
        val b = bitmap
        if (b != null) {
            Image(
                b.asImageBitmap(),
                contentDescription = stringResource(R.string.pdf_page_of, index + 1, doc.pageCount),
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize().testTag("pdf_page_$index"),
            )
        } else {
            CircularProgressIndicator(Modifier.size(32.dp))
        }
    }
}

@Composable
fun ProblemWithOpenWith(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, onOpenWith: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Message(icon, title, body)
        Button(
            onClick = onOpenWith,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(32.dp),
        ) { Text(stringResource(R.string.action_open_with)) }
    }
}
