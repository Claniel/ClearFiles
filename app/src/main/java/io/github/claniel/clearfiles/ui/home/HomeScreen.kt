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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import io.github.claniel.clearfiles.BuildConfig
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.ui.components.currentLocale
import io.github.claniel.clearfiles.core.formatSize
import io.github.claniel.clearfiles.data.StorageVolumes
import io.github.claniel.clearfiles.data.Volume
import io.github.claniel.clearfiles.data.VolumeType
import java.io.File

private data class Shortcut(val label: Int, val icon: ImageVector, val color: Color, val dir: File)

private fun shortcuts(): List<Shortcut> {
    fun pub(type: String) = Environment.getExternalStoragePublicDirectory(type)
    val dcim = pub(Environment.DIRECTORY_DCIM)
    val camera = File(dcim, "Camera").takeIf { it.isDirectory } ?: dcim
    return listOf(
        Shortcut(R.string.shortcut_downloads, Icons.Outlined.Download, Color(0xFF3F7FD8), pub(Environment.DIRECTORY_DOWNLOADS)),
        Shortcut(R.string.shortcut_camera, Icons.Outlined.PhotoCamera, Color(0xFFD9534F), camera),
        Shortcut(R.string.shortcut_pictures, Icons.Outlined.Image, Color(0xFF2E9E5B), pub(Environment.DIRECTORY_PICTURES)),
        Shortcut(R.string.shortcut_documents, Icons.Outlined.Description, Color(0xFF8A5CD1), pub(Environment.DIRECTORY_DOCUMENTS)),
        Shortcut(R.string.shortcut_music, Icons.Outlined.MusicNote, Color(0xFFE08A1E), pub(Environment.DIRECTORY_MUSIC)),
        Shortcut(R.string.shortcut_movies, Icons.Outlined.Movie, Color(0xFFC2185B), pub(Environment.DIRECTORY_MOVIES)),
    ).filter { it.dir.isDirectory }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpenFolder: (File) -> Unit) {
    val context = LocalContext.current
    var volumes by remember { mutableStateOf(StorageVolumes.list(context)) }
    var places by remember { mutableStateOf(shortcuts()) }
    var about by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        // SD cards and USB drives come and go; refresh the list each time the screen shows.
        volumes = StorageVolumes.list(context)
        places = shortcuts()
        onPauseOrDispose { }
    }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = { about = true }) {
                        Icon(Icons.Outlined.Info, contentDescription = stringResource(R.string.action_about))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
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
            if (places.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.section_quick)) }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        places.chunked(3).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                row.forEach { s ->
                                    ShortcutTile(s, Modifier.weight(1f)) { onOpenFolder(s.dir) }
                                }
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
            item { PrivacyNote() }
        }
    }

    if (about) AboutDialog(onDismiss = { about = false })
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
private fun ShortcutTile(shortcut: Shortcut, modifier: Modifier, onClick: () -> Unit) {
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
private fun PrivacyNote() {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.width(12.dp))
        Text(
            stringResource(R.string.privacy_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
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
        text = { Text(stringResource(R.string.about_body)) },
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
