package io.github.claniel.clearfiles.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material.icons.outlined.CopyAll
import androidx.compose.material.icons.outlined.DriveFolderUpload
import io.github.claniel.clearfiles.ui.components.DestinationPicker
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.app
import io.github.claniel.clearfiles.core.FileItem
import io.github.claniel.clearfiles.core.SortField
import io.github.claniel.clearfiles.data.FileOpener
import io.github.claniel.clearfiles.data.ViewMode
import io.github.claniel.clearfiles.ui.operationMessage
import java.io.File

private const val FOLDER_OPEN_MS = 200
private const val FOLDER_CLOSE_MS = 150

private sealed interface BrowserDialog {
    data object NewFolder : BrowserDialog
    data class Rename(val item: FileItem) : BrowserDialog
    data class Delete(val items: List<FileItem>) : BrowserDialog
    data class Info(val item: FileItem) : BrowserDialog
    data class Zip(val item: FileItem) : BrowserDialog
    data class Compress(val items: List<FileItem>) : BrowserDialog
    data class Destination(val items: List<FileItem>, val move: Boolean) : BrowserDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    onExit: () -> Unit,
    onOpenFile: (FileItem) -> Unit,
    vm: BrowserViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val operations = context.app.operations
    val snackbar = remember { SnackbarHostState() }
    var dialog by remember { mutableStateOf<BrowserDialog?>(null) }

    // Back retraces the user's own steps in this screen; with none left, it leaves the screen
    // (to Home, or wherever the folder was opened from). Breadcrumbs go to the real parent.
    BackHandler(enabled = state.selecting || state.search != null || state.canGoBack) {
        when {
            state.selecting -> vm.clearSelection()
            state.search != null -> vm.closeSearch()
            else -> if (!vm.back()) onExit()
        }
    }

    // Files can change while we are away (camera, downloads, other apps). Coming back, the folder
    // is read again only if it changed, and the list on screen is only touched if it did.
    LifecycleResumeEffect(Unit) {
        vm.refreshOnReturn()
        onPauseOrDispose { }
    }

    LaunchedEffect(Unit) {
        operations.results.collect { result -> snackbar.showSnackbar(operationMessage(context, result)) }
    }

    fun open(item: FileItem) {
        if (state.selecting) {
            vm.toggle(item)
        } else if (item.isDirectory) {
            vm.open(item.file)
        } else if (item.isZip) {
            dialog = BrowserDialog.Zip(item)
        } else {
            onOpenFile(item)
        }
    }

