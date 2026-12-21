package io.github.claniel.clearfiles.core.docs

import org.xmlpull.v1.XmlPullParser

/** Collects blocks and stops reading once the limits are reached. */
internal class BlockSink(private val limits: DocLimits) {
    val blocks = ArrayList<DocBlock>()
    private var chars = 0
    var truncated = false
        private set

    /** Thrown to stop reading a document that is bigger than the limits; what was read is kept. */
    class Full : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    fun add(block: DocBlock) {
        if (block is DocBlock.Paragraph && block.runs.isEmpty() && block.listLevel < 0 && block.heading == 0) {
            // Several empty paragraphs in a row are only spacing; one is enough.
            if (blocks.lastOrNull().let { it is DocBlock.Paragraph && it.text.isEmpty() && it.listLevel < 0 }) return
        }
        chars += when (block) {
            is DocBlock.Paragraph -> block.runs.sumOf { it.text.length }
            is DocBlock.Table -> block.rows.sumOf { r -> r.sumOf { it.length } }
            else -> 0
        }
        blocks += block
        if (blocks.size >= limits.maxBlocks || chars >= limits.maxChars) {
            truncated = true
            throw Full()
        }
    }

    fun result(): DocContent.Text {
        // No empty paragraph at the very start or end.
        while (blocks.firstOrNull().isBlankParagraph()) blocks.removeAt(0)
        while (blocks.lastOrNull().isBlankParagraph()) blocks.removeAt(blocks.lastIndex)
        return DocContent.Text(blocks.toList(), truncated)
    }

    private fun DocBlock?.isBlankParagraph() =
        this is DocBlock.Paragraph && text.isBlank() && listLevel < 0 && heading == 0
}

/** Joins runs with the same formatting, so the screen has fewer pieces to draw. */
internal fun MutableList<TextRun>.addRun(text: String, bold: Boolean, italic: Boolean, underline: Boolean) {
    if (text.isEmpty()) return
    val last = lastOrNull()
    if (last != null && last.bold == bold && last.italic == italic && last.underline == underline) {
        this[lastIndex] = last.copy(text = last.text + text)
    } else {
        add(TextRun(text, bold, italic, underline))
    }
}

/** Office Open XML (Word, Excel and PowerPoint files): relationships between parts. */
internal class OoxmlPackage(val zip: DocZip, val xml: XmlParserFactory) {
    /** The main part, found through the package relationships, or [fallback]. */
    fun mainPart(fallback: String): String {
        if (zip.has("_rels/.rels")) {
            val rels = readRels("_rels/.rels", base = "")
            rels.values.firstOrNull { it.type.endsWith("/officeDocument") }?.target?.let { if (zip.has(it)) return it }
        }
        if (!zip.has(fallback)) throw DocException(DocProblem.DAMAGED)
        return fallback
    }

    data class Rel(val target: String, val type: String)

    /** Relationship id to the part it points at, for [part]. External links are left out. */
    fun relationships(part: String): Map<String, Rel> {
        val dir = part.substringBeforeLast('/', "")
        val name = part.substringAfterLast('/')
        val relsPart = (if (dir.isEmpty()) "" else "$dir/") + "_rels/$name.rels"
        if (!zip.has(relsPart)) return emptyMap()
        return readRels(relsPart, base = part)
    }

    private fun readRels(relsPart: String, base: String): Map<String, Rel> {
        val out = HashMap<String, Rel>()
        val p = zip.xml(relsPart, xml)
        p.walk(onStart = {
            if (p.name == "Relationship") {
                val id = p.attr("Id")
                val target = p.attr("Target")
                val external = p.attr("TargetMode").equals("External", ignoreCase = true)
                if (id != null && target != null && !external) {
                    val resolved = if (base.isEmpty()) target.trimStart('/') else resolvePart(base, target)
                    if (resolved != null) out[id] = Rel(resolved, p.attr("Type").orEmpty())
                }
            }
            p.skipElement()
        })
        return out
    }
}

private const val REL_NS = "relationships"

/** Reads a Word document (.docx): headings, paragraphs, simple formatting, lists, tables and pictures. */
internal class DocxReader(private val pkg: OoxmlPackage, limits: DocLimits) {
    private val sink = BlockSink(limits)
    private lateinit var rels: Map<String, OoxmlPackage.Rel>
    private val styles = HashMap<String, ParagraphStyle>()
    private val numbering = HashMap<String, Map<Int, ListLevel>>()
    private val counters = HashMap<String, IntArray>()

