package io.github.claniel.clearfiles.core

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

sealed interface TextContent {
    data class Text(val lines: List<String>, val truncated: Boolean) : TextContent
    data object Binary : TextContent
    data object Unreadable : TextContent
}

/** Biggest part of a file the text viewer reads; enough for logs and code, light on memory. */
const val TEXT_VIEW_LIMIT = 1024 * 1024

/**
 * Reads a file for the text viewer. UTF-8 with broken bytes shown as replacement marks,
 * any line ending, and a quick check for binary files (zero bytes near the start).
 */
fun readTextContent(file: File, limit: Int = TEXT_VIEW_LIMIT): TextContent {
    val bytes = try {
        file.inputStream().use { input ->
            val buffer = ByteArray(limit + 1)
            var read = 0
            while (read < buffer.size) {
                val n = input.read(buffer, read, buffer.size - read)
                if (n < 0) break
                read += n
            }
            buffer.copyOf(read)
        }
    } catch (_: IOException) {
        return TextContent.Unreadable
    } catch (_: SecurityException) {
        return TextContent.Unreadable
    }
    val truncated = bytes.size > limit
    val data = if (truncated) bytes.copyOf(limit) else bytes
    val probe = data.size.coerceAtMost(8192)
    for (i in 0 until probe) if (data[i] == 0.toByte()) return TextContent.Binary

    val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    var text = decoder.decode(ByteBuffer.wrap(data)).toString()
    if (text.startsWith('\uFEFF')) text = text.substring(1)
    val lines = text.split("\r\n", "\n", "\r")
    // A file that ends with a newline does not have an extra empty last line.
    val trimmed = if (lines.size > 1 && lines.last().isEmpty()) lines.dropLast(1) else lines
    return TextContent.Text(trimmed, truncated)
}
