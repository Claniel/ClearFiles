package io.github.claniel.clearfiles

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Environment
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.claniel.clearfiles.core.ConflictChoice
import io.github.claniel.clearfiles.core.ConflictDecision
import io.github.claniel.clearfiles.data.TransferService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.random.Random

/**
 * Long jobs keep going when the app is in the background: a foreground service holds the app
 * alive and shows the progress in a notification, whose Cancel button stops the job.
 * The job is held at a name clash question, so it lasts exactly as long as the test needs.
 */
@RunWith(AndroidJUnit4::class)
class TransferServiceTest {
    companion object {
        init {
            grantStorageAccess()
        }
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as ClearFilesApplication
    private val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    private val root = File(downloads, "ClearFilesBg-" + System.nanoTime().toString().takeLast(6))
    private val src = File(root, "src")
    private val dest = File(root, "dest")

    @Before fun setUp() {
        src.mkdirs()
        dest.mkdirs()
        File(src, "clash.txt").writeText("new")
        File(src, "big.bin").writeBytes(Random(7).nextBytes(8 * 1024 * 1024))
        File(dest, "clash.txt").writeText("old")
    }

    @After fun tearDown() {
        rule.runOnUiThread { app.operations.cancel() }
        root.deleteRecursively()
    }

    private fun notification(): Notification? =
        context.getSystemService(NotificationManager::class.java).activeNotifications
            .firstOrNull { it.id == TransferService.NOTIFICATION_ID }?.notification

    @Suppress("DEPRECATION") // Still lists the app's own services.
    private fun serviceInForeground(): Boolean =
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getRunningServices(50)
            .any { it.service.className == TransferService::class.java.name && it.foreground }

    private fun startCopyThatWaits() {
        rule.waitForTag("home")
        rule.runOnUiThread {
            app.operations.setClip(listOf(File(src, "clash.txt"), File(src, "big.bin")), move = false)
            app.operations.paste(dest)
        }
        waitFor(what = "the name clash question") { app.operations.conflict.value != null }
        waitFor(what = "the progress notification") { notification() != null }
    }

    @Test fun keepsGoingInTheBackground() {
        startCopyThatWaits()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        Thread.sleep(1500)
        assertTrue("service runs in the foreground", serviceInForeground())
        assertTrue("notification still shown", notification() != null)

        app.operations.conflict.value!!.reply.complete(ConflictDecision(ConflictChoice.KEEP_BOTH, false))
        waitFor(timeoutMs = 60_000, what = "the copy to finish") { app.operations.progress.value == null }
        waitFor(what = "the notification to go away") { notification() == null }
        assertEquals("old", File(dest, "clash.txt").readText())
        assertEquals("new", File(dest, "clash (1).txt").readText())
        assertEquals(8L * 1024 * 1024, File(dest, "big.bin").length())
    }

    @Test fun cancelInTheNotificationStopsTheJob() {
        startCopyThatWaits()
        val cancel = notification()!!.actions.single().actionIntent
        cancel.send()
        waitFor(timeoutMs = 20_000, what = "the job to stop") { app.operations.progress.value == null }
        waitFor(what = "the notification to go away") { notification() == null }
        assertFalse(File(dest, "big.bin").exists())
        assertFalse(File(dest, "clash (1).txt").exists())
        assertEquals("old", File(dest, "clash.txt").readText())
    }
}