    private data class ParagraphStyle(
        val heading: Int,
        val basedOn: String?,
        val bulletList: Boolean,
        val numberList: Boolean,
        val bold: Boolean? = null,
        val italic: Boolean? = null,
    )

    private data class ListLevel(val format: String, val start: Int, val text: String)

    fun read(): DocContent.Text {
        val main = pkg.mainPart("word/document.xml")
        rels = pkg.relationships(main)
        rels.values.firstOrNull { it.type.endsWith("/styles") }?.let { readStyles(it.target) }
        rels.values.firstOrNull { it.type.endsWith("/numbering") }?.let { readNumbering(it.target) }
        try {
            val p = pkg.zip.xml(main, pkg.xml)
            p.walk(onStart = {
                if (p.name == "body") readBlocks(p, sink::add) else p.skipElement()
            })
        } catch (_: BlockSink.Full) {
            // Long document: show what fits.
        }
        return sink.result()
    }

    private fun readStyles(part: String) {
        if (!pkg.zip.has(part)) return
        val p = pkg.zip.xml(part, pkg.xml)
        p.walk(onStart = {
            if (p.name == "style" && (p.attr("type") ?: "paragraph") in setOf("paragraph", "character")) {
                val id = p.attr("styleId")
                var name = ""
                var basedOn: String? = null
                var outline = -1
                var bold: Boolean? = null
                var italic: Boolean? = null
                p.walk(onStart = {
                    when (p.name) {
                        "name" -> name = p.attr("val").orEmpty()
                        "basedOn" -> basedOn = p.attr("val")
                        "outlineLvl" -> outline = p.attr("val")?.toIntOrNull() ?: -1
                        "b" -> bold = onOff(p.attr("val"))
                        "i" -> italic = onOff(p.attr("val"))
                        "pPr", "rPr" -> return@walk
                    }
                    p.skipElement()
                })
                val lower = name.lowercase()
                val heading = when {
                    lower == "title" -> 1
                    lower == "subtitle" -> 2
                    lower.startsWith("heading ") -> lower.removePrefix("heading ").trim().toIntOrNull()?.coerceIn(1, 6) ?: 0
                    outline in 0..8 -> (outline + 1).coerceAtMost(6)
                    else -> 0
                }
                if (id != null) {
                    styles[id] = ParagraphStyle(
                        heading, basedOn,
                        bulletList = lower.startsWith("list bullet"),
                        numberList = lower.startsWith("list number"),
                        bold = bold, italic = italic,
                    )
                }
            } else {
                p.skipElement()
            }
        })
    }

    /** A style setting, looked up through the styles it is based on. */
    private fun <T> styleValue(id: String?, pick: (ParagraphStyle) -> T?): T? {
        var current = id
        repeat(10) {
            val style = styles[current ?: return null] ?: return null
            pick(style)?.let { return it }
            current = style.basedOn
        }
        return null
    }

    private fun readNumbering(part: String) {
        if (!pkg.zip.has(part)) return
        val abstract = HashMap<String, Map<Int, ListLevel>>()
        val nums = HashMap<String, String>()
        val p = pkg.zip.xml(part, pkg.xml)
        p.walk(onStart = {
            when (p.name) {
                "abstractNum" -> {
                    val id = p.attr("abstractNumId")
                    val levels = HashMap<Int, ListLevel>()
                    p.walk(onStart = {
                        if (p.name == "lvl") {
                            val ilvl = p.attr("ilvl")?.toIntOrNull() ?: 0
                            var format = "decimal"
                            var start = 1
                            var text = ""
                            p.walk(onStart = {
                                when (p.name) {
                                    "numFmt" -> format = p.attr("val") ?: format
                                    "start" -> start = p.attr("val")?.toIntOrNull() ?: 1
                                    "lvlText" -> text = p.attr("val").orEmpty()
                                }
                                p.skipElement()
                            })
                            levels[ilvl] = ListLevel(format, start, text)
                        } else {
                            p.skipElement()
                        }
                    })
                    if (id != null) abstract[id] = levels
                }
                "num" -> {
                    val id = p.attr("numId")
                    var abstractId: String? = null
                    p.walk(onStart = {
                        if (p.name == "abstractNumId") abstractId = p.attr("val")
                        p.skipElement()
                    })
                    if (id != null && abstractId != null) nums[id] = abstractId!!
                }
                else -> p.skipElement()
            }
        })
        for ((num, abs) in nums) abstract[abs]?.let { numbering[num] = it }
    }

