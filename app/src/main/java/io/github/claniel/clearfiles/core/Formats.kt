package io.github.claniel.clearfiles.core

import java.util.Locale
import kotlin.math.abs

/**
 * Human readable sizes with the same 1000 based units Android uses in Settings,
 * so "free space" here matches what the phone itself shows.
 */
fun formatSize(bytes: Long, locale: Locale = Locale.getDefault()): String {
    if (abs(bytes) < 1000) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB", "PB")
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
