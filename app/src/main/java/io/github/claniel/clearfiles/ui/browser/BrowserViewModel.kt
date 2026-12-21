package io.github.claniel.clearfiles.ui.browser

import android.app.Application
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.claniel.clearfiles.app
import io.github.claniel.clearfiles.core.FileItem
import io.github.claniel.clearfiles.core.FileLister
import io.github.claniel.clearfiles.core.NameProblem
import io.github.claniel.clearfiles.core.NameRules
import io.github.claniel.clearfiles.core.searchTree
import io.github.claniel.clearfiles.core.sortedWith
import io.github.claniel.clearfiles.data.Clip
import io.github.claniel.clearfiles.data.MediaIndex
import io.github.claniel.clearfiles.data.StorageVolumes
import io.github.claniel.clearfiles.data.ViewMode
import io.github.claniel.clearfiles.data.ViewSettings
import io.github.claniel.clearfiles.core.SortField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class SearchState(
    val query: String = "",
    val results: List<FileItem> = emptyList(),
    val running: Boolean = false,
    val limitReached: Boolean = false,
)

data class BrowserState(
    val root: File,
    val rootLabel: String,
    val dir: File,
    val items: List<FileItem> = emptyList(),
    val loading: Boolean = true,
    val unreadable: Boolean = false,
    val selection: Set<String> = emptySet(),
    val settings: ViewSettings = ViewSettings(),
    val clip: Clip? = null,
    val search: SearchState? = null,
    /** Direction of the last move, for the slide animation. */
    val wentDeeper: Boolean = true,
) {
    val selecting: Boolean get() = selection.isNotEmpty()
    val selectedItems: List<FileItem> get() = items.filter { it.path in selection }
    val atRoot: Boolean get() = dir.path == root.path

    /** Folders from the volume root down to the current one, for the breadcrumb bar. */
    val crumbs: List<File>
        get() {
            val list = ArrayList<File>()
            var f: File? = dir
            while (f != null) {
                list.add(0, f)
                if (f.path == root.path) break
                f = f.parentFile
            }
            return list
        }
}

class BrowserViewModel(application: Application, private val handle: SavedStateHandle) : AndroidViewModel(application) {
    private val operations = application.app.operations
    private val store = application.app.settings

    private val start: File = File(handle.get<String>(ARG_PATH) ?: Environment.getExternalStorageDirectory().path)
    private val volume = StorageVolumes.volumeFor(StorageVolumes.list(application), start)

    private val _state = MutableStateFlow(
        BrowserState(
            root = volume?.root ?: start,
            rootLabel = volume?.label ?: start.name,
            dir = File(handle.get<String>(KEY_DIR) ?: start.path),
            settings = store.settings.value,
        ),
    )
    val state: StateFlow<BrowserState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var searchJob: Job? = null