    /** Paragraphs and tables inside the body, a table cell or a content control. */
    private fun readBlocks(p: XmlPullParser, out: (DocBlock) -> Unit) {
        p.walk(onStart = {
            when (p.name) {
                "p" -> readParagraph(p, out)
                "tbl" -> out(readTable(p))
                "sectPr", "sdtPr", "sdtEndPr", "del", "moveFrom", "bookmarkStart", "bookmarkEnd" -> p.skipElement()
                else -> Unit
            }
        })
    }

    private fun readParagraph(p: XmlPullParser, out: (DocBlock) -> Unit) {
        var style: String? = null
        var numId: String? = null
        var ilvl = 0
        var outline = -1
        val runs = ArrayList<TextRun>()
        val pictures = ArrayList<String>()
        p.walk(onStart = {
            when (p.name) {
                "pPr" -> p.walk(onStart = {
                    when (p.name) {
                        "pStyle" -> style = p.attr("val")
                        "outlineLvl" -> outline = p.attr("val")?.toIntOrNull() ?: -1
                        "ilvl" -> ilvl = p.attr("val")?.toIntOrNull()?.coerceIn(0, 8) ?: 0
                        "numId" -> numId = p.attr("val")
                        "numPr" -> return@walk
                    }
                    p.skipElement()
                })
                "r" -> readRun(p, style, runs, pictures)
                "del", "moveFrom", "commentRangeStart", "commentRangeEnd" -> p.skipElement()
                else -> Unit
            }
        })
        val heading = styleValue(style) { s -> s.heading.takeIf { it > 0 } }
            ?: outline.takeIf { it in 0..8 }?.let { (it + 1).coerceAtMost(6) }
            ?: style?.takeIf { it !in styles }?.let(::headingFromStyleId)
            ?: 0
        val level = numbering[numId]
        val listStyle = styleValue(style) { s -> if (s.bulletList) "bullet" else if (s.numberList) "decimal" else null }
        when {
            numId != null && numId != "0" && level != null -> {
                out(DocBlock.Paragraph(runs, heading, listLevel = ilvl, marker = marker(numId!!, ilvl, level)))
            }
            listStyle != null && heading == 0 -> {
                val marker = if (listStyle == "bullet") BULLET else "${count(style.orEmpty(), 0, 1)}."
                out(DocBlock.Paragraph(runs, 0, listLevel = 0, marker = marker))
            }
            else -> out(DocBlock.Paragraph(runs, heading))
        }
        pictures.forEach { out(DocBlock.Image(it)) }
    }

    private fun count(key: String, ilvl: Int, start: Int): Int {
        val c = counters.getOrPut(key) { IntArray(9) { Int.MIN_VALUE } }
        c[ilvl] = if (c[ilvl] == Int.MIN_VALUE) start else c[ilvl] + 1
        for (deeper in ilvl + 1 until 9) c[deeper] = Int.MIN_VALUE
        return c[ilvl]
    }

    private fun marker(numId: String, ilvl: Int, levels: Map<Int, ListLevel>): String {
        val level = levels[ilvl] ?: return BULLET
        if (level.format == "bullet") return BULLET
        if (level.format == "none") return ""
        count(numId, ilvl, level.start)
        val c = counters.getValue(numId)
        val text = level.text.ifEmpty { "%${ilvl + 1}." }
        return Regex("%([1-9])").replace(text) { m ->
            val i = m.groupValues[1].toInt() - 1
            val value = c.getOrNull(i)?.takeIf { it != Int.MIN_VALUE } ?: (levels[i]?.start ?: 1)
            formatNumber(value, levels[i]?.format ?: "decimal")
        }
    }

    private fun readRun(p: XmlPullParser, paragraphStyle: String?, runs: MutableList<TextRun>, pictures: MutableList<String>) {
        var bold = styleValue(paragraphStyle) { it.bold } ?: false
        var italic = styleValue(paragraphStyle) { it.italic } ?: false
        var underline = false
        val text = StringBuilder()
        p.walk(onStart = {
            when (p.name) {
                "rPr" -> p.walk(onStart = {
                    when (p.name) {
                        "b" -> bold = onOff(p.attr("val"))
                        "i" -> italic = onOff(p.attr("val"))
                        "u" -> underline = p.attr("val").let { it == null || it != "none" }
                        "rStyle" -> {
                            styleValue(p.attr("val")) { it.bold }?.let { bold = it }
                            styleValue(p.attr("val")) { it.italic }?.let { italic = it }
                        }
                    }
                    p.skipElement()
                })
                "t" -> text.append(p.allText())
                "tab", "ptab" -> {
                    text.append('\t')
                    p.skipElement()
                }
                "br", "cr" -> {
                    text.append('\n')
                    p.skipElement()
                }
                "noBreakHyphen" -> {
                    text.append('-')
                    p.skipElement()
                }
                "drawing", "pict", "object" -> collectPictures(p, pictures)
                else -> p.skipElement()
            }
        })
        runs.addRun(text.toString(), bold, italic, underline)
    }

