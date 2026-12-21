package io.github.claniel.clearfiles.core.docs

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.Closeable
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile

/** Makes a new XML pull parser. On the phone that is the platform parser, in tests kXML. */
fun interface XmlParserFactory {
    fun create(): XmlPullParser
}

/**
 * The ZIP container of an Office or OpenDocument file, read with limits: the number of entries,
 * the size of each part and of everything read together, and the compression ratio are checked
 * while reading (the sizes written in an archive can lie).
 */
internal class DocZip(file: File, private val limits: DocLimits) : Closeable {
    private val zip: ZipFile = try {
        ZipFile(file)
    } catch (e: ZipException) {
        throw DocException(DocProblem.DAMAGED, e)
    } catch (e: IOException) {
        throw DocException(DocProblem.UNREADABLE, e)
    }
    private val entries: Map<String, ZipEntry>
    private val lowerCase: Map<String, ZipEntry>
    private var totalRead = 0L

    /** Set when a limit was hit, so a parser error caused by it is reported as "too big". */
    var overLimit = false
        private set

    init {
        val map = HashMap<String, ZipEntry>()
        try {
            val all = zip.entries()
            while (all.hasMoreElements()) {
                val entry = all.nextElement()
                if (map.size >= limits.zip.maxEntries) throw DocException(DocProblem.TOO_BIG)
                if (!entry.isDirectory) map[entry.name.trimStart('/')] = entry
            }
        } catch (e: DocException) {
            zip.close()
            throw e
        } catch (e: IllegalArgumentException) {
            zip.close()
            throw DocException(DocProblem.DAMAGED, e)
        }
        entries = map
        lowerCase = map.mapKeys { it.key.lowercase() }
    }

    val names: Set<String> get() = entries.keys

    /** Part names in Office files are not case sensitive. */
    private fun find(name: String): ZipEntry? = entries[name] ?: lowerCase[name.lowercase()]

    fun has(name: String): Boolean = find(name) != null

    fun open(name: String, cap: Long = limits.maxPartBytes): InputStream {
        val entry = find(name) ?: throw DocException(DocProblem.DAMAGED)
        if (entry.size > cap) tooBig()
        val compressed = entry.compressedSize
        return Counted(zip.getInputStream(entry), cap, compressed)
    }

    fun readBytes(name: String, cap: Long = limits.maxPartBytes): ByteArray = open(name, cap).use { it.readBytes() }

    /** The part as an XML parser that is already on its root element. */
    fun xml(name: String, factory: XmlParserFactory): XmlPullParser = openXml(factory, open(name))

    private fun tooBig(): Nothing {
        overLimit = true
        throw DocException(DocProblem.TOO_BIG)
    }

    override fun close() = zip.close()

    private inner class Counted(input: InputStream, private val cap: Long, private val compressed: Long) :
        FilterInputStream(input) {
        private var count = 0L

        private fun add(n: Long) {
            if (n <= 0) return
            count += n
            totalRead += n
            if (count > cap || totalRead > limits.maxTotalBytes) tooBig()
            if (compressed > 0 && count > limits.zip.ratioFloorBytes && count / compressed > limits.zip.maxRatio) tooBig()
        }

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) add(1)
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            add(n.toLong())
            return n
        }

        override fun skip(n: Long): Long {
            val skipped = super.skip(n)
            add(skipped)
            return skipped
        }
    }
}

/**
 * Starts parsing and stops at the root element. A document type declaration is refused outright:
 * Office and OpenDocument files never have one, and it is what entity expansion attacks (XXE,
 * "billion laughs") need. The parser never loads anything from outside the file either way.
 */
internal fun openXml(factory: XmlParserFactory, input: InputStream): XmlPullParser {
    val p = factory.create()
    try {
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        p.setInput(input, null)
        while (true) {
            when (p.nextToken()) {
                XmlPullParser.DOCDECL -> throw DocException(DocProblem.UNSAFE)
                XmlPullParser.START_TAG -> return p
                XmlPullParser.END_DOCUMENT -> throw DocException(DocProblem.DAMAGED)
            }
        }
    } catch (e: XmlPullParserException) {
        throw DocException(DocProblem.DAMAGED, e)
    }
}

/** The attribute with this local name, whatever its namespace prefix. */
internal fun XmlPullParser.attr(name: String): String? {
    for (i in 0 until attributeCount) if (getAttributeName(i) == name) return getAttributeValue(i)
    return null
}

/** The attribute with this local name in a namespace whose URI contains [namespacePart]. */
internal fun XmlPullParser.attr(namespacePart: String, name: String): String? {
    for (i in 0 until attributeCount) {
        if (getAttributeName(i) == name && getAttributeNamespace(i).orEmpty().contains(namespacePart)) {
            return getAttributeValue(i)
        }
    }
    return null
}

/** Office "on/off" values: a missing value means on. */
internal fun onOff(value: String?): Boolean =
    value == null || value == "1" || value.equals("true", ignoreCase = true) || value.equals("on", ignoreCase = true)

/** A plain boolean attribute: only an explicit true value counts. */
internal fun isTrue(value: String?): Boolean =
    value == "1" || value.equals("true", ignoreCase = true) || value.equals("on", ignoreCase = true)

/**
 * Walks the content of the element the parser is on, until its end tag. [onStart] is called for
 * every element inside; it may read the whole element (then the walk continues after it) or do
 * nothing, which walks into it as if its children were children of this element.
 */
internal inline fun XmlPullParser.walk(onStart: () -> Unit, onText: (String) -> Unit = {}) {
    val level = depth
    while (true) {
        when (next()) {
            XmlPullParser.START_TAG -> onStart()
            XmlPullParser.TEXT -> onText(text)
            XmlPullParser.END_TAG -> if (depth == level) return
            XmlPullParser.END_DOCUMENT -> throw DocException(DocProblem.DAMAGED)
        }
    }
}

/** Skips the element the parser is on, with everything inside it. */
internal fun XmlPullParser.skipElement() {
    var level = 1
    while (level > 0) {
        when (next()) {
            XmlPullParser.START_TAG -> level++
            XmlPullParser.END_TAG -> level--
            XmlPullParser.END_DOCUMENT -> throw DocException(DocProblem.DAMAGED)
        }
    }
}

/** All the text inside the element the parser is on, children included. */
internal fun XmlPullParser.allText(): String {
    val sb = StringBuilder()
    walk(onStart = {}, onText = { sb.append(it) })
    return sb.toString()
}

/**
 * Resolves a relationship target against the part it belongs to: "media/a.png" from
 * "word/document.xml" is "word/media/a.png", "../media/a.png" from "ppt/slides/slide1.xml" is
 * "ppt/media/a.png", and "/xl/sheet1.xml" is absolute. Null when it leaves the package.
 */
internal fun resolvePart(base: String, target: String): String? {
    val clean = target.substringBefore('#').replace('\\', '/')
    // Links to the web or to other files are never followed.
    if (clean.contains("://") || clean.startsWith("file:", ignoreCase = true)) return null
    val parts = ArrayList<String>()
    if (!clean.startsWith("/")) parts += base.split('/').dropLast(1)
    for (p in clean.split('/')) {
        when (p) {
            "", "." -> Unit
            ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
            else -> parts += p
        }
    }
    return parts.joinToString("/").ifEmpty { null }
}

private const val PICTURE_EXTENSIONS = "png jpg jpeg gif bmp webp"

/** Pictures the phone can draw; EMF, WMF and SVG pictures in documents are left out. */
internal fun isDrawablePicture(entry: String): Boolean =
    entry.substringAfterLast('.', "").lowercase() in PICTURE_EXTENSIONS.split(' ')
