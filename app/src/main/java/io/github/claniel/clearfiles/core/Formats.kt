package io.github.claniel.clearfiles.core

import java.util.Locale
import kotlin.math.abs

/**
 * Human readable sizes with the same 1000 based units Android uses in Settings,
 * so "free space" here matches what the phone itself shows.
 */
fun formatSize(bytes: Long, locale: Locale = Locale.getDefault()): String {
    val symbols = sizeSymbols(locale)
    if (abs(bytes) < 1000) return "$bytes ${symbols[0]}"
    val units = symbols.copyOfRange(1, symbols.size)
    var value = bytes.toDouble()
    var unit = -1
    while (abs(value) >= 1000 && unit < units.lastIndex) {
        value /= 1000
        unit++
    }
    if (abs(value) >= 999.5 && unit < units.lastIndex) {
        value /= 1000
        unit++
    }
    val pattern = if (abs(value) < 10) "%.1f %s" else "%.0f %s"
    return String.format(locale, pattern, value, units[unit])
}

/** Byte, KB, MB, GB, TB, PB the way the phone writes them in that language. */
private fun sizeSymbols(locale: Locale): Array<String> = when (locale.language) {
    "bg" -> arrayOf("Б", "КБ", "МБ", "ГБ", "ТБ", "ПБ")
    else -> arrayOf("B", "KB", "MB", "GB", "TB", "PB")
}
