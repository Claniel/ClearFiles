package io.github.claniel.clearfiles.core.docs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/**
 * Reads the sample documents in testdata/sample-storage/Documents. They were saved by common
 * office libraries, not built by hand, so they look like the files people really have.
 */
class SampleDocumentsTest {
    private val xml = XmlParserFactory { org.kxml2.io.KXmlParser() }
    private val dir = listOf("../testdata/sample-storage/Documents", "testdata/sample-storage/Documents")
        .map(::File).first { it.isDirectory }

    private fun read(name: String) = DocumentReader.read(File(dir, name), xml, locale = Locale.US)

    @Test fun `word document`() {
        val doc = read("Mountain weekend.docx") as DocContent.Text
        val paragraphs = doc.blocks.filterIsInstance<DocBlock.Paragraph>()
        val title = paragraphs.first()
        assertEquals("Weekend in the mountains", title.text)
        assertEquals(1, title.heading)
        assertTrue(paragraphs.any { it.text == "Packing list" && it.heading in 1..2 })
        val intro = paragraphs.first { it.text.startsWith("We leave on") }
        assertTrue(intro.runs.any { it.bold && it.text == "Friday at 7:30" })
        assertTrue(intro.runs.any { it.italic && it.text == "two hours" })
        val bullets = paragraphs.filter { it.listLevel >= 0 && it.marker == "\u2022" }
        assertEquals(4, bullets.size)
        val numbered = paragraphs.filter { it.listLevel >= 0 && it.marker != "\u2022" }
        assertEquals(listOf("1.", "2.", "3.", "4."), numbered.map { it.marker })
        val table = doc.blocks.filterIsInstance<DocBlock.Table>().single()
        assertEquals(listOf("Item", "Who", "Done"), table.rows.first())
        assertEquals(listOf("Map", "Sam", "Yes"), table.rows.last())
        val picture = doc.blocks.filterIsInstance<DocBlock.Image>().single()
        val bytes = DocumentReader.readPicture(File(dir, "Mountain weekend.docx"), picture.entry)
        assertTrue(bytes != null && bytes.size > 1000)
    }

    @Test fun `spreadsheet`() {
        val book = read("Trip budget.xlsx") as DocContent.Workbook
        assertEquals(listOf("Budget", "People"), book.sheets.map { it.name })
        val budget = book.sheets[0].rows
        assertEquals(listOf("Item", "Date", "Price", "Share"), budget[0])
        assertEquals(listOf("Fuel", "2026-12-18", "64.50 EUR", "25%"), budget[1])
        assertEquals(listOf("Total", "", "365.60 EUR", "100%"), budget.last())
        val people = book.sheets[1].rows
        assertEquals(listOf("Sam", "48.80", "72.30"), people.last())
    }

    @Test fun `presentation`() {
        val doc = read("Trip slides.pptx") as DocContent.Text
        assertEquals(3, doc.blocks.count { it is DocBlock.SlideStart })
        val text = doc.blocks.filterIsInstance<DocBlock.Paragraph>().map { it.text }
        assertTrue(text.containsAll(listOf("Our mountain weekend", "Highlights", "Lunch by the lake", "The forest trail")))
        assertEquals(1, doc.blocks.count { it is DocBlock.Image })
    }

    @Test fun `csv file`() {
        val book = read("Contacts.csv") as DocContent.Workbook
        val rows = book.sheets.single().rows
        assertEquals(listOf("Name", "Phone", "City"), rows.first())
        assertEquals(4, rows.size)
        assertEquals("Leeds", rows.last()[2])
    }
}
