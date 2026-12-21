package io.github.claniel.clearfiles

import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry

/** Runs a shell command as the test runner and waits until it has finished. */
fun shell(command: String): String {
    val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
    return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().decodeToString() }
}

/** Gives the app storage access the same way a user would in Settings, before the activity starts. */
fun grantStorageAccess() {
    val pkg = InstrumentationRegistry.getInstrumentation().targetContext.packageName
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        shell("appops set --uid $pkg MANAGE_EXTERNAL_STORAGE allow")
    } else {
        shell("pm grant $pkg android.permission.READ_EXTERNAL_STORAGE")
        shell("pm grant $pkg android.permission.WRITE_EXTERNAL_STORAGE")
    }
}

fun ComposeTestRule.waitForTag(tag: String, timeoutMs: Long = 10_000) {
    waitUntil(timeoutMs) { onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }
}

fun ComposeTestRule.waitForTagGone(tag: String, timeoutMs: Long = 10_000) {
    waitUntil(timeoutMs) { onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty() }
}

fun SemanticsNodeInteractionsProvider.exists(tag: String): Boolean =
    onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
