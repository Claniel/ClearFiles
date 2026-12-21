package io.github.claniel.clearfiles

import android.media.MediaScannerConnection
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Runs a shell command as the test runner and waits until it has finished. */
fun shell(command: String): String {
    val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
    return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().decodeToString() }
}

/**
 * Gives the app storage access the same way a user would in Settings, before the activity starts.
 * Notifications are allowed too, so the system question about them never covers the app in a test.
 */
fun grantStorageAccess() {
    val pkg = InstrumentationRegistry.getInstrumentation().targetContext.packageName
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        shell("appops set --uid $pkg MANAGE_EXTERNAL_STORAGE allow")
    } else {
        shell("pm grant $pkg android.permission.READ_EXTERNAL_STORAGE")
        shell("pm grant $pkg android.permission.WRITE_EXTERNAL_STORAGE")
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        shell("pm grant $pkg android.permission.POST_NOTIFICATIONS")
    }
}

/** Asks Android's media index to look at these files again and waits until it has. */
fun rescan(files: List<File>) {
    if (files.isEmpty()) return
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val latch = CountDownLatch(files.size)
    MediaScannerConnection.scanFile(context, files.map { it.path }.toTypedArray(), null) { _, _ -> latch.countDown() }
    latch.await(60, TimeUnit.SECONDS)
}

/**
 * A calm status bar for screenshots: 12:00, full battery, full wifi, no notification icons.
 * Uses the system UI demo mode, which only changes what the status bar shows.
 */
fun enterDemoMode() {
    shell("settings put global sysui_demo_allowed 1")
    fun demo(args: String) = shell("am broadcast -a com.android.systemui.demo -e command $args")
    demo("enter")
    demo("clock -e hhmm 1200")
    demo("battery -e level 100 -e plugged false -e powersave false")
    demo("network -e wifi show -e level 4 -e fully true")
    demo("network -e mobile hide")
    demo("network -e airplane hide")
    demo("notifications -e visible false")
    demo("status -e volume hide -e bluetooth hide -e location hide -e alarm hide -e sync hide -e mute hide -e speakerphone hide")
}

fun exitDemoMode() {
    shell("am broadcast -a com.android.systemui.demo -e command exit")
}

fun ComposeTestRule.waitForTag(tag: String, timeoutMs: Long = 10_000) {
    waitUntil(timeoutMs) { onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }
}

/** For text that shows up after background work, such as a check on the disk. */
fun ComposeTestRule.waitForText(text: String, timeoutMs: Long = 10_000, substring: Boolean = false) {
    waitUntil(timeoutMs) { onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty() }
}

/**
 * Waits until the folder list has its items (the list shows up before they are read from the
 * disk), then scrolls to the item called [name].
 */
fun ComposeTestRule.scrollListTo(name: String, timeoutMs: Long = 15_000) {
    waitUntil(timeoutMs) {
        onAllNodes(hasTestTag("file_list")).fetchSemanticsNodes().any { node ->
            (node.config.getOrNull(SemanticsProperties.CollectionInfo)?.rowCount ?: 0) > 0
        }
    }
    onNode(hasTestTag("file_list")).performScrollToNode(hasTestTag("file:$name"))
}

/**
 * Taps a storage card or shortcut on the home screen once it has stopped moving. Recent files load
 * a moment after the screen shows and push the cards below them down, so a tap sent straight away
 * can land on whatever has just slid under it.
 */
fun ComposeTestRule.tapOnHome(tag: String) {
    waitForTag("home")
    // With an SD card or a USB drive in, the shortcuts can start below the bottom of the screen.
    onNode(hasTestTag("home")).performScrollToNode(hasTestTag(tag))
    waitForTag(tag)
    var last = onNode(hasTestTag(tag)).fetchSemanticsNode().boundsInRoot
    var still = 0
    waitFor(10_000, "$tag to stop moving") {
        val now = onNode(hasTestTag(tag)).fetchSemanticsNode().boundsInRoot
        still = if (now == last) still + 1 else 0
        last = now
        still >= 8
    }
    onNode(hasTestTag("home")).performScrollToNode(hasTestTag(tag))
    waitForIdle()
    onNode(hasTestTag(tag)).performClick()
}

/**
 * Recent files load a moment after Home shows, below the storage cards and quick access, so they
 * can start below the bottom of the screen. Waits for the card [tag] and scrolls it into view.
 */
fun ComposeTestRule.waitForRecent(tag: String, timeoutMs: Long = 20_000) {
    waitForTag("home")
    val end = System.currentTimeMillis() + timeoutMs
    while (runCatching { onNode(hasTestTag("home")).performScrollToNode(hasTestTag(tag)) }.isFailure) {
        if (System.currentTimeMillis() > end) throw AssertionError("Timed out waiting for $tag")
        Thread.sleep(300)
    }
    waitForTag(tag)
}

/** From the home screen into Downloads, then into [folder] there. */
fun ComposeTestRule.openFolderInDownloads(folder: String, thenWaitFor: String) {
    tapOnHome("shortcut:Downloads")
    scrollListTo(folder)
    onNode(hasTestTag("file:$folder")).performClick()
    waitForTag(thenWaitFor)
}

/** Polls [condition] off the main thread, for state outside of Compose. */
fun waitFor(timeoutMs: Long = 10_000, what: String = "condition", condition: () -> Boolean) {
    val end = System.currentTimeMillis() + timeoutMs
    while (!condition()) {
        if (System.currentTimeMillis() > end) throw AssertionError("Timed out waiting for $what")
        Thread.sleep(100)
    }
}

/**
 * The system back button, sent straight to the activity. Unlike Espresso.pressBack() this does not
 * need the window to have focus, so a system dialog on a slow emulator can't break the test.
 */
fun AndroidComposeTestRule<*, out ComponentActivity>.pressBack() {
    val current = activity
    runOnUiThread { current.onBackPressedDispatcher.onBackPressed() }
    waitForIdle()
}

fun ComposeTestRule.waitForTagGone(tag: String, timeoutMs: Long = 10_000) {
    waitUntil(timeoutMs) { onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty() }
}

fun SemanticsNodeInteractionsProvider.exists(tag: String): Boolean =
    onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

/**
 * If a test is still running after [limitMs], writes the stack of every thread to the log (tag
 * HangWatch) and ends the test process. A blocked main thread would otherwise hold up the whole
 * run, because the runner's own timeout can't interrupt a wait for the main thread.
 */
class HangWatch(private val limitMs: Long = 300_000) : org.junit.rules.TestRule {
    override fun apply(base: org.junit.runners.model.Statement, description: org.junit.runner.Description) =
        object : org.junit.runners.model.Statement() {
            override fun evaluate() {
                val done = CountDownLatch(1)
                Thread {
                    if (!done.await(limitMs, TimeUnit.MILLISECONDS)) {
                        android.util.Log.e("HangWatch", "${description.displayName} still running after $limitMs ms")
                        for ((thread, stack) in Thread.getAllStackTraces()) {
                            if (stack.isEmpty()) continue
                            val text = stack.take(40).joinToString("\n") { "    at $it" }
                            android.util.Log.e("HangWatch", "${thread.name} (${thread.state})\n$text")
                        }
                        android.os.Process.killProcess(android.os.Process.myPid())
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
                try {
                    base.evaluate()
                } finally {
                    done.countDown()
                }
            }
        }
}
