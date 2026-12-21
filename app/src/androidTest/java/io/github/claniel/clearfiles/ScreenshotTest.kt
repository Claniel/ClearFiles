package io.github.claniel.clearfiles

import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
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
            // The sample files got their dates after they were copied over; let the media index
            // see those dates, so "Recent files" shows the right ones.
            val storage = Environment.getExternalStorageDirectory()
            val samples = listOf("DCIM", "Documents", "Download", "Movies", "Music", "Pictures")
                .flatMap { File(storage, it).walkTopDown().filter { f -> f.isFile }.toList() }
            rescan(samples)
        }

        /** Hidden folder, so it never shows up in the screenshots themselves. */
        val OUT = File(Environment.getExternalStorageDirectory(), ".clearfiles-screenshots")
    }

    @get:Rule(order = 0) val hangWatch = HangWatch(limitMs = 600_000)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    private val camera = File(Environment.getExternalStorageDirectory(), "DCIM/Camera")
    private val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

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
        rule.scrollListTo(name)
        open(name)
    }

    @Test fun captureReadmeScreenshots() {
        assumeTrue("sample files are not on this device", File(camera, "IMG_20261214_103012.jpg").exists())
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ClearFilesApplication
        app.settings.update { it.copy(mode = io.github.claniel.clearfiles.data.ViewMode.LIST, showHidden = false) }
        enterDemoMode()
        rule.runOnUiThread { app.operations.notifyChanged() }

        rule.waitForRecent("recent:IMG_20261220_193045.jpg")
        rule.onNode(hasTestTag("home")).performScrollToIndex(0)
        shot("01-home", settle = 3000)

        // Long press on a recent photo: the usual actions, plus "Show in folder".
        rule.waitForRecent("recent:IMG_20261220_193045.jpg")
        rule.onNodeWithTag("recent:IMG_20261220_193045.jpg").performTouchInput { longClick() }
        rule.waitForTag("action_show_in_folder")
        shot("12-recent-menu")
        rule.onNodeWithTag("action_show_in_folder").performClick()

        rule.waitForTag("file:IMG_20261214_103012.jpg")
        rule.onNodeWithTag("toggle_view").performClick()
        rule.waitForTag("file_grid")
        shot("03-photos-grid", settle = 3000)

        open("IMG_20261218_090233.jpg")
        rule.waitForTag("image_viewer")
        shot("04-photo-viewer", settle = 2500)
        rule.pressBack()

        rule.waitForTag("file_grid")
        rule.onNodeWithTag("file:IMG_20261215_181544.jpg").performTouchInput { longClick() }
        rule.onNodeWithTag("file:IMG_20261219_201107.jpg").performClick()
        rule.waitForTag("selection_title")
        shot("05-select")
        rule.onNodeWithTag("bar_copy").performClick()

        rule.onNodeWithTag("toggle_view").performClick()
        rule.waitForTag("file_list")
        rule.pressBack() // Home: the camera folder was opened from Recent files
        rule.waitForTag("home")
        rule.tapOnHome("volume:Internal storage")
        openInList("Documents")
        rule.waitForTag("paste_here")
        shot("06-paste")
        // Leave the sample files as they were.
        app.operations.clearClip()

        open("Weekend trip plan.pdf")
        rule.waitForTag("pdf_page_0", timeoutMs = 30_000)
        shot("07-pdf-viewer")
        rule.pressBack()

        open("Notes")
        open("Trip notes.md")
        rule.waitForTag("text_lines")
        shot("08-text-viewer")
        rule.pressBack()
        rule.waitForTag("file:Trip notes.md")
        rule.pressBack() // Documents
        rule.waitForTag("file:Notes")
        rule.pressBack() // Internal storage

        openInList("Download")
        open("Holiday photos.zip")
        rule.waitForTag("zip_dialog")
        shot("10-zip")
        rule.onNodeWithTag("zip_extract_folder").performClick()
        rule.waitForTag("file:Holiday photos")
        rule.waitForText("Extracted to \"Holiday photos\".")
        shot("11-extracted", settle = 400)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            open("Insurance policy.pdf")
            rule.waitForTag("pdf_password_field", timeoutMs = 20_000)
            shot("13-pdf-password", settle = 2000)
            rule.pressBack()
            rule.waitForTag("file:Insurance policy.pdf")
        }
        File(downloads, "Holiday photos").deleteRecursively()
        rule.pressBack() // Internal storage

        openInList("Android")
        open("data")
        rule.waitForTag("restricted_folder")
        shot("14-android-data")
        rule.pressBack() // Android
        rule.waitForTag("file:data")
        rule.pressBack() // Internal storage

        openInList("Documents")
        rule.waitForTag("file:Notes")
        shell("cmd uimode night yes")
        Thread.sleep(1500)
        rule.activityRule.scenario.recreate()
        // The theme change restarts parts of the system UI, which drops the demo status bar.
        enterDemoMode()
        rule.waitForTag("file:Notes")
        shot("09-dark", settle = 2000)
        shell("cmd uimode night no")
    }

    /** The player, the music notification and the document reader, on the sample files. */
    @Test fun capturePlayerAndDocumentScreenshots() {
        val storage = Environment.getExternalStorageDirectory()
        assumeTrue("sample files are not on this device", File(storage, "Movies/Mountain morning.mp4").exists())
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ClearFilesApplication
        app.settings.update { it.copy(mode = io.github.claniel.clearfiles.data.ViewMode.LIST, showHidden = false) }
        enterDemoMode()

        rule.tapOnHome("shortcut:Movies")
        open("Mountain morning.mp4")
        rule.waitForTag("video_player")
        // The first subtitle shows from half a second to 3.5 seconds; the controls hide after 3.5.
        rule.waitForTag("subtitle", timeoutMs = 20_000)
        shot("17-video-player", settle = 300)
        rule.pressBack()
        rule.waitForTag("file:Mountain morning.mp4")
        rule.pressBack() // Home

        rule.tapOnHome("shortcut:Music")
        open("Morning walk.mp3")
        rule.waitForTag("audio_player")
        rule.waitForText("Morning walk", timeoutMs = 15_000)
        Thread.sleep(2000)
        // The time under the seek bar ticks on the test clock, which only moves when told to.
        rule.mainClock.advanceTimeBy(1000)
        shot("18-music-player", settle = 500)
        shell("cmd statusbar expand-notifications")
        Thread.sleep(2500)
        val shade = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(OUT, "19-music-notification.png").outputStream().use { shade.compress(Bitmap.CompressFormat.PNG, 100, it) }
        shell("cmd statusbar collapse")
        Thread.sleep(800)
        rule.onNodeWithTag("play_pause").performClick()
        rule.pressBack()
        rule.waitForTag("file:Morning walk.mp3")
        rule.pressBack() // Home

        rule.tapOnHome("shortcut:Documents")
        open("Mountain weekend.docx")
        rule.waitForTag("doc_blocks", timeoutMs = 20_000)
        shot("20-word-document", settle = 1500)
        rule.pressBack()
        open("Trip budget.xlsx")
        rule.waitForTag("sheet_grid", timeoutMs = 20_000)
        shot("21-spreadsheet")
        rule.pressBack()
        rule.waitForTag("file:Trip budget.xlsx")
    }
}