    fun act(item: FileItem, action: ItemAction) {
        when (action) {
            ItemAction.OPEN_WITH -> FileOpener.openWith(context, item.file, chooser = true)
            ItemAction.SHARE -> FileOpener.share(context, listOf(item.file))
            ItemAction.RENAME -> dialog = BrowserDialog.Rename(item)
            ItemAction.COPY -> vm.copy(listOf(item), move = false)
            ItemAction.MOVE -> vm.copy(listOf(item), move = true)
            ItemAction.COPY_TO -> dialog = BrowserDialog.Destination(listOf(item), move = false)
            ItemAction.MOVE_TO -> dialog = BrowserDialog.Destination(listOf(item), move = true)
            ItemAction.DELETE -> dialog = BrowserDialog.Delete(listOf(item))
            ItemAction.INFO -> dialog = BrowserDialog.Info(item)
            ItemAction.EXTRACT_HERE -> vm.extract(item, here = true)
            ItemAction.EXTRACT_TO_FOLDER -> vm.extract(item, here = false)
            ItemAction.COMPRESS -> dialog = BrowserDialog.Compress(listOf(item))
            ItemAction.SHOW_IN_FOLDER -> item.file.parentFile?.let { vm.open(it) }
        }
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Column {
                when {
                    state.selecting -> SelectionTopBar(
                        count = state.selection.size,
                        onClose = vm::clearSelection,
                        onSelectAll = vm::selectAll,
                    )
                    state.search != null -> SearchTopBar(
                        query = state.search?.query.orEmpty(),
                        folderName = if (state.atRoot) state.rootLabel else state.dir.name,
                        onQuery = vm::setQuery,
                        onClose = vm::closeSearch,
                    )
                    else -> BrowserTopBar(
                        title = if (state.atRoot) state.rootLabel else state.dir.name,
                        state = state,
                        vm = vm,
                        onBack = { if (!vm.back()) onExit() },
                        onSearch = vm::openSearch,
                        onNewFolder = { dialog = BrowserDialog.NewFolder },
                        scrollBehavior = scrollBehavior,
                    )
                }
                if (state.search == null && !state.atRoot) {
                    Breadcrumbs(state.crumbs, state.root, state.rootLabel, onPick = { vm.jumpUp(it) })
                }
                val showBar = (state.loading && state.items.isEmpty() && state.search == null) ||
                    state.search?.running == true
                Box(Modifier.fillMaxWidth().height(2.dp)) {
                    if (showBar) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        },
        bottomBar = {
            when {
                state.selecting -> SelectionBottomBar(
                    selected = state.selectedItems,
                    onCopy = { vm.copy(state.selectedItems, move = false) },
                    onMove = { vm.copy(state.selectedItems, move = true) },
                    onShare = { FileOpener.share(context, state.selectedItems.map { it.file }) },
                    onDelete = { dialog = BrowserDialog.Delete(state.selectedItems) },
                    onRename = { state.selectedItems.singleOrNull()?.let { dialog = BrowserDialog.Rename(it) } },
                    onInfo = { state.selectedItems.singleOrNull()?.let { dialog = BrowserDialog.Info(it) } },
                    onOpenWith = {
                        state.selectedItems.singleOrNull()?.let { FileOpener.openWith(context, it.file, chooser = true) }
                    },
                    onCompress = { dialog = BrowserDialog.Compress(state.selectedItems) },
                    onCopyTo = { dialog = BrowserDialog.Destination(state.selectedItems, move = false) },
                    onMoveTo = { dialog = BrowserDialog.Destination(state.selectedItems, move = true) },
                )
                state.clip != null && state.search == null -> PasteBar(
                    count = state.clip!!.files.size,
                    move = state.clip!!.move,
                    onPaste = vm::paste,
                    onCancel = vm::clearClip,
                )
            }
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = !state.selecting && state.search == null && state.clip == null && !state.unreadable && !state.restricted,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                FloatingActionButton(
                    onClick = { dialog = BrowserDialog.NewFolder },
                    modifier = Modifier.testTag("fab_new_folder"),
                ) {
                    Icon(Icons.Outlined.CreateNewFolder, contentDescription = stringResource(R.string.action_new_folder))
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val search = state.search
        if (search != null) {
            SearchResults(
                search = search,
                base = state.dir,
                padding = padding,
                onClick = { item ->
                    if (item.isDirectory) vm.open(item.file) else onOpenFile(item)
                },
                onAction = ::act,
            )
            return@Scaffold
        }

        var refreshing by remember { mutableStateOf(false) }
        LaunchedEffect(state.loading) { if (!state.loading) refreshing = false }
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                vm.reload()
            },
            modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
        ) {
            AnimatedContent(
                targetState = state,
                contentKey = { it.dir.path },
                transitionSpec = {
                    // As between screens: only the deeper folder moves. Opening one, it slides in
                    // over the folder it came from; going back, the folder above is there at once
                    // and the one being left slides away over it.
                    val going = if (targetState.wentDeeper) {
                        (slideInHorizontally(tween(FOLDER_OPEN_MS)) { w -> w / 10 } + fadeIn(tween(FOLDER_OPEN_MS)))
                            .togetherWith(ExitTransition.KeepUntilTransitionsFinished)
                    } else {
                        EnterTransition.None.togetherWith(
                            slideOutHorizontally(tween(FOLDER_CLOSE_MS)) { w -> w / 10 } + fadeOut(tween(FOLDER_CLOSE_MS)),
                        )
                    }
                    going.apply { targetContentZIndex = targetState.dir.path.count { it == '/' }.toFloat() }
                },
                label = "folder",
            ) { s ->
                val bottom = PaddingValues(bottom = padding.calculateBottomPadding() + 88.dp)
                when {
                    // Nothing to draw yet: an empty list here would forget where it was scrolled to.
                    s.items.isEmpty() && s.loading -> Box(Modifier.fillMaxSize())
                    s.restricted -> ScrollableMessage(
                        icon = Icons.Outlined.Lock,
                        title = stringResource(R.string.restricted_title),
                        body = stringResource(R.string.restricted_body),
                        modifier = Modifier.testTag("restricted_folder"),
                    )
                    s.unreadable -> ScrollableMessage(
                        icon = Icons.Outlined.FolderOff,
                        title = stringResource(R.string.folder_unreadable_title),
                        body = stringResource(R.string.folder_unreadable_body),
                    )
                    s.items.isEmpty() && !s.loading -> ScrollableMessage(
                        icon = Icons.Outlined.FolderOpen,
                        title = stringResource(R.string.folder_empty_title),
                        body = stringResource(if (s.clip != null) R.string.folder_empty_paste else R.string.folder_empty_body),
                        modifier = Modifier.testTag("empty_folder"),
                    )
                    s.settings.mode == ViewMode.GRID -> {
                        val gridState = rememberFolderGridState(vm, s.dir)
                        FileGridView(
                            items = s.items,
                            selection = s.selection,
                            state = gridState,
                            contentPadding = bottom,
                            onClick = ::open,
                            onLongClick = vm::toggle,
                        )
                    }
                    else -> {
                        val listState = rememberFolderListState(vm, s.dir)
                        FileListView(
                            items = s.items,
                            selection = s.selection,
                            state = listState,
                            contentPadding = bottom,
                            onClick = ::open,
                            onLongClick = vm::toggle,
                            onAction = ::act,
                        )
                    }
                }
            }
        }
    }

    when (val d = dialog) {
        null -> Unit
        BrowserDialog.NewFolder -> NameDialog(
            title = stringResource(R.string.dialog_new_folder_title),
            initial = "",
            confirmLabel = stringResource(R.string.action_create),
            isDirectory = true,
            onDismiss = { dialog = null },
            onConfirm = { name -> vm.createFolder(name) },
        )
        is BrowserDialog.Rename -> NameDialog(
            title = stringResource(R.string.dialog_rename_title),
            initial = d.item.name,
            confirmLabel = stringResource(R.string.action_rename),
            isDirectory = d.item.isDirectory,
            onDismiss = { dialog = null },
            onConfirm = { name -> vm.rename(d.item, name) },
        )
        is BrowserDialog.Delete -> DeleteDialog(
            items = d.items,
            onDismiss = { dialog = null },
            onConfirm = {
                dialog = null
                vm.delete(d.items)
            },
        )
        is BrowserDialog.Info -> InfoDialog(item = d.item, onDismiss = { dialog = null })
        is BrowserDialog.Zip -> ZipChoiceDialog(
            item = d.item,
            onExtractHere = {
                dialog = null
                vm.extract(d.item, here = true)
            },
            onExtractToFolder = {
                dialog = null
                vm.extract(d.item, here = false)
            },
            onOpenWith = {
                dialog = null
                FileOpener.openWith(context, d.item.file, chooser = true)
            },
            onDismiss = { dialog = null },
        )
        is BrowserDialog.Compress -> {
            val fallback = stringResource(R.string.zip_default_name)
            val initial = remember(d) { vm.zipNameFor(d.items, fallback) }
            NameDialog(
                title = stringResource(R.string.dialog_compress_title),
                initial = initial,
                confirmLabel = stringResource(R.string.action_compress),
                isDirectory = false,
                onDismiss = { dialog = null },
                onConfirm = { name -> vm.compress(d.items, name) },
            )
        }
        is BrowserDialog.Destination -> DestinationPicker(
            move = d.move,
            count = d.items.size,
            showHidden = state.settings.showHidden,
            onPick = { target ->
                dialog = null
                vm.transfer(d.items, target, d.move)
            },
            onDismiss = { dialog = null },
        )
    }
}

@Composable
private fun rememberFolderListState(vm: BrowserViewModel, dir: File): LazyListState {
    val saved = vm.scrollPositions[dir.path]
    val listState = remember(dir.path) { LazyListState(saved?.first ?: 0, saved?.second ?: 0) }
    DisposableEffect(dir.path) {
        onDispose { vm.scrollPositions[dir.path] = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
    }
    return listState
}

@Composable
private fun rememberFolderGridState(vm: BrowserViewModel, dir: File): LazyGridState {
    val saved = vm.scrollPositions[dir.path]
    val gridState = remember(dir.path) { LazyGridState(saved?.first ?: 0, saved?.second ?: 0) }
    DisposableEffect(dir.path) {
        onDispose { vm.scrollPositions[dir.path] = gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
    }
    return gridState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserTopBar(
    title: String,
    state: BrowserState,
    vm: BrowserViewModel,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onNewFolder: () -> Unit,
    scrollBehavior: androidx.compose.material3.TopAppBarScrollBehavior,
) {
    var menu by remember { mutableStateOf(false) }
    val settings = state.settings
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("folder_title")) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
            }
        },
        actions = {
            IconButton(onClick = onSearch) {
                Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.action_search))
            }
            IconButton(
                onClick = { vm.setViewMode(if (settings.mode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST) },
                modifier = Modifier.testTag("toggle_view"),
            ) {
                if (settings.mode == ViewMode.LIST) {
                    Icon(Icons.Outlined.GridView, contentDescription = stringResource(R.string.action_grid_view))
                } else {
                    Icon(Icons.AutoMirrored.Filled.ViewList, contentDescription = stringResource(R.string.action_list_view))
                }
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.testTag("view_menu")) {
                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.action_sort_and_view))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    Text(
                        stringResource(R.string.sort_by),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    listOf(
                        SortField.NAME to R.string.sort_name,
                        SortField.DATE to R.string.sort_date,
                        SortField.SIZE to R.string.sort_size,
                        SortField.TYPE to R.string.sort_type,
                    ).forEach { (field, label) ->
                        DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            leadingIcon = { RadioButton(selected = settings.sort.field == field, onClick = null) },
                            onClick = { vm.setSortField(field) },
                        )
                    }
                    HorizontalDivider()
                    val reverseLabel = when (settings.sort.field) {
                        SortField.NAME, SortField.TYPE -> R.string.sort_z_to_a
                        SortField.DATE -> R.string.sort_newest_first
                        SortField.SIZE -> R.string.sort_largest_first
                    }
                    MenuCheck(stringResource(reverseLabel), settings.sort.ascending.not()) {
                        vm.setAscending(!settings.sort.ascending)
                    }
                    MenuCheck(stringResource(R.string.folders_first), settings.sort.foldersFirst) {
                        vm.setFoldersFirst(!settings.sort.foldersFirst)
                    }
                    MenuCheck(stringResource(R.string.show_hidden), settings.showHidden, Modifier.testTag("toggle_hidden")) {
                        vm.setShowHidden(!settings.showHidden)
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_new_folder)) },
                        leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, contentDescription = null) },
                        onClick = {
                            menu = false
                            onNewFolder()
                        },
                    )
                }
            }
        },
        scrollBehavior = scrollBehavior,
    )
}

