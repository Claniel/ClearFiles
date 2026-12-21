package io.github.claniel.clearfiles.ui

import android.net.Uri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.claniel.clearfiles.core.FileItem
import io.github.claniel.clearfiles.core.FileKind
import io.github.claniel.clearfiles.data.FileOpener
import io.github.claniel.clearfiles.data.StorageAccess
import io.github.claniel.clearfiles.ui.browser.BrowserScreen
import io.github.claniel.clearfiles.ui.home.HomeScreen
import io.github.claniel.clearfiles.ui.permission.PermissionScreen
import io.github.claniel.clearfiles.ui.viewer.ImageViewerScreen
import io.github.claniel.clearfiles.ui.viewer.PdfViewerScreen
import io.github.claniel.clearfiles.ui.viewer.TextViewerScreen
import io.github.claniel.clearfiles.ui.viewer.DocumentScreen
import io.github.claniel.clearfiles.ui.player.AudioPlayerScreen
import io.github.claniel.clearfiles.ui.player.VideoPlayerScreen
import io.github.claniel.clearfiles.core.docs.DocumentReader
import io.github.claniel.clearfiles.app
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

object Routes {
    const val HOME = "home"
    const val BROWSER = "browser?path={path}"
    const val IMAGE = "image?path={path}"
    const val PDF = "pdf?path={path}"
    const val TEXT = "text?path={path}&edit={edit}"
    const val DOCUMENT = "document?path={path}"
    const val VIDEO = "video?path={path}"
    const val AUDIO = "audio?path={path}"

    fun withPath(route: String, path: String) = route.substringBefore('?') + "?path=" + Uri.encode(path)
}

@Composable
fun ClearFilesRoot() {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(StorageAccess.isGranted(context)) }
    // The user may switch the permission on or off in Settings while we are in the background.
    LifecycleResumeEffect(Unit) {
        granted = StorageAccess.isGranted(context)
        onPauseOrDispose { }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (!granted) {
            PermissionScreen(onResult = { granted = StorageAccess.isGranted(context) })
        } else {
            AppNavHost(rememberNavController())
            OperationDialogs()
        }
    }
}

/** Pops one screen, but never the last one (a fast double tap on back would leave a blank screen). */
private fun NavHostController.back() {
    if (previousBackStackEntry != null) popBackStack()
}

/**
 * How one screen replaces another. Navigation's own default is a 0.7 second crossfade in which
 * both screens are half see-through at once, and its back gesture shrinks the old screen to 70%
 * and then drops it. That read as lag. Here only the screen on top moves: a new screen fades in
 * over the one it covers, and on back the screen underneath is there at once, still and solid,
 * while the top one quickly fades away. With the back gesture the top screen follows the finger,
 * shrinking a little as it fades, so you see where back goes before you let go.
 */
private object Motion {
    const val OPEN_MS = 180
    const val CLOSE_MS = 150
    const val GESTURE_MS = 300
    const val SCALE = 0.96f
    const val GESTURE_SCALE = 0.9f
}

private val pathArg = listOf(navArgument("path") { type = NavType.StringType; defaultValue = "" })
private val textArgs = pathArg + navArgument("edit") { type = NavType.BoolType; defaultValue = false }

@Composable
private fun AppNavHost(nav: NavHostController) {
    val context = LocalContext.current
    fun openFile(item: FileItem) {
        val route = when (item.kind) {
            FileKind.IMAGE -> Routes.IMAGE
            FileKind.PDF -> Routes.PDF
            FileKind.TEXT -> if (DocumentReader.isSupported(item.name)) Routes.DOCUMENT else Routes.TEXT
            FileKind.VIDEO -> Routes.VIDEO
            FileKind.AUDIO -> Routes.AUDIO
            FileKind.DOCUMENT, FileKind.SPREADSHEET, FileKind.PRESENTATION -> Routes.DOCUMENT
            else -> null
        }
        if (route != null) {
            nav.navigate(Routes.withPath(route, item.path))
        } else {
            // APKs, archives other than ZIP and unknown files go to the app the user picks.
            FileOpener.openWith(context, item.file, chooser = false)
        }
    }

    // Tapping the music notification shows the player.
    val openPlayer by context.app.openPlayer.collectAsStateWithLifecycle()
    LaunchedEffect(openPlayer) {
        if (openPlayer == 0L) return@LaunchedEffect
        // Handled once: a rotation later must not open the player again.
        context.app.openPlayer.value = 0L
        if (nav.currentDestination?.route != Routes.AUDIO) nav.navigate(Routes.withPath(Routes.AUDIO, ""))
    }

    NavHost(
        navController = nav,
        startDestination = Routes.HOME,
        enterTransition = {
            fadeIn(tween(Motion.OPEN_MS)) + scaleIn(tween(Motion.OPEN_MS), initialScale = Motion.SCALE)
        },
        exitTransition = { ExitTransition.KeepUntilTransitionsFinished },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = {
            fadeOut(tween(Motion.CLOSE_MS)) + scaleOut(tween(Motion.CLOSE_MS), targetScale = Motion.SCALE)
        },
        predictivePopEnterTransition = { EnterTransition.None },
        predictivePopExitTransition = {
            scaleOut(tween(Motion.GESTURE_MS), targetScale = Motion.GESTURE_SCALE) + fadeOut(tween(Motion.GESTURE_MS))
        },
    ) {
        composable(Routes.HOME) {
            HomeScreen(
                onOpenFolder = { nav.navigate(Routes.withPath(Routes.BROWSER, it.path)) },
                onOpenFile = ::openFile,
            )
        }
        composable(Routes.BROWSER, arguments = pathArg) {
            BrowserScreen(onExit = { nav.back() }, onOpenFile = ::openFile)
        }
        composable(Routes.IMAGE, arguments = pathArg) {
            ImageViewerScreen(onBack = { nav.back() })
        }
        composable(Routes.PDF, arguments = pathArg) {
            PdfViewerScreen(onBack = { nav.back() })
        }
        composable(Routes.TEXT, arguments = textArgs) {
            TextViewerScreen(onBack = { nav.back() })
        }
        composable(Routes.DOCUMENT, arguments = pathArg) {
            DocumentScreen(
                onBack = { nav.back() },
                onEditAsText = { nav.navigate(Routes.withPath(Routes.TEXT, it.path) + "&edit=true") },
            )
        }
        composable(Routes.VIDEO, arguments = pathArg) {
            VideoPlayerScreen(onBack = { nav.back() })
        }
        composable(Routes.AUDIO, arguments = pathArg) {
            AudioPlayerScreen(onBack = { nav.back() })
        }
    }
}