    /** Recently seen folders, so going back up shows the list at once while it refreshes. */
    private val cache = object : LinkedHashMap<String, List<FileItem>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<FileItem>>) = size > 24
    }

    /** Scroll position per folder: first visible item and its offset. */
    val scrollPositions = HashMap<String, Pair<Int, Int>>()

    init {
        viewModelScope.launch {
            store.settings.collect { s ->
                val old = _state.value.settings
                _state.update { it.copy(settings = s, items = it.items.sortedWith(s.sort)) }
                if (old.showHidden != s.showHidden) {
                    cache.clear()
                    reload()
                }
            }
        }
        viewModelScope.launch { operations.clip.collect { c -> _state.update { it.copy(clip = c) } } }
        viewModelScope.launch { operations.changes.drop(1).collect { reload() } }
        reload()
    }

    fun reload() {
        val dir = _state.value.dir
        loadJob?.cancel()
        _state.update { it.copy(loading = true) }
        loadJob = viewModelScope.launch {
            val showHidden = _state.value.settings.showHidden
            val list = withContext(Dispatchers.IO) { FileLister.list(dir, showHidden) }
            if (list != null) cache[dir.path] = list
            _state.update { s ->
                if (s.dir.path != dir.path) {
                    s
                } else {
                    val paths = list?.mapTo(HashSet()) { it.path } ?: emptySet()
                    s.copy(
                        items = list?.sortedWith(s.settings.sort) ?: emptyList(),
                        loading = false,
                        unreadable = list == null,
                        selection = s.selection.filterTo(HashSet()) { it in paths },
                    )
                }
            }
        }
    }

    fun open(dir: File) = moveTo(dir, deeper = true)

    /** Jump to a folder above the current one (breadcrumb tap). */
    fun jumpUp(dir: File) = moveTo(dir, deeper = false)

    /** System back: one folder up. False when already at the top of the volume. */
    fun up(): Boolean {
        val s = _state.value
        if (s.atRoot) return false
        val parent = s.dir.parentFile ?: return false
        moveTo(parent, deeper = false)
        return true
    }

    private fun moveTo(dir: File, deeper: Boolean) {
        searchJob?.cancel()
        handle[KEY_DIR] = dir.path
        _state.update {
            it.copy(
                dir = dir,
                items = cache[dir.path]?.sortedWith(it.settings.sort) ?: emptyList(),
                unreadable = false,
                selection = emptySet(),
                search = null,
                wentDeeper = deeper,
            )
        }
        reload()
    }

    // Selection

    fun toggle(item: FileItem) = _state.update {
        it.copy(selection = if (item.path in it.selection) it.selection - item.path else it.selection + item.path)
    }

    fun selectAll() = _state.update { s -> s.copy(selection = s.items.mapTo(HashSet()) { it.path }) }

    fun clearSelection() = _state.update { it.copy(selection = emptySet()) }

    // View settings

    fun setViewMode(mode: ViewMode) = store.update { it.copy(mode = mode) }

    fun setSortField(field: SortField) = store.update {
        // Picking the same field again flips the order, like tapping a column header.
        if (it.sort.field == field) it.copy(sort = it.sort.copy(ascending = !it.sort.ascending))
        else it.copy(sort = it.sort.copy(field = field, ascending = field == SortField.NAME || field == SortField.TYPE))
    }

    fun setAscending(ascending: Boolean) = store.update { it.copy(sort = it.sort.copy(ascending = ascending)) }

    fun setFoldersFirst(on: Boolean) = store.update { it.copy(sort = it.sort.copy(foldersFirst = on)) }

    fun setShowHidden(on: Boolean) = store.update { it.copy(showHidden = on) }

    // File actions

    fun copy(items: List<FileItem>, move: Boolean) {
        operations.setClip(items.map { it.file }, move)
        clearSelection()
    }

    fun clearClip() = operations.clearClip()

    fun paste() = operations.paste(_state.value.dir)

    fun delete(items: List<FileItem>) {
        operations.delete(items.map { it.file })
        clearSelection()
    }

    /** Creates a folder here. Returns a problem with the name, or null when it worked. */
    suspend fun createFolder(name: String): NameResult = withContext(Dispatchers.IO) {
        val dir = _state.value.dir
        NameRules.problemIn(dir, name)?.let { return@withContext NameResult.Invalid(it) }
        val folder = File(dir, name.trim())
        if (folder.mkdir()) {
            operations.notifyChanged()
            NameResult.Done(folder)
        } else {
            NameResult.Failed
        }
    }

    suspend fun rename(item: FileItem, name: String): NameResult = withContext(Dispatchers.IO) {
        val from = item.file
        val parent = from.parentFile ?: return@withContext NameResult.Failed
        NameRules.problemIn(parent, name, current = from)?.let { return@withContext NameResult.Invalid(it) }
        val to = File(parent, name.trim())
        if (to.path == from.path) return@withContext NameResult.Done(to)
        val ok = if (to.name.equals(from.name, ignoreCase = true)) {
            // Case only rename on storage that ignores case: go through a temporary name.
            val temp = File(parent, ".${from.name}.renaming")
            from.renameTo(temp) && temp.renameTo(to)
        } else {
            from.renameTo(to)
        }
        if (ok) {
            MediaIndex.update(getApplication(), listOf(from, to))
            clearSelection()
            operations.notifyChanged()
            NameResult.Done(to)
        } else {
            NameResult.Failed
        }
    }

    // Search

    fun openSearch() {
        clearSelection()
        _state.update { it.copy(search = SearchState()) }
    }

    fun closeSearch() {
        searchJob?.cancel()
        _state.update { it.copy(search = null) }
    }

    fun setQuery(query: String) {
        searchJob?.cancel()
        _state.update { it.copy(search = SearchState(query = query, running = query.isNotBlank())) }
        if (query.isBlank()) return
        val dir = _state.value.dir
        val showHidden = _state.value.settings.showHidden
        searchJob = viewModelScope.launch {
            delay(250)
            val found = ArrayList<FileItem>()
            var lastPublish = 0L
            val limited = withContext(Dispatchers.IO) {
                searchTree(dir, query, includeHidden = showHidden, limit = SEARCH_LIMIT) { f ->
                    found += FileItem.from(f)
                    val now = System.currentTimeMillis()
                    if (now - lastPublish > 150) {
                        lastPublish = now
                        val snapshot = found.toList()
                        _state.update { s -> s.copy(search = s.search?.copy(results = snapshot)) }
                    }
                }
            }
            _state.update { s ->
                s.copy(search = s.search?.copy(results = found.toList(), running = false, limitReached = limited))
            }
        }
    }

    companion object {
        const val ARG_PATH = "path"
        private const val KEY_DIR = "dir"
        private const val SEARCH_LIMIT = 1000
    }
}

sealed interface NameResult {
    data class Done(val file: File) : NameResult
    data class Invalid(val problem: NameProblem) : NameResult
    data object Failed : NameResult
}
