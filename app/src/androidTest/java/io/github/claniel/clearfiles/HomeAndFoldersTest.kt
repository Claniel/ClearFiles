package io.github.claniel.clearfiles

import android.os.Build
import android.os.Environment
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Recent files on the home screen, and the explanation for Android/data. */
@RunWith(AndroidJUnit4::class)
class HomeAndFoldersTest {
    companion object {
        init {
            grantStorageAccess()
        }
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ClearFilesApplication
    private val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    private val root = File(downloads, "ClearFilesRecent-" + System.nanoTime().toString().takeLast(6))

    @After fun tearDown() {
        val gone = root.walkTopDown().toList()
        root.deleteRecursively()
        rescan(gone)
    }

    @Test fun recentFilesOpenAndShowTheirFolder() {
        root.mkdirs()
        val fresh = File(root, "fresh-note.txt").apply { writeText("hello from recent files") }
        val hidden = File(root, ".secret-note.txt").apply { writeText("not for the home screen") }
        rescan(listOf(fresh, hidden))
        rule.runOnUiThread { app.operations.notifyChanged() }

        rule.waitForTag("home")
        rule.waitForTag("recent:fresh-note.txt", timeoutMs = 20_000)
        assertFalse(rule.exists("recent:.secret-note.txt"))

        rule.onNodeWithTag("recent:fresh-note.txt").performClick()
        rule.waitForTag("text_lines")
        rule.waitForText("hello from recent files")
        rule.pressBack()

        rule.waitForTag("recent:fresh-note.txt")
        rule.onNodeWithTag("recent:fresh-note.txt").performTouchInput { longClick() }
        rule.waitForTag("action_show_in_folder")
        rule.onNodeWithTag("action_show_in_folder").performClick()
        rule.waitForTag("file:fresh-note.txt")
    }

    @Test fun androidDataExplainsWhyItCantBeOpened() {
        assumeTrue("Android 10 and older still allow it", Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
        rule.waitForTag("home")
        rule.onNodeWithTag("volume:Internal storage").performClick()
        rule.waitForTag("file_list")
        rule.onNodeWithTag("file_list").performScrollToNode(hasTestTag("file:Android"))
        rule.onNodeWithTag("file:Android").performClick()
        rule.waitForTag("file:data")
        rule.onNodeWithTag("file:data").performClick()
        rule.waitForTag("restricted_folder")
        rule.waitForText("Android keeps this folder private")
        assertFalse(rule.exists("fab_new_folder"))
    }
}
