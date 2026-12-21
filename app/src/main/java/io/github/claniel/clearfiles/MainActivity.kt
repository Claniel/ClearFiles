package io.github.claniel.clearfiles

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.claniel.clearfiles.ui.ClearFilesRoot
import io.github.claniel.clearfiles.ui.theme.ClearFilesTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        setContent {
            ClearFilesTheme {
                ClearFilesRoot()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) app.stops++
    }

    private fun handle(intent: Intent?) {
        if (intent?.action == ACTION_SHOW_PLAYER) app.openPlayer.value = System.nanoTime()
    }

    companion object {
        const val ACTION_SHOW_PLAYER = "io.github.claniel.clearfiles.action.SHOW_PLAYER"
    }
}
