package io.github.claniel.clearfiles.data

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import io.github.claniel.clearfiles.R
import java.io.File

enum class VolumeType { INTERNAL, SD_CARD, USB }

data class Volume(
    val root: File,
    val label: String,
    val type: VolumeType,
    val totalBytes: Long,
    val freeBytes: Long,
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0)
    val usedFraction: Float get() = if (totalBytes > 0) usedBytes.toFloat() / totalBytes else 0f
}

object StorageVolumes {
    @Volatile
    private var last: List<Volume>? = null

    /**
     * The volumes as last listed, for places that only need their roots and names. Listing asks
     * the system and every volume for its size, which is too slow to do while a screen opens.
     */
    fun cached(context: Context): List<Volume> = last ?: list(context)

    /** Internal storage first, then SD cards and USB drives that are mounted right now. */
    fun list(context: Context): List<Volume> = listNow(context).also { last = it }

    private fun listNow(context: Context): List<Volume> {
        val sm = context.getSystemService(StorageManager::class.java)
        val roots = linkedSetOf<File>()
        roots += Environment.getExternalStorageDirectory()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            sm.storageVolumes
                .filter { it.state == Environment.MEDIA_MOUNTED || it.state == Environment.MEDIA_MOUNTED_READ_ONLY }
                .mapNotNull { it.directory }
                .forEach { roots += it }
        } else {
            // Before Android 11 the volume roots are found through the app's own folder on each volume.
            context.getExternalFilesDirs(null).filterNotNull().forEach { dir ->
                val path = dir.path
                val cut = path.indexOf("/Android/data/")
                if (cut > 0) roots += File(path.substring(0, cut))
            }
        }
        return roots.filter { it.isDirectory }.map { root -> describe(context, sm, root) }
    }

    private fun describe(context: Context, sm: StorageManager, root: File): Volume {
        val sv = try {
            sm.getStorageVolume(root)
        } catch (_: Exception) {
            null
        }
        val type = when {
            sv == null -> if (root == Environment.getExternalStorageDirectory()) VolumeType.INTERNAL else VolumeType.SD_CARD
            sv.isPrimary -> VolumeType.INTERNAL
            looksLikeUsb(sv.getDescription(context)) -> VolumeType.USB
            else -> VolumeType.SD_CARD
        }
        val label = when (type) {
            VolumeType.INTERNAL -> context.getString(R.string.volume_internal)
            else -> sv?.getDescription(context)?.takeIf { it.isNotBlank() }
                ?: context.getString(if (type == VolumeType.USB) R.string.volume_usb else R.string.volume_sd)
        }
        val (total, free) = try {
            val stat = StatFs(root.path)
            stat.totalBytes to stat.availableBytes
        } catch (_: IllegalArgumentException) {
            0L to 0L
        }
        return Volume(root, label, type, total, free)
    }

    private fun looksLikeUsb(description: String?): Boolean =
        description?.contains("usb", ignoreCase = true) == true

    /** The volume a path belongs to, so the browser knows where "up" ends. */
    fun volumeFor(volumes: List<Volume>, path: File): Volume? =
        volumes.filter { path.path == it.root.path || path.path.startsWith(it.root.path.trimEnd('/') + "/") }
            .maxByOrNull { it.root.path.length }
}
