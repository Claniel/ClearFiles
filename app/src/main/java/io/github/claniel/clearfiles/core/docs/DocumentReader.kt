package io.github.claniel.clearfiles.core.docs

import io.github.claniel.clearfiles.core.extensionOf
import org.xmlpull.v1.XmlPullParserException
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Locale

enum class DocFormat { DOCX, XLSX, PPTX, ODT, ODS, ODP, CSV, TSV, NOT_SUPPORTED }

/**
 * Opens documents for reading, offline and read only. Word, Excel and PowerPoint files from Office
 * 2007 on, OpenDocument files and CSV are understood; everything else (old .doc, .xls and .ppt
 * files among them) is [DocProblem.NOT_SUPPORTED], and the screen offers another app instead.
 */
object DocumentReader {
    fun formatOf(name: String): DocFormat = when (extensionOf(name)) {
        "docx", "docm", "dotx" -> DocFormat.DOCX
        "xlsx", "xlsm", "xltx" -> DocFormat.XLSX
        "pptx", "pptm", "ppsx", "potx" -> DocFormat.PPTX
        "odt", "ott" -> DocFormat.ODT
        "ods", "ots" -> DocFormat.ODS
        "odp", "otp" -> DocFormat.ODP
        "csv" -> DocFormat.CSV
        "tsv", "tab" -> DocFormat.TSV
        else -> DocFormat.NOT_SUPPORTED
    }

    fun isSupported(name: String): Boolean = formatOf(name) != DocFormat.NOT_SUPPORTED

    /** Reads the whole document. Throws [DocException] with the reason when it can't. */
    fun read(file: File, xml: XmlParserFactory, limits: DocLimits = DocLimits(), locale: Locale = Locale.getDefault()): DocContent {
        val format = formatOf(file.name)
        if (format == DocFormat.NOT_SUPPORTED) throw DocException(DocProblem.NOT_SUPPORTED)
        if (!file.canRead()) throw DocException(DocProblem.UNREADABLE)
        if (format == DocFormat.CSV || format == DocFormat.TSV) return readCsv(file, limits, format == DocFormat.TSV)
        if (isOleFile(file)) {
            // Office keeps password protected files in its old container format.
            throw DocException(DocProblem.PROTECTED)
        }
        val zip = DocZip(file, limits)
        try {
            return when (format) {
                DocFormat.DOCX -> DocxReader(OoxmlPackage(zip, xml), limits).read()
                DocFormat.XLSX -> XlsxReader(OoxmlPackage(zip, xml), limits, locale).read()
                DocFormat.PPTX -> PptxReader(OoxmlPackage(zip, xml), limits).read()
                DocFormat.ODT -> OdtReader(OdfPackage(zip, xml), limits).read()
                DocFormat.ODS -> OdsReader(OdfPackage(zip, xml), limits).read()
                DocFormat.ODP -> OdpReader(OdfPackage(zip, xml), limits).read()
                else -> throw DocException(DocProblem.NOT_SUPPORTED)
            }
        } catch (e: DocException) {
            throw e
        } catch (e: XmlPullParserException) {
            throw DocException(if (zip.overLimit) DocProblem.TOO_BIG else DocProblem.DAMAGED, e)
        } catch (e: IOException) {
            throw DocException(if (zip.overLimit) DocProblem.TOO_BIG else DocProblem.DAMAGED, e)
        } catch (e: RuntimeException) {
            // Odd numbers, attributes or structure in a broken file.
            throw DocException(if (zip.overLimit) DocProblem.TOO_BIG else DocProblem.DAMAGED, e)
        } finally {
            zip.close()
        }
    }

    /** Reads one picture of a document, for showing it. Null when it is missing or too big. */
    fun readPicture(file: File, entry: String, limits: DocLimits = DocLimits()): ByteArray? = try {
        DocZip(file, limits).use { if (it.has(entry)) it.readBytes(entry, limits.maxImageBytes) else null }
    } catch (_: IOException) {
        null
    }

