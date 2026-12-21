package io.github.claniel.clearfiles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Every translation has every string, nothing extra, and the same placeholders as English,
 * so a translated screen can never crash on a missing or mismatched format argument.
 */
class TranslationsTest {
    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
    private val placeholder = Regex("""%(\d+\$)?[,]?[ds]""")

    /** name -> list of texts (one for a string, one per quantity for plurals) */
    private fun load(folder: String): Map<String, Map<String, String>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(res, "$folder/strings.xml"))
        val out = linkedMapOf<String, Map<String, String>>()
        val strings = doc.getElementsByTagName("string")
        for (i in 0 until strings.length) {
            val e = strings.item(i) as Element
            if (e.getAttribute("translatable") == "false") continue
            out[e.getAttribute("name")] = mapOf("" to e.textContent)
        }
        val plurals = doc.getElementsByTagName("plurals")
        for (i in 0 until plurals.length) {
            val e = plurals.item(i) as Element
            val items = e.getElementsByTagName("item")
            out[e.getAttribute("name")] = (0 until items.length).associate {
                val item = items.item(it) as Element
                item.getAttribute("quantity") to item.textContent
            }
        }
        return out
    }

    private fun placeholders(text: String) = placeholder.findAll(text).map { it.value }.toSortedSet()

    private fun check(folder: String) {
        val english = load("values")
        val translated = load(folder)
        assertEquals("missing in $folder", emptySet<String>(), english.keys - translated.keys)
        assertEquals("extra in $folder", emptySet<String>(), translated.keys - english.keys)
        for ((name, texts) in english) {
            val expected = placeholders(texts.getValue(texts.keys.last()))
            for ((quantity, text) in translated.getValue(name)) {
                assertTrue("$folder: $name is empty", text.isNotBlank())
                assertEquals("$folder: placeholders of $name $quantity", expected, placeholders(text))
            }
        }
    }

    @Test fun `every translation covers every string with the same placeholders`() {
        val folders = res.listFiles { f -> f.name.startsWith("values-") && File(f, "strings.xml").exists() }!!
            .map { it.name }
        assertTrue("values-bg is missing", "values-bg" in folders)
        folders.forEach(::check)
    }
}
