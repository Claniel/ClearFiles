package io.github.claniel.clearfiles.data

import android.content.Context
import androidx.core.content.edit
import io.github.claniel.clearfiles.core.SortField
import io.github.claniel.clearfiles.core.SortSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ViewMode { LIST, GRID }

data class ViewSettings(
    val mode: ViewMode = ViewMode.LIST,
    val sort: SortSpec = SortSpec(),
    val showHidden: Boolean = false,
    /** The "no ads, no tracking" card on Home was closed. The same words stay under About. */
    val privacyNoteHidden: Boolean = false,
)

/** Remembers how the user likes to see folders. Kept in plain shared preferences on the phone. */
class ViewSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("view_settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val settings: StateFlow<ViewSettings> = state.asStateFlow()

    private fun read() = ViewSettings(
        mode = enumOr(prefs.getString(KEY_MODE, null), ViewMode.LIST),
        sort = SortSpec(
            field = enumOr(prefs.getString(KEY_SORT, null), SortField.NAME),
            ascending = prefs.getBoolean(KEY_ASC, true),
            foldersFirst = prefs.getBoolean(KEY_FOLDERS_FIRST, true),
        ),
        showHidden = prefs.getBoolean(KEY_HIDDEN, false),
        privacyNoteHidden = prefs.getBoolean(KEY_PRIVACY_NOTE_HIDDEN, false),
    )

    fun update(change: (ViewSettings) -> ViewSettings) {
        val next = change(state.value)
        state.value = next
        prefs.edit {
            putString(KEY_MODE, next.mode.name)
            putString(KEY_SORT, next.sort.field.name)
            putBoolean(KEY_ASC, next.sort.ascending)
            putBoolean(KEY_FOLDERS_FIRST, next.sort.foldersFirst)
            putBoolean(KEY_HIDDEN, next.showHidden)
            putBoolean(KEY_PRIVACY_NOTE_HIDDEN, next.privacyNoteHidden)
        }
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback

    private companion object {
        const val KEY_MODE = "mode"
        const val KEY_SORT = "sort"
        const val KEY_ASC = "ascending"
        const val KEY_FOLDERS_FIRST = "folders_first"
        const val KEY_HIDDEN = "show_hidden"
        const val KEY_PRIVACY_NOTE_HIDDEN = "privacy_note_hidden"
    }
}