    /** Pictures inside a drawing; text boxes in it are left out. */
    private fun collectPictures(p: XmlPullParser, pictures: MutableList<String>) {
        p.walk(onStart = {
            when (p.name) {
                "blip" -> {
                    p.attr(REL_NS, "embed")?.let { id -> rels[id]?.target?.takeIf(::isDrawablePicture)?.let { pictures += it } }
                    p.skipElement()
                }
                "imagedata" -> {
                    p.attr(REL_NS, "id")?.let { id -> rels[id]?.target?.takeIf(::isDrawablePicture)?.let { pictures += it } }
                    p.skipElement()
                }
                "txbxContent", "textbox" -> p.skipElement()
                else -> Unit
            }
        })
    }

    private fun readTable(p: XmlPullParser): DocBlock.Table {
        val rows = ArrayList<List<String>>()
        p.walk(onStart = {
            when (p.name) {
                "tr" -> {
                    val cells = ArrayList<String>()
                    p.walk(onStart = {
                        when (p.name) {
                            "tc" -> cells += cellText(p)
                            "trPr", "tblPrEx" -> p.skipElement()
                            else -> Unit
                        }
                    })
                    rows += cells
                }
                "tblPr", "tblGrid" -> p.skipElement()
                else -> Unit
            }
        })
        return DocBlock.Table(rows)
    }

    private fun cellText(p: XmlPullParser): String {
        val lines = ArrayList<String>()
        readBlocks(p) { block ->
            when (block) {
                is DocBlock.Paragraph -> lines += (if (block.marker.isNotEmpty()) block.marker + " " else "") + block.text
                is DocBlock.Table -> block.rows.forEach { lines += it.joinToString("  ") }
                else -> Unit
            }
        }
        return lines.joinToString("\n").trim()
    }
}

internal const val BULLET = "\u2022"

/** For files without a styles part: Word's own style ids, like "Heading1" or "Title". */
internal fun headingFromStyleId(id: String): Int? {
    val lower = id.lowercase()
    return when {
        lower == "title" -> 1
        lower == "subtitle" -> 2
        lower.startsWith("heading") -> lower.removePrefix("heading").trim().toIntOrNull()?.takeIf { it in 1..9 }?.coerceAtMost(6)
        else -> null
    }
}

/** A list number in the style Word and LibreOffice use: 3, c, C, iii or III. */
internal fun formatNumber(n: Int, format: String): String = when (format) {
    "lowerLetter", "a" -> letters(n).lowercase()
    "upperLetter", "A" -> letters(n)
    "lowerRoman", "i" -> roman(n).lowercase()
    "upperRoman", "I" -> roman(n)
    else -> n.toString()
}

private fun letters(n: Int): String {
    if (n <= 0) return n.toString()
    // a, b, ... z, aa, bb, ... as Word counts.
    val letter = 'A' + (n - 1) % 26
    return letter.toString().repeat((n - 1) / 26 + 1)
}

private fun roman(n: Int): String {
    if (n !in 1..3999) return n.toString()
    val values = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
    val symbols = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
    var rest = n
    val sb = StringBuilder()
    for (i in values.indices) while (rest >= values[i]) {
        sb.append(symbols[i])
        rest -= values[i]
    }
    return sb.toString()
}

/** Reads a PowerPoint presentation (.pptx): the text and pictures of each slide, in order. */
internal class PptxReader(private val pkg: OoxmlPackage, private val limits: DocLimits) {
    private val sink = BlockSink(limits)

