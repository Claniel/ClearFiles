package io.github.claniel.clearfiles.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

class FileTransferTest {
    @get:Rule val tmp = TemporaryFolder()

    private val noConflicts = ConflictResolver { _, _ -> error("no conflict expected") }

    private fun always(choice: ConflictChoice, all: Boolean = false): ConflictResolver {
        return ConflictResolver { _, _ -> ConflictDecision(choice, all) }
    }

    private suspend fun run(sources: List<File>, dest: File, move: Boolean, resolver: ConflictResolver = noConflicts) =
        FileTransfer(sources, dest, move, resolver, bufferSize = 7).run()

    @Test fun `copies files and nested folders with their dates`() = runTest {
        val a = tmp.file("src/a.txt", "hello", modified = 1_600_000_000_000)
        tmp.file("src/Album/x.jpg", "x")
        tmp.file("src/Album/Deep/y.jpg", "yy")
        tmp.dir("src/Album/Empty")
        val dest = tmp.dir("dest")

        val result = run(listOf(a, File(tmp.root, "src/Album")), dest, move = false)

        assertEquals(2, result.done.size)
        assertTrue(result.failures.isEmpty())
        assertEquals(listOf("Album/", "Album/Deep/", "Album/Deep/y.jpg", "Album/Empty/", "Album/x.jpg", "a.txt"), dest.tree())
        assertEquals("hello", File(dest, "a.txt").readText())
        assertEquals(1_600_000_000_000, File(dest, "a.txt").lastModified())
        // The originals are untouched.
        assertTrue(a.exists())
        assertTrue(File(tmp.root, "src/Album/Deep/y.jpg").exists())
    }

    @Test fun `moves files and folders`() = runTest {
        val a = tmp.file("src/a.txt", "hello")
        tmp.file("src/Folder/b.txt", "b")
        val dest = tmp.dir("dest")
        val result = run(listOf(a, File(tmp.root, "src/Folder")), dest, move = true)
        assertEquals(2, result.done.size)
        assertEquals(listOf("Folder/", "Folder/b.txt", "a.txt"), dest.tree())
        assertEquals(emptyList<String>(), File(tmp.root, "src").tree())
    }

    @Test fun `progress reaches the total`() = runTest {
        tmp.file("src/one.bin", "x".repeat(1000))
        tmp.file("src/two.bin", "y".repeat(500))
        val dest = tmp.dir("dest")
        var last: TransferProgress? = null
        FileTransfer(listOf(File(tmp.root, "src")), dest, false, noConflicts, onProgress = { last = it }).run()
        val end = last!!
        assertEquals(1500, end.bytesTotal)
        assertEquals(1500, end.bytesDone)
        assertEquals(2, end.filesDone)
        assertEquals(2, end.filesTotal)
        assertEquals(1f, end.fraction)
    }

    @Test fun `copy into the same folder keeps both`() = runTest {
        val a = tmp.file("dir/photo.jpg", "x")
        val dir = File(tmp.root, "dir")
        val result = run(listOf(a), dir, move = false)
        assertEquals("photo (1).jpg", result.done.single().name)
        assertEquals(listOf("photo (1).jpg", "photo.jpg"), dir.tree())
    }

    @Test fun `move into the same folder does nothing`() = runTest {
        val a = tmp.file("dir/photo.jpg", "x")
        val result = run(listOf(a), File(tmp.root, "dir"), move = true)
        assertEquals(1, result.skipped)
        assertTrue(a.exists())
    }

    @Test fun `a folder can not go inside itself`() = runTest {
        val folder = tmp.dir("Folder")
        val inner = tmp.dir("Folder/Inner")
        val result = run(listOf(folder), inner, move = false)
        assertEquals(FailureReason.INTO_ITSELF, result.failures.single().reason)
        assertEquals(emptyList<String>(), inner.tree())
        val again = run(listOf(folder), folder, move = true)
        assertEquals(1, again.skipped + again.failures.size)
    }

    @Test fun `conflict skip leaves the old file`() = runTest {
        val src = tmp.file("src/a.txt", "new")
        tmp.file("dest/a.txt", "old")
        val result = run(listOf(src), File(tmp.root, "dest"), move = false, always(ConflictChoice.SKIP))
        assertEquals(1, result.skipped)
        assertEquals("old", File(tmp.root, "dest/a.txt").readText())
    }

    @Test fun `conflict replace overwrites and move removes the source`() = runTest {
        val src = tmp.file("src/a.txt", "new")
        tmp.file("dest/a.txt", "old")
        val result = run(listOf(src), File(tmp.root, "dest"), move = true, always(ConflictChoice.REPLACE))
        assertEquals(1, result.done.size)
        assertEquals("new", File(tmp.root, "dest/a.txt").readText())
        assertFalse(src.exists())
        // No temporary leftovers.
        assertEquals(listOf("a.txt"), File(tmp.root, "dest").tree())
    }

    @Test fun `conflict keep both renames the incoming copy`() = runTest {
        val src = tmp.file("src/a.txt", "new")
        tmp.file("dest/a.txt", "old")
        tmp.file("dest/a (1).txt", "older")
        val result = run(listOf(src), File(tmp.root, "dest"), move = false, always(ConflictChoice.KEEP_BOTH))
        assertEquals("a (2).txt", result.done.single().name)
        assertEquals("new", File(tmp.root, "dest/a (2).txt").readText())
        assertEquals("old", File(tmp.root, "dest/a.txt").readText())
    }

