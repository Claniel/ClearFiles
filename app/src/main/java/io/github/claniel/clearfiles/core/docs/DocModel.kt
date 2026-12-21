package io.github.claniel.clearfiles.core.docs

import io.github.claniel.clearfiles.core.ZipLimits
import java.io.IOException

/** A piece of text with the little formatting the reader shows. */
data class TextRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
)

sealed interface DocBlock {
    /**
     * A paragraph. [heading] is 0 for body text and 1 to 6 for headings. [listLevel] is -1 outside
     * lists, and [marker] is the bullet or number shown in front of a list item (empty for the
     * second paragraph of the same item).
     */
    data class Paragraph(
        val runs: List<TextRun>,
        val heading: Int = 0,
        val listLevel: Int = -1,
        val marker: String = "",
    ) : DocBlock {
        val text: String get() = runs.joinToString("") { it.text }
    }

    /** A table as plain text, row by row. */
    data class Table(val rows: List<List<String>>) : DocBlock

    /** A picture stored in the document file under [entry]; it is read only when shown. */
    data class Image(val entry: String) : DocBlock

    /** The start of a slide in a presentation, counted from 1. */
    data class SlideStart(val number: Int) : DocBlock
}

/** One sheet of a spreadsheet: rows of cell texts, already formatted for display. */
data class Sheet(val name: String, val rows: List<List<String>>, val truncated: Boolean) {
    val columnCount: Int get() = rows.maxOfOrNull { it.size } ?: 0
}

sealed interface DocContent {
    /** A text document or a presentation. */
    data class Text(val blocks: List<DocBlock>, val truncated: Boolean) : DocContent

    /** A spreadsheet or a CSV file. */
    data class Workbook(val sheets: List<Sheet>) : DocContent
}

enum class DocProblem {
    /** Old binary Office files (.doc, .xls, .ppt) and other formats the reader does not know. */
    NOT_SUPPORTED,

    /** Protected with a password. */
    PROTECTED,

    /** Asks the parser to load outside files or to expand entities (a DOCTYPE): never read. */
    UNSAFE,

    /** Bigger than the reader allows, or unpacks to far more than it holds. */
    TOO_BIG,

    /** Not the format its name says, or broken. */
    DAMAGED,

    /** The file could not be read at all. */
    UNREADABLE,
}

class DocException(val problem: DocProblem, cause: Throwable? = null) : IOException(problem.name, cause)

/**
 * Limits that keep a hostile or huge document from using up the phone's memory. The entry count
 * and the compression ratio check are the same as for ZIP files; the size limits are lower,
 * because a document is read into memory instead of onto the disk.
 */
data class DocLimits(
    val zip: ZipLimits = ZipLimits(),
    /** One XML part, unpacked. */
    val maxPartBytes: Long = 64L * 1024 * 1024,
    /** Everything read for one document, unpacked. */
    val maxTotalBytes: Long = 256L * 1024 * 1024,
    val maxImageBytes: Long = 20L * 1024 * 1024,
    /** Biggest CSV file read whole; longer ones are cut at the row limit. */
    val maxCsvBytes: Long = 32L * 1024 * 1024,
    val maxBlocks: Int = 20_000,
    val maxChars: Int = 2_000_000,
    val maxRows: Int = 10_000,
    val maxColumns: Int = 100,
    val maxCells: Int = 300_000,
    val maxSharedStrings: Int = 1_000_000,
    val maxSheets: Int = 100,
    val maxSlides: Int = 500,
)
