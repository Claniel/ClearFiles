package io.github.claniel.clearfiles.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale

/** The language the UI is in right now, for number and size formatting. */
@Composable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]
