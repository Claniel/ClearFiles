package io.github.claniel.clearfiles.ui.player

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.media.playOrPause
import io.github.claniel.clearfiles.data.FileOpener
import io.github.claniel.clearfiles.media.MediaFiles
import io.github.claniel.clearfiles.media.PlaybackService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Connects to [PlaybackService], which does the playing so music goes on in the background.
 * With a path it plays that song with the rest of its folder; without one it shows what is playing.
 */
class AudioPlayerViewModel(application: Application, handle: SavedStateHandle) : AndroidViewModel(application) {
    private val requested = handle.get<String>("path").orEmpty()
    private val future: ListenableFuture<MediaController> =
        MediaController.Builder(application, SessionToken(application, ComponentName(application, PlaybackService::class.java)))
            .buildAsync()

    private val _controller = MutableStateFlow<MediaController?>(null)
    val controller: StateFlow<MediaController?> = _controller.asStateFlow()

    init {
        future.addListener({
            val c = try {
                future.get()
            } catch (_: Exception) {
                return@addListener
            }
            if (requested.isNotEmpty() && c.currentMediaItem?.mediaId != requested) {
                val file = File(requested)
                val songs = MediaFiles.audioPlaylist(file)
                c.setMediaItems(songs.map(MediaFiles::audioItem), songs.indexOfFirst { it.path == file.path }.coerceAtLeast(0), 0L)
                c.prepare()
                c.play()
            } else if (c.playbackState == Player.STATE_IDLE && c.mediaItemCount > 0) {
                c.prepare()
            }
            _controller.value = c
        }, ContextCompat.getMainExecutor(application))
    }

    override fun onCleared() {
        // Only this screen lets go; the music keeps playing in the service.
        MediaController.releaseFuture(future)
    }
}

private data class NowPlaying(
    val title: String,
    val artist: String?,
    val artwork: Bitmap?,
    val path: String?,
)

private fun nowPlaying(player: Player): NowPlaying {
    val meta: MediaMetadata = player.mediaMetadata
    val item = player.currentMediaItem
    val fallback = item?.mediaId?.let { File(it).nameWithoutExtension }.orEmpty()
    val artwork = meta.artworkData?.let { bytes ->
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        var sample = 1
        while (options.outWidth / sample > 1024 || options.outHeight / sample > 1024) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
    return NowPlaying(
        title = meta.title?.toString()?.takeIf { it.isNotBlank() } ?: fallback,
        artist = (meta.artist ?: meta.albumArtist)?.toString()?.takeIf { it.isNotBlank() },
        artwork = artwork,
        path = item?.mediaId,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioPlayerScreen(onBack: () -> Unit, vm: AudioPlayerViewModel = viewModel()) {
    val context = LocalContext.current
    val controller by vm.controller.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.player_now_playing)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
                actions = {
                    val path = controller?.currentMediaItem?.mediaId
                    if (path != null) {
                        IconButton(
                            onClick = {
                                controller?.pause()
                                FileOpener.openWith(context, File(path), chooser = true)
                            },
                            modifier = Modifier.testTag("open_with_other_app"),
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.action_open_with_other_app))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("audio_player"),
        ) {
            val c = controller
            if (c == null) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            } else {
                AudioControls(c)
            }
        }
    }
}

@Composable
private fun AudioControls(player: Player) {
    val context = LocalContext.current
    var now by remember(player) { mutableStateOf(nowPlaying(player)) }
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    var failed by remember(player) { mutableStateOf(player.playerError != null) }
    var hasNext by remember(player) { mutableStateOf(player.hasNextMediaItem()) }
    var hasPrevious by remember(player) { mutableStateOf(player.hasPreviousMediaItem()) }
    var position by remember(player) { mutableLongStateOf(player.currentPosition) }
    var duration by remember(player) { mutableLongStateOf(player.duration.coerceAtLeast(0)) }
    var dragging by remember { mutableStateOf<Float?>(null) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                // The cover is decoded again only when the song or its details change.
                if (events.containsAny(Player.EVENT_MEDIA_METADATA_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) now = nowPlaying(p)
                playing = p.isPlaying
                failed = p.playerError != null
                hasNext = p.hasNextMediaItem()
                hasPrevious = p.hasPreviousMediaItem()
                // Right away when the song changes or loads, not only on the next tick below.
                position = p.currentPosition
                duration = p.duration.coerceAtLeast(0)
            }

            override fun onPlayerError(error: PlaybackException) {
                failed = true
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0)
            delay(500)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .testTag("cover"),
            contentAlignment = Alignment.Center,
        ) {
            val art = now.artwork
            if (art != null) {
                Image(art.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(
                    Icons.Outlined.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(96.dp),
                )
            }
        }
        Spacer(Modifier.height(28.dp))
        Text(
            now.title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("song_title"),
        )
        now.artist?.let {
            Spacer(Modifier.height(4.dp))
            Text(
                it,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("song_artist"),
            )
        }
        Spacer(Modifier.height(20.dp))
        if (failed) {
            PlaybackProblem(onOpenWith = {
                now.path?.let { FileOpener.openWith(context, File(it), chooser = true) }
            })
        } else {
            SeekBar(
                position = position,
                duration = duration,
                dragging = dragging,
                onDrag = { dragging = it },
                onDone = {
                    dragging?.let { player.seekTo((it * duration).toLong()) }
                    dragging = null
                },
                dark = false,
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                IconButton(
                    onClick = { player.seekToPreviousMediaItem() },
                    enabled = hasPrevious,
                    modifier = Modifier.size(56.dp).testTag("previous"),
                ) {
                    Icon(Icons.Filled.SkipPrevious, stringResource(R.string.player_previous), modifier = Modifier.size(36.dp))
                }
                FilledIconButton(
                    onClick = { playOrPause(player) },
                    modifier = Modifier.size(80.dp).testTag("play_pause"),
                ) {
                    Icon(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        stringResource(if (playing) R.string.player_pause else R.string.player_play),
                        modifier = Modifier.size(44.dp),
                    )
                }
                IconButton(
                    onClick = { player.seekToNextMediaItem() },
                    enabled = hasNext,
                    modifier = Modifier.size(56.dp).testTag("next"),
                ) {
                    Icon(Icons.Filled.SkipNext, stringResource(R.string.player_next), modifier = Modifier.size(36.dp))
                }
            }
        }
    }
}
