package io.github.claniel.clearfiles

import android.os.Environment
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** ZIP files: extract to a folder, extract here with a name clash, compress, and a hostile archive. */
@RunWith(AndroidJUnit4::class)
class ArchiveFlowsTest {
    companion object {
        init {
            grantStorageAccess()
        }
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    private val root = File(downloads, "ClearFilesZip-" + System.nanoTime().toString().takeLast(6))

    @Before fun setUp() {
        File(root, "Inbox").mkdirs()
        File(root, "Inbox/letter.txt").writeText("Dear reader")
        File(root, "Trip.zip").writeBytes(
            TestFiles.zip("Day 1/plan.txt" to "pack the tent", "photo.txt" to "a photo", "Empty/" to ""),
        )
        File(root, "evil.zip").writeBytes(TestFiles.zip("fine.txt" to "ok", "../escaped.txt" to "gotcha"))
    }

    @After fun tearDown() {
        root.deleteRecursively()
        File(downloads, "escaped.txt").delete()
    }

    @Test fun tapZipAndExtractToFolder() {
        rule.openFolderInDownloads(root.name, thenWaitFor = "file:Trip.zip")
        rule.onNodeWithTag("file:Trip.zip").performClick()
        rule.waitForTag("zip_dialog")
        rule.onNodeWithTag("zip_extract_folder").performClick()
        rule.waitForTag("file:Trip")
        rule.waitForText("Extracted to \"Trip\".")
        assertEquals("pack the tent", File(root, "Trip/Day 1/plan.txt").readText())
        assertEquals("a photo", File(root, "Trip/photo.txt").readText())
        assertTrue(File(root, "Trip/Empty").isDirectory)
    }

    @Test fun extractHereAsksAboutNameClashes() {
        File(root, "photo.txt").writeText("older photo")
        rule.openFolderInDownloads(root.name, thenWaitFor = "file:Trip.zip")
        rule.onNodeWithTag("menu:Trip.zip").performClick()
        rule.onNodeWithTag("action_extract_here").performClick()
        rule.waitForTag("conflict_dialog")
        rule.onNodeWithTag("conflict_keep_both").performClick()
        rule.waitForTag("file:photo (1).txt")
        assertEquals("older photo", File(root, "photo.txt").readText())
        assertEquals("a photo", File(root, "photo (1).txt").readText())
        assertEquals("pack the tent", File(root, "Day 1/plan.txt").readText())
        // The hidden work folder is cleaned up.
        waitFor(what = "work folder removed") { root.listFiles().orEmpty().none { it.name.endsWith(".extracting") } }
    }

    @Test fun compressSelectionIntoZip() {
        rule.openFolderInDownloads(root.name, thenWaitFor = "file:Inbox")
        rule.onNodeWithTag("file:Inbox").performTouchInput { longClick() }
        rule.waitForTag("selection_title")
        rule.onNodeWithTag("bar_more").performClick()
        rule.onNodeWithTag("bar_compress").performClick()
        rule.waitForTag("name_field")
        rule.onNodeWithTag("name_confirm").performClick()
        rule.waitForTag("file:Inbox.zip")
        rule.waitForText("Created Inbox.zip.")
        assertEquals(listOf("Inbox/", "Inbox/letter.txt"), TestFiles.zipNames(File(root, "Inbox.zip")))
        assertFalse(File(root, ".Inbox.zip.part").exists())
    }

    @Test fun zipSlipArchiveIsRefused() {
        rule.openFolderInDownloads(root.name, thenWaitFor = "file:evil.zip")
        rule.onNodeWithTag("file:evil.zip").performClick()
        rule.waitForTag("zip_dialog")
        rule.onNodeWithTag("zip_extract_folder").performClick()
        rule.waitForText("tries to put files outside the folder", substring = true)
        assertFalse(File(root, "escaped.txt").exists())
        assertFalse(File(downloads, "escaped.txt").exists())
        assertFalse(File(root, "evil").exists())
    }
}
