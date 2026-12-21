package io.github.claniel.clearfiles.ui

import android.net.Uri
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

object Routes {
    const val HOME = "home"
    const val BROWSER = "browser?path={path}"
    const val IMAGE = "image?path={path}"
    const val PDF = "pdf?path={path}"
    const val TEXT = "text?path={path}"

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

private val pathArg = listOf(navArgument("path") { type = NavType.StringType; defaultValue = "" })

@Composable
private fun AppNavHost(nav: NavHostController) {
    val context = LocalContext.current
    fun openFile(item: FileItem) {
        val route = when (item.kind) {
            FileKind.IMAGE -> Routes.IMAGE
            FileKind.PDF -> Routes.PDF
            FileKind.TEXT -> Routes.TEXT
            else -> null
        }
        if (route != null) {
            nav.navigate(Routes.withPath(route, item.path))
        } else {
            // Videos, music, documents and the rest go to the app the user already likes for them.
            FileOpener.openWith(context, item.file, chooser = false)
        }
    }

    NavHost(navController = nav, startDestination = Routes.HOME) {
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
        composable(Routes.TEXT, arguments = pathArg) {
            TextViewerScreen(onBack = { nav.back() })
        }
    }
}
