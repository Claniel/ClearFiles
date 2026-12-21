package io.github.claniel.clearfiles.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class FileKindTest {
    @Test fun `kinds come from the extension, any case`() {
        assertEquals(FileKind.IMAGE, FileKind.of("IMG_0001.JPG"))
        assertEquals(FileKind.IMAGE, FileKind.of("scan.heic"))
        assertEquals(FileKind.VIDEO, FileKind.of("clip.mp4"))
        assertEquals(FileKind.AUDIO, FileKind.of("song.flac"))
        assertEquals(FileKind.PDF, FileKind.of("Ticket.Pdf"))
        assertEquals(FileKind.TEXT, FileKind.of("notes.md"))
        assertEquals(FileKind.TEXT, FileKind.of("Main.kt"))
        assertEquals(FileKind.ARCHIVE, FileKind.of("backup.tar.gz"))
        assertEquals(FileKind.APK, FileKind.of("app-release.apk"))
        assertEquals(FileKind.OTHER, FileKind.of("Makefile"))
        assertEquals(FileKind.OTHER, FileKind.of(".bashrc"))
        assertEquals(FileKind.VIDEO, FileKind.of("recording.ts"))
    }

    @Test fun `viewer and thumbnail flags`() {
        assertTrue(FileKind.PDF.hasBuiltInViewer)
        assertTrue(FileKind.TEXT.hasBuiltInViewer)
        assertTrue(FileKind.VIDEO.hasBuiltInViewer)
        assertTrue(FileKind.AUDIO.hasBuiltInViewer)
        assertTrue(FileKind.SPREADSHEET.hasBuiltInViewer)
        assertFalse(FileKind.APK.hasBuiltInViewer)
        assertFalse(FileKind.ARCHIVE.hasBuiltInViewer)
        assertTrue(FileKind.VIDEO.hasThumbnail)
        assertFalse(FileKind.PDF.hasThumbnail)
    }

    @Test fun `extension helper`() {
        assertEquals("jpg", extensionOf("a.b.JPG"))
        assertEquals("", extensionOf(".gitignore"))
        assertEquals("", extensionOf("README"))
        assertEquals("", extensionOf("dots."))
    }

    @Test fun `sizes use the same units as Android settings`() {
        val en = Locale.US
        assertEquals("0 B", formatSize(0, en))
        assertEquals("999 B", formatSize(999, en))
        assertEquals("1.0 KB", formatSize(1000, en))
        assertEquals("1.5 MB", formatSize(1_500_000, en))
        assertEquals("1.0 MB", formatSize(999_999, en))
        val bg = Locale.forLanguageTag("bg")
        assertEquals("29 Б", formatSize(29, bg))
        assertEquals("4,9 ГБ", formatSize(4_900_000_000, bg))
        assertEquals("64 GB", formatSize(64_000_000_000, en))
        assertEquals("12 GB", formatSize(12_340_000_000, en))
        assertEquals("1,5 MB", formatSize(1_500_000, Locale.GERMANY))
    }
}
