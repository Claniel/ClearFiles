package io.github.claniel.clearfiles

import android.graphics.Bitmap
import android.os.Environment
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith
import java.io.File

/**
 * Walks through the app on the sample files from testdata/sample-storage and saves screenshots
 * for the README. Skipped when the sample files are not on the device.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotTest {
    companion object {
        init {
            grantStorageAccess()
        }

        /** Hidden folder, so it never shows up in the screenshots themselves. */
        val OUT = File(Environment.getExternalStorageDirectory(), ".clearfiles-screenshots")
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val camera = File(Environment.getExternalStorageDirectory(), "DCIM/Camera")

    private fun shot(name: String, settle: Long = 1500) {
        rule.waitForIdle()
        Thread.sleep(settle)
        rule.waitForIdle()
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        OUT.mkdirs()
        File(OUT, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun open(name: String) {
        rule.waitForTag("file:$name")
        rule.onNodeWithTag("file:$name").performClick()
    }

    private fun openInList(name: String) {
        rule.waitForTag("file_list")
        rule.onNodeWithTag("file_list").performScrollToNode(hasTestTag("file:$name"))
        open(name)
    }

    @Test fun captureReadmeScreenshots() {
        assumeTrue("sample files are not on this device", File(camera, "IMG_20261214_103012.jpg").exists())
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ClearFilesApplication
        app.settings.update { it.copy(mode = io.github.claniel.clearfiles.data.ViewMode.LIST) }

        rule.waitForTag("home")
        shot("01-home")

        rule.onNodeWithTag("volume:Internal storage").performClick()
        rule.waitForTag("file:DCIM")
        shot("02-folders")

        openInList("DCIM")
        open("Camera")
        rule.waitForTag("file:IMG_20261214_103012.jpg")
        rule.onNodeWithTag("toggle_view").performClick()
        rule.waitForTag("file_grid")
        shot("03-photos-grid", settle = 3000)

        open("IMG_20261218_090233.jpg")
        rule.waitForTag("image_viewer")
        shot("04-photo-viewer", settle = 2500)
        Espresso.pressBack()

        rule.waitForTag("file_grid")
        rule.onNodeWithTag("file:IMG_20261215_181544.jpg").performTouchInput { longClick() }
        rule.onNodeWithTag("file:IMG_20261219_201107.jpg").performClick()
        rule.waitForTag("selection_title")
        shot("05-select")
        rule.onNodeWithTag("bar_copy").performClick()

        rule.onNodeWithTag("toggle_view").performClick()
        rule.waitForTag("file_list")
        Espresso.pressBack() // DCIM
        Espresso.pressBack() // Internal storage
        openInList("Documents")
        rule.waitForTag("paste_here")
        shot("06-paste")
        // Leave the sample files as they were.
        rule.onNodeWithTag("paste_here").assertExists()
        app.operations.clearClip()

        open("Weekend trip plan.pdf")
        rule.waitForTag("pdf_page_0", timeoutMs = 30_000)
        shot("07-pdf-viewer")
        Espresso.pressBack()

        open("Notes")
        open("Trip notes.md")
        rule.waitForTag("text_lines")
        shot("08-text-viewer")
        Espresso.pressBack()

        shell("cmd uimode night yes")
        Thread.sleep(1500)
        rule.activityRule.scenario.recreate()
        rule.waitForTag("file_list")
        Espresso.pressBack() // Documents
        rule.waitForTag("file:Notes")
        shot("09-dark", settle = 2000)
        shell("cmd uimode night no")
    }
}
