package io.github.claniel.clearfiles.ui.viewer

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.annotation.RequiresApi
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

/** Android 15 added passwords to PdfRenderer. A wrong password throws SecurityException. */
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private fun openWithPassword(fd: ParcelFileDescriptor, password: String): PdfRenderer =
    PdfRenderer(fd, LoadParams.Builder().setPassword(password).build())

/** True when this Android version can open PDFs that have a password. */
val canOpenProtectedPdfs: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM

/**
 * An open PDF. Android's PdfRenderer can only work on one page at a time, hence the lock.
 * [password] is only used on Android 15 and newer, and only kept in memory.
 */
class PdfDocument(file: File, password: String? = null) : Closeable {
    private val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = try {
        if (password != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            openWithPassword(fd, password)
        } else {
            PdfRenderer(fd)
        }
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

    /** Needs a password. [wrongPassword] is true after a password that did not work. */
    data class Locked(val wrongPassword: Boolean = false) : PdfState
    data object Broken : PdfState
    data class Ready(val doc: PdfDocument) : PdfState
}

class PdfViewerViewModel(application: Application, handle: SavedStateHandle) : AndroidViewModel(application) {
    val file = File(handle.get<String>("path").orEmpty())
    private val _state = MutableStateFlow<PdfState>(PdfState.Loading)
    val state: StateFlow<PdfState> = _state.asStateFlow()

    init {
        open(null)
    }

    /** Tries the typed password (Android 15 and newer). */
    fun unlock(password: String) {
        if (_state.value !is PdfState.Locked) return
        _state.value = PdfState.Loading
        open(password)
    }

    private fun open(password: String?) {
        viewModelScope.launch {
            _state.value = withContext(Dispatchers.IO) {
                try {
                    PdfState.Ready(PdfDocument(file, password))
                } catch (_: SecurityException) {
                    PdfState.Locked(wrongPassword = password != null)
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
        Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).testTag("pdf_viewer")) {
            when (val s = state) {
                PdfState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is PdfState.Locked -> if (canOpenProtectedPdfs) {
                    PasswordPrompt(
                        wrongPassword = s.wrongPassword,
                        onUnlock = vm::unlock,
                        onOpenWith = { FileOpener.openWith(context, vm.file, chooser = true) },
                    )
                } else {
                    ProblemWithOpenWith(
                        Icons.Outlined.Lock,
                        stringResource(R.string.pdf_locked_title),
                        stringResource(R.string.pdf_locked_old_android),
                    ) { FileOpener.openWith(context, vm.file, chooser = true) }
                }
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
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(32.dp).testTag("problem_open_with"),
        ) { Text(stringResource(R.string.action_open_with_other_app)) }
    }
}

@Composable
private fun PasswordPrompt(wrongPassword: Boolean, onUnlock: (String) -> Unit, onOpenWith: () -> Unit) {
    var password by rememberSaveable { mutableStateOf("") }
    var visible by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun submit() {
        if (password.isNotEmpty()) onUnlock(password)
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = 32.dp, vertical = 48.dp)
            .testTag("pdf_password"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Outlined.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.pdf_locked_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.pdf_password_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            singleLine = true,
            label = { Text(stringResource(R.string.pdf_password_label)) },
            isError = wrongPassword,
            supportingText = { if (wrongPassword) Text(stringResource(R.string.pdf_password_wrong)) },
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { visible = !visible }) {
                    Icon(
                        if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = stringResource(if (visible) R.string.pdf_password_hide else R.string.pdf_password_show),
                    )
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("pdf_password_field"),
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = ::submit,
            enabled = password.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().testTag("pdf_password_open"),
        ) { Text(stringResource(R.string.action_open)) }
        TextButton(onClick = onOpenWith, modifier = Modifier.padding(top = 8.dp)) {
            Text(stringResource(R.string.action_open_with_other_app))
        }
    }
}
