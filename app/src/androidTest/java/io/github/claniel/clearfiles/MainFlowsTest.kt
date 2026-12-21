package io.github.claniel.clearfiles

import android.os.Environment
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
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

/**
 * The everyday flows, on a real device or emulator: browse, make and rename a folder, copy with
 * a name clash, delete, search, switch to grid, and open the built in viewers.
 */
@RunWith(AndroidJUnit4::class)
class MainFlowsTest {
    companion object {
        init {
            grantStorageAccess()
        }
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    private val root = File(downloads, "ClearFilesTest-" + System.nanoTime().toString().takeLast(6))

    @Before fun setUp() {
        File(root, "Inbox").mkdirs()
        File(root, "Archive").mkdirs()
        File(root, "Inbox/letter.txt").writeText("Dear reader,\nthe needle is in here.\n")
        File(root, "Archive/letter.txt").writeText("an older letter")
        File(root, "notes.txt").writeText("line one\nline two\nline three\n")
        // A tiny real PDF and PNG so the viewers have something to open.
        File(root, "doc.pdf").writeBytes(TestFiles.pdf())
        File(root, "dot.png").writeBytes(TestFiles.png())
    }

    @After fun tearDown() {
        root.deleteRecursively()
    }

    private fun openTestFolder() {
        rule.waitForTag("home")
        rule.onNodeWithTag("shortcut:Downloads").performClick()
        rule.waitForTag("file:" + root.name)
        rule.onNodeWithTag("file:" + root.name).performClick()
        rule.waitForTag("file:Inbox")
    }

    @Test fun createRenameAndDeleteFolder() {
        openTestFolder()
        rule.onNodeWithTag("fab_new_folder").performClick()
        rule.onNodeWithTag("name_field").performTextInput("Holiday")
        rule.onNodeWithTag("name_confirm").performClick()
        rule.waitForTag("file:Holiday")
        assertTrue(File(root, "Holiday").isDirectory)

        // A name that already exists is refused with a message, nothing is overwritten.
        rule.onNodeWithTag("fab_new_folder").performClick()
        rule.onNodeWithTag("name_field").performTextInput("Inbox")
        rule.onNodeWithTag("name_confirm").performClick()
        rule.waitForText("Something with this name is already here")
        rule.onNodeWithText("Something with this name is already here").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForTagGone("name_field")

        rule.onNodeWithTag("menu:Holiday").performClick()
        rule.onNodeWithText("Rename").performClick()
        rule.onNodeWithTag("name_field").performTextReplacement("Holiday 2026")
        rule.onNodeWithTag("name_confirm").performClick()
        rule.waitForTag("file:Holiday 2026")
        assertTrue(File(root, "Holiday 2026").isDirectory)
        assertFalse(File(root, "Holiday").exists())

        rule.onNodeWithTag("menu:Holiday 2026").performClick()
        rule.onNodeWithText("Delete").performClick()
        rule.onNodeWithTag("delete_confirm").performClick()
        rule.waitForTagGone("file:Holiday 2026")
        assertFalse(File(root, "Holiday 2026").exists())
    }

    @Test fun copyWithNameClashKeepsBoth() {
        openTestFolder()
        rule.onNodeWithTag("file:Inbox").performClick()
        rule.waitForTag("file:letter.txt")
        rule.onNodeWithTag("file:letter.txt").performTouchInput { longClick() }
        rule.waitForTag("selection_title")
        rule.onNodeWithTag("bar_copy").performClick()
        // Up one level with the system back button, then into Archive.
        rule.pressBack()
        rule.waitForTag("file:Archive")
        rule.onNodeWithTag("file:Archive").performClick()
        rule.waitForTag("paste_here")
        rule.onNodeWithTag("paste_here").performClick()
        rule.waitForTag("conflict_dialog")
        rule.onNodeWithTag("conflict_keep_both").performClick()
        rule.waitForTag("file:letter (1).txt")
        assertEquals("an older letter", File(root, "Archive/letter.txt").readText())
        assertTrue(File(root, "Archive/letter (1).txt").readText().contains("needle"))
        assertTrue(File(root, "Inbox/letter.txt").exists())
    }

    @Test fun moveSeveralItems() {
        openTestFolder()
        rule.onNodeWithTag("file:notes.txt").performTouchInput { longClick() }
        rule.onNodeWithTag("file:dot.png").performClick()
        rule.onNode(hasTestTag("selection_title") and hasText("2 selected")).assertIsDisplayed()
        rule.onNodeWithTag("bar_move").performClick()
        rule.onNodeWithTag("file:Archive").performClick()
        rule.waitForTag("paste_here")
        rule.onNodeWithTag("paste_here").performClick()
        rule.waitForTag("file:notes.txt")
        rule.waitForTag("file:dot.png")
        assertTrue(File(root, "Archive/notes.txt").exists())
        assertFalse(File(root, "notes.txt").exists())
        assertFalse(File(root, "dot.png").exists())
    }

    @Test fun searchFindsFilesInSubfolders() {
        openTestFolder()
        rule.onNodeWithContentDescription("Search").performClick()
        rule.onNodeWithTag("search_field").performTextInput("letter")
        rule.waitUntil(10_000) {
            rule.onAllNodes(hasTestTag("file:letter.txt")).fetchSemanticsNodes().size == 2
        }
        rule.onNodeWithTag("search_field").performTextReplacement("zzz-nothing")
        rule.waitForTag("search_none")
    }

    @Test fun gridViewAndViewers() {
        openTestFolder()
        rule.onNodeWithTag("toggle_view").performClick()
        rule.waitForTag("file_grid")
        rule.onNodeWithTag("toggle_view").performClick()
        rule.waitForTag("file_list")

        rule.onNodeWithTag("file:dot.png").performClick()
        rule.waitForTag("image_viewer")
        rule.pressBack()
        rule.waitForTag("file:doc.pdf")

        rule.onNodeWithTag("file:doc.pdf").performClick()
        rule.waitForTag("pdf_page_0", timeoutMs = 30_000)
        rule.onNodeWithText("Page 1 of 2").assertIsDisplayed()
        rule.pressBack()
        rule.waitForTag("file:notes.txt")

        rule.onNodeWithTag("file:notes.txt").performClick()
        rule.waitForTag("text_lines")
        rule.onNodeWithText("line three").assertIsDisplayed()
    }

    @Test fun infoShowsSizeAndPath() {
        openTestFolder()
        rule.onNodeWithTag("menu:notes.txt").performClick()
        rule.onNodeWithText("Info").performClick()
        rule.waitForTag("info_dialog")
        rule.onNodeWithText(File(root, "notes.txt").path).assertIsDisplayed()
        rule.onNodeWithText("29 B (29 bytes)").assertIsDisplayed()
    }
}
