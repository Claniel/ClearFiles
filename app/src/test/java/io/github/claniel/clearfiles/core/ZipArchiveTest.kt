package io.github.claniel.clearfiles.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random

class ZipArchiveTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Writes a ZIP with exactly these entry names, the way a hostile tool could. */
    private fun rawZip(name: String, entries: List<Pair<String, ByteArray>>, charset: Charset = Charsets.UTF_8): File {
        val zip = File(tmp.root, name)
        ZipOutputStream(zip.outputStream(), charset).use { out ->
            for ((entryName, bytes) in entries) {
                out.putNextEntry(ZipEntry(entryName))
                out.write(bytes)
                out.closeEntry()
            }
        }
        return zip
    }

    private fun problemOf(block: suspend () -> Unit): ArchiveProblem? = runBlocking {
        try {
            block()
            null
        } catch (e: ArchiveException) {
            e.problem
        }
    }

    @Test fun `compress then extract gives back the same tree, empty folders included`() = runBlocking {
        tmp.file("src/Holiday/beach.jpg", "sand", modified = 1_600_000_000_000)
        tmp.file("src/Holiday/Day 2/sea.jpg", "water")
        tmp.dir("src/Holiday/Empty")
        tmp.file("src/notes.txt", "remember the sunscreen")
        val zip = File(tmp.root, "out/Holiday.zip").apply { parentFile?.mkdirs() }

        compressToZip(listOf(File(tmp.root, "src/Holiday"), File(tmp.root, "src/notes.txt")), zip)
        assertTrue(zip.isFile)
        assertFalse(File(zip.parentFile, ".Holiday.zip.part").exists())

        val into = File(tmp.root, "out/Holiday")
        extractZip(zip, into)
        assertEquals(
            listOf("Holiday/", "Holiday/Day 2/", "Holiday/Day 2/sea.jpg", "Holiday/Empty/", "Holiday/beach.jpg", "notes.txt"),
            into.tree(),
        )
        assertEquals("water", File(into, "Holiday/Day 2/sea.jpg").readText())
        assertEquals("remember the sunscreen", File(into, "notes.txt").readText())
        // ZIP keeps dates to two seconds.
        val date = File(into, "Holiday/beach.jpg").lastModified()
        assertTrue(kotlin.math.abs(date - 1_600_000_000_000) <= 2000)
    }

    @Test fun `zip slip archive is refused and writes nothing`() {
        val evil = rawZip(
            "evil.zip",
            listOf(
                "fine.txt" to "ok".toByteArray(),
                "../escaped.txt" to "gotcha".toByteArray(),
            ),
        )
        val into = File(tmp.root, "target/evil")
        File(tmp.root, "target").mkdirs()

        assertEquals(ArchiveProblem.UNSAFE_PATH, problemOf { extractZip(evil, into) })
        assertFalse(into.exists())
        assertFalse(File(tmp.root, "target/escaped.txt").exists())
        assertFalse(File(tmp.root, "escaped.txt").exists())
    }

    @Test fun `absolute, drive letter and sneaky nested paths are refused`() {
        for ((i, bad) in listOf("/etc/passwd", "a/../../up.txt", "C:\\Windows\\x.dll", "..\\win.txt").withIndex()) {
            val zip = rawZip("bad$i.zip", listOf(bad to "x".toByteArray()))
            val into = File(tmp.root, "t$i")
            assertEquals(bad, ArchiveProblem.UNSAFE_PATH, problemOf { extractZip(zip, into) })
            assertFalse(into.exists())
        }
    }

    @Test fun `entry names are checked part by part`() {
        assertEquals(listOf("a", "b.txt"), safeEntryParts("a/./b.txt"))
        assertEquals(listOf("dir"), safeEntryParts("dir/"))
        assertEquals(listOf("..hidden", "x"), safeEntryParts("..hidden/x"))
        assertNull(safeEntryParts("../x"))
        assertNull(safeEntryParts("a/.."))
        assertNull(safeEntryParts("/x"))
        assertNull(safeEntryParts("D:x"))
        assertNull(safeEntryParts("./"))
        assertNull(safeEntryParts("a\u0000b"))
    }

    @Test fun `zip bomb is stopped by the ratio check and cleaned up`() {
        val bomb = rawZip("bomb.zip", listOf("zeros.bin" to ByteArray(5_000_000)))
        val into = File(tmp.root, "bomb")
        val limits = ZipLimits(maxRatio = 100, ratioFloorBytes = 1_000_000)
        assertEquals(ArchiveProblem.TOO_BIG, problemOf { extractZip(bomb, into, limits) })
        assertFalse(into.exists())
    }

    @Test fun `total size limit is enforced`() {
        val zip = rawZip("big.zip", listOf("a.bin" to Random(1).nextBytes(6000)))
        val into = File(tmp.root, "big")
        assertEquals(ArchiveProblem.TOO_BIG, problemOf { extractZip(zip, into, ZipLimits(maxTotalBytes = 5000)) })
        assertFalse(into.exists())
    }

    @Test fun `too many entries is refused before anything is written`() {
        val zip = rawZip("many.zip", (1..11).map { "f$it.txt" to "x".toByteArray() })
        val into = File(tmp.root, "many")
        assertEquals(ArchiveProblem.TOO_MANY_ENTRIES, problemOf { extractZip(zip, into, ZipLimits(maxEntries = 10)) })
        assertFalse(into.exists())
    }

    @Test fun `a file that is not a zip says so`() {
        val text = tmp.file("notes.zip", "just some text, not an archive")
        assertEquals(ArchiveProblem.NOT_A_ZIP, problemOf { extractZip(text, File(tmp.root, "notes")) })
        assertFalse(File(tmp.root, "notes").exists())
    }

    @Test fun `names from old Windows tools are read in the DOS code page`() = runBlocking {
        val zip = rawZip("old.zip", listOf("café.txt" to "x".toByteArray()), Charset.forName("IBM437"))
        val into = File(tmp.root, "old")
        extractZip(zip, into)
        assertEquals(listOf("café.txt"), into.tree())
    }

    @Test fun `cancelling an extract removes the half done folder`() {
        val zip = rawZip("photos.zip", listOf("a.bin" to Random(2).nextBytes(3_000_000), "b.bin" to Random(3).nextBytes(3_000_000)))
        val into = File(tmp.root, "photos")
        val started = CompletableDeferred<Unit>()
        runBlocking {
            val job = async(Dispatchers.IO) {
                extractZip(zip, into) {
                    if (started.complete(Unit)) Thread.sleep(300)
                }
            }
            withTimeout(10_000) { started.await() }
            job.cancel()
            try {
                job.await()
                fail("should have been cancelled")
            } catch (_: CancellationException) {
            }
        }
        assertFalse(into.exists())
    }

    @Test fun `cancelling a compress leaves no zip and no temporary file`() {
        tmp.file("src/a.bin", "z".repeat(10))
        File(tmp.root, "src/big.bin").writeBytes(Random(4).nextBytes(4_000_000))
        val target = File(tmp.root, "out.zip")
        val started = CompletableDeferred<Unit>()
        runBlocking {
            val job = async(Dispatchers.IO) {
                compressToZip(listOf(File(tmp.root, "src")), target) {
                    if (started.complete(Unit)) Thread.sleep(300)
                }
            }
            withTimeout(10_000) { started.await() }
            job.cancel()
            try {
                job.await()
                fail("should have been cancelled")
            } catch (_: CancellationException) {
            }
        }
        assertFalse(target.exists())
        assertFalse(File(tmp.root, ".out.zip.part").exists())
    }

    @Test fun `the folder for extract to folder is named after the archive`() {
        assertEquals("Photos", archiveFolderName(File("/x/Photos.zip")))
        assertEquals("report.final", archiveFolderName(File("/x/report.final.zip")))
        assertEquals(".zip", archiveFolderName(File("/x/.zip")))
    }

    @Test fun `extract refuses to merge into a folder that already exists`() {
        val zip = rawZip("a.zip", listOf("a.txt" to "a".toByteArray()))
        val into = tmp.dir("a")
        assertEquals(ArchiveProblem.WRITE_FAILED, problemOf { extractZip(zip, into) })
        assertTrue(into.isDirectory)
    }
}
