package io.github.claniel.clearfiles.media

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import io.github.claniel.clearfiles.MainActivity
import io.github.claniel.clearfiles.R

/**
 * Plays music in the background: a media notification and lock screen controls, pause when
 * headphones are unplugged, and pause or duck for calls and other apps (audio focus). Only local
 * files are played. The service is not exported; the system reaches it through the media session.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java)
                .setAction(MainActivity.ACTION_SHOW_PLAYER)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player).setSessionActivity(open).build()
        setMediaNotificationProvider(NotificationProvider(this).apply { setSmallIcon(R.drawable.ic_stat_clearfiles) })
    }

    /** The song's title from its tags, or else the file name. */
    @OptIn(UnstableApi::class)
    private class NotificationProvider(service: PlaybackService) : DefaultMediaNotificationProvider(
        service,
        { DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID },
        CHANNEL_ID,
        R.string.player_channel,
    ) {
        override fun getNotificationContentTitle(metadata: MediaMetadata): CharSequence? =
            metadata.title ?: metadata.displayTitle
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Swiping the app away keeps music that is playing; a paused player goes away with it. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            player?.stop()
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "playback"
    }
}
