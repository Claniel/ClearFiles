package io.github.claniel.clearfiles.ui.player

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ScreenLockRotation
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.PlayerSurface
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.media.playOrPause
import io.github.claniel.clearfiles.data.FileOpener
import io.github.claniel.clearfiles.media.MediaFiles
import io.github.claniel.clearfiles.media.PlaybackPositions
import io.github.claniel.clearfiles.ui.viewer.ScreenWindowSettings
import kotlinx.coroutines.delay
import java.io.File

class VideoPlayerViewModel(application: Application, handle: SavedStateHandle) : AndroidViewModel(application) {
    val file = File(handle.get<String>("path").orEmpty())
    private val positions = PlaybackPositions(application)

    /** Lives here, not in the screen, so turning the phone does not restart the video. */
    val player: ExoPlayer = ExoPlayer.Builder(application)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(SEEK_MS)
        .setSeekForwardIncrementMs(SEEK_MS)
        .build()
        .apply {
            setMediaItem(MediaFiles.videoItem(file), positions.get(file))
            prepare()
            playWhenReady = true
        }

    fun saveProgress() {
        if (player.playerError == null) positions.save(file, player.currentPosition, player.duration.coerceAtLeast(0))
    }

    override fun onCleared() {
        saveProgress()
        player.release()
    }

    companion object {
        const val SEEK_MS = 10_000L
    }
}

internal fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** "1:05" or "1:02:05". */
internal fun formatTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1000)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

// PlayerSurface is marked unstable in Media3 1.x; it is the Compose way to show the video.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun VideoPlayerScreen(onBack: () -> Unit, vm: VideoPlayerViewModel = viewModel()) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val view = LocalView.current
    val player = vm.player

    var controls by rememberSaveable { mutableStateOf(true) }
    var rotationLocked by rememberSaveable { mutableStateOf(false) }
    var playing by remember { mutableStateOf(player.isPlaying) }
    var failed by remember { mutableStateOf(player.playerError != null) }
    var cues by remember { mutableStateOf(player.currentCues.cues.mapNotNull { it.text?.toString() }) }
    var videoSize by remember { mutableStateOf(player.videoSize) }
    var position by remember { mutableLongStateOf(player.currentPosition) }
    var duration by remember { mutableLongStateOf(player.duration.coerceAtLeast(0)) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var seekHint by remember { mutableIntStateOf(0) }
    var seekHintKey by remember { mutableIntStateOf(0) }
    // True from the moment the player starts to close. The video surface is a separate window
    // layer that neither fades nor shrinks with the screen, and once stopped it would stretch the
    // last frame, so it leaves at once and only the dark screen fades out.
    var closing by remember { mutableStateOf(false) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlayerError(error: PlaybackException) {
                failed = true
            }

            override fun onCues(cueGroup: CueGroup) {
                cues = cueGroup.cues.mapNotNull { it.text?.toString() }
            }

            override fun onVideoSizeChanged(size: VideoSize) {
                videoSize = size
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0)
            delay(250)
        }
    }

    // Pause when the app goes to the background, but not when the phone is just turned.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (activity?.isChangingConfigurations != true) player.pause()
        vm.saveProgress()
    }

    DisposableEffect(playing) {
        view.keepScreenOn = playing
        onDispose { view.keepScreenOn = false }
    }

    // Full screen: the status and navigation bars come back with a swipe from the edge. They hide
    // once the player is fully on screen and come back the moment it starts to close, so the
    // folder underneath never shifts while it is visible.
    ScreenWindowSettings(
        rightAway = false,
        apply = {
            val insets = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
            insets?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insets?.hide(WindowInsetsCompat.Type.systemBars())
            closing = false
            // Stopped below when something of ours covered the player: get ready again.
            if (player.playbackState == Player.STATE_IDLE && player.playerError == null) player.prepare()
        },
        restore = {
            closing = true
            activity?.window?.let { WindowCompat.getInsetsController(it, view) }?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            // Let go of the video decoder now, in the background, while the screen fades out.
            // Releasing a busy player waits for it, which held up the end of the animation.
            vm.saveProgress()
            player.stop()
        },
    )

    // Follows the phone's position (landscape for wide videos) unless the user locks it.
    LaunchedEffect(rotationLocked) {
        activity?.requestedOrientation = if (rotationLocked) {
            ActivityInfo.SCREEN_ORIENTATION_LOCKED
        } else {
            ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
    }

    LaunchedEffect(controls, playing, dragging) {
        if (controls && playing && dragging == null) {
            delay(HIDE_CONTROLS_MS)
            controls = false
        }
    }

    LaunchedEffect(seekHintKey) {
        if (seekHint != 0) {
            delay(700)
            seekHint = 0
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("video_player")
            .pointerInput(player) {
                detectTapGestures(
                    onTap = { controls = !controls },
                    onDoubleTap = { offset ->
                        if (offset.x < size.width / 2) {
                            player.seekBack()
                            seekHint = -1
                        } else {
                            player.seekForward()
                            seekHint = 1
                        }
                        seekHintKey++
                    },
                )
            },
    ) {
        val ratio = if (videoSize.height > 0) videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height else 0f
        if (!closing) {
            PlayerSurface(
                player = player,
                modifier = Modifier
                    .align(Alignment.Center)
                    .then(if (ratio > 0f) Modifier.aspectRatio(ratio) else Modifier.fillMaxSize()),
            )
        }

        if (cues.isNotEmpty()) {
            Text(
                cues.joinToString("\n"),
                color = Color.White,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .safeDrawingPadding()
                    .padding(start = 24.dp, end = 24.dp, bottom = if (controls) 96.dp else 32.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .testTag("subtitle"),
            )
        }

        if (seekHint != 0) {
            Text(
                stringResource(if (seekHint < 0) R.string.player_back_10 else R.string.player_forward_10),
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .align(if (seekHint < 0) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(horizontal = 48.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        if (failed) {
            PlaybackProblem(
                onOpenWith = { FileOpener.openWith(context, vm.file, chooser = true) },
                modifier = Modifier.align(Alignment.Center),
                dark = true,
            )
        }

        AnimatedVisibility(controls || failed, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .safeDrawingPadding()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = Color.White)
                    }
                    Text(
                        vm.file.name,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { rotationLocked = !rotationLocked },
                        modifier = Modifier.testTag("rotation_lock").semantics {
                            stateDescription = if (rotationLocked) "locked" else "auto"
                        },
                    ) {
                        Icon(
                            if (rotationLocked) Icons.Outlined.ScreenLockRotation else Icons.Outlined.ScreenRotation,
                            stringResource(if (rotationLocked) R.string.player_rotation_locked else R.string.player_rotation_auto),
                            tint = Color.White,
                        )
                    }
                    IconButton(
                        onClick = {
                            player.pause()
                            FileOpener.openWith(context, vm.file, chooser = true)
                        },
                        modifier = Modifier.testTag("open_with_other_app"),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.action_open_with_other_app), tint = Color.White)
                    }
                }

                if (!failed) {
                    FilledIconButton(
                        onClick = { playOrPause(player) },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(72.dp)
                            .testTag("play_pause"),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.5f),
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(
                            if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            stringResource(if (playing) R.string.player_pause else R.string.player_play),
                            modifier = Modifier.size(40.dp),
                        )
                    }

                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.45f))
                            .safeDrawingPadding()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        SeekBar(
                            position = position,
                            duration = duration,
                            dragging = dragging,
                            onDrag = { dragging = it },
                            onDone = {
                                dragging?.let { player.seekTo((it * duration).toLong()) }
                                dragging = null
                            },
                            dark = true,
                        )
                    }
                }
            }
        }
    }
}

