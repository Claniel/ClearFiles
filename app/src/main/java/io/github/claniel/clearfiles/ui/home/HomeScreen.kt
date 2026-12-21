package io.github.claniel.clearfiles.ui.home

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.claniel.clearfiles.BuildConfig
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.app
import io.github.claniel.clearfiles.core.FileItem
import io.github.claniel.clearfiles.core.NameResult
import io.github.claniel.clearfiles.data.FileOpener
import io.github.claniel.clearfiles.data.renameFile
import io.github.claniel.clearfiles.data.suggestZipName
import io.github.claniel.clearfiles.data.zipTarget
import io.github.claniel.clearfiles.ui.browser.DeleteDialog
import io.github.claniel.clearfiles.ui.browser.InfoDialog
import io.github.claniel.clearfiles.ui.browser.ItemAction
import io.github.claniel.clearfiles.ui.browser.NameDialog
import io.github.claniel.clearfiles.ui.browser.ZipChoiceDialog
import io.github.claniel.clearfiles.ui.browser.isZip
import io.github.claniel.clearfiles.ui.operationMessage
import io.github.claniel.clearfiles.ui.components.currentLocale
import io.github.claniel.clearfiles.ui.components.DestinationPicker
import io.github.claniel.clearfiles.core.formatSize
import io.github.claniel.clearfiles.data.Volume
import io.github.claniel.clearfiles.data.VolumeType
import kotlinx.coroutines.launch
import java.io.File

/** The folders offered under Quick access. */
internal enum class QuickFolder(val label: Int, val icon: ImageVector, val color: Color) {
    DOWNLOADS(R.string.shortcut_downloads, Icons.Outlined.Download, Color(0xFF3F7FD8)),
    CAMERA(R.string.shortcut_camera, Icons.Outlined.PhotoCamera, Color(0xFFD9534F)),
    PICTURES(R.string.shortcut_pictures, Icons.Outlined.Image, Color(0xFF2E9E5B)),
    DOCUMENTS(R.string.shortcut_documents, Icons.Outlined.Description, Color(0xFF8A5CD1)),
    MUSIC(R.string.shortcut_music, Icons.Outlined.MusicNote, Color(0xFFE08A1E)),
    MOVIES(R.string.shortcut_movies, Icons.Outlined.Movie, Color(0xFFC2185B)),
}

/**
 * Quick access folders that exist, Downloads first. Downloads is always offered, since it is
 * where most files arrive; on a phone without the folder it is made when tapped. Reads the disk.
 */
internal fun quickFolders(): List<Pair<QuickFolder, File>> {
    fun pub(type: String) = Environment.getExternalStoragePublicDirectory(type)
    val download = pub(Environment.DIRECTORY_DOWNLOADS)
    val downloads = if (download.isDirectory) download else File(download.parentFile, "Downloads").takeIf { it.isDirectory } ?: download
    val dcim = pub(Environment.DIRECTORY_DCIM)
    val camera = File(dcim, "Camera").takeIf { it.isDirectory } ?: dcim
    return listOf(QuickFolder.DOWNLOADS to downloads) + listOf(
        QuickFolder.CAMERA to camera,
        QuickFolder.PICTURES to pub(Environment.DIRECTORY_PICTURES),
        QuickFolder.DOCUMENTS to pub(Environment.DIRECTORY_DOCUMENTS),
        QuickFolder.MUSIC to pub(Environment.DIRECTORY_MUSIC),
        QuickFolder.MOVIES to pub(Environment.DIRECTORY_MOVIES),
    ).filter { it.second.isDirectory }
}

