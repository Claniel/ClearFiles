package io.github.claniel.clearfiles.ui.browser

import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.ui.components.currentLocale
import io.github.claniel.clearfiles.core.FileItem
import io.github.claniel.clearfiles.core.FileKind
import io.github.claniel.clearfiles.core.formatSize
import io.github.claniel.clearfiles.ui.components.FileThumbnail
import java.text.DateFormat

/** What can be done to one item from its own menu. */
enum class ItemAction { OPEN_WITH, SHARE, RENAME, COPY, MOVE, DELETE, INFO }

@Composable
fun itemSubtitle(item: FileItem, extra: String? = null): String {
    val date = remember(item.lastModified) {
        DateUtils.formatSameDayTime(item.lastModified, System.currentTimeMillis(), DateFormat.MEDIUM, DateFormat.SHORT)
            .toString()
    }
    val first = when {
        item.isDirectory && item.childCount >= 0 -> pluralStringResource(R.plurals.item_count, item.childCount, item.childCount)
        item.isDirectory -> stringResource(R.string.kind_folder)
        else -> formatSize(item.size, currentLocale())
    }
    return listOfNotNull(first, date, extra).joinToString("  ·  ")
}

@Composable
fun FileRow(
    item: FileItem,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onAction: (ItemAction) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String = itemSubtitle(item),
) {
    ListItem(
        selected = selected,
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = stringResource(R.string.action_select),
        supportingContent = { Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingContent = {
            Box {
                FileThumbnail(item, Modifier.size(44.dp))
                if (selected) SelectedMark(Modifier.align(Alignment.BottomEnd))
            }
        },
        trailingContent = if (selecting) null else {
            { ItemMenuButton(item, onAction) }
        },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
        modifier = modifier.testTag("file:" + item.name),
    ) {
        Text(item.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileGridCell(
    item: FileItem,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .testTag("file:" + item.name)
            .semantics { this.selected = selected }
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            FileThumbnail(
                item,
                Modifier.fillMaxSize(),
                corner = 14.dp,
                iconSize = if (item.kind == FileKind.FOLDER) 44.dp else 36.dp,
            )
            if (selected) SelectedMark(Modifier.align(Alignment.TopEnd).padding(4.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            item.name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SelectedMark(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun ItemMenuButton(item: FileItem, onAction: (ItemAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("menu:" + item.name)) {
            Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.action_more_for, item.name))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            fun pick(action: ItemAction) {
                open = false
                onAction(action)
            }
            @Composable
            fun entry(label: Int, icon: ImageVector, action: ItemAction) = DropdownMenuItem(
                text = { Text(stringResource(label)) },
                leadingIcon = { Icon(icon, contentDescription = null) },
                onClick = { pick(action) },
            )
            if (!item.isDirectory) {
                entry(R.string.action_open_with, Icons.AutoMirrored.Outlined.OpenInNew, ItemAction.OPEN_WITH)
                entry(R.string.action_share, Icons.Outlined.Share, ItemAction.SHARE)
            }
            entry(R.string.action_rename, Icons.Outlined.DriveFileRenameOutline, ItemAction.RENAME)
            entry(R.string.action_copy, Icons.Outlined.ContentCopy, ItemAction.COPY)
            entry(R.string.action_move, Icons.AutoMirrored.Outlined.DriveFileMove, ItemAction.MOVE)
            entry(R.string.action_delete, Icons.Outlined.Delete, ItemAction.DELETE)
            entry(R.string.action_info, Icons.Outlined.Info, ItemAction.INFO)
        }
    }
}

@Composable
fun FileListView(
    items: List<FileItem>,
    selection: Set<String>,
    state: LazyListState,
    contentPadding: PaddingValues,
    onClick: (FileItem) -> Unit,
    onLongClick: (FileItem) -> Unit,
    onAction: (FileItem, ItemAction) -> Unit,
    subtitle: (@Composable (FileItem) -> String)? = null,
) {
    val selecting = selection.isNotEmpty()
    LazyColumn(state = state, contentPadding = contentPadding, modifier = Modifier.fillMaxSize().testTag("file_list")) {
        items(items, key = { it.path }, contentType = { if (it.isDirectory) 0 else 1 }) { item ->
            FileRow(
                item = item,
                selected = item.path in selection,
                selecting = selecting,
                onClick = { onClick(item) },
                onLongClick = { onLongClick(item) },
                onAction = { onAction(item, it) },
                subtitle = subtitle?.invoke(item) ?: itemSubtitle(item),
                modifier = Modifier.animateItem(),
            )
        }
    }
}

@Composable
fun FileGridView(
    items: List<FileItem>,
    selection: Set<String>,
    state: LazyGridState,
    contentPadding: PaddingValues,
    onClick: (FileItem) -> Unit,
    onLongClick: (FileItem) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 104.dp),
        state = state,
        contentPadding = PaddingValues(
            start = 8.dp,
            end = 8.dp,
            top = contentPadding.calculateTopPadding() + 4.dp,
            bottom = contentPadding.calculateBottomPadding() + 4.dp,
        ),
        modifier = Modifier.fillMaxSize().testTag("file_grid"),
    ) {
        items(items, key = { it.path }) { item ->
            FileGridCell(
                item = item,
                selected = item.path in selection,
                onClick = { onClick(item) },
                onLongClick = { onLongClick(item) },
                modifier = Modifier.animateItem(),
            )
        }
    }
}