@Composable
private fun MenuCheck(label: String, checked: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Checkbox(checked = checked, onCheckedChange = null) },
        onClick = onToggle,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(count: Int, onClose: () -> Unit, onSelectAll: () -> Unit) {
    TopAppBar(
        title = { Text(pluralStringResource(R.plurals.selected_count, count, count), modifier = Modifier.testTag("selection_title")) },
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_clear_selection))
            }
        },
        actions = {
            IconButton(onClick = onSelectAll) {
                Icon(Icons.Outlined.SelectAll, contentDescription = stringResource(R.string.action_select_all))
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchTopBar(query: String, folderName: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TopAppBar(
        title = {
            TextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text(stringResource(R.string.search_hint, folderName), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("search_field"),
            )
        },
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_close_search))
            }
        },
        actions = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_clear))
                }
            }
        },
    )
}

@Composable
private fun Breadcrumbs(crumbs: List<File>, root: File, rootLabel: String, onPick: (File) -> Unit) {
    val listState = rememberLazyListState()
    LaunchedEffect(crumbs.size, crumbs.lastOrNull()?.path) {
        if (crumbs.isNotEmpty()) listState.animateScrollToItem(crumbs.lastIndex)
    }
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(40.dp).testTag("breadcrumbs"),
    ) {
        itemsIndexed(crumbs, key = { _, f -> f.path }) { index, f ->
            val last = index == crumbs.lastIndex
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (index > 0) {
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                TextButton(
                    onClick = { if (!last) onPick(f) },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text(
                        if (f.path == root.path) rootLabel else f.name,
                        fontWeight = if (last) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (last) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectionBottomBar(
    selected: List<FileItem>,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onInfo: () -> Unit,
    onOpenWith: () -> Unit,
    onCompress: () -> Unit,
    onCopyTo: () -> Unit,
    onMoveTo: () -> Unit,
) {
    val single = selected.singleOrNull()
    val anyFile = selected.any { !it.isDirectory }
    var more by remember { mutableStateOf(false) }
    BottomAppBar {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            BarAction(Icons.Outlined.ContentCopy, stringResource(R.string.action_copy), onCopy, "bar_copy")
            BarAction(Icons.AutoMirrored.Outlined.DriveFileMove, stringResource(R.string.action_move), onMove, "bar_move")
            BarAction(Icons.Outlined.Share, stringResource(R.string.action_share), onShare, "bar_share", enabled = anyFile)
            BarAction(Icons.Outlined.Delete, stringResource(R.string.action_delete), onDelete, "bar_delete")
            Box {
                BarAction(Icons.Outlined.MoreVert, stringResource(R.string.action_more), { more = true }, "bar_more")
                DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_copy_to)) },
                        leadingIcon = { Icon(Icons.Outlined.CopyAll, null) },
                        onClick = { more = false; onCopyTo() },
                        modifier = Modifier.testTag("bar_copy_to"),
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_move_to)) },
                        leadingIcon = { Icon(Icons.Outlined.DriveFolderUpload, null) },
                        onClick = { more = false; onMoveTo() },
                        modifier = Modifier.testTag("bar_move_to"),
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_compress)) },
                        leadingIcon = { Icon(Icons.Outlined.FolderZip, null) },
                        onClick = { more = false; onCompress() },
                        modifier = Modifier.testTag("bar_compress"),
                    )
                    if (single != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_rename)) },
                            leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) },
                            onClick = { more = false; onRename() },
                        )
                    }
                    if (single?.isDirectory == false) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_open_with_other_app)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                            onClick = { more = false; onOpenWith() },
                        )
                    }
                    if (single != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_info)) },
                            leadingIcon = { Icon(Icons.Outlined.Info, null) },
                            onClick = { more = false; onInfo() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BarAction(icon: ImageVector, label: String, onClick: () -> Unit, tag: String, enabled: Boolean = true) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.testTag(tag)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null)
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun PasteBar(count: Int, move: Boolean, onPaste: () -> Unit, onCancel: () -> Unit) {
    Surface(tonalElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (move) Icons.AutoMirrored.Outlined.DriveFileMove else Icons.Outlined.ContentCopy, contentDescription = null)
            Spacer(Modifier.size(12.dp))
            Text(
                pluralStringResource(if (move) R.plurals.ready_to_move else R.plurals.ready_to_copy, count, count),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
            Button(onClick = onPaste, modifier = Modifier.testTag("paste_here")) {
                Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(if (move) R.string.action_move_here else R.string.action_paste_here))
            }
        }
    }
}

