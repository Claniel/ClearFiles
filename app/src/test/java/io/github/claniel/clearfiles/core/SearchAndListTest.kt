package io.github.claniel.clearfiles.core

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SearchAndListTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `matcher plain text and wildcards`() {
        assertTrue(NameMatcher("holiday").matches("Summer HOLIDAY 2026.jpg"))
        assertFalse(NameMatcher("holiday").matches("work.pdf"))
        assertTrue(NameMatcher("*.pdf").matches("Ticket.PDF"))
        assertFalse(NameMatcher("*.pdf").matches("pdf-notes.txt"))
        assertTrue(NameMatcher("IMG_20??").matches("IMG_2026"))
        assertFalse(NameMatcher("IMG_20??").matches("IMG_202"))
        assertTrue(NameMatcher("a+b(1)").matches("x a+b(1) y"))
        assertFalse(NameMatcher("  ").matches("anything"))
    }

    @Test fun `search walks the tree, closest first, skipping hidden`() = runTest {
        tmp.file("Docs/Deep/Deeper/report-old.pdf")
        tmp.file("Docs/report.pdf")
        tmp.file("report.txt")
        tmp.file(".secret/report.pdf")
        tmp.file("Docs/.report-hidden.pdf")
        val found = mutableListOf<String>()
        val limited = searchTree(tmp.root, "report", includeHidden = false) { found += it.relativeTo(tmp.root).path }
        assertFalse(limited)
        assertEquals(listOf("report.txt", "Docs/report.pdf", "Docs/Deep/Deeper/report-old.pdf"), found)

        val all = mutableListOf<String>()
        searchTree(tmp.root, "*.pdf", includeHidden = true) { all += it.name }
        assertEquals(setOf("report-old.pdf", "report.pdf", ".report-hidden.pdf"), all.toSet())
        assertEquals(4, all.size)
    }

    @Test fun `search stops at the limit`() = runTest {
        (1..30).forEach { tmp.file("many/file$it.txt") }
        val found = mutableListOf<File>()
        val limited = searchTree(tmp.root, "file", includeHidden = false, limit = 10) { found += it }
        assertTrue(limited)
        assertEquals(10, found.size)
    }

    @Test fun `listing hides dot files unless asked and counts folder contents`() {
        tmp.file("a.txt")
        tmp.file(".hidden")
        tmp.file("Folder/one")
        tmp.file("Folder/two")
        tmp.file("Folder/.three")
        val plain = FileLister.list(tmp.root, showHidden = false)!!
        assertEquals(setOf("a.txt", "Folder"), plain.map { it.name }.toSet())
        assertEquals(2, plain.first { it.name == "Folder" }.childCount)
        val all = FileLister.list(tmp.root, showHidden = true)!!
        assertEquals(3, all.size)
        assertEquals(3, all.first { it.name == "Folder" }.childCount)
        assertNull(FileLister.list(File(tmp.root, "missing"), showHidden = false))
    }

    @Test fun `text content reads lines, spots binary and cuts big files`() {
        val text = tmp.file("t.txt", "\uFEFFone\r\ntwo\nthree\n")
        assertEquals(TextContent.Text(listOf("one", "two", "three"), truncated = false), readTextContent(text))

        val bin = File(tmp.root, "b.bin").apply { writeBytes(byteArrayOf(0x50, 0x4b, 0, 3, 4)) }
        assertEquals(TextContent.Binary, readTextContent(bin))

        val big = tmp.file("big.log", "line\n".repeat(100))
        val cut = readTextContent(big, limit = 52) as TextContent.Text
        assertTrue(cut.truncated)
        assertEquals("line", cut.lines.first())

        val broken = File(tmp.root, "latin1.txt").apply { writeBytes(byteArrayOf(0x63, 0x61, 0x66, 0xE9.toByte())) }
        assertEquals("caf\uFFFD", (readTextContent(broken) as TextContent.Text).lines.single())

        assertEquals(TextContent.Unreadable, readTextContent(File(tmp.root, "missing.txt")))
    }
}
