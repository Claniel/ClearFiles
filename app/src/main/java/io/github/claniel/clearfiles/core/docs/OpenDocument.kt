package io.github.claniel.clearfiles.core.docs

import org.xmlpull.v1.XmlPullParser

/**
 * OpenDocument files (LibreOffice and others): text (.odt), spreadsheets (.ods) and presentations
 * (.odp). Everything shown is in content.xml; styles.xml adds the named styles.
 */
internal class OdfPackage(val zip: DocZip, val xml: XmlParserFactory) {
    init {
        // A password protected file keeps its parts encrypted; the manifest says so.
        if (zip.has("META-INF/manifest.xml")) {
            val manifest = zip.readBytes("META-INF/manifest.xml").toString(Charsets.UTF_8)
            if (manifest.contains("encryption-data")) throw DocException(DocProblem.PROTECTED)
        }
        if (!zip.has("content.xml")) throw DocException(DocProblem.DAMAGED)
    }

    fun content(): XmlPullParser = zip.xml("content.xml", xml)
}

/** Text formatting of a named style, looked up through its parent styles. */
internal class OdfStyles {
    private data class Style(val parent: String?, val bold: Boolean?, val italic: Boolean?, val underline: Boolean?, val name: String)

    private val styles = HashMap<String, Style>()

    /** List style name to the levels (from 1) that are numbered rather than bulleted. */
    private val numbered = HashMap<String, MutableSet<Int>>()

    /** Reads the style definitions of the element the parser is on (office:styles or office:automatic-styles). */
    fun read(p: XmlPullParser) {
        p.walk(onStart = {
            when (p.name) {
                "style" -> {
                    val name = p.attr("name")
                    val parent = p.attr("parent-style-name")
                    val display = p.attr("display-name") ?: name.orEmpty()
                    var bold: Boolean? = null
                    var italic: Boolean? = null
                    var underline: Boolean? = null
                    p.walk(onStart = {
                        if (p.name == "text-properties") {
                            p.attr("font-weight")?.let { w -> bold = w == "bold" || (w.toIntOrNull() ?: 400) >= 600 }
                            p.attr("font-style")?.let { s -> italic = s == "italic" || s == "oblique" }
                            p.attr("text-underline-style")?.let { u -> underline = u != "none" }
                        }
                        p.skipElement()
                    })
                    if (name != null) styles[name] = Style(parent, bold, italic, underline, display)
                }
                "list-style" -> {
                    val name = p.attr("name")
                    val levels = HashSet<Int>()
                    p.walk(onStart = {
                        if (p.name == "list-level-style-number") {
                            val level = p.attr("level")?.toIntOrNull() ?: 1
                            // A number style with no number format is a list without marks.
                            if (!p.attr("num-format").isNullOrEmpty()) levels += level
                        }
                        p.skipElement()
                    })
                    if (name != null) numbered[name] = levels
                }
                else -> p.skipElement()
            }
        })
    }

    private fun <T> lookup(name: String?, pick: (Style) -> T?): T? {
        var current = name
        repeat(10) {
            val s = styles[current ?: return null] ?: return null
            pick(s)?.let { return it }
            current = s.parent
        }
        return null
    }

    fun bold(name: String?) = lookup(name) { it.bold }
    fun italic(name: String?) = lookup(name) { it.italic }
    fun underline(name: String?) = lookup(name) { it.underline }

    /** Headings written as styled paragraphs ("Title", "Heading 2") instead of text:h. */
    fun headingLevel(name: String?): Int {
        val display = lookup(name) { s -> s.name.takeIf { n -> isHeadingName(n) } } ?: return 0
        val lower = display.lowercase().replace('_', ' ')
        return when {
            lower == "title" -> 1
            lower == "subtitle" -> 2
            else -> lower.removePrefix("heading").trim().toIntOrNull()?.coerceIn(1, 6) ?: 0
        }
    }

    private fun isHeadingName(n: String): Boolean {
        val lower = n.lowercase().replace('_', ' ')
        return lower == "title" || lower == "subtitle" || Regex("heading ?[1-6]").matches(lower)
    }

