package io.github.claniel.clearfiles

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
        setContent {
            ClearFilesTheme {
                ClearFilesRoot()
            }
        }
    }
}
