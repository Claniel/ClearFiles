package io.github.claniel.clearfiles.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import io.github.claniel.clearfiles.core.FileItem
import io.github.claniel.clearfiles.core.FileKind
import io.github.claniel.clearfiles.core.hasThumbnail

fun FileKind.icon(): ImageVector = when (this) {
    FileKind.FOLDER -> Icons.Filled.Folder
    FileKind.IMAGE -> Icons.Outlined.Image
    FileKind.VIDEO -> Icons.Outlined.Movie
    FileKind.AUDIO -> Icons.Outlined.MusicNote
    FileKind.PDF -> Icons.Outlined.PictureAsPdf
    FileKind.TEXT -> Icons.Outlined.Description
    FileKind.ARCHIVE -> Icons.Outlined.FolderZip
    FileKind.APK -> Icons.Outlined.Android
    FileKind.DOCUMENT -> Icons.AutoMirrored.Outlined.Article
    FileKind.SPREADSHEET -> Icons.Outlined.TableChart
    FileKind.PRESENTATION -> Icons.Outlined.Slideshow
    FileKind.OTHER -> Icons.AutoMirrored.Outlined.InsertDriveFile
}

/** One accent color per kind, readable on both light and dark backgrounds. */
@Composable
fun FileKind.accent(): Color = when (this) {
    FileKind.FOLDER -> MaterialTheme.colorScheme.primary
    FileKind.IMAGE -> Color(0xFF2E9E5B)
    FileKind.VIDEO -> Color(0xFFD9534F)
    FileKind.AUDIO -> Color(0xFFE08A1E)
    FileKind.PDF -> Color(0xFFD64541)
    FileKind.TEXT -> Color(0xFF3F7FD8)
    FileKind.ARCHIVE -> Color(0xFF9A6B3F)
    FileKind.APK -> Color(0xFF3DA35D)
    FileKind.DOCUMENT -> Color(0xFF3A6FD8)
    FileKind.SPREADSHEET -> Color(0xFF1E8E4E)
    FileKind.PRESENTATION -> Color(0xFFE0662E)
    FileKind.OTHER -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** Tinted icon on a soft rounded square. Give it a size through [modifier]. */
@Composable
fun KindBadge(kind: FileKind, modifier: Modifier = Modifier, corner: Dp = 12.dp, iconSize: Dp = 24.dp) {
    val accent = kind.accent()
    Box(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(accent.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(kind.icon(), contentDescription = null, tint = accent, modifier = Modifier.size(iconSize))
    }
}

/**
 * A photo or video frame when there is one, otherwise the kind icon.
 * Thumbnails are read from the file itself, never from the network.
 *
 * [thumbSize] is about how big the thumbnail is drawn. Giving the size up front lets a thumbnail that
 * is already in memory show in the very first frame. Otherwise the image loader waits for the
 * layout, and every thumbnail blinked empty for a frame each time a folder came back on screen.
 */
@Composable
fun FileThumbnail(
    item: FileItem,
    modifier: Modifier = Modifier,
    corner: Dp = 12.dp,
    iconSize: Dp = 24.dp,
    thumbSize: Dp = 48.dp,
) {
    val kind = item.kind
    if (!kind.hasThumbnail) {
        KindBadge(kind, modifier, corner, iconSize)
        return
    }
    var failed by remember(item.path) { mutableStateOf(false) }
    if (failed) {
        KindBadge(kind, modifier, corner, iconSize)
        return
    }
    val context = LocalPlatformContext.current
    val px = with(LocalDensity.current) { thumbSize.roundToPx() }
    val request = remember(item.path, item.lastModified, px) {
        ImageRequest.Builder(context).data(item.file).size(px).build()
    }
    Box(modifier.clip(RoundedCornerShape(corner)), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().background(kind.accent().copy(alpha = 0.10f)))
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onError = { failed = true },
            modifier = Modifier.fillMaxSize(),
        )
        if (kind == FileKind.VIDEO) {
            Icon(
                Icons.Outlined.PlayCircle,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}
