package io.github.claniel.clearfiles.data

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.core.FileKind
import io.github.claniel.clearfiles.core.extensionOf
import java.io.File

/** Hands files to other apps (open with, share) through a FileProvider content link. */
object FileOpener {
    fun mimeType(file: File): String {
        val ext = extensionOf(file.name)
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
        return when (FileKind.of(file.name)) {
            FileKind.IMAGE -> "image/*"
            FileKind.VIDEO -> "video/*"
            FileKind.AUDIO -> "audio/*"
            FileKind.TEXT -> "text/plain"
            FileKind.PDF -> "application/pdf"
            FileKind.APK -> "application/vnd.android.package-archive"
            else -> "*/*"
        }
    }

    fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".files", file)

    /** Opens the file in another app. With [chooser] the user always picks the app. */
    fun openWith(context: Context, file: File, chooser: Boolean) {
        val uri = try {
            uriFor(context, file)
        } catch (_: IllegalArgumentException) {
            toast(context, R.string.error_cannot_open)
            return
        }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mimeType(file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val launch = if (chooser) Intent.createChooser(intent, context.getString(R.string.action_open_with)) else intent
        try {
            context.startActivity(launch)
        } catch (_: ActivityNotFoundException) {
            toast(context, R.string.error_no_app)
        } catch (_: SecurityException) {
            toast(context, R.string.error_cannot_open)
        }
    }

    fun share(context: Context, files: List<File>) {
        val shareable = files.filter { it.isFile }
        if (shareable.isEmpty()) {
            toast(context, R.string.error_share_folders)
            return
        }
        val uris = try {
            shareable.map { uriFor(context, it) }
        } catch (_: IllegalArgumentException) {
            toast(context, R.string.error_cannot_open)
            return
        }
        val types = shareable.map { mimeType(it) }.distinct()
        val type = when {
            types.size == 1 -> types.first()
            types.map { it.substringBefore('/') }.distinct().size == 1 -> types.first().substringBefore('/') + "/*"
            else -> "*/*"
        }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.type = type
        intent.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            context.startActivity(Intent.createChooser(intent, context.getString(R.string.action_share)))
        } catch (_: ActivityNotFoundException) {
            toast(context, R.string.error_no_app)
        }
    }

    private fun toast(context: Context, text: Int) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}
