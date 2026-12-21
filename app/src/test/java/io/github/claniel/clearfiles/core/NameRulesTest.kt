package io.github.claniel.clearfiles.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NameRulesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `good names pass`() {
        assertNull(NameRules.problem("Holiday photos"))
        assertNull(NameRules.problem("report.final.v2.pdf"))
        assertNull(NameRules.problem(".nomedia"))
        assertNull(NameRules.problem("Fotos 2026 ünïcødé"))
    }

    @Test fun `bad names are explained`() {
        assertEquals(NameProblem.EMPTY, NameRules.problem("   "))
        assertEquals(NameProblem.RESERVED, NameRules.problem(".."))
        assertEquals(NameProblem.RESERVED, NameRules.problem("."))
        assertEquals(NameProblem.INVALID_CHARACTER, NameRules.problem("a/b"))
        assertEquals(NameProblem.INVALID_CHARACTER, NameRules.problem("what?"))
        assertEquals(NameProblem.INVALID_CHARACTER, NameRules.problem("tab\there"))
        assertEquals(NameProblem.TOO_LONG, NameRules.problem("x".repeat(256)))
        // 255 bytes is fine, but a few multi byte letters push it over.
        assertNull(NameRules.problem("x".repeat(255)))
        assertEquals(NameProblem.TOO_LONG, NameRules.problem("ж".repeat(128)))
    }

    @Test fun `existing names are caught but renaming to yourself is fine`() {
        val a = tmp.file("a.txt")
        tmp.file("b.txt")
        assertEquals(NameProblem.ALREADY_EXISTS, NameRules.problemIn(tmp.root, "b.txt", current = a))
        assertNull(NameRules.problemIn(tmp.root, "a.txt", current = a))
        assertNull(NameRules.problemIn(tmp.root, "A.TXT", current = a))
        assertNull(NameRules.problemIn(tmp.root, "c.txt", current = a))
        assertEquals(NameProblem.ALREADY_EXISTS, NameRules.problemIn(tmp.root, "a.txt"))
    }

    @Test fun `split keeps double extensions and dot files together`() {
        assertEquals("photo" to ".jpg", NameRules.splitName("photo.jpg"))
        assertEquals("backup" to ".tar.gz", NameRules.splitName("backup.tar.gz"))
        assertEquals(".bashrc" to "", NameRules.splitName(".bashrc"))
        assertEquals("v1.2 notes" to "", NameRules.splitName("v1.2 notes", isDirectory = true))
        assertEquals("trailing." to "", NameRules.splitName("trailing."))
    }

    @Test fun `unique names count up`() {
        val dir = tmp.root
        assertEquals("new.txt", NameRules.uniqueName(dir, "new.txt"))
        tmp.file("photo.jpg")
        assertEquals("photo (1).jpg", NameRules.uniqueName(dir, "photo.jpg"))
        tmp.file("photo (1).jpg")
        assertEquals("photo (2).jpg", NameRules.uniqueName(dir, "photo.jpg"))
        // Starting from a numbered copy continues the count instead of "photo (1) (1).jpg".
        assertEquals("photo (2).jpg", NameRules.uniqueName(dir, "photo (1).jpg"))
        tmp.file("backup.tar.gz")
        assertEquals("backup (1).tar.gz", NameRules.uniqueName(dir, "backup.tar.gz"))
        tmp.dir("Music")
        assertEquals("Music (1)", NameRules.uniqueName(dir, "Music", isDirectory = true))
        tmp.file(".hidden")
        assertEquals(".hidden (1)", NameRules.uniqueName(dir, ".hidden"))
    }

    @Test fun `unique names use the taken check`() {
        val taken = setOf("a.txt", "a (1).txt", "a (2).txt")
        assertEquals("a (3).txt", NameRules.uniqueName(File("/x"), "a.txt") { it.name in taken })
    }
}