    fun isNumbered(listStyle: String?, level: Int): Boolean = numbered[listStyle]?.contains(level) == true
}

private data class Fmt(val bold: Boolean = false, val italic: Boolean = false, val underline: Boolean = false)

/** Paragraphs, lists, tables and pictures of OpenDocument text, shared by .odt and .odp. */
internal class OdfTextReader(private val styles: OdfStyles, private val sink: BlockSink) {
    private fun fmtOf(style: String?, base: Fmt) = Fmt(
        bold = styles.bold(style) ?: base.bold,
        italic = styles.italic(style) ?: base.italic,
        underline = styles.underline(style) ?: base.underline,
    )

    /** Reads block content (body, section, text box, table cell) until the end of the current element. */
    fun readBlocks(p: XmlPullParser, heading: Int = 0) {
        p.walk(onStart = { block(p, heading) })
    }

    /** Handles one element at block level. */
    fun block(p: XmlPullParser, heading: Int = 0) {
        when (p.name) {
            "h" -> {
                val level = p.attr("outline-level")?.toIntOrNull()?.coerceIn(1, 6) ?: 1
                paragraph(p, level, -1, "")
            }
            "p" -> {
                val style = p.attr("style-name")
                paragraph(p, if (heading > 0) heading else styles.headingLevel(style), -1, "")
            }
            "list" -> list(p, 0, p.attr("style-name"))
            "table" -> sink.add(table(p))
            "image" -> image(p)
            "tracked-changes", "sequence-decls", "variable-decls", "user-field-decls", "forms",
            "notes", "annotation", "office-annotation" -> p.skipElement()
            else -> Unit
        }
    }

    private fun list(p: XmlPullParser, level: Int, inherited: String?) {
        val style = p.attr("style-name") ?: inherited
        var number = 0
        p.walk(onStart = {
            when (p.name) {
                "list-item", "list-header" -> {
                    val header = p.name == "list-header"
                    var first = true
                    p.walk(onStart = {
                        when (p.name) {
                            "p", "h" -> {
                                val marker = when {
                                    !first || header -> ""
                                    styles.isNumbered(style, level + 1) -> "${++number}."
                                    else -> BULLET
                                }
                                first = false
                                paragraph(p, 0, level, marker)
                            }
                            "list" -> list(p, level + 1, style)
                            else -> block(p)
                        }
                    })
                }
                else -> p.skipElement()
            }
        })
    }

    private fun paragraph(p: XmlPullParser, heading: Int, listLevel: Int, marker: String) {
        val runs = ArrayList<TextRun>()
        val pictures = ArrayList<String>()
        inline(p, fmtOf(p.attr("style-name"), Fmt()), runs, pictures)
        // Trailing line breaks only add height.
        if (runs.isNotEmpty() && runs.last().text.endsWith('\n')) {
            val last = runs.last()
            runs[runs.lastIndex] = last.copy(text = last.text.trimEnd('\n'))
            if (runs.last().text.isEmpty()) runs.removeAt(runs.lastIndex)
        }
        sink.add(DocBlock.Paragraph(runs, heading, listLevel, marker))
        pictures.forEach { sink.add(DocBlock.Image(it)) }
    }

    private fun inline(p: XmlPullParser, fmt: Fmt, runs: MutableList<TextRun>, pictures: MutableList<String>) {
        p.walk(
            onStart = {
                when (p.name) {
                    "span" -> inline(p, fmtOf(p.attr("style-name"), fmt), runs, pictures)
                    "a", "meta", "ruby", "ruby-base" -> inline(p, fmt, runs, pictures)
                    "s" -> {
                        val count = p.attr("c")?.toIntOrNull()?.coerceIn(1, 200) ?: 1
                        runs.addRun(" ".repeat(count), fmt.bold, fmt.italic, fmt.underline)
                        p.skipElement()
                    }
                    "tab" -> {
                        runs.addRun("\t", fmt.bold, fmt.italic, fmt.underline)
                        p.skipElement()
                    }
                    "line-break" -> {
                        runs.addRun("\n", fmt.bold, fmt.italic, fmt.underline)
                        p.skipElement()
                    }
                    "frame" -> framePictures(p, pictures)
                    "note", "annotation", "ruby-text", "bookmark-ref" -> p.skipElement()
                    else -> inline(p, fmt, runs, pictures)
                }
            },
            onText = { runs.addRun(it, fmt.bold, fmt.italic, fmt.underline) },
        )
    }

