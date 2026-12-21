package io.github.claniel.clearfiles.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SortingTest {
    private fun file(name: String, size: Long = 0, date: Long = 0) = FileItem("/s/$name", name, false, size, date)
    private fun folder(name: String, count: Int = 0, date: Long = 0) = FileItem("/s/$name", name, true, 0, date, count)

    @Test fun `natural order treats numbers as numbers and ignores case`() {
        val names = listOf("IMG_10.jpg", "img_2.jpg", "IMG_1.jpg", "Zebra", "apple", "img_02.jpg")
        assertEquals(
            listOf("apple", "IMG_1.jpg", "img_2.jpg", "img_02.jpg", "IMG_10.jpg", "Zebra"),
            names.sortedWith(NaturalOrder),
        )
    }

    @Test fun `natural order handles huge numbers without overflow`() {
        assertTrue(NaturalOrder.compare("a99999999999999999999999", "a100000000000000000000000") < 0)
        assertTrue(NaturalOrder.compare("same", "same") == 0)
        assertTrue(NaturalOrder.compare("abc", "abcd") < 0)
    }

    @Test fun `folders first by default`() {
        val items = listOf(file("b.txt"), folder("Zed"), file("a.txt"), folder("Alpha"))
        assertEquals(listOf("Alpha", "Zed", "a.txt", "b.txt"), items.sortedWith(SortSpec()).map { it.name })
    }

    @Test fun `folders can mix with files`() {
        val items = listOf(file("b.txt"), folder("Zed"), file("a.txt"), folder("Alpha"))
        assertEquals(
            listOf("a.txt", "Alpha", "b.txt", "Zed"),
            items.sortedWith(SortSpec(foldersFirst = false)).map { it.name },
        )
    }

    @Test fun `sort by size and date, both directions`() {
        val items = listOf(file("small", size = 10, date = 300), file("big", size = 900, date = 100), file("mid", size = 50, date = 200))
        assertEquals(listOf("small", "mid", "big"), items.sortedWith(SortSpec(SortField.SIZE)).map { it.name })
        assertEquals(listOf("big", "mid", "small"), items.sortedWith(SortSpec(SortField.SIZE, ascending = false)).map { it.name })
        assertEquals(listOf("big", "mid", "small"), items.sortedWith(SortSpec(SortField.DATE)).map { it.name })
        assertEquals(listOf("small", "mid", "big"), items.sortedWith(SortSpec(SortField.DATE, ascending = false)).map { it.name })
    }

    @Test fun `descending keeps folders on top`() {
        val items = listOf(folder("A"), file("z.txt"), folder("B"), file("a.txt"))
        assertEquals(listOf("B", "A", "z.txt", "a.txt"), items.sortedWith(SortSpec(ascending = false)).map { it.name })
    }

    @Test fun `sort by type groups extensions then names`() {
        val items = listOf(file("b.pdf"), file("a.txt"), file("c.jpg"), file("a.pdf"), file("noext"))
        assertEquals(
            listOf("noext", "c.jpg", "a.pdf", "b.pdf", "a.txt"),
            items.sortedWith(SortSpec(SortField.TYPE)).map { it.name },
        )
    }

    @Test fun `folders sort by how much is inside when sorting by size`() {
        val items = listOf(folder("Few", count = 2), folder("Many", count = 40), folder("None", count = 0))
        assertEquals(listOf("None", "Few", "Many"), items.sortedWith(SortSpec(SortField.SIZE)).map { it.name })
    }
}
