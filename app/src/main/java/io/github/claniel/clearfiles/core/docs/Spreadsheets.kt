package io.github.claniel.clearfiles.core.docs

import org.xmlpull.v1.XmlPullParser
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

/** Collects the cells of one sheet within the limits; rows and columns count from 0. */
internal class GridBuilder(private val limits: DocLimits, private val cellBudget: IntArray) {
    private val rows = java.util.TreeMap<Int, java.util.TreeMap<Int, String>>()
    var truncated = false
        private set

    /** False once the sheet is full: the caller can stop reading it. */
    fun put(row: Int, column: Int, value: String): Boolean {
        if (value.isEmpty()) return true
        if (row >= limits.maxRows || cellBudget[0] <= 0) {
            truncated = true
            return false
        }
        if (column >= limits.maxColumns || column < 0 || row < 0) {
            truncated = true
            return true
        }
        val previous = rows.getOrPut(row) { java.util.TreeMap() }.put(column, value)
        if (previous == null) cellBudget[0]--
        return true
    }

    fun build(name: String): Sheet {
        if (rows.isEmpty()) return Sheet(name, emptyList(), truncated)
        val last = rows.lastKey()
        val out = ArrayList<List<String>>(last + 1)
        for (r in 0..last) {
            val cells = rows[r]
            if (cells == null) {
                out += emptyList<String>()
            } else {
                val width = cells.lastKey() + 1
                out += List(width) { cells[it].orEmpty() }
            }
        }
        return Sheet(name, out, truncated)
    }
}

/** "B12" to (11, 1). Null when it is not a cell reference. */
internal fun parseCellRef(ref: String): Pair<Int, Int>? {
    var i = 0
    var column = 0
    while (i < ref.length && ref[i].isLetter()) {
        column = column * 26 + (ref[i].uppercaseChar() - 'A' + 1)
        if (column > 100_000) return null
        i++
    }
    if (i == 0 || i == ref.length) return null
    val row = ref.substring(i).toIntOrNull() ?: return null
    if (row < 1) return null
    return (row - 1) to (column - 1)
}

/** Column name as spreadsheets show it: 0 is A, 25 is Z, 26 is AA. */
fun columnName(index: Int): String {
    var n = index + 1
    val sb = StringBuilder()
    while (n > 0) {
        val rem = (n - 1) % 26
        sb.append('A' + rem)
        n = (n - 1) / 26
    }
    return sb.reverse().toString()
}

/** Reads an Excel workbook (.xlsx): every sheet with the values shown in its cells. */
internal class XlsxReader(private val pkg: OoxmlPackage, private val limits: DocLimits, private val locale: Locale) {
    private val shared = ArrayList<String>()
    private val formats = HashMap<Int, String>()
    private val cellFormats = ArrayList<Int>()
    private var date1904 = false

    fun read(): DocContent.Workbook {
        val main = pkg.mainPart("xl/workbook.xml")
        val rels = pkg.relationships(main)
        val sheets = ArrayList<Pair<String, String>>()
        val p = pkg.zip.xml(main, pkg.xml)
        p.walk(onStart = {
            when (p.name) {
                "workbookPr" -> {
                    date1904 = isTrue(p.attr("date1904"))
                    p.skipElement()
                }
                "sheets" -> Unit
                "sheet" -> {
                    val name = p.attr("name").orEmpty()
                    p.attr("relationships", "id")?.let { id -> rels[id]?.target?.let { sheets += name to it } }
                    p.skipElement()
                }
                else -> p.skipElement()
            }
        })
        rels.values.firstOrNull { it.type.endsWith("/sharedStrings") }?.target?.let { if (pkg.zip.has(it)) readShared(it) }
        rels.values.firstOrNull { it.type.endsWith("/styles") }?.target?.let { if (pkg.zip.has(it)) readStyles(it) }

        val budget = intArrayOf(limits.maxCells)
        val out = ArrayList<Sheet>()
        for ((name, part) in sheets.take(limits.maxSheets)) {
            if (!pkg.zip.has(part)) continue
            out += readSheet(name, part, GridBuilder(limits, budget))
        }
        if (out.isEmpty()) out += Sheet("", emptyList(), false)
        return DocContent.Workbook(out)
    }

    private fun readShared(part: String) {
        val p = pkg.zip.xml(part, pkg.xml)
        p.walk(onStart = {
            if (p.name == "si") {
                if (shared.size >= limits.maxSharedStrings) throw DocException(DocProblem.TOO_BIG)
                shared += inlineText(p)
            } else {
                p.skipElement()
            }
        })
    }

    /** The text of a shared or inline string, formatted runs joined, phonetic hints left out. */
    private fun inlineText(p: XmlPullParser): String {
        val sb = StringBuilder()
        p.walk(onStart = {
            when (p.name) {
                "t" -> sb.append(p.allText())
                "rPh", "rPr", "phoneticPr" -> p.skipElement()
                else -> Unit
            }
        })
        return sb.toString()
    }

