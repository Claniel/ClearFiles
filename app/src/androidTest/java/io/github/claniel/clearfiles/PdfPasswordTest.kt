package io.github.claniel.clearfiles

import android.os.Build
import android.os.Environment
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** A PDF with the password 1234: a prompt on Android 15 and newer, a clear note before that. */
@RunWith(AndroidJUnit4::class)
class PdfPasswordTest {
    companion object {
        init {
            grantStorageAccess()
        }
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    private val root = File(downloads, "ClearFilesPdf-" + System.nanoTime().toString().takeLast(6))

    @Before fun setUp() {
        root.mkdirs()
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        File(root, "locked.pdf").outputStream().use { out -> assets.open("locked.pdf").use { it.copyTo(out) } }
    }

    @After fun tearDown() {
        root.deleteRecursively()
    }

    @Test fun lockedPdf() {
        rule.openFolderInDownloads(root.name, thenWaitFor = "file:locked.pdf")
        rule.onNodeWithTag("file:locked.pdf").performClick()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            rule.waitForTag("pdf_password_field", timeoutMs = 20_000)
            rule.onNodeWithTag("pdf_password_field").performTextInput("0000")
            rule.onNodeWithTag("pdf_password_open").performClick()
            rule.waitForText("Wrong password. Try again.", timeoutMs = 20_000)
            rule.onNodeWithTag("pdf_password_field").performTextReplacement("1234")
            rule.onNodeWithTag("pdf_password_open").performClick()
            rule.waitForTag("pdf_page_0", timeoutMs = 30_000)
        } else {
            rule.waitForText("Android versions before 15", timeoutMs = 20_000, substring = true)
        }
    }
}
