package io.github.claniel.clearfiles.ui.permission

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.SettingsSuggest
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.data.StorageAccess

/**
 * Explains, in plain words, why a file manager needs to see all files, then asks.
 * If the user says no, nothing breaks: the screen stays and explains how to change it later.
 */
@Composable
fun PermissionScreen(onResult: () -> Unit) {
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(false) }
    var blocked by rememberSaveable { mutableStateOf(false) }

    val legacyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        asked = true
        if (result.values.all { it }) {
            onResult()
        } else {
            // When Android stops showing the question, the only way left is the app settings page.
            val activity = context as? Activity
            blocked = activity != null && StorageAccess.legacyPermissions.none { activity.shouldShowRequestPermissionRationale(it) }
        }
    }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        asked = true
        onResult()
    }

    fun request() {
        if (StorageAccess.usesAllFilesAccess) {
            val intents = StorageAccess.allFilesAccessIntents(context)
            for (intent in intents) {
                if (runCatching { settingsLauncher.launch(intent) }.isSuccess) return
            }
        } else if (blocked) {
            settingsLauncher.launch(StorageAccess.appDetailsIntent(context))
        } else {
            legacyLauncher.launch(StorageAccess.legacyPermissions)
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp)
                .testTag("permission_screen"),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(24.dp))
            Box(
                Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(48.dp),
                )
            }
            Spacer(Modifier.height(24.dp))
            Text(
                stringResource(R.string.permission_title),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(
                    if (StorageAccess.usesAllFilesAccess) R.string.permission_body_all_files else R.string.permission_body_legacy,
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Point(Icons.Outlined.CloudOff, stringResource(R.string.permission_point_offline))
                Point(Icons.Outlined.Lock, stringResource(R.string.permission_point_private))
                Point(Icons.Outlined.SettingsSuggest, stringResource(R.string.permission_point_change))
            }
            Spacer(Modifier.height(32.dp))
            if (asked) {
                Text(
                    stringResource(if (blocked) R.string.permission_denied_blocked else R.string.permission_denied),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 16.dp).testTag("permission_denied"),
                )
            }
            Button(
                onClick = ::request,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("grant_access"),
            ) {
                Text(
                    stringResource(
                        when {
                            StorageAccess.usesAllFilesAccess -> R.string.permission_button_all_files
                            blocked -> R.string.permission_button_settings
                            else -> R.string.permission_button
                        },
                    ),
                )
            }
            if (asked && !StorageAccess.usesAllFilesAccess && !blocked) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { settingsLauncher.launch(StorageAccess.appDetailsIntent(context)) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.permission_button_settings)) }
            }
        }
    }
}

@Composable
private fun Point(icon: ImageVector, text: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