/** A seek bar with the time on both sides. [dragging] is the fraction while the user drags. */
@Composable
internal fun SeekBar(
    position: Long,
    duration: Long,
    dragging: Float?,
    onDrag: (Float) -> Unit,
    onDone: () -> Unit,
    dark: Boolean,
) {
    val fraction = dragging ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val textColor = if (dark) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            formatTime(if (dragging != null) (dragging * duration).toLong() else position),
            color = textColor,
            style = MaterialTheme.typography.labelLarge,
        )
        Slider(
            value = fraction,
            onValueChange = onDrag,
            onValueChangeFinished = onDone,
            enabled = duration > 0,
            colors = if (dark) {
                SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.3f))
            } else {
                SliderDefaults.colors()
            },
            modifier = Modifier
                .weight(1f)
                .testTag("seek_bar")
                .semantics { contentDescription = "seek" },
        )
        Text(formatTime(duration), color = textColor, style = MaterialTheme.typography.labelLarge)
    }
}

/** Shown when a file can't be played: says so, and offers another app. */
@Composable
internal fun PlaybackProblem(onOpenWith: () -> Unit, modifier: Modifier = Modifier, dark: Boolean = false) {
    val color = if (dark) Color.White else MaterialTheme.colorScheme.onSurface
    Column(
        modifier
            .padding(32.dp)
            .testTag("playback_problem"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.player_cannot_play_title),
            color = color,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.player_cannot_play_body),
            color = color.copy(alpha = 0.8f),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(20.dp))
        androidx.compose.material3.Button(onClick = onOpenWith, modifier = Modifier.testTag("problem_open_with")) {
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.action_open_with_other_app))
        }
    }
}

private const val HIDE_CONTROLS_MS = 3500L
