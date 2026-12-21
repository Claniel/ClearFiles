package io.github.claniel.clearfiles.ui.components

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.core.NaturalOrder
import io.github.claniel.clearfiles.core.formatSize
import io.github.claniel.clearfiles.data.StorageVolumes
import io.github.claniel.clearfiles.data.Volume
import io.github.claniel.clearfiles.data.VolumeType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * "Copy to" and "Move to": pick a folder on the phone, an SD card or a USB drive. It starts with
 * the list of storage, so moving files between the phone and a memory card takes a few taps.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DestinationPicker(
    move: Boolean,
    count: Int,
    showHidden: Boolean,
    onPick: (File) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val locale = context.resources.configuration.locales[0]
    var volume by remember { mutableStateOf<Volume?>(null) }
    var dir by remember { mutableStateOf<File?>(null) }
    val volumes by produceState(emptyList<Volume>()) {
        value = withContext(Dispatchers.IO) { StorageVolumes.list(context) }
    }
    val folders by produceState(emptyList<File>(), dir, showHidden) {
        val d = dir
        value = if (d == null) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) {
                d.listFiles { f -> f.isDirectory && (showHidden || !f.name.startsWith('.')) }
                    ?.sortedWith { a, b -> NaturalOrder.compare(a.name, b.name) }
                    .orEmpty()
            }
        }
    }
    val writable by produceState(false, dir) {
        value = dir?.let { withContext(Dispatchers.IO) { it.canWrite() } } ?: false
    }

    fun up() {
        val d = dir ?: return onDismiss()
        val v = volume
        if (v == null || d.path == v.root.path) {
            dir = null
            volume = null
        } else {
            dir = d.parentFile
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BackHandler { up() }
        Surface(Modifier.fillMaxSize().testTag("destination_picker")) {
            Column(Modifier.fillMaxSize()) {
                TopAppBar(
                    title = {
                        Column {
                            Text(stringResource(if (move) R.string.picker_title_move else R.string.picker_title_copy))
                            Text(
                                pluralStringResource(R.plurals.item_count, count, count),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    navigationIcon = {
                        if (dir == null) {
                            IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, stringResource(R.string.action_cancel)) }
                        } else {
                            IconButton(onClick = { up() }, modifier = Modifier.testTag("picker_up")) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                            }
                        }
                    },
                )
                val current = dir
                val v = volume
                Text(
                    if (current == null || v == null) {
                        stringResource(R.string.picker_choose)
                    } else {
                        v.label + current.path.removePrefix(v.root.path).ifEmpty { "" }.replace("/", " / ")
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.StartEllipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp).testTag("picker_path"),
                )
                HorizontalDivider()
                LazyColumn(Modifier.weight(1f).testTag("picker_list")) {
                    if (current == null) {
                        items(volumes, key = { it.root.path }) { vol ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        volume = vol
                                        dir = vol.root
                                    }
                                    .padding(horizontal = 20.dp, vertical = 14.dp)
                                    .testTag("picker_volume:${vol.label}"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    when (vol.type) {
                                        VolumeType.INTERNAL -> Icons.Outlined.PhoneAndroid
                                        VolumeType.SD_CARD -> Icons.Outlined.SdCard
                                        VolumeType.USB -> Icons.Outlined.Usb
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(16.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(vol.label, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        stringResource(R.string.volume_free_of, formatSize(vol.freeBytes, locale), formatSize(vol.totalBytes, locale)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.size(6.dp))
                                    LinearProgressIndicator(progress = { vol.usedFraction }, modifier = Modifier.fillMaxWidth())
                                }
                            }
                        }
                    } else {
                        items(folders, key = { it.path }) { folder ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { dir = folder }
                                    .padding(horizontal = 20.dp, vertical = 14.dp)
                                    .testTag("picker_folder:${folder.name}"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(16.dp))
                                Text(folder.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                            }
                        }
                        if (folders.isEmpty()) {
                            item {
                                Text(
                                    stringResource(R.string.picker_no_folders),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(20.dp),
                                )
                            }
                        }
                    }
                }
                if (current != null && !writable) {
                    val oldCard = Build.VERSION.SDK_INT < Build.VERSION_CODES.R && v != null && v.type != VolumeType.INTERNAL
                    Text(
                        stringResource(if (oldCard) R.string.picker_card_old_android else R.string.picker_read_only),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp).testTag("picker_read_only"),
                    )
                }
                HorizontalDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss, modifier = Modifier.testTag("picker_cancel")) { Text(stringResource(R.string.action_cancel)) }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { current?.let(onPick) },
                        enabled = current != null && writable,
                        modifier = Modifier.testTag("picker_confirm"),
                    ) {
                        Text(stringResource(if (move) R.string.action_move_here else R.string.picker_copy_here))
                    }
                }
            }
        }
    }
}
