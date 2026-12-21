package io.github.claniel.clearfiles.ui.viewer

import android.app.Application
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.app
import io.github.claniel.clearfiles.core.FileItem
import io.github.claniel.clearfiles.core.FileKind
import io.github.claniel.clearfiles.core.FileLister
import io.github.claniel.clearfiles.core.sortedWith
import io.github.claniel.clearfiles.data.FileOpener
import io.github.claniel.clearfiles.ui.browser.DeleteDialog
import io.github.claniel.clearfiles.ui.browser.InfoDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ImageViewerViewModel(application: Application, handle: SavedStateHandle) : AndroidViewModel(application) {
    private val operations = application.app.operations
    private val settings = application.app.settings
    private val start = File(handle.get<String>("path").orEmpty())

    /** The photo on screen right now; kept so the pager stays put when the list reloads. */
    var currentPath: String = start.path

    private val _images = MutableStateFlow<List<FileItem>?>(null)
    val images: StateFlow<List<FileItem>?> = _images.asStateFlow()

    init {
        load()
        viewModelScope.launch { operations.changes.drop(1).collect { load() } }
    }

    private fun load() {
        viewModelScope.launch {
            val s = settings.settings.value
            val dir = start.parentFile
            _images.value = withContext(Dispatchers.IO) {
                val all = dir?.let { FileLister.list(it, showHidden = true) }.orEmpty()
                all.filter { it.kind == FileKind.IMAGE && (s.showHidden || !it.isHidden || it.path == start.path) }
                    .sortedWith(s.sort.copy(foldersFirst = false))
                    .ifEmpty { if (start.isFile) listOf(FileItem.from(start)) else emptyList() }
            }
        }
    }

    fun delete(item: FileItem) = operations.delete(listOf(item.file))
}

@Composable
fun ImageViewerScreen(onBack: () -> Unit, vm: ImageViewerViewModel = viewModel()) {
    DarkSystemBars()
    val images by vm.images.collectAsStateWithLifecycle()
    val list = images
    Box(Modifier.fillMaxSize().background(Color.Black).testTag("image_viewer")) {
        when {
            list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            list.isEmpty() -> LaunchedEffect(Unit) { onBack() }
            else -> ImagePager(list, vm, onBack)
        }
    }
}

@Composable
private fun ImagePager(list: List<FileItem>, vm: ImageViewerViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val initial = remember(list) { list.indexOfFirst { it.path == vm.currentPath }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = initial) { list.size }
    LaunchedEffect(list) { if (pager.currentPage != initial) pager.scrollToPage(initial) }
    val zoomStates = remember { HashMap<String, ZoomState>() }
    var chrome by remember { mutableStateOf(true) }
    var showInfo by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val current = list.getOrNull(pager.currentPage) ?: list.first()
    LaunchedEffect(pager.settledPage, list) {
        val path = list.getOrNull(pager.settledPage)?.path ?: return@LaunchedEffect
        vm.currentPath = path
        zoomStates.forEach { (key, z) -> if (key != path) z.reset() }
    }
    val zoomed = zoomStates[current.path]?.isZoomed == true

    // Decode big enough to stay sharp when zoomed, small enough to stay fast and light.
    val maxSide = 2560
    HorizontalPager(
        state = pager,
        userScrollEnabled = !zoomed,
        beyondViewportPageCount = 1,
        key = { list[it].path },
        modifier = Modifier.fillMaxSize(),
    ) { page ->
        val item = list[page]
        val zoom = zoomStates.getOrPut(item.path) { ZoomState() }
        Box(
            Modifier.fillMaxSize().zoomable(zoom, onTap = { chrome = !chrome }),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = remember(item.path) {
                    ImageRequest.Builder(context).data(item.file).size(maxSide).precision(Precision.INEXACT).build()
                },
                contentDescription = item.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().zoomGraphics(zoom),
            )
        }
    }

    AnimatedVisibility(visible = chrome, enter = fadeIn(), exit = fadeOut()) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)))
                .statusBarsPadding()
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = Color.White)
            }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(
                    current.name,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                Text(
                    stringResource(R.string.viewer_position, pager.currentPage + 1, list.size),
                    color = Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            IconButton(onClick = { FileOpener.share(context, listOf(current.file)) }) {
                Icon(Icons.Outlined.Share, stringResource(R.string.action_share), tint = Color.White)
            }
            IconButton(
                onClick = { FileOpener.openWith(context, current.file, chooser = true) },
                modifier = Modifier.testTag("open_with_other_app"),
            ) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.action_open_with_other_app), tint = Color.White)
            }
            IconButton(onClick = { showInfo = true }) {
                Icon(Icons.Outlined.Info, stringResource(R.string.action_info), tint = Color.White)
            }
            IconButton(onClick = { confirmDelete = true }) {
                Icon(Icons.Outlined.Delete, stringResource(R.string.action_delete), tint = Color.White)
            }
        }
    }

    if (showInfo) InfoDialog(current, onDismiss = { showInfo = false })
    if (confirmDelete) {
        DeleteDialog(
            items = listOf(current),
            onDismiss = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                // Stay near the same spot: the next photo slides in where this one was.
                vm.currentPath = (list.getOrNull(pager.currentPage + 1) ?: list.getOrNull(pager.currentPage - 1))?.path ?: ""
                vm.delete(current)
            },
        )
    }
}