    private fun readStyles(part: String) {
        val p = pkg.zip.xml(part, pkg.xml)
        p.walk(onStart = {
            when (p.name) {
                "numFmts" -> p.walk(onStart = {
                    if (p.name == "numFmt") {
                        val id = p.attr("numFmtId")?.toIntOrNull()
                        val code = p.attr("formatCode")
                        if (id != null && code != null) formats[id] = code
                    }
                    p.skipElement()
                })
                "cellXfs" -> p.walk(onStart = {
                    if (p.name == "xf") cellFormats += p.attr("numFmtId")?.toIntOrNull() ?: 0
                    p.skipElement()
                })
                else -> p.skipElement()
            }
        })
    }

    private fun readSheet(name: String, part: String, grid: GridBuilder): Sheet {
        val p = pkg.zip.xml(part, pkg.xml)
        try {
            p.walk(onStart = {
                if (p.name == "sheetData") readRows(p, grid) else p.skipElement()
            })
        } catch (_: SheetFull) {
            // The rest of this sheet is over the limits.
        }
        return grid.build(name)
    }

    private class SheetFull : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    private fun readRows(p: XmlPullParser, grid: GridBuilder) {
        var nextRow = 0
        p.walk(onStart = {
            if (p.name == "row") {
                val row = p.attr("r")?.toIntOrNull()?.minus(1) ?: nextRow
                nextRow = row + 1
                var nextColumn = 0
                p.walk(onStart = {
                    if (p.name == "c") {
                        val ref = p.attr("r")?.let(::parseCellRef)
                        val column = ref?.second ?: nextColumn
                        nextColumn = column + 1
                        val value = readCell(p)
                        if (!grid.put(ref?.first ?: row, column, value)) throw SheetFull()
                    } else {
                        p.skipElement()
                    }
                })
            } else {
                p.skipElement()
            }
        })
    }

    private fun readCell(p: XmlPullParser): String {
        val type = p.attr("t") ?: "n"
        val style = p.attr("s")?.toIntOrNull() ?: 0
        var raw: String? = null
        var inline: String? = null
        p.walk(onStart = {
            when (p.name) {
                "v" -> raw = p.allText()
                "is" -> inline = inlineText(p)
                else -> p.skipElement()
            }
        })
        val v = raw
        return when (type) {
            "s" -> v?.trim()?.toIntOrNull()?.let { shared.getOrNull(it) }.orEmpty()
            "inlineStr" -> inline ?: v.orEmpty()
            "str", "e" -> v.orEmpty()
            "b" -> if (v?.trim() == "1") "TRUE" else if (v == null) "" else "FALSE"
            "d" -> v.orEmpty().replace('T', ' ').removeSuffix("Z")
            else -> {
                val number = v?.trim()?.toDoubleOrNull() ?: return v.orEmpty()
                val id = cellFormats.getOrNull(style) ?: 0
                CellFormat.format(number, id, formats[id], date1904, locale)
            }
        }
    }
}

/** Shows a spreadsheet number the way its cell format asks, for the common formats. */
object CellFormat {
    private val builtIn = mapOf(
        1 to "0", 2 to "0.00", 3 to "#,##0", 4 to "#,##0.00", 9 to "0%", 10 to "0.00%", 11 to "0.00E+00",
        37 to "#,##0", 38 to "#,##0", 39 to "#,##0.00", 40 to "#,##0.00", 48 to "##0.0E+0",
    )
    private val builtInDates = (14..22).toSet() + (45..47).toSet()

    fun format(value: Double, id: Int, code: String?, date1904: Boolean, locale: Locale): String {
        if (value.isNaN() || value.isInfinite()) return value.toString()
        val fmt = code ?: builtIn[id]
        if (id in builtInDates || (fmt != null && isDateFormat(fmt))) {
            return formatDate(value, id, fmt, date1904) ?: general(value, locale)
        }
        if (fmt == null || fmt.equals("General", ignoreCase = true) || fmt == "@") return general(value, locale)
        val section = firstSection(fmt)
        val plain = stripLiterals(section)
        val percent = plain.contains('%')
        val scientific = plain.contains("E+", ignoreCase = true) || plain.contains("E-", ignoreCase = true)
        val decimals = Regex("""\.([0#?]+)""").find(plain)?.groupValues?.get(1)?.length ?: 0
        val grouping = plain.contains(',') && plain.substringBefore('.').contains(Regex("[0#?],[0#?]"))
        val symbols = DecimalFormatSymbols.getInstance(locale)
        val number = if (percent) value * 100 else value
        val pattern = if (scientific) {
            "0." + "0".repeat(decimals.coerceAtLeast(1)) + "E00"
        } else {
            (if (grouping) "#,##0" else "0") + (if (decimals > 0) "." + "0".repeat(decimals) else "")
        }
        // Spreadsheets round halves away from zero (2.5 to 3), not to the even neighbour.
        val (prefix, suffix) = affixes(section)
        val negative = number < 0 && prefix.isNotEmpty()
        val text = DecimalFormat(pattern, symbols).apply { roundingMode = RoundingMode.HALF_UP }
            .format(if (negative) -number else number)
        return (if (negative) "-" else "") + prefix + text + (if (percent) "%" else "") + suffix
    }