    private fun isOleFile(file: File): Boolean = try {
        file.inputStream().use { input ->
            val head = ByteArray(8)
            input.read(head) == 8 && head.contentEquals(OLE_MAGIC)
        }
    } catch (_: IOException) {
        false
    }

    private val OLE_MAGIC = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())
}

/** Reads a CSV or tab separated file into one sheet. */
internal fun readCsv(file: File, limits: DocLimits, tabs: Boolean): DocContent.Workbook {
    val length = file.length()
    val cap = limits.maxCsvBytes
    val bytes = try {
        file.inputStream().use { input ->
            val buffer = ByteArray(minOf(length, cap).toInt().coerceAtLeast(0))
            var read = 0
            while (read < buffer.size) {
                val n = input.read(buffer, read, buffer.size - read)
                if (n < 0) break
                read += n
            }
            buffer.copyOf(read)
        }
    } catch (e: IOException) {
        throw DocException(DocProblem.UNREADABLE, e)
    }
    val cut = length > cap
    val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    var text = decoder.decode(ByteBuffer.wrap(bytes)).toString()
    if (text.startsWith('\uFEFF')) text = text.substring(1)
    val delimiter = if (tabs) '\t' else guessDelimiter(text)
    val grid = GridBuilder(limits, intArrayOf(limits.maxCells))
    val rows = parseCsv(text, delimiter, limits.maxRows + 1)
    // When the file was cut, its last row may be cut in half: leave it out.
    val usable = if (cut && rows.isNotEmpty()) rows.dropLast(1) else rows
    var full = false
    for ((r, row) in usable.withIndex()) {
        for ((c, value) in row.withIndex()) {
            if (!grid.put(r, c, value)) {
                full = true
                break
            }
        }
        if (full) break
    }
    val sheet = grid.build(file.name)
    return DocContent.Workbook(listOf(sheet.copy(truncated = sheet.truncated || cut || rows.size > limits.maxRows)))
}

/** Comma, semicolon (common in Europe) or tab: whichever the first line has most of. */
internal fun guessDelimiter(text: String): Char {
    val firstLine = text.lineSequence().firstOrNull().orEmpty()
    var quoted = false
    val counts = HashMap<Char, Int>()
    for (c in firstLine) {
        if (c == '"') quoted = !quoted
        if (!quoted && (c == ',' || c == ';' || c == '\t')) counts[c] = (counts[c] ?: 0) + 1
    }
    return counts.maxByOrNull { it.value }?.key ?: ','
}

/** RFC 4180 CSV: quoted fields may hold the delimiter, line breaks and doubled quotes. */
internal fun parseCsv(text: String, delimiter: Char, maxRows: Int): List<List<String>> {
    val rows = ArrayList<List<String>>()
    var row = ArrayList<String>()
    val field = StringBuilder()
    var quoted = false
    var i = 0
    fun endField() {
        row += field.toString()
        field.setLength(0)
    }
    fun endRow() {
        endField()
        rows += row
        row = ArrayList()
    }
    while (i < text.length && rows.size < maxRows) {
        val c = text[i]
        if (quoted) {
            if (c == '"') {
                if (i + 1 < text.length && text[i + 1] == '"') {
                    field.append('"')
                    i++
                } else {
                    quoted = false
                }
            } else {
                field.append(c)
            }
        } else {
            when (c) {
                '"' -> if (field.isEmpty()) quoted = true else field.append(c)
                delimiter -> endField()
                '\r' -> {
                    if (i + 1 < text.length && text[i + 1] == '\n') i++
                    endRow()
                }
                '\n' -> endRow()
                else -> field.append(c)
            }
        }
        i++
    }
    if ((field.isNotEmpty() || row.isNotEmpty()) && rows.size < maxRows) endRow()
    return rows
}
