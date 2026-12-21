package io.github.claniel.clearfiles

import android.os.Environment
import androidx.activity.BackEventCompat
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Going back keeps the folder as it was (scrolled to the same place), the back gesture can be
 * started and cancelled without leaving the screen, and Downloads is the first quick access folder.
 */
@RunWith(AndroidJUnit4::class)
class SmoothBackTest {
    companion object {
        init {
            grantStorageAccess()
        }
    }

    @get:Rule(order = 0) val hangWatch = HangWatch()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    private val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    private val root = File(downloads, "ClearFilesSmooth-" + System.nanoTime().toString().takeLast(6))

    @Before fun setUp() {
        root.mkdirs()
        // Far more than fit on one screen, with the photo near the end.
        for (i in 1..60) File(root, "note %02d.txt".format(i)).writeText("note $i")
        File(root, "zz photo.png").writeBytes(TestFiles.png())
    }

    @After fun tearDown() {
        root.deleteRecursively()
    }

    private fun openPhotoAtTheEnd() {
        rule.openFolderInDownloads(root.name, thenWaitFor = "file:note 01.txt")
        rule.scrollListTo("zz photo.png")
        rule.onNodeWithTag("file:zz photo.png").performClick()
        rule.waitForTag("image_viewer")
    }

    private fun assertBackInTheFolderAtTheSamePlace() {
        rule.waitForTagGone("image_viewer")
        rule.waitForTag("file:zz photo.png")
        // Still scrolled to the end: the photo is on screen, the first notes are not.
        rule.onNodeWithTag("file:zz photo.png").assertIsDisplayed()
        assertTrue(rule.onAllNodes(hasTestTag("file:note 01.txt")).fetchSemanticsNodes().isEmpty())
    }

    @Test fun backFromAPhotoKeepsTheFolderScrolledWhereItWas() {
        openPhotoAtTheEnd()
        rule.pressBack()
        assertBackInTheFolderAtTheSamePlace()
    }

    @Test fun backGestureCanBeCancelledAndThenCompleted() {
        openPhotoAtTheEnd()
        val dispatcher = rule.activity.onBackPressedDispatcher

        // The thumb moves in from the edge, then goes back: the photo stays.
        rule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 800f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(300f, 800f, 0.4f, BackEventCompat.EDGE_LEFT))
        }
        rule.waitForIdle()
        rule.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNodeWithTag("image_viewer").assertIsDisplayed()

        // This time it is let go: back in the folder, where it was.
        rule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 800f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(500f, 800f, 0.7f, BackEventCompat.EDGE_LEFT))
        }
        rule.waitForIdle()
        rule.runOnUiThread { dispatcher.onBackPressed() }
        rule.waitForIdle()
        assertBackInTheFolderAtTheSamePlace()
    }

    @Test fun downloadsIsTheFirstQuickAccessFolderAboveRecentFiles() {
        rule.waitForTag("home")
        rule.onNode(hasTestTag("home")).performScrollToNode(hasTestTag("shortcut:Downloads"))
        val downloadsTile = rule.onNodeWithTag("shortcut:Downloads").fetchSemanticsNode().boundsInRoot
        for (other in listOf("Camera", "Pictures", "Documents", "Music", "Movies")) {
            val nodes = rule.onAllNodes(hasTestTag("shortcut:$other")).fetchSemanticsNodes()
            for (node in nodes) {
                val b = node.boundsInRoot
                assertTrue("Downloads comes before $other", b.top > downloadsTile.top || b.left > downloadsTile.left)
            }
        }
        val recent = rule.onAllNodes(hasTestTag("recent_files")).fetchSemanticsNodes()
        for (node in recent) assertTrue("Quick access is above recent files", node.boundsInRoot.top > downloadsTile.bottom)
    }
}