    /**
     * The text a number format shows before and after the number: quoted text, escaped
     * characters, currency symbols like `[$€-407]`, and the few characters Excel shows as they are.
     */
    internal fun affixes(section: String): Pair<String, String> {
        val prefix = StringBuilder()
        val suffix = StringBuilder()
        var seenDigit = false
        fun add(text: CharSequence) {
            (if (seenDigit) suffix else prefix).append(text)
        }
        var i = 0
        while (i < section.length) {
            val c = section[i]
            when {
                c == '"' -> {
                    val end = section.indexOf('"', i + 1).let { if (it < 0) section.length else it }
                    add(section.substring(i + 1, end))
                    i = end + 1
                    continue
                }
                c == '\\' && i + 1 < section.length -> {
                    add(section[i + 1].toString())
                    i += 2
                    continue
                }
                c == '[' -> {
                    val end = section.indexOf(']', i + 1).let { if (it < 0) section.length else it }
                    val inner = section.substring(i + 1, end)
                    if (inner.startsWith("$")) add(inner.drop(1).substringBefore('-'))
                    i = end + 1
                    continue
                }
                c == '_' -> {
                    add(" ")
                    i += 2
                    continue
                }
                c == '*' -> {
                    i += 2
                    continue
                }
                (c == 'E' || c == 'e') && i + 1 < section.length && (section[i + 1] == '+' || section[i + 1] == '-') -> {
                    i += 2
                    continue
                }
                c == '0' || c == '#' || c == '?' -> {
                    // Text between two digit places is not an affix.
                    seenDigit = true
                    suffix.setLength(0)
                }
                c == '.' || c == ',' || c == '%' -> Unit
                c in AFFIX_CHARS -> add(c.toString())
                else -> Unit
            }
            i++
        }
        return prefix.toString().trimStart() to suffix.toString().trimEnd()
    }

    private const val AFFIX_CHARS = "$-+/():!^&'~{}<>= \u20ac\u00a3\u00a5"

    /** Excel's "General": whole numbers as they are, others with up to 10 significant digits. */
    fun general(value: Double, locale: Locale): String {
        val symbols = DecimalFormatSymbols.getInstance(locale)
        if (value == floor(value) && abs(value) < 1e15) return value.toLong().toString()
        val a = abs(value)
        if (a < 1e-9 || a >= 1e15) return DecimalFormat("0.#####E0", symbols).format(value)
        val rounded = BigDecimal(value).round(MathContext(10)).stripTrailingZeros().toPlainString()
        return rounded.replace('.', symbols.decimalSeparator)
    }

    private fun firstSection(code: String): String {
        var quoted = false
        for ((i, c) in code.withIndex()) {
            if (c == '"') quoted = !quoted
            if (c == ';' && !quoted) return code.substring(0, i)
        }
        return code
    }

    /** The format code without quoted text, [colors and locales] and escaped characters. */
    private fun stripLiterals(code: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < code.length) {
            when (val c = code[i]) {
                '"' -> {
                    val end = code.indexOf('"', i + 1)
                    i = if (end < 0) code.length else end + 1
                    continue
                }
                '[' -> {
                    val end = code.indexOf(']', i + 1)
                    i = if (end < 0) code.length else end + 1
                    continue
                }
                '\\', '_', '*' -> {
                    i += 2
                    continue
                }
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString()
    }

    fun isDateFormat(code: String): Boolean {
        val plain = stripLiterals(firstSection(code)).lowercase()
        if (plain == "general") return false
        return plain.any { it == 'y' || it == 'd' || it == 'h' || it == 's' } ||
            (plain.contains('m') && !plain.contains('0') && !plain.contains('#'))
    }

    private fun formatDate(value: Double, id: Int, code: String?, date1904: Boolean): String? {
        if (value < 0 || value > 2_958_465) return null
        val plain = code?.let { stripLiterals(firstSection(it)).lowercase() }.orEmpty()
        val hasDate = id in 14..17 || id == 22 || plain.contains('y') || plain.contains('d') ||
            (plain.contains('m') && !plain.contains('h') && !plain.contains('s'))
        val hasTime = id in 18..22 || id in 45..47 || plain.contains('h') || plain.contains('s')
        val days = floor(value).toLong()
        val millis = ((value - days) * 86_400_000).roundToLong()
        val epoch = when {
            date1904 -> LocalDate.of(1904, 1, 1)
            // Excel counts 29 February 1900, which never existed; dates before it are one day off.
            days < 60 -> LocalDate.of(1899, 12, 31)
            else -> LocalDate.of(1899, 12, 30)
        }
        val time = LocalDateTime.of(epoch, java.time.LocalTime.MIDNIGHT).plusDays(days).plusNanos(millis * 1_000_000)
        val showSeconds = plain.contains('s') || id == 21 || id == 46 || id == 47
        val timePattern = if (showSeconds) "HH:mm:ss" else "HH:mm"
        val pattern = when {
            hasDate && hasTime -> "yyyy-MM-dd $timePattern"
            hasTime && !hasDate -> timePattern
            else -> "yyyy-MM-dd"
        }
        return time.format(DateTimeFormatter.ofPattern(pattern, Locale.ROOT))
    }
}
