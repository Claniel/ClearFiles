package io.github.claniel.clearfiles.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/** Biggest file the text editor opens; bigger ones can still be read in the viewer. */
const val TEXT_EDIT_LIMIT = 512 * 1024

/** A text file ready for editing: the text with "\n" line ends, and how to write it back. */
data class EditableText(val text: String, val lineEnding: String, val bom: Boolean)

sealed interface EditCheck {
    data class Ok(val content: EditableText) : EditCheck

    /** Over [TEXT_EDIT_LIMIT]. */
    data object TooBig : EditCheck

    /** Not valid UTF-8 or has zero bytes: saving would damage it. */
    data object NotText : EditCheck
    data object Unreadable : EditCheck
}

/**
 * Reads a file for the editor. Only clean UTF-8 text is offered for editing, so saving never
 * changes bytes the user did not touch (other than keeping one kind of line end).
 */
fun readEditableText(file: File, limit: Int = TEXT_EDIT_LIMIT): EditCheck {
    if (file.length() > limit) return EditCheck.TooBig
    val bytes = try {
        file.readBytes()
    } catch (_: IOException) {
        return EditCheck.Unreadable
    } catch (_: SecurityException) {
        return EditCheck.Unreadable
    }
    if (bytes.size > limit) return EditCheck.TooBig
    if (bytes.any { it == 0.toByte() }) return EditCheck.NotText
    val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    var text = try {
        decoder.decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        return EditCheck.NotText
    }
    val bom = text.startsWith('\uFEFF')
    if (bom) text = text.substring(1)
    val lineEnding = if (text.contains("\r\n")) "\r\n" else "\n"
    return EditCheck.Ok(EditableText(text.replace("\r\n", "\n"), lineEnding, bom))
}

/**
 * Writes [text] to [target] safely: into a hidden file next to it first, then swapped in, so a
 * full storage or a crash while saving never leaves a half written file. True when it worked.
 */
fun writeText(target: File, text: String, lineEnding: String, bom: Boolean): Boolean {
    val parent = target.absoluteFile.parentFile ?: return false
    val temp = File(parent, ".${target.name}.saving")
    return try {
        FileOutputStream(temp).use { out ->
            if (bom) out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
            val body = if (lineEnding == "\n") text else text.replace("\n", lineEnding)
            out.write(body.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (temp.renameTo(target)) {
            true
        } else {
            temp.delete()
            false
        }
    } catch (_: IOException) {
        temp.delete()
        false
    } catch (_: SecurityException) {
        temp.delete()
        false
    }
}

/** Where [query] occurs in [lines], ignoring case: (line, start) pairs, at most [max]. */
fun findInLines(lines: List<String>, query: String, max: Int = 10_000): List<Pair<Int, Int>> {
    if (query.isEmpty()) return emptyList()
    val out = ArrayList<Pair<Int, Int>>()
    for ((i, line) in lines.withIndex()) {
        var from = 0
        while (true) {
            val at = line.indexOf(query, from, ignoreCase = true)
            if (at < 0) break
            out += i to at
            if (out.size >= max) return out
            from = at + query.length.coerceAtLeast(1)
        }
    }
    return out
}
