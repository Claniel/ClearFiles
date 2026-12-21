package io.github.claniel.clearfiles

import android.app.LocaleManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.os.LocaleList
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.AfterClass
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * A few screens in Bulgarian, to check that the translation fits. Uses the per app language
 * setting (Android 13 and newer) and the sample files, like [ScreenshotTest].
 */
@RunWith(AndroidJUnit4::class)
class BulgarianScreenshotTest {
    companion object {
        private val camera = File(Environment.getExternalStorageDirectory(), "DCIM/Camera")
        private val ready = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            File(camera, "IMG_20261214_103012.jpg").exists()

        private fun setAppLanguage(tags: String) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                LocaleList.forLanguageTags(tags)
        }

        init {
            grantStorageAccess()
            // Before the activity starts, so it opens in Bulgarian right away.
            if (ready) setAppLanguage("bg")
        }

        @JvmStatic @AfterClass fun backToEnglish() = setAppLanguage("")
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun shot(name: String) {
        rule.waitForIdle()
        Thread.sleep(1500)
        rule.waitForIdle()
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        ScreenshotTest.OUT.mkdirs()
        File(ScreenshotTest.OUT, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun captureBulgarianScreens() {
        assumeTrue("needs Android 13 and the sample files", ready)
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ClearFilesApplication
        app.settings.update { it.copy(mode = io.github.claniel.clearfiles.data.ViewMode.LIST) }

        rule.waitForTag("home")
        shot("bg-01-home")

        rule.onNodeWithTag("shortcut:Камера").performClick()
        rule.waitForTag("file:IMG_20261214_103012.jpg")
        rule.onNodeWithTag("file:IMG_20261215_181544.jpg").performTouchInput { longClick() }
        rule.onNodeWithTag("file:IMG_20261219_201107.jpg").performClick()
        rule.waitForTag("selection_title")
        shot("bg-02-select")
        rule.pressBack()

        rule.waitForTagGone("selection_title")
        rule.onNodeWithTag("view_menu").performClick()
        shot("bg-03-menu")
    }
}