private sealed interface HomeDialog {
    data class Zip(val item: FileItem) : HomeDialog
    data class Rename(val item: FileItem) : HomeDialog
    data class Delete(val item: FileItem) : HomeDialog
    data class Info(val item: FileItem) : HomeDialog
    data class Compress(val item: FileItem) : HomeDialog
    data class Destination(val item: FileItem, val move: Boolean) : HomeDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenFolder: (File) -> Unit,
    onOpenFile: (FileItem) -> Unit,
    vm: HomeViewModel = viewModel(),
) {
    val context = LocalContext.current
    val operations = context.app.operations
    val volumes by vm.volumes.collectAsStateWithLifecycle()
    val places by vm.places.collectAsStateWithLifecycle()
    var about by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<HomeDialog?>(null) }
    val recent by vm.recent.collectAsStateWithLifecycle()
    val settings by context.app.settings.settings.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) {
        // Refreshed in the background each time Home shows; the screen draws at once from what
        // is already known.
        vm.refreshPlaces()
        vm.refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) {
        operations.results.collect { result -> snackbar.showSnackbar(operationMessage(context, result)) }
    }
    val pickFolder = stringResource(R.string.recent_pick_folder)
    val hiddenMessage = stringResource(R.string.privacy_note_hidden)

    fun open(item: FileItem) {
        if (item.isZip) dialog = HomeDialog.Zip(item) else onOpenFile(item)
    }

    fun act(item: FileItem, action: ItemAction) {
        when (action) {
            ItemAction.OPEN_WITH -> FileOpener.openWith(context, item.file, chooser = true)
            ItemAction.SHARE -> FileOpener.share(context, listOf(item.file))
            ItemAction.SHOW_IN_FOLDER -> item.file.parentFile?.let(onOpenFolder)
            ItemAction.EXTRACT_HERE -> operations.extract(item.file, here = true)
            ItemAction.EXTRACT_TO_FOLDER -> operations.extract(item.file, here = false)
            ItemAction.COMPRESS -> dialog = HomeDialog.Compress(item)
            ItemAction.RENAME -> dialog = HomeDialog.Rename(item)
            ItemAction.COPY, ItemAction.MOVE -> {
                operations.setClip(listOf(item.file), move = action == ItemAction.MOVE)
                scope.launch { snackbar.showSnackbar(pickFolder) }
            }
            ItemAction.COPY_TO -> dialog = HomeDialog.Destination(item, move = false)
            ItemAction.MOVE_TO -> dialog = HomeDialog.Destination(item, move = true)
            ItemAction.DELETE -> dialog = HomeDialog.Delete(item)
            ItemAction.INFO -> dialog = HomeDialog.Info(item)
        }
    }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = { about = true }, modifier = Modifier.testTag("about")) {
                        Icon(Icons.Outlined.Info, contentDescription = stringResource(R.string.action_about))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().testTag("home"),
        ) {
            item { SectionTitle(stringResource(R.string.section_storage)) }
            items(volumes, key = { it.root.path }) { v -> VolumeCard(v) { onOpenFolder(v.root) } }
            // Quick access before recent files, so the folders people open most are on the first screen.
            if (places.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.section_quick)) }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        places.chunked(3).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                row.forEach { (place, dir) ->
                                    ShortcutTile(place, Modifier.weight(1f)) {
                                        if (!dir.isDirectory) dir.mkdirs()
                                        onOpenFolder(dir)
                                    }
                                }
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
            if (recent.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.section_recent)) }
                item { RecentFilesRow(recent, onOpen = ::open, onAction = ::act) }
            }
            if (!settings.privacyNoteHidden) {
                item(key = "privacy_note") {
                    PrivacyNote(
                        onHide = {
                            context.app.settings.update { it.copy(privacyNoteHidden = true) }
                            scope.launch { snackbar.showSnackbar(hiddenMessage) }
                        },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }

    if (about) AboutDialog(onDismiss = { about = false })

    when (val d = dialog) {
        null -> Unit
        is HomeDialog.Zip -> ZipChoiceDialog(
            item = d.item,
            onExtractHere = {
                dialog = null
                operations.extract(d.item.file, here = true)
            },
            onExtractToFolder = {
                dialog = null
                operations.extract(d.item.file, here = false)
            },
            onOpenWith = {
                dialog = null
                FileOpener.openWith(context, d.item.file, chooser = true)
            },
            onDismiss = { dialog = null },
        )
        is HomeDialog.Rename -> NameDialog(
            title = stringResource(R.string.dialog_rename_title),
            initial = d.item.name,
            confirmLabel = stringResource(R.string.action_rename),
            isDirectory = d.item.isDirectory,
            onDismiss = { dialog = null },
            onConfirm = { name ->
                renameFile(context, d.item.file, name).also { if (it is NameResult.Done) operations.notifyChanged() }
            },
        )
        is HomeDialog.Delete -> DeleteDialog(
            items = listOf(d.item),
            onDismiss = { dialog = null },
            onConfirm = {
                dialog = null
                operations.delete(listOf(d.item.file))
            },
        )
        is HomeDialog.Info -> InfoDialog(item = d.item, onDismiss = { dialog = null })
        is HomeDialog.Compress -> {
            val dir = d.item.file.parentFile ?: File("/")
            val fallback = stringResource(R.string.zip_default_name)
            val initial = remember(d) { suggestZipName(dir, listOf(d.item.file), fallback) }
            NameDialog(
                title = stringResource(R.string.dialog_compress_title),
                initial = initial,
                confirmLabel = stringResource(R.string.action_compress),
                isDirectory = false,
                onDismiss = { dialog = null },
                onConfirm = { name ->
                    zipTarget(dir, name).also { if (it is NameResult.Done) operations.compress(listOf(d.item.file), it.file) }
                },
            )
        }
        is HomeDialog.Destination -> DestinationPicker(
            move = d.move,
            count = 1,
            showHidden = settings.showHidden,
            onPick = { target ->
                dialog = null
                operations.transfer(listOf(d.item.file), target, d.move)
            },
            onDismiss = { dialog = null },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
    )
}

@Composable
private fun VolumeCard(volume: Volume, onClick: () -> Unit) {
    val locale = currentLocale()
    val icon = when (volume.type) {
        VolumeType.INTERNAL -> Icons.Outlined.PhoneAndroid
        VolumeType.SD_CARD -> Icons.Outlined.SdCard
        VolumeType.USB -> Icons.Outlined.Usb
    }
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().testTag("volume:" + volume.label),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(volume.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (volume.totalBytes > 0) {
                        Text(
                            stringResource(R.string.volume_free_of, formatSize(volume.freeBytes, locale), formatSize(volume.totalBytes, locale)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (volume.totalBytes > 0) {
                Spacer(Modifier.height(16.dp))
                LinearProgressIndicator(
                    progress = { volume.usedFraction },
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier.fillMaxWidth().height(10.dp),
                    gapSize = 4.dp,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.volume_used, formatSize(volume.usedBytes, locale)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ShortcutTile(shortcut: QuickFolder, modifier: Modifier, onClick: () -> Unit) {
    val label = stringResource(shortcut.label)
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(vertical = 18.dp, horizontal = 8.dp)
            .testTag("shortcut:$label"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(shortcut.color.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(shortcut.icon, contentDescription = null, tint = shortcut.color)
        }
        Spacer(Modifier.height(10.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
private fun PrivacyNote(onHide: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f))
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)
            .testTag("privacy_note"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.width(12.dp))
        Text(
            stringResource(R.string.privacy_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
        IconButton(onClick = onHide, modifier = Modifier.testTag("privacy_note_hide")) {
            Icon(
                Icons.Outlined.Close,
                contentDescription = stringResource(R.string.privacy_note_hide),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val sourceUrl = stringResource(R.string.source_url)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.VerifiedUser, contentDescription = null) },
        title = { Text(stringResource(R.string.about_title, BuildConfig.VERSION_NAME)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.testTag("about_text")) {
                Text(stringResource(R.string.privacy_note), fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.about_body))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
        dismissButton = {
            TextButton(onClick = {
                // Opens the project page in the browser app. Clear Files itself has no internet access.
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, sourceUrl.toUri()))
                } catch (_: ActivityNotFoundException) {
                    // No browser installed; nothing else to do.
                }
            }) { Text(stringResource(R.string.action_source_code)) }
        },
    )
}