    @Test fun `replacing a folder merges it and asks again inside`() = runTest {
        tmp.file("src/Album/same.jpg", "new")
        tmp.file("src/Album/only-new.jpg", "n")
        tmp.file("dest/Album/same.jpg", "old")
        tmp.file("dest/Album/only-old.jpg", "o")
        val asked = mutableListOf<String>()
        val resolver = ConflictResolver { source, _ ->
            asked += source.name
            if (source.isDirectory) ConflictDecision(ConflictChoice.REPLACE) else ConflictDecision(ConflictChoice.SKIP)
        }
        val result = run(listOf(File(tmp.root, "src/Album")), File(tmp.root, "dest"), move = false, resolver)
        assertEquals(listOf("Album", "same.jpg"), asked)
        assertEquals(listOf("Album/", "Album/only-new.jpg", "Album/only-old.jpg", "Album/same.jpg"), File(tmp.root, "dest").tree())
        assertEquals("old", File(tmp.root, "dest/Album/same.jpg").readText())
        assertEquals(1, result.skipped)
    }

    @Test fun `apply to all is asked only once`() = runTest {
        val sources = (1..5).map { tmp.file("src/f$it.txt", "new$it") }
        (1..5).forEach { tmp.file("dest/f$it.txt", "old") }
        var asked = 0
        val resolver = ConflictResolver { _, _ ->
            asked++
            ConflictDecision(ConflictChoice.REPLACE, applyToAll = true)
        }
        run(sources, File(tmp.root, "dest"), move = false, resolver)
        assertEquals(1, asked)
        assertEquals("new3", File(tmp.root, "dest/f3.txt").readText())
    }

    @Test fun `a moved folder that had a skipped file keeps that file in the source`() = runTest {
        tmp.file("src/Box/keep.txt", "mine")
        tmp.file("src/Box/go.txt", "go")
        tmp.file("dest/Box/keep.txt", "theirs")
        val resolver = ConflictResolver { s, _ ->
            ConflictDecision(if (s.isDirectory) ConflictChoice.REPLACE else ConflictChoice.SKIP)
        }
        run(listOf(File(tmp.root, "src/Box")), File(tmp.root, "dest"), move = true, resolver)
        assertEquals(listOf("Box/", "Box/keep.txt"), File(tmp.root, "src").tree())
        assertEquals("theirs", File(tmp.root, "dest/Box/keep.txt").readText())
        assertEquals("go", File(tmp.root, "dest/Box/go.txt").readText())
    }

    @Test fun `missing sources are reported, others still copied`() = runTest {
        val gone = File(tmp.root, "nope.txt")
        val ok = tmp.file("ok.txt")
        val dest = tmp.dir("dest")
        val result = run(listOf(gone, ok), dest, move = false)
        assertEquals(FailureReason.NOT_FOUND, result.failures.single().reason)
        assertEquals(listOf("ok.txt"), dest.tree())
    }

    @Test fun `cancelling removes the half written file`() {
        val big = tmp.file("src/big.bin", "z".repeat(200_000))
        val dest = tmp.dir("dest")
        val started = CompletableDeferred<Unit>()
        runBlocking {
            val job = async(Dispatchers.IO) {
                FileTransfer(
                    listOf(big), dest, move = false, resolver = noConflicts, bufferSize = 16, progressIntervalNanos = 0,
                    onProgress = {
                        if (it.bytesDone > 1000 && started.complete(Unit)) Thread.sleep(300)
                    },
                ).run()
            }
            withTimeout(10_000) { started.await() }
            job.cancel()
            try {
                job.await()
            } catch (_: CancellationException) {
            }
        }
        assertFalse(File(dest, "big.bin").exists())
        assertTrue(big.exists())
    }

    @Test fun `cancel at a conflict question stops everything`() {
        val a = tmp.file("src/a.txt", "a")
        val b = tmp.file("src/b.txt", "b")
        tmp.file("dest/a.txt", "old")
        val dest = File(tmp.root, "dest")
        var thrown = false
        runBlocking {
            try {
                FileTransfer(listOf(a, b), dest, false, { _, _ -> throw CancellationException("stop") }).run()
            } catch (_: CancellationException) {
                thrown = true
            }
        }
        assertTrue(thrown)
        assertEquals(listOf("a.txt"), dest.tree())
    }

    @Test fun `measure adds up a tree`() = runTest {
        tmp.file("t/a", "12345")
        tmp.file("t/sub/b", "123")
        tmp.dir("t/sub/empty")
        val info = measure(File(tmp.root, "t"))
        assertEquals(SizeInfo(bytes = 8, files = 2, folders = 3), info)
        assertEquals(SizeInfo(bytes = 5, files = 1), measure(File(tmp.root, "t/a")))
        assertEquals(SizeInfo(), measure(File(tmp.root, "missing")))
    }

    @Test fun `delete removes files and whole folders with progress`() = runTest {
        val a = tmp.file("d/a.txt")
        tmp.file("d/Folder/x/y.txt")
        val folder = File(tmp.root, "d/Folder")
        val seen = mutableListOf<Pair<Int, Int>>()
        val result = deleteAll(listOf(a, folder)) { done, total -> seen += done to total }
        assertEquals(2, result.deleted)
        assertTrue(result.failures.isEmpty())
        assertEquals(emptyList<String>(), File(tmp.root, "d").tree())
        assertEquals(4 to 4, seen.last())
    }
}
