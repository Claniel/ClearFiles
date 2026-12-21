package io.github.claniel.clearfiles

import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.claniel.clearfiles.data.StorageVolumes
import io.github.claniel.clearfiles.data.Volume
import io.github.claniel.clearfiles.data.VolumeType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * "Copy to" and "Move to", within the phone and to and from a memory card. The emulator in CI
 * has a virtual SD card; on a device without one the card tests are skipped.
 */
@RunWith(AndroidJUnit4::class)
class CopyToAndCardTest {
    companion object {
        init {
            grantStorageAccess()
        }
    }

    @get:Rule(order = 0) val hangWatch = HangWatch()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    private val stamp = System.nanoTime().toString().takeLast(6)
    private val root = File(downloads, "ClearFilesCopyTo-$stamp")
    private var cardDir: File? = null

    @Before fun setUp() {
        File(root, "From").mkdirs()
        File(root, "To").mkdirs()
        File(root, "From/report.txt").writeText("the report")
        File(root, "To/report.txt").writeText("an older report")
    }

    @After fun tearDown() {
        root.deleteRecursively()
        cardDir?.let { dir ->
            dir.deleteRecursively()
            // Before Android 11 only the shell may write to the card. Paths here have no spaces.
            if (dir.exists()) shell("rm -rf ${dir.path}")
        }
    }

    private fun card(): Volume? = StorageVolumes.list(context).firstOrNull { it.type != VolumeType.INTERNAL }

    private fun openInList(name: String) {
        rule.scrollListTo(name)
        rule.onNodeWithTag("file:$name").performClick()
    }

    /** In the open picker: a storage, then folders by name, then the confirm button. */
    private fun pick(volume: String, vararg folders: String) {
        rule.waitForTag("destination_picker")
        rule.waitForTag("picker_volume:$volume")
        rule.onNodeWithTag("picker_volume:$volume").performClick()
        for (name in folders) {
            rule.waitUntil(10_000) {
                rule.onAllNodes(hasTestTag("picker_list")).fetchSemanticsNodes().isNotEmpty() &&
                    runCatching { rule.onNodeWithTag("picker_list").performScrollToNode(hasTestTag("picker_folder:$name")) }.isSuccess
            }
            rule.onNodeWithTag("picker_folder:$name").performClick()
        }
    }

    private fun internalLabel() = context.getString(R.string.volume_internal)

    @Test fun copyToAndMoveToWithANameClash() {
        rule.openFolderInDownloads(root.name, thenWaitFor = "file:From")
        rule.onNodeWithTag("file:From").performClick()
        rule.waitForTag("file:report.txt")

        rule.onNodeWithTag("menu:report.txt").performClick()
        rule.onNodeWithTag("action_copy_to").performClick()
        pick(internalLabel(), "Download", root.name, "To")
        rule.onNodeWithTag("picker_confirm").performClick()
        rule.waitForTag("conflict_dialog", timeoutMs = 15_000)
        rule.onNodeWithTag("conflict_keep_both").performClick()
        waitFor(15_000, "the copy") { File(root, "To/report (1).txt").exists() }
        assertEquals("an older report", File(root, "To/report.txt").readText())
        assertEquals("the report", File(root, "To/report (1).txt").readText())
        assertTrue(File(root, "From/report.txt").exists())

        // Move to: the file leaves this folder.
        rule.onNodeWithTag("menu:report.txt").performClick()
        rule.onNodeWithTag("action_move_to").performClick()
        pick(internalLabel(), "Download", root.name)
        rule.onNodeWithTag("picker_confirm").performClick()
        rule.waitForTagGone("file:report.txt", timeoutMs = 15_000)
        assertTrue(File(root, "report.txt").exists())
        assertFalse(File(root, "From/report.txt").exists())
    }

    @Test fun memoryCardBothWays() {
        val sd = card()
        assumeTrue("no SD card on this device", sd != null)
        sd!!
        assertTrue("the card shows its size", sd.totalBytes > 0)
        rule.waitForTag("home")
        rule.onNodeWithTag("home").performScrollToNode(hasTestTag("volume:${sd.label}"))
        rule.onNodeWithTag("volume:${sd.label}").assertIsDisplayed()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) saveScreenshot("15-sd-card")

        val dir = File(sd.root, "ClearFilesCard-$stamp").also { cardDir = it }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Android 11 and newer: with "All files access" the card works like the phone.
            assertTrue(dir.mkdirs())
            File(dir, "report.txt").writeText("on the card")

