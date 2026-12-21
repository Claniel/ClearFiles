package io.github.claniel.clearfiles

import android.os.Environment
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Back retraces the user's own steps: after opening a shortcut from Home, back goes to Home,
 * not to the parent folder. Breadcrumbs still go to the real parent, and back after a
 * breadcrumb jump returns to the folder the user was in.
 */
@RunWith(AndroidJUnit4::class)
class BackNavigationTest {
    companion object {
        init {
            grantStorageAccess()
            // The shortcuts only show up for folders that exist; a fresh emulator may lack them.
            val storage = Environment.getExternalStorageDirectory()
            File(storage, "Pictures").mkdirs()
            File(storage, "DCIM/Camera").mkdirs()
        }
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    private val root = File(downloads, "ClearFilesBack-" + System.nanoTime().toString().takeLast(6))

    @Before fun setUp() {
        File(root, "Trips/2026").mkdirs()
        File(root, "Trips/2026/packing.txt").writeText("tent, stove, map")
    }

    @After fun tearDown() {
        root.deleteRecursively()
    }

    private fun waitForFolder(name: String) {
        rule.waitUntil(10_000) {
            rule.onAllNodes(hasTestTag("folder_title") and hasText(name)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun backToHome() {
        rule.pressBack()
        rule.waitForTag("home")
        rule.waitForTagGone("folder_title")
    }

    @Test fun backFromPicturesShortcutGoesHome() {
        rule.waitForTag("home")
        rule.onNodeWithTag("shortcut:Pictures").performClick()
        waitForFolder("Pictures")
        backToHome()
    }

    @Test fun backArrowInTheToolbarAlsoGoesHome() {
        rule.waitForTag("home")
        rule.onNodeWithTag("shortcut:Pictures").performClick()
        waitForFolder("Pictures")
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForTag("home")
    }

    @Test fun backFromCameraShortcutGoesHome() {
        rule.waitForTag("home")
        rule.onNodeWithTag("shortcut:Camera").performClick()
        waitForFolder("Camera")
        backToHome()
    }

    @Test fun backFromStorageCardGoesHome() {
        rule.waitForTag("home")
        rule.onNodeWithTag("volume:Internal storage").performClick()
        waitForFolder("Internal storage")
        backToHome()
    }

    @Test fun backRetracesTwoLevelsThenHome() {
        rule.openFolderInDownloads(root.name, thenWaitFor = "file:Trips")
        rule.onNodeWithTag("file:Trips").performClick()
        rule.waitForTag("file:2026")
        rule.onNodeWithTag("file:2026").performClick()
        rule.waitForTag("file:packing.txt")

        rule.pressBack()
        waitForFolder("Trips")
        rule.pressBack()
        waitForFolder(root.name)
        rule.pressBack()
        waitForFolder("Download")
        backToHome()
    }

    @Test fun backAfterBreadcrumbJumpReturnsToTheFolderBefore() {
        rule.openFolderInDownloads(root.name, thenWaitFor = "file:Trips")
        rule.onNodeWithTag("file:Trips").performClick()
        rule.waitForTag("file:2026")
        rule.onNodeWithTag("file:2026").performClick()
        rule.waitForTag("file:packing.txt")

        // The breadcrumb goes to the real parent folder...
        rule.onNode(hasText("Download") and hasClickAction()).performClick()
        waitForFolder("Download")
        rule.waitForTag("file:" + root.name)
        // ...and back returns to where the user was before the jump.
        rule.pressBack()
        waitForFolder("2026")
        rule.waitForTag("file:packing.txt")
        rule.pressBack()
        waitForFolder("Trips")
        rule.pressBack()
        waitForFolder(root.name)
        rule.pressBack()
        waitForFolder("Download")
        backToHome()
    }

    @Test fun backFromAFolderFoundInSearchShowsTheResultsAgain() {
        rule.openFolderInDownloads(root.name, thenWaitFor = "file:Trips")
        rule.onNodeWithContentDescription("Search").performClick()
        rule.onNodeWithTag("search_field").performTextInput("2026")
        rule.waitForTag("file:2026")
        rule.onNodeWithTag("file:2026").performClick()
        rule.waitForTag("file:packing.txt")

        rule.pressBack()
        rule.waitForTag("search_field")
        rule.waitForTag("file:2026")
        rule.pressBack() // closes the search
        rule.waitForTagGone("search_field")
        waitForFolder(root.name)
        rule.pressBack()
        waitForFolder("Download")
        backToHome()
    }

    @Test fun historySurvivesRotation() {
        rule.openFolderInDownloads(root.name, thenWaitFor = "file:Trips")
        rule.onNodeWithTag("file:Trips").performClick()
        rule.waitForTag("file:2026")
        rule.activityRule.scenario.recreate()
        waitForFolder("Trips")
        rule.pressBack()
        waitForFolder(root.name)
        rule.pressBack()
        waitForFolder("Download")
        backToHome()
    }
}