@Composable
fun Message(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(72.dp))
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** A message that still lets pull to refresh work. */
@Composable
private fun ScrollableMessage(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier) {
    LazyColumn(Modifier.fillMaxSize()) {
        item { Message(icon, title, body, modifier.fillParentMaxSize()) }
    }
}

@Composable
private fun SearchResults(
    search: SearchState,
    base: File,
    padding: PaddingValues,
    onClick: (FileItem) -> Unit,
    onAction: (FileItem, ItemAction) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        if (search.limitReached) {
            Text(
                stringResource(R.string.search_limit),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        when {
            search.query.isBlank() -> Message(
                Icons.Outlined.Search,
                stringResource(R.string.search_empty_title),
                stringResource(R.string.search_empty_body),
            )
            search.results.isEmpty() && !search.running -> Message(
                Icons.Outlined.SearchOff,
                stringResource(R.string.search_none_title),
                stringResource(R.string.search_none_body, search.query),
                modifier = Modifier.testTag("search_none"),
            )
            else -> {
                val listState = rememberLazyListState()
                FileListView(
                    items = search.results,
                    selection = emptySet(),
                    state = listState,
                    contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 16.dp),
                    onClick = onClick,
                    onLongClick = onClick,
                    onAction = onAction,
                    subtitle = { item ->
                        val parent = item.file.parentFile?.path.orEmpty()
                        val rel = parent.removePrefix(base.path).trimStart('/')
                        if (rel.isEmpty()) itemSubtitle(item) else itemSubtitle(item, extra = rel)
                    },
                )
            }
        }
    }
}