            // Phone to card, with a name clash: keep both.
            rule.openFolderInDownloads(root.name, thenWaitFor = "file:From")
            rule.onNodeWithTag("file:From").performClick()
            rule.waitForTag("file:report.txt")
            rule.onNodeWithTag("menu:report.txt").performClick()
            rule.onNodeWithTag("action_copy_to").performClick()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                rule.waitForTag("picker_volume:${sd.label}")
                saveScreenshot("16-copy-to")
            }
            pick(sd.label, dir.name)
            rule.onNodeWithTag("picker_confirm").performClick()
            rule.waitForTag("conflict_dialog", timeoutMs = 15_000)
            rule.onNodeWithTag("conflict_keep_both").performClick()
            waitFor(15_000, "the copy on the card") { File(dir, "report (1).txt").exists() }
            assertEquals("the report", File(dir, "report (1).txt").readText())
            assertEquals("on the card", File(dir, "report.txt").readText())

            // Card to phone with Move to: a copy, then the original on the card is deleted.
            rule.pressBack() // the test folder
            rule.waitForTag("file:From")
            rule.pressBack() // Downloads
            rule.pressBack() // Home
            rule.tapOnHome("volume:${sd.label}")
            openInList(dir.name)
            rule.waitForTag("file:report.txt")
            rule.onNodeWithTag("menu:report.txt").performClick()
            rule.onNodeWithTag("action_move_to").performClick()
            pick(internalLabel(), "Download", root.name, "To")
            rule.onNodeWithTag("picker_confirm").performClick()
            rule.waitForTag("conflict_dialog", timeoutMs = 15_000)
            rule.onNodeWithTag("conflict_keep_both").performClick()
            rule.waitForTagGone("file:report.txt", timeoutMs = 15_000)
            assertEquals("on the card", File(root, "To/report (1).txt").readText())
            assertFalse(File(dir, "report.txt").exists())
            assertTrue(File(dir, "report (1).txt").exists())
        } else {
            // Android 8 to 10: apps may read the card but not write to it with plain file access.
            val source = File(root, "card-source.txt").apply { writeText("on the card") }
            shell("mkdir -p ${dir.path}")
            shell("cp ${source.path} ${dir.path}/report.txt")
            source.delete()
            assumeTrue("the shell can't write to the card here", File(dir, "report.txt").exists())

            // The picker says why the card can't be picked as a destination.
            rule.openFolderInDownloads(root.name, thenWaitFor = "file:From")
            rule.onNodeWithTag("file:From").performClick()
            rule.waitForTag("file:report.txt")
            rule.onNodeWithTag("menu:report.txt").performClick()
            rule.onNodeWithTag("action_copy_to").performClick()
            pick(sd.label)
            rule.waitForTag("picker_read_only")
            rule.onNodeWithTag("picker_confirm").assertIsNotEnabled()
            rule.onNodeWithTag("picker_up").performClick() // back to the list of storage
            rule.waitForTag("picker_volume:${internalLabel()}")
            rule.onNodeWithTag("picker_cancel").performClick()
            rule.waitForTagGone("destination_picker")

            // Copying from the card to the phone works.
            rule.pressBack() // the test folder
            rule.waitForTag("file:From")
            rule.pressBack() // Downloads
            rule.pressBack() // Home
            rule.tapOnHome("volume:${sd.label}")
            openInList(dir.name)
            rule.waitForTag("file:report.txt")
            rule.onNodeWithTag("menu:report.txt").performClick()
            rule.onNodeWithTag("action_copy_to").performClick()
            pick(internalLabel(), "Download", root.name, "To")
            rule.onNodeWithTag("picker_confirm").performClick()
            rule.waitForTag("conflict_dialog", timeoutMs = 15_000)
            rule.onNodeWithTag("conflict_keep_both").performClick()
            waitFor(15_000, "the copy from the card") { File(root, "To/report (1).txt").exists() }
            assertEquals("on the card", File(root, "To/report (1).txt").readText())
        }
    }

    private fun saveScreenshot(name: String) {
        enterDemoMode()
        rule.waitForIdle()
        Thread.sleep(1500)
        rule.waitForIdle()
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val out = File(Environment.getExternalStorageDirectory(), ".clearfiles-screenshots").apply { mkdirs() }
        File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
