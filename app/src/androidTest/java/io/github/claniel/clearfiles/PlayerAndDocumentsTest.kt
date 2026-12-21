package io.github.claniel.clearfiles

import android.os.Environment
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The built in players, the document reader and the text editor, with small files made for the
 * test: a short video with subtitles, two tagged songs, a Word document, a spreadsheet, an old
 * .doc file and a text file.
 */
@RunWith(AndroidJUnit4::class)
class PlayerAndDocumentsTest {
    companion object {
        init {
            grantStorageAccess()
        }
    }

    @get:Rule(order = 0) val hangWatch = HangWatch()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    private val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    private val root = File(downloads, "ClearFilesMedia-" + System.nanoTime().toString().takeLast(6))
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ClearFilesApplication

    private fun asset(name: String, to: File) {
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { input ->
            to.outputStream().use { input.copyTo(it) }
        }
    }

    @Before fun setUp() {
        root.mkdirs()
        asset("clip.mp4", File(root, "clip.mp4"))
        File(root, "clip.srt").writeText("1\n00:00:00,100 --> 00:00:03,900\nHello from the subtitles\n")
        File(root, "Songs").mkdirs()
        asset("song1.mp3", File(root, "Songs/1 first.mp3"))
        asset("song2.mp3", File(root, "Songs/2 second.mp3"))
        File(root, "letter.docx").writeBytes(docx())
        File(root, "money.xlsx").writeBytes(xlsx())
        // An old Word file starts with the OLE signature.
        File(root, "old.doc").writeBytes(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()) + ByteArray(504))
        File(root, "notes.txt").writeText("first line\nthe needle\nlast line with a needle\n")
        rescan(root.walkTopDown().filter { it.isFile }.toList())
    }

    @After fun tearDown() {
        // Leave nothing playing for the next test.
        stopMusic()
        root.deleteRecursively()
    }

    private fun stopMusic() {
        // Stops the music service in this process. (The shell's "media dispatch" can hang on
        // newer Android versions, so it is not used.)
        runCatching { app.stopService(android.content.Intent(app, io.github.claniel.clearfiles.media.PlaybackService::class.java)) }
    }

    private fun open(name: String) {
        rule.scrollListTo(name)
        rule.onNodeWithTag("file:$name").performClick()
    }

    @Test fun videoPlaysWithSubtitles() {
        rule.openFolderInDownloads(root.name, thenWaitFor = "file:clip.mp4")
        open("clip.mp4")
        rule.waitForTag("video_player")
        rule.waitForTag("subtitle", timeoutMs = 20_000)
        rule.onNodeWithText("Hello from the subtitles").assertIsDisplayed()
        assertTrue(!rule.exists("playback_problem"))
        rule.pressBack()
        rule.waitForTag("file:clip.mp4")
    }

    @Test fun musicPlaysTheFolderAndShowsTheTags() {
        rule.openFolderInDownloads(root.name, thenWaitFor = "file:Songs")
        rule.onNodeWithTag("file:Songs").performClick()
        open("1 first.mp3")
        rule.waitForTag("audio_player")
        rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("song_title") and hasText("First song")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasTestTag("song_artist") and hasText("Test band")).assertIsDisplayed()
        rule.onNodeWithTag("next").performClick()
        rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("song_title") and hasText("Second song")).fetchSemanticsNodes().isNotEmpty() }

        // The music has a media notification, so it keeps going outside the app.
        waitFor(15_000, "the media notification") {
            shell("dumpsys notification --noredact").contains("pkg=${app.packageName}")
        }
        rule.onNodeWithTag("play_pause").performClick()
    }

    @Test fun wordAndSpreadsheetOpenInTheReader() {
        rule.openFolderInDownloads(root.name, thenWaitFor = "file:letter.docx")
        open("letter.docx")
        rule.waitForTag("doc_blocks", timeoutMs = 15_000)
        rule.onNode(hasTestTag("doc_heading") and hasText("Dear friend")).assertIsDisplayed()
        rule.onNodeWithText("This is the body of the letter.").assertIsDisplayed()
        rule.onNodeWithTag("doc_table").assertIsDisplayed()
        rule.onNodeWithTag("open_with_other_app").assertIsDisplayed()
        rule.pressBack()

        open("money.xlsx")
        rule.waitForTag("sheet_grid", timeoutMs = 15_000)
        rule.onNodeWithText("Coffee").assertIsDisplayed()
        rule.onNodeWithText("3.5").assertIsDisplayed()
        rule.onNodeWithTag("sheet_tab:Notes").performClick()
        rule.waitForText("Paid in cash")
        rule.pressBack()

        open("old.doc")
        rule.waitForTag("doc_problem", timeoutMs = 15_000)
        rule.onNodeWithTag("problem_open_with").assertIsDisplayed()
    }

    @Test fun searchAndEditAText() {
        rule.openFolderInDownloads(root.name, thenWaitFor = "file:notes.txt")
        open("notes.txt")
        rule.waitForTag("text_lines")
        rule.onNodeWithTag("text_search").performClick()
        rule.onNodeWithTag("text_search_field").performTextInput("needle")
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("match_line")).fetchSemanticsNodes().size == 2 }
        rule.pressBack() // closes the search

        rule.onNodeWithTag("text_edit").performClick()
        rule.waitForTag("text_editor")
        rule.onNodeWithTag("text_editor").performTextReplacement("a new text\n")
        // Leaving with changes asks first; "Save" keeps them.
        rule.pressBack()
        rule.waitForTag("unsaved_dialog")
        rule.onNodeWithTag("unsaved_save").performClick()
        rule.waitForTagGone("text_editor")
        waitFor(5_000, "the saved file") { File(root, "notes.txt").readText() == "a new text\n" }

        // Changes that are thrown away leave the file alone.
        rule.onNodeWithTag("text_edit").performClick()
        rule.waitForTag("text_editor")
        rule.onNodeWithTag("text_editor").performTextReplacement("something else")
        rule.pressBack()
        rule.waitForTag("unsaved_dialog")
        rule.onNodeWithTag("unsaved_discard").performClick()
        rule.waitForTagGone("text_editor")
        assertEquals("a new text\n", File(root, "notes.txt").readText())
    }

    @Test fun privacyNoteCanBeHiddenAndStaysInAbout() {
        app.settings.update { it.copy(privacyNoteHidden = false) }
        try {
            rule.waitForTag("home")
            rule.onNodeWithTag("home").performScrollToNode(hasTestTag("privacy_note"))
            rule.onNodeWithTag("privacy_note_hide").performClick()
            rule.waitForTagGone("privacy_note")
            assertTrue(app.settings.settings.value.privacyNoteHidden)
            rule.onNodeWithTag("about").performClick()
            rule.waitForTag("about_text")
            rule.onNode(hasText("No ads, no tracking", substring = true)).assertIsDisplayed()
        } finally {
            app.settings.update { it.copy(privacyNoteHidden = false) }
        }
    }

    private fun zip(vararg parts: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { out ->
            for ((name, text) in parts) {
                out.putNextEntry(ZipEntry(name))
                out.write(text.toByteArray())
                out.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private val rels = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private val pkgRels = "http://schemas.openxmlformats.org/package/2006/relationships"

    private fun docx(): ByteArray {
        val w = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
        return zip(
            "_rels/.rels" to """<Relationships xmlns="$pkgRels"><Relationship Id="r1" Type="$rels/officeDocument" Target="word/document.xml"/></Relationships>""",
            "word/document.xml" to """<w:document $w><w:body>
                <w:p><w:pPr><w:outlineLvl w:val="0"/></w:pPr><w:r><w:t>Dear friend</w:t></w:r></w:p>
                <w:p><w:r><w:t>This is the body of the letter.</w:t></w:r></w:p>
                <w:tbl><w:tr><w:tc><w:p><w:r><w:t>Day</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Plan</w:t></w:r></w:p></w:tc></w:tr>
                <w:tr><w:tc><w:p><w:r><w:t>Monday</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Walk</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
                </w:body></w:document>""",
        )
    }

    private fun xlsx(): ByteArray {
        val s = "xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\""
        return zip(
            "_rels/.rels" to """<Relationships xmlns="$pkgRels"><Relationship Id="r1" Type="$rels/officeDocument" Target="xl/workbook.xml"/></Relationships>""",
            "xl/workbook.xml" to """<workbook $s xmlns:r="$rels"><sheets><sheet name="Costs" sheetId="1" r:id="rId1"/><sheet name="Notes" sheetId="2" r:id="rId2"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships xmlns="$pkgRels">
                <Relationship Id="rId1" Type="$rels/worksheet" Target="worksheets/sheet1.xml"/>
                <Relationship Id="rId2" Type="$rels/worksheet" Target="worksheets/sheet2.xml"/></Relationships>""",
            "xl/worksheets/sheet1.xml" to """<worksheet $s><sheetData>
                <row r="1"><c r="A1" t="inlineStr"><is><t>Coffee</t></is></c><c r="B1"><v>3.5</v></c></row>
                </sheetData></worksheet>""",
            "xl/worksheets/sheet2.xml" to """<worksheet $s><sheetData>
                <row r="1"><c r="A1" t="inlineStr"><is><t>Paid in cash</t></is></c></row>
                </sheetData></worksheet>""",
        )
    }
}