    private fun framePictures(p: XmlPullParser, pictures: MutableList<String>) {
        p.walk(onStart = {
            if (p.name == "image") {
                p.attr("href")?.let { href -> resolvePart("content.xml", href)?.takeIf(::isDrawablePicture)?.let { pictures += it } }
            }
            p.skipElement()
        })
    }

    private fun image(p: XmlPullParser) {
        p.attr("href")?.let { href -> resolvePart("content.xml", href)?.takeIf(::isDrawablePicture)?.let { sink.add(DocBlock.Image(it)) } }
        p.skipElement()
    }

    private fun table(p: XmlPullParser): DocBlock.Table {
        val rows = ArrayList<List<String>>()
        p.walk(onStart = {
            when (p.name) {
                "table-row" -> {
                    val cells = ArrayList<String>()
                    p.walk(onStart = {
                        if (p.name == "table-cell" || p.name == "covered-table-cell") {
                            cells += p.allParagraphText()
                        } else {
                            p.skipElement()
                        }
                    })
                    rows += cells
                }
                "table-column", "table-columns", "table-header-columns" -> p.skipElement()
                else -> Unit
            }
        })
        return DocBlock.Table(rows)
    }
}

/** The text of a cell: its paragraphs on separate lines, with spaces, tabs and breaks. */
internal fun XmlPullParser.allParagraphText(): String {
    val lines = ArrayList<String>()
    val current = StringBuilder()
    fun inline() {
        walk(
            onStart = {
                when (name) {
                    "s" -> {
                        current.append(" ".repeat(attr("c")?.toIntOrNull()?.coerceIn(1, 200) ?: 1))
                        skipElement()
                    }
                    "tab" -> {
                        current.append('\t')
                        skipElement()
                    }
                    "line-break" -> {
                        current.append('\n')
                        skipElement()
                    }
                    "note", "annotation" -> skipElement()
                    else -> inline()
                }
            },
            onText = { current.append(it) },
        )
    }
    walk(onStart = {
        when (name) {
            "p", "h" -> {
                inline()
                lines += current.toString()
                current.setLength(0)
            }
            "annotation" -> skipElement()
            else -> Unit
        }
    })
    return lines.joinToString("\n").trim()
}

/** Reads OpenDocument text (.odt). */
internal class OdtReader(private val pkg: OdfPackage, private val limits: DocLimits) {
    fun read(): DocContent.Text {
        val styles = OdfStyles()
        if (pkg.zip.has("styles.xml")) {
            val s = pkg.zip.xml("styles.xml", pkg.xml)
            s.walk(onStart = { if (s.name == "styles" || s.name == "automatic-styles") styles.read(s) else s.skipElement() })
        }
        val sink = BlockSink(limits)
        val reader = OdfTextReader(styles, sink)
        val p = pkg.content()
        try {
            p.walk(onStart = {
                when (p.name) {
                    "automatic-styles" -> styles.read(p)
                    "body" -> Unit
                    "text" -> reader.readBlocks(p)
                    else -> p.skipElement()
                }
            })
        } catch (_: BlockSink.Full) {
            // Long document: show what fits.
        }
        return sink.result()
    }

}

