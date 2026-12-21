package io.github.claniel.clearfiles.ui.home

import android.app.Application
import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.claniel.clearfiles.app
import io.github.claniel.clearfiles.core.FileItem
import io.github.claniel.clearfiles.data.RecentFiles
import io.github.claniel.clearfiles.data.StorageVolumes
import io.github.claniel.clearfiles.data.Volume
import io.github.claniel.clearfiles.ui.browser.ItemAction
import io.github.claniel.clearfiles.ui.browser.ItemActionsMenu
import io.github.claniel.clearfiles.ui.components.FileThumbnail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * What the home screen shows: storage volumes, quick access folders and recent files. Kept here,
 * so coming back to Home draws at once from what is known, and refreshed in the background.
 */
class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val _recent = MutableStateFlow<List<FileItem>>(emptyList())
    val recent: StateFlow<List<FileItem>> = _recent.asStateFlow()

    private val _volumes = MutableStateFlow(StorageVolumes.list(application))
    val volumes: StateFlow<List<Volume>> = _volumes.asStateFlow()

    private val _places = MutableStateFlow(quickFolders())
    val places: StateFlow<List<Pair<QuickFolder, File>>> = _places.asStateFlow()

    private val store = application.app.settings
    private val operations = application.app.operations
    private var job: Job? = null

    init {
        viewModelScope.launch {
            // Reload when the hidden files setting flips or our own jobs change files.
            combine(store.settings.map { it.showHidden }.distinctUntilChanged(), operations.changes) { hidden, _ -> hidden }
                .collect { refresh() }
        }
    }

    fun refresh() {
        job?.cancel()
        val showHidden = store.settings.value.showHidden
        job = viewModelScope.launch {
            _recent.value = withContext(Dispatchers.IO) { RecentFiles.load(getApplication(), showHidden) }
        }
    }

    /** SD cards and USB drives come and go. Nothing on screen changes unless something did. */
    fun refreshPlaces() {
        viewModelScope.launch {
            val (volumes, places) = withContext(Dispatchers.IO) { StorageVolumes.list(getApplication()) to quickFolders() }
            _volumes.value = volumes
            _places.value = places
        }
    }
}

/** A row of cards for the newest files: tap opens, long press shows the usual actions. */
@Composable
fun RecentFilesRow(
    items: List<FileItem>,
    onOpen: (FileItem) -> Unit,
    onAction: (FileItem, ItemAction) -> Unit,
) {
    // A list keeps its place by key, so a file that just arrived would sit to the left, out of
    // sight. Go back to the start whenever the newest file changes.
    val state = rememberLazyListState()
    val newest = items.firstOrNull()?.path
    LaunchedEffect(newest) { state.scrollToItem(0) }
    LazyRow(
        state = state,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = 0.dp),
        modifier = Modifier.fillMaxWidth().testTag("recent_files"),
    ) {
        items(items, key = { it.path }) { item -> RecentCard(item, onOpen, onAction) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentCard(item: FileItem, onOpen: (FileItem) -> Unit, onAction: (FileItem, ItemAction) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val age = remember(item.lastModified) {
        DateUtils.getRelativeTimeSpanString(
            item.lastModified, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE,
        ).toString()
    }
    Box {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .width(128.dp)
                .clip(RoundedCornerShape(20.dp))
                .combinedClickable(onClick = { onOpen(item) }, onLongClick = { menu = true })
                .testTag("recent:" + item.name),
        ) {
            Column(Modifier.padding(8.dp)) {
                FileThumbnail(
                    item,
                    Modifier.fillMaxWidth().aspectRatio(1f),
                    corner = 14.dp,
                    iconSize = 40.dp,
                    thumbSize = 112.dp,
                )
                Text(
                    item.name,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                    modifier = Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp),
                )
                Text(
                    age,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 2.dp),
                )
            }
        }
        ItemActionsMenu(
            item = item,
            expanded = menu,
            onDismiss = { menu = false },
            onAction = { onAction(item, it) },
            showInFolder = true,
        )
    }
}
