package io.github.claniel.clearfiles

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import io.github.claniel.clearfiles.data.FileOperations
import io.github.claniel.clearfiles.data.ViewSettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

class ClearFilesApplication : Application(), SingletonImageLoader.Factory {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings by lazy { ViewSettingsStore(this) }
    val operations by lazy { FileOperations(this, appScope) }

    /** Bumped when the music notification is tapped, so the app shows the player. */
    val openPlayer = MutableStateFlow(0L)

    /** Thumbnails come only from files on the phone; there is no network part in this loader. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(VideoFrameDecoder.Factory()) }
            .crossfade(true)
            .build()
}

val android.content.Context.app: ClearFilesApplication
    get() = applicationContext as ClearFilesApplication