/** Reads an OpenDocument presentation (.odp): text and pictures of each slide. */
internal class OdpReader(private val pkg: OdfPackage, private val limits: DocLimits) {
    fun read(): DocContent.Text {
        val styles = OdfStyles()
        val sink = BlockSink(limits)
        val reader = OdfTextReader(styles, sink)
        val p = pkg.content()
        var slide = 0
        var more = false
        try {
            p.walk(onStart = {
                when (p.name) {
                    "automatic-styles" -> styles.read(p)
                    "body", "presentation" -> Unit
                    "page" -> {
                        if (slide >= limits.maxSlides) {
                            more = true
                            p.skipElement()
                        } else {
                            sink.add(DocBlock.SlideStart(++slide))
                            page(p, reader)
                        }
                    }
                    else -> p.skipElement()
                }
            })
        } catch (_: BlockSink.Full) {
            // Long presentation: show what fits.
        }
        val result = sink.result()
        return if (more) result.copy(truncated = true) else result
    }

    private fun page(p: XmlPullParser, reader: OdfTextReader) {
        p.walk(onStart = {
            when (p.name) {
                "frame" -> {
                    val heading = when (p.attr("class")) {
                        "title" -> 1
                        "subtitle" -> 2
                        else -> 0
                    }
                    p.walk(onStart = {
                        when (p.name) {
                            "text-box" -> reader.readBlocks(p, heading)
                            "image" -> reader.block(p)
                            "table" -> reader.block(p)
                            else -> p.skipElement()
                        }
                    })
                }
                "notes", "forms", "animations" -> p.skipElement()
                "p", "h", "list", "table", "image" -> reader.block(p)
                else -> Unit
            }
        })
    }
}

/** Reads an OpenDocument spreadsheet (.ods): every sheet with the text shown in its cells. */
internal class OdsReader(private val pkg: OdfPackage, private val limits: DocLimits) {
    fun read(): DocContent.Workbook {
        val sheets = ArrayList<Sheet>()
        val budget = intArrayOf(limits.maxCells)
        val p = pkg.content()
        p.walk(onStart = {
            when (p.name) {
                "body", "spreadsheet" -> Unit
                "table" -> if (sheets.size < limits.maxSheets) sheets += table(p, GridBuilder(limits, budget)) else p.skipElement()
                else -> p.skipElement()
            }
        })
        if (sheets.isEmpty()) sheets += Sheet("", emptyList(), false)
        return DocContent.Workbook(sheets)
    }

    private fun table(p: XmlPullParser, grid: GridBuilder): Sheet {
        val name = p.attr("name").orEmpty()
        var row = 0
        var full = false
        fun rows() {
            p.walk(onStart = {
                when (p.name) {
                    "table-row" -> {
                        // Repeats are used for long runs of empty rows (up to a million); they cost
                        // nothing while empty, and only a few are kept when they have content.
                        val repeat = p.attr("number-rows-repeated")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                        val cells = cells(p)
                        if (cells.isNotEmpty() && !full) {
                            for (r in 0 until repeat.coerceAtMost(limits.maxRows)) {
                                if (row + r >= limits.maxRows) break
                                for ((column, text) in cells) {
                                    if (!grid.put(row + r, column, text)) {
                                        full = true
                                        break
                                    }
                                }
                                if (full) break
                            }
                        }
                        row = (row.toLong() + repeat).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    }
                    "table-header-rows", "table-rows", "table-row-group" -> rows()
                    else -> p.skipElement()
                }
            })
        }
        rows()
        return grid.build(name)
    }

    /** The cells of a row that have text, by column. */
    private fun cells(p: XmlPullParser): List<Pair<Int, String>> {
        val out = ArrayList<Pair<Int, String>>()
        var column = 0
        p.walk(onStart = {
            if (p.name == "table-cell" || p.name == "covered-table-cell") {
                val repeat = p.attr("number-columns-repeated")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                // The shown text is in the paragraphs; a few programs only write the value.
                val value = p.attr("value") ?: p.attr("date-value") ?: p.attr("time-value") ?: p.attr("boolean-value")
                val text = p.allParagraphText().ifEmpty { value.orEmpty() }
                if (text.isNotEmpty()) {
                    for (c in 0 until repeat.coerceAtMost(limits.maxColumns)) {
                        if (column + c < limits.maxColumns) out += (column + c) to text
                    }
                }
                column = (column.toLong() + repeat).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            } else {
                p.skipElement()
            }
        })
        return out
    }
}
