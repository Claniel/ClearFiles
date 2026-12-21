package io.github.claniel.clearfiles.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlacesTest {
    private val root = File("/storage/emulated/0")

    @Test fun `Android data and obb are private areas`() {
        assertTrue(isAppPrivateArea(File(root, "Android/data"), root))
        assertTrue(isAppPrivateArea(File(root, "Android/obb"), root))
        assertTrue(isAppPrivateArea(File(root, "Android/data/com.example.game/files"), root))
        assertTrue(isAppPrivateArea(File("/storage/emulated/0/android/DATA/"), root))
    }

    @Test fun `other folders are not`() {
        assertFalse(isAppPrivateArea(root, root))
        assertFalse(isAppPrivateArea(File(root, "Android"), root))
        assertFalse(isAppPrivateArea(File(root, "Android/media"), root))
        assertFalse(isAppPrivateArea(File(root, "Download/Android/data"), root))
        assertFalse(isAppPrivateArea(File(root, "Android/database"), root))
        assertFalse(isAppPrivateArea(File("/storage/1234-ABCD/Android/data"), root))
        assertTrue(isAppPrivateArea(File("/storage/1234-ABCD/Android/data"), File("/storage/1234-ABCD")))
    }

    @Test fun `recent files skip hidden places unless asked`() {
        assertTrue(showInRecent("/storage/emulated/0/Download/report.pdf", showHidden = false))
        assertFalse(showInRecent("/storage/emulated/0/.secret/photo.jpg", showHidden = false))
        assertFalse(showInRecent("/storage/emulated/0/Pictures/.thumb.jpg", showHidden = false))
        assertTrue(showInRecent("/storage/emulated/0/.secret/photo.jpg", showHidden = true))
    }

    @Test fun `recent files skip half written copies and app private files`() {
        assertFalse(showInRecent("/storage/emulated/0/Download/.movie.mp4.part", showHidden = true))
        assertFalse(showInRecent("/storage/emulated/0/Download/movie.mp4.part", showHidden = true))
        assertFalse(showInRecent("/storage/emulated/0/Android/data/com.app/cache/x.jpg", showHidden = true))
        assertTrue(showInRecent("/storage/emulated/0/Android/media/com.whatsapp/x.jpg", showHidden = true))
    }
}