    fun read(): DocContent.Text {
        val main = pkg.mainPart("ppt/presentation.xml")
        val rels = pkg.relationships(main)
        val slides = ArrayList<String>()
        val p = pkg.zip.xml(main, pkg.xml)
        p.walk(onStart = {
            when (p.name) {
                "sldIdLst" -> Unit
                "sldId" -> {
                    p.attr(REL_NS, "id")?.let { id -> rels[id]?.target?.let { slides += it } }
                    p.skipElement()
                }
                else -> p.skipElement()
            }
        })
        try {
            slides.take(limits.maxSlides).forEachIndexed { i, part ->
                sink.add(DocBlock.SlideStart(i + 1))
                if (pkg.zip.has(part)) readSlide(part)
            }
        } catch (_: BlockSink.Full) {
            // Long presentation: show what fits.
        }
        val result = sink.result()
        return if (slides.size > limits.maxSlides) result.copy(truncated = true) else result
    }

    private fun readSlide(part: String) {
        val rels = pkg.relationships(part)
        val p = pkg.zip.xml(part, pkg.xml)
        p.walk(onStart = {
            when (p.name) {
                "sp" -> readShape(p)
                "pic" -> readPicture(p, rels)
                "graphicFrame" -> readFrame(p)
                "clrMapOvr", "transition", "timing", "extLst" -> p.skipElement()
                else -> Unit
            }
        })
    }

    private fun readShape(p: XmlPullParser) {
        var heading = 0
        p.walk(onStart = {
            when (p.name) {
                "ph" -> {
                    heading = when (p.attr("type")) {
                        "title", "ctrTitle" -> 1
                        "subTitle" -> 2
                        else -> 0
                    }
                    p.skipElement()
                }
                "txBody" -> readTextBody(p, heading)
                "spPr", "style" -> p.skipElement()
                else -> Unit
            }
        })
    }

    private fun readTextBody(p: XmlPullParser, heading: Int) {
        p.walk(onStart = {
            if (p.name == "p") readParagraph(p, heading) else p.skipElement()
        })
    }

    private fun readParagraph(p: XmlPullParser, heading: Int) {
        val runs = ArrayList<TextRun>()
        var level = 0
        var bullet = false
        p.walk(onStart = {
            when (p.name) {
                "pPr" -> {
                    level = p.attr("lvl")?.toIntOrNull()?.coerceIn(0, 8) ?: 0
                    p.walk(onStart = {
                        if (p.name == "buChar" || p.name == "buAutoNum") bullet = true
                        p.skipElement()
                    })
                }
                "r", "fld" -> {
                    var bold = false
                    var italic = false
                    var underline = false
                    val text = StringBuilder()
                    p.walk(onStart = {
                        when (p.name) {
                            "rPr" -> {
                                bold = isTrue(p.attr("b"))
                                italic = isTrue(p.attr("i"))
                                underline = p.attr("u").let { it != null && it != "none" }
                                p.skipElement()
                            }
                            "t" -> text.append(p.allText())
                            else -> p.skipElement()
                        }
                    })
                    runs.addRun(text.toString(), bold, italic, underline)
                }
                "br" -> {
                    runs.addRun("\n", false, false, false)
                    p.skipElement()
                }
                else -> p.skipElement()
            }
        })
        if (runs.isEmpty()) return
        if (bullet && heading == 0) {
            sink.add(DocBlock.Paragraph(runs, 0, listLevel = level, marker = BULLET))
        } else {
            sink.add(DocBlock.Paragraph(runs, heading))
        }
    }

    private fun readPicture(p: XmlPullParser, rels: Map<String, OoxmlPackage.Rel>) {
        p.walk(onStart = {
            if (p.name == "blip") {
                p.attr(REL_NS, "embed")?.let { id ->
                    rels[id]?.target?.takeIf(::isDrawablePicture)?.let { sink.add(DocBlock.Image(it)) }
                }
                p.skipElement()
            }
        })
    }

    private fun readFrame(p: XmlPullParser) {
        p.walk(onStart = {
            if (p.name == "tbl") {
                val rows = ArrayList<List<String>>()
                p.walk(onStart = {
                    if (p.name == "tr") {
                        val cells = ArrayList<String>()
                        p.walk(onStart = {
                            if (p.name == "tc") {
                                val lines = ArrayList<String>()
                                p.walk(onStart = {
                                    if (p.name == "t") lines += p.allText()
                                    else if (p.name == "p" && lines.isNotEmpty()) lines += "\n"
                                })
                                cells += lines.joinToString("").trim()
                            } else {
                                p.skipElement()
                            }
                        })
                        rows += cells
                    } else {
                        p.skipElement()
                    }
                })
                sink.add(DocBlock.Table(rows))
            }
        })
    }
}
