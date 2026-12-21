package io.github.claniel.clearfiles.ui.browser

import android.app.Application
import android.os.Build
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.claniel.clearfiles.app
import io.github.claniel.clearfiles.core.FileItem
import io.github.claniel.clearfiles.core.FileLister
import io.github.claniel.clearfiles.core.NameResult
import io.github.claniel.clearfiles.core.NameRules
import io.github.claniel.clearfiles.core.isAppPrivateArea
import io.github.claniel.clearfiles.core.searchTree
import io.github.claniel.clearfiles.core.sortedWith
import io.github.claniel.clearfiles.data.Clip
import io.github.claniel.clearfiles.data.renameFile
import io.github.claniel.clearfiles.data.suggestZipName
import io.github.claniel.clearfiles.data.zipTarget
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
    /** Android/data or Android/obb on Android 11 and newer: no file manager may look inside. */
    val restricted: Boolean = false,
    val selection: Set<String> = emptySet(),
    val settings: ViewSettings = ViewSettings(),
    val clip: Clip? = null,
    val search: SearchState? = null,
    /** Direction of the last move, for the slide animation. */
    val wentDeeper: Boolean = true,
    /** True when back has a folder of this screen to return to (otherwise back leaves the screen). */
    val canGoBack: Boolean = false,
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
    private val app = application.app
    private val operations = app.operations
    private val store = application.app.settings

    private val start: File = File(handle.get<String>(ARG_PATH) ?: Environment.getExternalStorageDirectory().path)
    private val volume = StorageVolumes.volumeFor(StorageVolumes.cached(application), start)

    /**
     * The folders the user came through on this screen, oldest first, so back retraces their own
     * steps (Home after a shortcut, the folder before a breadcrumb jump) instead of going to the
     * parent folder. Kept in the saved state, so it survives rotation and the app being restarted.
     */
    private val history: ArrayList<BackStep> =
        ArrayList(handle.get<ArrayList<String>>(KEY_HISTORY).orEmpty().map { BackStep.decode(it) })

    private val _state = MutableStateFlow(
        BrowserState(
            root = volume?.root ?: start,
            rootLabel = volume?.label ?: start.name,
            dir = File(handle.get<String>(KEY_DIR) ?: start.path),
            settings = store.settings.value,
            canGoBack = history.isNotEmpty(),
        ),
    )
    val state: StateFlow<BrowserState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var searchJob: Job? = null

    /** Recently seen folders, so going back up shows the list at once while it refreshes. */
    private val cache = object : LinkedHashMap<String, List<FileItem>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<FileItem>>) = size > 24
    }

    /** When each folder was last read (its modified time), to tell whether it changed since. */
    private val stamps = HashMap<String, Long>()

    /** How often the app had been in the background when the folder was last read. */
    private var stopsAtLoad = application.app.stops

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

    private fun isRestricted(dir: File): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && isAppPrivateArea(dir, _state.value.root)

    /** Reads the folder again, with the progress indicator (pull to refresh, settings, our own changes). */
    fun reload() = load(quiet = false)

    /**
     * Reads the folder. Quiet: a list already on screen stays as it is meanwhile, and the screen
     * only changes if the folder did, so going back never redraws a list that is already right.
     */
    private fun load(quiet: Boolean) {
        val dir = _state.value.dir
        loadJob?.cancel()
        if (isRestricted(dir)) {
            _state.update { it.copy(items = emptyList(), loading = false, unreadable = false, restricted = true, selection = emptySet()) }
            return
        }
        if (!quiet || _state.value.items.isEmpty()) _state.update { it.copy(loading = true, restricted = false) }
        stopsAtLoad = app.stops
        loadJob = viewModelScope.launch {
            val showHidden = _state.value.settings.showHidden
            val (stamp, list) = withContext(Dispatchers.IO) { dir.lastModified() to FileLister.list(dir, showHidden) }
            if (list != null) {
                cache[dir.path] = list
                stamps[dir.path] = stamp
            }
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

    /**
     * Back on this screen after another one (a photo, a video, another app). Reads the folder again
     * only if it changed meanwhile, or if the app was in the background, where other apps may have
     * changed files without touching the folder itself. Either way quietly.
     */
    fun refreshOnReturn() {
        if (loadJob?.isActive == true) return
        val dir = _state.value.dir
        val away = app.stops != stopsAtLoad
        viewModelScope.launch {
            val stamp = withContext(Dispatchers.IO) { dir.lastModified() }
            val current = _state.value
            if (current.dir.path != dir.path) return@launch
            if (away || current.unreadable || stamp != stamps[dir.path]) load(quiet = true)
        }
    }

    fun open(dir: File) = moveTo(dir, deeper = true)

    /** Jump to a folder above the current one (breadcrumb tap): the real parent, not history. */
    fun jumpUp(dir: File) = moveTo(dir, deeper = false)

    /**
     * Back: return to the folder the user was in before, with the search that was open there.
     * False when this screen has nothing to go back to, so the screen itself should close.
     */
    fun back(): Boolean {
        while (history.isNotEmpty()) {
            val step = history.removeAt(history.lastIndex)
            val dir = File(step.path)
            // Skip folders that were deleted or moved in the meantime.
            if (!dir.isDirectory) continue
            saveHistory()
            moveTo(dir, deeper = false, remember = false)
            step.query?.let { setQuery(it) }
            return true
        }
        saveHistory()
        return false
    }

    private fun saveHistory() {
        handle[KEY_HISTORY] = ArrayList(history.map(BackStep::encode))
        _state.update { it.copy(canGoBack = history.isNotEmpty()) }
    }

    private fun moveTo(dir: File, deeper: Boolean, remember: Boolean = true) {
        val current = _state.value
        if (remember && dir.path != current.dir.path) {
            history += BackStep(current.dir.path, current.search?.query?.takeIf { it.isNotBlank() })
            if (history.size > MAX_HISTORY) history.removeAt(0)
            saveHistory()
        }
        searchJob?.cancel()
        handle[KEY_DIR] = dir.path
        _state.update {
            it.copy(
                dir = dir,
                items = cache[dir.path]?.sortedWith(it.settings.sort) ?: emptyList(),
                unreadable = false,
                restricted = isRestricted(dir),
                selection = emptySet(),
                search = null,
                wentDeeper = deeper,
            )
        }
        load(quiet = true)
    }

    // Selection

    fun toggle(item: FileItem) = _state.update {
        it.copy(selection = if (item.path in it.selection) it.selection - item.path else it.selection + item.path)
    }

    fun selectAll() = _state.update { s -> s.copy(selection = s.items.mapTo(HashSet()) { it.path }) }

    fun clearSelection() = _state.update { it.copy(selection = emptySet()) }

    // View settings

    fun setViewMode(mode: ViewMode) = store.update { it.copy(mode = mode) }

    /** Names and types start A to Z; dates and sizes start with the newest and largest. */
    fun setSortField(field: SortField) = store.update {
        if (it.sort.field == field) it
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

    fun transfer(items: List<FileItem>, destination: File, move: Boolean) {
        operations.transfer(items.map { it.file }, destination, move)
        clearSelection()
    }

    fun paste() = operations.paste(_state.value.dir)

    fun delete(items: List<FileItem>) {
        operations.delete(items.map { it.file })
        clearSelection()
    }

    fun extract(item: FileItem, here: Boolean) = operations.extract(item.file, here)

    /** A free name for a new ZIP file made from [items]. */
    fun zipNameFor(items: List<FileItem>, fallback: String): String =
        suggestZipName(items.firstOrNull()?.file?.parentFile ?: _state.value.dir, items.map { it.file }, fallback)

    /** Starts packing [items] into a ZIP file with the typed name (".zip" is added when missing). */
    suspend fun compress(items: List<FileItem>, name: String): NameResult {
        val dir = items.firstOrNull()?.file?.parentFile ?: _state.value.dir
        val r = zipTarget(dir, name)
        if (r is NameResult.Done) {
            operations.compress(items.map { it.file }, r.file)
            clearSelection()
        }
        return r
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

    suspend fun rename(item: FileItem, name: String): NameResult {
        val r = renameFile(getApplication(), item.file, name)
        if (r is NameResult.Done) {
            clearSelection()
            operations.notifyChanged()
        }
        return r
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
        private const val KEY_HISTORY = "history"
        private const val MAX_HISTORY = 100
        private const val SEARCH_LIMIT = 1000
    }
}

/** One step of the back history: a folder, and the search that was open in it, if any. */
private data class BackStep(val path: String, val query: String?) {
    fun encode(): String = if (query == null) path else path + SEPARATOR + query

    companion object {
        // Can't be part of a file path or typed into the search field.
        private const val SEPARATOR = '\u0000'

        fun decode(value: String): BackStep {
            val i = value.indexOf(SEPARATOR)
            return if (i < 0) BackStep(value, null) else BackStep(value.substring(0, i), value.substring(i + 1))
        }
    }
}
