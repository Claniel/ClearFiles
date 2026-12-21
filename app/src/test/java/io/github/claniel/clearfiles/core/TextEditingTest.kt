package io.github.claniel.clearfiles.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TextEditingTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `windows line ends and the BOM are kept when saving`() {
        val f = tmp.newFile("notes.txt")
        f.writeBytes(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "one\r\ntwo\r\n".toByteArray())
        val read = (readEditableText(f) as EditCheck.Ok).content
        assertEquals("one\ntwo\n", read.text)
        assertEquals("\r\n", read.lineEnding)
        assertTrue(read.bom)
        assertTrue(writeText(f, read.text + "three\n", read.lineEnding, read.bom))
        assertArrayEquals(
            byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "one\r\ntwo\r\nthree\r\n".toByteArray(),
            f.readBytes(),
        )
        assertFalse(tmp.root.listFiles()!!.any { it.name.endsWith(".saving") })
    }

    @Test fun `only clean small UTF-8 text can be edited`() {
        assertEquals(EditCheck.NotText, readEditableText(tmp.newFile("a.bin").apply { writeBytes(byteArrayOf(1, 0, 2)) }))
        assertEquals(EditCheck.NotText, readEditableText(tmp.newFile("b.txt").apply { writeBytes(byteArrayOf(0xC3.toByte(), 0x28)) }))
        assertEquals(EditCheck.TooBig, readEditableText(tmp.newFile("c.txt").apply { writeText("x".repeat(100)) }, limit = 50))
        assertEquals("caf\u00e9", ((readEditableText(tmp.newFile("d.txt").apply { writeText("caf\u00e9") })) as EditCheck.Ok).content.text)
    }

    @Test fun `search finds every match, ignoring case`() {
        val lines = listOf("Tent and TENT", "no", "tent")
        assertEquals(listOf(0 to 0, 0 to 9, 2 to 0), findInLines(lines, "tent"))
        assertEquals(emptyList<Pair<Int, Int>>(), findInLines(lines, ""))
        assertEquals(2, findInLines(lines, "t", max = 2).size)
    }
}
