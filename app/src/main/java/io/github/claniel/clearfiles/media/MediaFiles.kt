package io.github.claniel.clearfiles.media

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import io.github.claniel.clearfiles.core.FileKind
import io.github.claniel.clearfiles.core.NaturalOrder
import java.io.File

/** Local media files for the built in player. Nothing here ever reads from the network. */
object MediaFiles {
    /** Most songs a folder playlist holds, so a huge folder can't make the player slow. */
    private const val MAX_PLAYLIST = 500

    /** A subtitle file next to the video with the same name: "Trip.srt" or "Trip.en.srt" for "Trip.mp4". */
    fun subtitleFor(video: File): File? {
        val stem = video.nameWithoutExtension
        val siblings = video.parentFile?.listFiles { f -> f.isFile && f.extension.equals("srt", ignoreCase = true) }
            ?: return null
        return siblings.firstOrNull { it.nameWithoutExtension.equals(stem, ignoreCase = true) }
            ?: siblings.filter { it.nameWithoutExtension.startsWith("$stem.", ignoreCase = true) }.minByOrNull { it.name }
    }

    /** The songs in the same folder in name order, for next and previous. Always holds [file]. */
    fun audioPlaylist(file: File): List<File> {
        val songs = file.parentFile
            ?.listFiles { f -> f.isFile && !f.name.startsWith('.') && FileKind.of(f.name) == FileKind.AUDIO }
            ?.sortedWith { a, b -> NaturalOrder.compare(a.name, b.name) }
            .orEmpty()
        if (songs.none { it.path == file.path }) return listOf(file)
        if (songs.size <= MAX_PLAYLIST) return songs
        // Keep the songs around the one that was tapped.
        val index = songs.indexOfFirst { it.path == file.path }
        val start = (index - MAX_PLAYLIST / 2).coerceIn(0, songs.size - MAX_PLAYLIST)
        return songs.subList(start, start + MAX_PLAYLIST)
    }

    fun videoItem(file: File): MediaItem {
        val builder = MediaItem.Builder()
            .setMediaId(file.path)
            .setUri(Uri.fromFile(file))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(file.nameWithoutExtension).build())
        subtitleFor(file)?.let { srt ->
            builder.setSubtitleConfigurations(
                listOf(
                    MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(srt))
                        .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                        .build(),
                ),
            )
        }
        return builder.build()
    }

    /** The title starts as the file name; the song's own tags replace it once the file is read. */
    fun audioItem(file: File): MediaItem = MediaItem.Builder()
        .setMediaId(file.path)
        .setUri(Uri.fromFile(file))
        // Only a display title: a title set here would hide the one stored in the song's tags.
        .setMediaMetadata(MediaMetadata.Builder().setDisplayTitle(file.nameWithoutExtension).build())
        .build()
}

/**
 * Where each video was left, so it continues there next time. Kept on the phone only, for the
 * last [MAX] videos, and only for videos stopped somewhere in the middle.
 */
class PlaybackPositions(context: Context) {
    private val prefs = context.getSharedPreferences("playback_positions", Context.MODE_PRIVATE)

    private fun key(file: File) = file.path + "|" + file.length()

    fun get(file: File): Long = prefs.getString(key(file), null)?.substringBefore(':')?.toLongOrNull() ?: 0L

    fun save(file: File, positionMs: Long, durationMs: Long) {
        val worth = durationMs > MIN_DURATION_MS && positionMs > EDGE_MS && positionMs < durationMs - EDGE_MS
        prefs.edit {
            if (!worth) {
                remove(key(file))
                return@edit
            }
            putString(key(file), "$positionMs:${System.currentTimeMillis()}")
        }
        trim()
    }

    private fun trim() {
        val all = prefs.all
        if (all.size <= MAX) return
        val oldest = all.entries
            .sortedBy { (it.value as? String)?.substringAfter(':')?.toLongOrNull() ?: 0L }
            .take(all.size - MAX)
        prefs.edit { oldest.forEach { remove(it.key) } }
    }

    private companion object {
        const val MAX = 200
        const val MIN_DURATION_MS = 60_000L
        const val EDGE_MS = 5_000L
    }
}

/** The play and pause button: also starts again after the end, or after an error was cleared. */
fun playOrPause(player: androidx.media3.common.Player) {
    when {
        player.isPlaying -> player.pause()
        player.playbackState == androidx.media3.common.Player.STATE_IDLE -> {
            player.prepare()
            player.play()
        }
        player.playbackState == androidx.media3.common.Player.STATE_ENDED -> {
            player.seekToDefaultPosition(player.currentMediaItemIndex)
            player.play()
        }
        else -> player.play()
    }
}
