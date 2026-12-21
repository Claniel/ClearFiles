package io.github.claniel.clearfiles.core.docs

import io.github.claniel.clearfiles.core.ZipLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Small hand built documents in each format, plus hostile ones: an XXE document, a
 * "billion laughs" document, a part over the size limit and a zip bomb.
 */
class DocumentReaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private val xml = XmlParserFactory { org.kxml2.io.KXmlParser() }

    private fun zip(name: String, vararg parts: Pair<String, Any>): File {
        val file = tmp.newFile(name)
        ZipOutputStream(file.outputStream()).use { out ->
            for ((path, content) in parts) {
                out.putNextEntry(ZipEntry(path))
                out.write(if (content is ByteArray) content else content.toString().toByteArray())
                out.closeEntry()
            }
        }
        return file
    }

    private fun read(file: File, limits: DocLimits = DocLimits()) = DocumentReader.read(file, xml, limits, Locale.US)

    private fun problem(file: File, limits: DocLimits = DocLimits()): DocProblem {
        try {
            read(file, limits)
        } catch (e: DocException) {
            return e.problem
        }
        fail("expected the document to be refused")
        throw AssertionError()
    }

    private fun DocContent.paragraphs() = (this as DocContent.Text).blocks.filterIsInstance<DocBlock.Paragraph>()

    // Word

    private val w = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" " +
        "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" " +
        "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" " +
        "xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\""

    private val rootRels = """<?xml version="1.0" encoding="UTF-8"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
          <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
        </Relationships>"""

    private val docRels = """<?xml version="1.0" encoding="UTF-8"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
          <Relationship Id="rIdS" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
          <Relationship Id="rIdN" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering" Target="numbering.xml"/>
          <Relationship Id="rIdP" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/image1.png"/>
          <Relationship Id="rIdW" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="http://example.com/x.png" TargetMode="External"/>
        </Relationships>"""

    private val styles = """<?xml version="1.0" encoding="UTF-8"?>
        <w:styles $w>
          <w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/></w:style>
          <w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/></w:style>
          <w:style w:type="paragraph" w:styleId="MyTitle"><w:name w:val="Title"/></w:style>
        </w:styles>"""

    private val numbering = """<?xml version="1.0" encoding="UTF-8"?>
        <w:numbering $w>
          <w:abstractNum w:abstractNumId="0"><w:lvl w:ilvl="0"><w:numFmt w:val="bullet"/><w:lvlText w:val="o"/></w:lvl></w:abstractNum>
          <w:abstractNum w:abstractNumId="1"><w:lvl w:ilvl="0"><w:start w:val="1"/><w:numFmt w:val="decimal"/><w:lvlText w:val="%1."/></w:lvl>
            <w:lvl w:ilvl="1"><w:start w:val="1"/><w:numFmt w:val="lowerLetter"/><w:lvlText w:val="%2)"/></w:lvl></w:abstractNum>
          <w:num w:numId="1"><w:abstractNumId w:val="0"/></w:num>
          <w:num w:numId="2"><w:abstractNumId w:val="1"/></w:num>
        </w:numbering>"""

    private fun docx(body: String, name: String = "test.docx", vararg extra: Pair<String, Any>) = zip(
        name,
        "_rels/.rels" to rootRels,
        "word/_rels/document.xml.rels" to docRels,
        "word/styles.xml" to styles,
        "word/numbering.xml" to numbering,
        "word/document.xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document $w><w:body>$body<w:sectPr/></w:body></w:document>""",
        *extra,
    )

    private fun p(text: String, props: String = "", runProps: String = "") =
        "<w:p><w:pPr>$props</w:pPr><w:r><w:rPr>$runProps</w:rPr><w:t xml:space=\"preserve\">$text</w:t></w:r></w:p>"

    @Test fun `docx headings, formatting, lists, tables and pictures`() {
        val body = p("Trip plan", "<w:pStyle w:val=\"MyTitle\"/>") +
            p("Day one", "<w:pStyle w:val=\"Heading1\"/>") +
            "<w:p><w:r><w:t xml:space=\"preserve\">Pack </w:t></w:r><w:r><w:rPr><w:b/></w:rPr><w:t>the tent</w:t></w:r>" +
            "<w:r><w:rPr><w:i/><w:u w:val=\"single\"/></w:rPr><w:t xml:space=\"preserve\"> today</w:t></w:r>" +
            "<w:r><w:rPr><w:b w:val=\"0\"/></w:rPr><w:t>.</w:t></w:r></w:p>" +
            p("Water", "<w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"1\"/></w:numPr>") +
            p("First", "<w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"2\"/></w:numPr>") +
            p("Inner", "<w:numPr><w:ilvl w:val=\"1\"/><w:numId w:val=\"2\"/></w:numPr>") +
            p("Second", "<w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"2\"/></w:numPr>") +
            "<w:tbl><w:tblPr/><w:tblGrid/><w:tr><w:tc><w:p><w:r><w:t>Item</w:t></w:r></w:p></w:tc>" +
            "<w:tc><w:p><w:r><w:t>Count</w:t></w:r></w:p></w:tc></w:tr>" +
            "<w:tr><w:tc><w:p><w:r><w:t>Tent</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>1</w:t></w:r></w:p></w:tc></w:tr></w:tbl>" +
            "<w:p><w:r><w:drawing><wp:inline><a:graphic><a:graphicData><a:blip r:embed=\"rIdP\"/></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>" +
            "<w:p><w:r><w:drawing><a:blip r:embed=\"rIdW\"/></w:drawing></w:r></w:p>" +
            "<w:p><w:del><w:r><w:delText>removed</w:delText></w:r></w:del></w:p>"
        val doc = read(docx(body, "test.docx", "word/media/image1.png" to PNG)) as DocContent.Text
        val paragraphs = doc.blocks.filterIsInstance<DocBlock.Paragraph>()
        assertEquals("Trip plan", paragraphs[0].text)
        assertEquals(1, paragraphs[0].heading)
        assertEquals(1, paragraphs[1].heading)

        val runs = paragraphs[2].runs
        assertEquals("Pack the tent today.", paragraphs[2].text)
        assertEquals(TextRun("Pack "), runs[0])
        assertEquals(TextRun("the tent", bold = true), runs[1])
        assertEquals(TextRun(" today", italic = true, underline = true), runs[2])

        val items = paragraphs.filter { it.listLevel >= 0 }
        assertEquals(listOf("\u2022", "1.", "a)", "2."), items.map { it.marker })
        assertEquals(listOf(0, 0, 1, 0), items.map { it.listLevel })

        val table = doc.blocks.filterIsInstance<DocBlock.Table>().single()
        assertEquals(listOf(listOf("Item", "Count"), listOf("Tent", "1")), table.rows)

        // The embedded picture is there; the linked one on the web is not.
        assertEquals(listOf(DocBlock.Image("word/media/image1.png")), doc.blocks.filterIsInstance<DocBlock.Image>())
        assertFalse(paragraphs.any { it.text.contains("removed") })
        assertNotNull(DocumentReader.readPicture(docx(body, "again.docx", "word/media/image1.png" to PNG), "word/media/image1.png"))
    }

    @Test fun `a DOCTYPE is refused, so XXE can't read files`() {
        val secret = tmp.newFile("secret.txt").apply { writeText("password") }
        val evil = zip(
            "evil.docx",
            "_rels/.rels" to rootRels,
            "word/document.xml" to """<?xml version="1.0"?>
                <!DOCTYPE d [<!ENTITY xxe SYSTEM "file://${secret.absolutePath}">]>
                <w:document $w><w:body><w:p><w:r><w:t>&xxe;</w:t></w:r></w:p></w:body></w:document>""",
        )
        assertEquals(DocProblem.UNSAFE, problem(evil))
    }

    @Test fun `billion laughs is refused before any entity is expanded`() {
        val entities = (1..9).joinToString("") { i -> "<!ENTITY l$i \"" + "&l${i - 1};".repeat(10) + "\">" }
        val evil = zip(
            "laughs.xlsx",
            "xl/workbook.xml" to """<?xml version="1.0"?><!DOCTYPE w [<!ENTITY l0 "ha">$entities]>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheets/>&l9;</workbook>""",
        )
        assertEquals(DocProblem.UNSAFE, problem(evil))
    }

    @Test fun `a part over the size limit is refused`() {
        val big = docx(p("x".repeat(50_000)), "big.docx")
        assertEquals(DocProblem.TOO_BIG, problem(big, DocLimits(maxPartBytes = 20_000)))
    }

    @Test fun `a zip bomb is stopped by the compression ratio`() {
        val bomb = docx(p(" ".repeat(3_000_000)), "bomb.docx")
        val limits = DocLimits(zip = ZipLimits(maxRatio = 100, ratioFloorBytes = 100_000))
        assertEquals(DocProblem.TOO_BIG, problem(bomb, limits))
    }

    @Test fun `too many entries is refused like in ZIP files`() {
        val parts = (1..30).map { "word/media/x$it.png" to PNG }.toTypedArray()
        val crowded = docx(p("hi"), "crowded.docx", *parts)
        assertEquals(DocProblem.TOO_BIG, problem(crowded, DocLimits(zip = ZipLimits(maxEntries = 20))))
    }

    @Test fun `a long document is cut, not refused`() {
        val body = (1..50).joinToString("") { p("Line $it") }
        val doc = read(docx(body, "long.docx"), DocLimits(maxBlocks = 10)) as DocContent.Text
        assertTrue(doc.truncated)
        assertEquals(10, doc.blocks.size)
    }

    @Test fun `headings without a styles part`() {
        val file = zip(
            "bare.docx",
            "_rels/.rels" to rootRels,
            "word/document.xml" to """<w:document $w><w:body>
                <w:p><w:pPr><w:pStyle w:val="Heading2"/></w:pPr><w:r><w:t>Two</w:t></w:r></w:p>
                <w:p><w:pPr><w:outlineLvl w:val="0"/></w:pPr><w:r><w:t>One</w:t></w:r></w:p>
                <w:p><w:pPr><w:pStyle w:val="Quote"/></w:pPr><w:r><w:t>Body</w:t></w:r></w:p>
                </w:body></w:document>""",
        )
        val blocks = (DocumentReader.read(file, xml) as DocContent.Text).blocks.filterIsInstance<DocBlock.Paragraph>()
        assertEquals(listOf("Two" to 2, "One" to 1, "Body" to 0), blocks.map { it.text to it.heading })
    }

    @Test fun `old, protected and broken files say why`() {
        assertEquals(DocProblem.NOT_SUPPORTED, problem(tmp.newFile("old.doc").apply { writeBytes(OLE) }))
        assertEquals(DocProblem.NOT_SUPPORTED, problem(tmp.newFile("old.xls").apply { writeBytes(OLE) }))
        assertEquals(DocProblem.NOT_SUPPORTED, problem(tmp.newFile("old.ppt").apply { writeBytes(OLE) }))
        assertEquals(DocProblem.PROTECTED, problem(tmp.newFile("locked.docx").apply { writeBytes(OLE) }))
        assertEquals(DocProblem.DAMAGED, problem(tmp.newFile("broken.xlsx").apply { writeText("not a zip at all") }))
        assertEquals(DocProblem.DAMAGED, problem(zip("empty.docx", "readme.txt" to "hello")))
        val badXml = zip("bad.docx", "_rels/.rels" to rootRels, "word/document.xml" to "<w:document $w><w:body><w:p>")
        assertEquals(DocProblem.DAMAGED, problem(badXml))
    }

    // Excel

    private val s = "xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" " +
        "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""

    @Test fun `xlsx sheets, shared strings, numbers, dates and cached formula values`() {
        val file = zip(
            "book.xlsx",
            "_rels/.rels" to rootRels.replace("word/document.xml", "xl/workbook.xml"),
            "xl/workbook.xml" to """<workbook $s><workbookPr/><sheets>
                <sheet name="Costs" sheetId="1" r:id="rId1"/><sheet name="Notes" sheetId="2" r:id="rId2"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="/xl/worksheets/sheet2.xml"/>
                <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/>
                <Relationship Id="rId4" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
                </Relationships>""",
            "xl/sharedStrings.xml" to """<sst $s><si><t>Item</t></si><si><t>Price</t></si>
                <si><r><t>Tent </t></r><r><rPr><b/></rPr><t>big</t></r><rPh><t>x</t></rPh></si></sst>""",
            "xl/styles.xml" to """<styleSheet $s><numFmts><numFmt numFmtId="164" formatCode="#,##0.00 &quot;EUR&quot;"/></numFmts>
                <cellStyleXfs><xf numFmtId="0"/></cellStyleXfs>
                <cellXfs><xf numFmtId="0"/><xf numFmtId="14"/><xf numFmtId="10"/><xf numFmtId="164"/></cellXfs></styleSheet>""",
            "xl/worksheets/sheet1.xml" to """<worksheet $s><sheetData>
                <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row>
                <row r="2"><c r="A2" t="s"><v>2</v></c><c r="B2" s="3"><v>1234.5</v></c><c r="C2" s="1"><v>45000</v></c></row>
                <row r="4"><c r="A4" t="inlineStr"><is><t>Total</t></is></c><c r="B4" s="3"><f>SUM(B2:B3)</f><v>1234.5</v></c>
                  <c r="C4" s="2"><v>0.256</v></c><c r="D4" t="b"><v>1</v></c><c r="E4"><v>0.30000000000000004</v></c>
                  <c r="F4" t="str"><f>A1&amp;"!"</f><v>Item!</v></c><c r="G4" t="e"><v>#DIV/0!</v></c></row>
                </sheetData></worksheet>""",
            "xl/worksheets/sheet2.xml" to """<worksheet $s><sheetData><row r="1"><c r="B1" t="inlineStr"><is><t>Bring a map</t></is></c></row></sheetData></worksheet>""",
        )
        val book = read(file) as DocContent.Workbook
        assertEquals(listOf("Costs", "Notes"), book.sheets.map { it.name })
        val rows = book.sheets[0].rows
        assertEquals(listOf("Item", "Price"), rows[0])
        assertEquals(listOf("Tent big", "1,234.50 EUR", "2023-03-15"), rows[1])
        assertEquals(emptyList<String>(), rows[2])
        assertEquals(listOf("Total", "1,234.50 EUR", "25.60%", "TRUE", "0.3", "Item!", "#DIV/0!"), rows[3])
        assertEquals(listOf("", "Bring a map"), book.sheets[1].rows[0])
        assertEquals(7, book.sheets[0].columnCount)
    }

    @Test fun `a sheet over the cell limits is cut`() {
        val cells = (1..30).joinToString("") { r -> "<row r=\"$r\"><c r=\"A$r\"><v>$r</v></c></row>" }
        val file = zip(
            "many.xlsx",
            "xl/workbook.xml" to """<workbook $s><sheets><sheet name="S" r:id="rId1"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="x/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""",
            "xl/worksheets/sheet1.xml" to "<worksheet $s><sheetData>$cells</sheetData></worksheet>",
        )
        val sheet = (read(file, DocLimits(maxRows = 10)) as DocContent.Workbook).sheets.single()
        assertTrue(sheet.truncated)
        assertEquals(10, sheet.rows.size)
    }

    // OpenDocument

    private val odf = "xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\" " +
        "xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\" " +
        "xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\" " +
        "xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\" " +
        "xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\" " +
        "xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\" " +
        "xmlns:presentation=\"urn:oasis:names:tc:opendocument:xmlns:presentation:1.0\" " +
        "xmlns:xlink=\"http://www.w3.org/1999/xlink\""

    @Test fun `odt headings, styled spans, lists, tables and pictures`() {
        val file = zip(
            "notes.odt",
            "mimetype" to "application/vnd.oasis.opendocument.text",
            "META-INF/manifest.xml" to "<manifest/>",
            "content.xml" to """<office:document-content $odf>
                <office:automatic-styles>
                  <style:style style:name="T1" style:family="text"><style:text-properties fo:font-weight="bold"/></style:style>
                  <style:style style:name="T2" style:family="text"><style:text-properties fo:font-style="italic" style:text-underline-style="solid"/></style:style>
                  <text:list-style style:name="L1"><text:list-level-style-number text:level="1" style:num-format="1"/></text:list-style>
                </office:automatic-styles>
                <office:body><office:text>
                  <text:sequence-decls><text:sequence-decl text:name="Figure"/></text:sequence-decls>
                  <text:h text:outline-level="2">Packing</text:h>
                  <text:p>Take <text:span text:style-name="T1">the tent</text:span><text:s text:c="2"/><text:span text:style-name="T2">and</text:span> go.</text:p>
                  <text:list text:style-name="L1"><text:list-item><text:p>One</text:p></text:list-item><text:list-item><text:p>Two</text:p>
                    <text:list><text:list-item><text:p>Inside</text:p></text:list-item></text:list></text:list-item></text:list>
                  <text:list><text:list-item><text:p>Dot</text:p></text:list-item></text:list>
                  <table:table table:name="T"><table:table-column table:number-columns-repeated="2"/>
                    <table:table-row><table:table-cell><text:p>A</text:p></table:table-cell><table:table-cell><text:p>B</text:p></table:table-cell></table:table-row>
                  </table:table>
                  <text:p><draw:frame><draw:image xlink:href="Pictures/p.png"/></draw:frame></text:p>
                  <text:p><text:note><text:note-body><text:p>footnote</text:p></text:note-body></text:note></text:p>
                </office:text></office:body></office:document-content>""",
            "Pictures/p.png" to PNG,
        )
        val doc = read(file) as DocContent.Text
        val paragraphs = doc.paragraphs()
        assertEquals("Packing", paragraphs[0].text)
        assertEquals(2, paragraphs[0].heading)
        assertEquals("Take the tent  and go.", paragraphs[1].text)
        assertEquals(TextRun("the tent", bold = true), paragraphs[1].runs[1])
        assertEquals(TextRun("and", italic = true, underline = true), paragraphs[1].runs[3])
        val items = paragraphs.filter { it.listLevel >= 0 }
        assertEquals(listOf("One", "Two", "Inside", "Dot"), items.map { it.text })
        assertEquals(listOf("1.", "2.", "\u2022", "\u2022"), items.map { it.marker })
        assertEquals(listOf(0, 0, 1, 0), items.map { it.listLevel })
        assertEquals(listOf(listOf("A", "B")), doc.blocks.filterIsInstance<DocBlock.Table>().single().rows)
        assertEquals(listOf(DocBlock.Image("Pictures/p.png")), doc.blocks.filterIsInstance<DocBlock.Image>())
        assertFalse(paragraphs.any { it.text.contains("footnote") })
    }

    @Test fun `ods sheets with repeated rows and columns`() {
        val file = zip(
            "plan.ods",
            "content.xml" to """<office:document-content $odf><office:body><office:spreadsheet>
                <table:table table:name="Budget">
                  <table:table-column table:number-columns-repeated="1024"/>
                  <table:table-row><table:table-cell office:value-type="string"><text:p>Food</text:p></table:table-cell>
                    <table:table-cell office:value-type="float" office:value="12.5"><text:p>12,50</text:p></table:table-cell>
                    <table:table-cell table:number-columns-repeated="1022"/></table:table-row>
                  <table:table-row table:number-rows-repeated="2"><table:table-cell table:number-columns-repeated="1024"/></table:table-row>
                  <table:table-row><table:table-cell table:number-columns-repeated="2"><text:p>x</text:p></table:table-cell></table:table-row>
                  <table:table-row table:number-rows-repeated="1048570"><table:table-cell table:number-columns-repeated="1024"/></table:table-row>
                </table:table>
                <table:table table:name="Empty"/>
                </office:spreadsheet></office:body></office:document-content>""",
        )
        val book = read(file) as DocContent.Workbook
        assertEquals(listOf("Budget", "Empty"), book.sheets.map { it.name })
        val rows = book.sheets[0].rows
        assertEquals(listOf(listOf("Food", "12,50"), emptyList(), emptyList(), listOf("x", "x")), rows)
        assertFalse(book.sheets[0].truncated)
    }

    @Test fun `password protected OpenDocument files say so`() {
        val file = zip(
            "secret.odt",
            "META-INF/manifest.xml" to "<manifest><file-entry><encryption-data/></file-entry></manifest>",
            "content.xml" to "garbled",
        )
        assertEquals(DocProblem.PROTECTED, problem(file))
    }

    // Presentations

    @Test fun `pptx slides in order with titles, bullets, tables and pictures`() {
        val p = "xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" " +
            "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" " +
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""
        fun slide(title: String, body: String) = """<p:sld $p><p:cSld><p:spTree>
            <p:sp><p:nvSpPr><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr><p:txBody><a:p><a:r><a:t>$title</a:t></a:r></a:p></p:txBody></p:sp>
            $body</p:spTree></p:cSld></p:sld>"""
        val file = zip(
            "talk.pptx",
            "_rels/.rels" to rootRels.replace("word/document.xml", "ppt/presentation.xml"),
            "ppt/presentation.xml" to "<p:presentation $p><p:sldIdLst><p:sldId id=\"257\" r:id=\"rId8\"/><p:sldId id=\"256\" r:id=\"rId7\"/></p:sldIdLst></p:presentation>",
            "ppt/_rels/presentation.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId7" Type="x/slide" Target="slides/slide2.xml"/><Relationship Id="rId8" Type="x/slide" Target="slides/slide1.xml"/></Relationships>""",
            "ppt/slides/slide1.xml" to slide(
                "Welcome",
                "<p:sp><p:txBody><a:p><a:pPr><a:buChar char=\"x\"/></a:pPr><a:r><a:rPr b=\"1\"/><a:t>Bold point</a:t></a:r></a:p></p:txBody></p:sp>" +
                    "<p:pic><p:blipFill><a:blip r:embed=\"rId2\"/></p:blipFill></p:pic>",
            ),
            "ppt/slides/_rels/slide1.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId2" Type="x/image" Target="../media/image1.png"/></Relationships>""",
            "ppt/slides/slide2.xml" to slide(
                "Numbers",
                "<p:graphicFrame><a:graphic><a:graphicData><a:tbl><a:tr><a:tc><a:txBody><a:p><a:r><a:t>1</a:t></a:r></a:p></a:txBody></a:tc>" +
                    "<a:tc><a:txBody><a:p><a:r><a:t>2</a:t></a:r></a:p></a:txBody></a:tc></a:tr></a:tbl></a:graphicData></a:graphic></p:graphicFrame>",
            ),
            "ppt/media/image1.png" to PNG,
        )
        val doc = read(file) as DocContent.Text
        val b = doc.blocks
        assertEquals(DocBlock.SlideStart(1), b[0])
        assertEquals(DocBlock.Paragraph(listOf(TextRun("Welcome")), heading = 1), b[1])
        assertEquals(DocBlock.Paragraph(listOf(TextRun("Bold point", bold = true)), 0, 0, "\u2022"), b[2])
        assertEquals(DocBlock.Image("ppt/media/image1.png"), b[3])
        assertEquals(DocBlock.SlideStart(2), b[4])
        assertEquals("Numbers", (b[5] as DocBlock.Paragraph).text)
        assertEquals(DocBlock.Table(listOf(listOf("1", "2"))), b[6])
    }

    @Test fun `odp slides with title frames`() {
        val file = zip(
            "talk.odp",
            "content.xml" to """<office:document-content $odf><office:body><office:presentation>
                <draw:page draw:name="One"><draw:frame presentation:class="title"><draw:text-box><text:p>Hello</text:p></draw:text-box></draw:frame>
                  <draw:frame presentation:class="outline"><draw:text-box><text:list><text:list-item><text:p>Point</text:p></text:list-item></text:list></draw:text-box></draw:frame>
                  <presentation:notes><draw:frame><draw:text-box><text:p>speaker notes</text:p></draw:text-box></draw:frame></presentation:notes></draw:page>
                <draw:page draw:name="Two"><draw:frame><draw:image xlink:href="Pictures/a.png"/></draw:frame></draw:page>
                </office:presentation></office:body></office:document-content>""",
        )
        val b = (read(file) as DocContent.Text).blocks
        assertEquals(DocBlock.SlideStart(1), b[0])
        assertEquals(DocBlock.Paragraph(listOf(TextRun("Hello")), heading = 1), b[1])
        assertEquals("Point", (b[2] as DocBlock.Paragraph).text)
        assertEquals(DocBlock.SlideStart(2), b[3])
        assertEquals(DocBlock.Image("Pictures/a.png"), b[4])
        assertEquals(5, b.size)
    }

    // CSV

    @Test fun `csv with quotes, semicolons and line breaks in fields`() {
        val comma = tmp.newFile("list.csv").apply { writeText("\uFEFFname,note\r\n\"Smith, Ann\",\"said \"\"hi\"\"\nthen left\"\r\nBob,\n") }
        assertEquals(
            listOf(listOf("name", "note"), listOf("Smith, Ann", "said \"hi\"\nthen left"), listOf("Bob")),
            (read(comma) as DocContent.Workbook).sheets.single().rows,
        )
        val semicolon = tmp.newFile("eu.csv").apply { writeText("a;b;c\n1,5;2;3\n") }
        assertEquals(listOf(listOf("a", "b", "c"), listOf("1,5", "2", "3")), (read(semicolon) as DocContent.Workbook).sheets.single().rows)
        val tabs = tmp.newFile("t.tsv").apply { writeText("x\ty\n1\t2") }
        assertEquals(listOf(listOf("x", "y"), listOf("1", "2")), (read(tabs) as DocContent.Workbook).sheets.single().rows)
    }

    // Formats

    @Test fun `cell formats`() {
        val us = Locale.US
        assertEquals("0.3", CellFormat.general(0.1 + 0.2, us))
        assertEquals("42", CellFormat.general(42.0, us))
        assertEquals("3", CellFormat.format(2.5, 1, null, false, us))
        assertEquals("1,234.50", CellFormat.format(1234.5, 4, null, false, us))
        assertEquals("1.234,50", CellFormat.format(1234.5, 4, null, false, Locale.GERMANY))
        assertEquals("26%", CellFormat.format(0.256, 9, null, false, us))
        assertEquals("2023-03-15", CellFormat.format(45000.0, 14, null, false, us))
        assertEquals("2023-03-15 12:00", CellFormat.format(45000.5, 22, null, false, us))
        assertEquals("18:30", CellFormat.format(0.770833333, 165, "h:mm", false, us))
        assertEquals("1900-01-01", CellFormat.format(1.0, 14, null, false, us))
        assertEquals("1904-01-02", CellFormat.format(1.0, 14, null, true, us))
        assertEquals("\$1,234.50", CellFormat.format(1234.5, 164, "\"\$\"#,##0.00", false, us))
        assertEquals("-\$5.00", CellFormat.format(-5.0, 164, "\$0.00", false, us))
        assertEquals("\u20ac 1.234,50", CellFormat.format(1234.5, 164, "[\$\u20ac-407] #,##0.00", false, Locale.GERMANY))
        assertEquals("\$1,234.50", CellFormat.format(1234.5, 44, "_(\"\$\"* #,##0.00_)", false, us))
        assertEquals("12 days", CellFormat.format(12.0, 164, "0 \"days\"", false, us))
        assertTrue(CellFormat.isDateFormat("[\$-409]mmmm d, yyyy"))
        assertFalse(CellFormat.isDateFormat("#,##0.00 \"days\""))
        assertEquals(listOf("A", "Z", "AA", "ZZ", "AAA"), listOf(0, 25, 26, 701, 702).map(::columnName))
        assertEquals(11 to 1, parseCellRef("B12"))
    }

    private companion object {
        /** A real 1 by 1 PNG picture. */
        val PNG: ByteArray = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==",
        )

        /** The start of an old Office file (OLE compound document). */
        val OLE: ByteArray = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()) +
            ByteArray(504)
    }
}
