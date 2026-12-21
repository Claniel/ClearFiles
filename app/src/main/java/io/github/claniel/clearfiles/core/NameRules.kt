package io.github.claniel.clearfiles.core

import java.io.File

enum class NameProblem { EMPTY, TOO_LONG, INVALID_CHARACTER, RESERVED, ALREADY_EXISTS }

object NameRules {
    /** Characters Android file systems (FAT/exFAT on SD cards included) do not accept. */
    private const val FORBIDDEN = "/\\:*?\"<>|"
    private const val MAX_BYTES = 255

    /** Returns what is wrong with [name], or null when it can be used. */
    fun problem(name: String): NameProblem? {
        val trimmed = name.trim()
        return when {
            trimmed.isEmpty() -> NameProblem.EMPTY
            trimmed == "." || trimmed == ".." -> NameProblem.RESERVED
            trimmed.any { it in FORBIDDEN || it.code < 32 } -> NameProblem.INVALID_CHARACTER
            trimmed.toByteArray(Charsets.UTF_8).size > MAX_BYTES -> NameProblem.TOO_LONG
            else -> null
        }
    }

    /** Like [problem], plus a check that nothing else in [dir] already has the name. */
    fun problemIn(dir: File, name: String, current: File? = null): NameProblem? {
        problem(name)?.let { return it }
        val target = File(dir, name.trim())
        if (current != null && target.path == current.path) return null
        // Case only renames ("photo.JPG" to "photo.jpg") are allowed on case insensitive storage.
        if (current != null && target.name.equals(current.name, ignoreCase = true)) return null
        return if (target.exists()) NameProblem.ALREADY_EXISTS else null
    }

    private val COPY_SUFFIX = Regex("""^(.*) \((\d+)\)$""")
    private val DOUBLE_EXTENSIONS = listOf(".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst")

    /** Splits "report.final.pdf" into "report.final" and ".pdf", keeping ".tar.gz" together. */
    fun splitName(name: String, isDirectory: Boolean = false): Pair<String, String> {
        if (isDirectory) return name to ""
        val lower = name.lowercase()
        DOUBLE_EXTENSIONS.firstOrNull { lower.endsWith(it) && lower.length > it.length }?.let {
            return name.substring(0, name.length - it.length) to name.substring(name.length - it.length)
        }
        val dot = name.lastIndexOf('.')
        return if (dot <= 0 || dot == name.length - 1) name to "" else name.substring(0, dot) to name.substring(dot)
    }

    /**
     * A free name in [dir] for "keep both": "photo.jpg" becomes "photo (1).jpg", then "photo (2).jpg".
     * A name that already ends in " (n)" keeps counting from there instead of growing "(1) (1)".
     */
    fun uniqueName(dir: File, name: String, isDirectory: Boolean = false, taken: (File) -> Boolean = { it.exists() }): String {
        if (!taken(File(dir, name))) return name
        val (stem, ext) = splitName(name, isDirectory)
        val match = COPY_SUFFIX.matchEntire(stem)
        val base = match?.groupValues?.get(1) ?: stem
        var n = (match?.groupValues?.get(2)?.toIntOrNull() ?: 0) + 1
        while (true) {
            val candidate = "$base ($n)$ext"
            if (!taken(File(dir, candidate))) return candidate
            n++
        }
    }
}
