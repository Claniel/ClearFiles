package io.github.claniel.clearfiles.ui.viewer

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * Window settings that belong to one screen, such as the status bar icon color or full screen.
 *
 * [apply] runs when the screen shows (right away, or only once it is fully on screen when
 * [rightAway] is false) and again whenever it comes back. [restore] runs as soon as the screen
 * starts to close: at the start of the back animation, not at its end. Restoring at the end made
 * the screen underneath jump or flicker just as it settled. Leaving the app for a moment keeps the
 * settings as they are.
 */
@Composable
fun ScreenWindowSettings(apply: () -> Unit, restore: () -> Unit, rightAway: Boolean = true) {
    val activity = LocalActivity.current
    val currentApply by rememberUpdatedState(apply)
    val currentRestore by rememberUpdatedState(restore)
    val applied = remember { booleanArrayOf(false) }

    // This screen pauses while the app stays resumed only when it closes or one of our own
    // screens opens over it.
    fun appOnScreen() =
        (activity as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) ?: true

    fun doApply() {
        applied[0] = true
        currentApply()
    }

    fun doRestore() {
        if (applied[0] && appOnScreen()) {
            applied[0] = false
            currentRestore()
        }
    }

    DisposableEffect(Unit) {
        if (rightAway) doApply()
        // Closed before it was ever fully on screen (a very quick back).
        onDispose { doRestore() }
    }
    LifecycleResumeEffect(Unit) {
        doApply()
        onPauseOrDispose { doRestore() }
    }
}

/** Light status and navigation bar icons while a dark viewer is on screen. */
@Composable
fun DarkSystemBars() {
    val view = LocalView.current
    val activity = LocalActivity.current
    val darkTheme = isSystemInDarkTheme()
    fun lightIcons(light: Boolean) {
        val window = activity?.window ?: return
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
    ScreenWindowSettings(apply = { lightIcons(false) }, restore = { lightIcons(!darkTheme) })
}
