package io.github.claniel.clearfiles.core

enum class SortField { NAME, DATE, SIZE, TYPE }

data class SortSpec(
    val field: SortField = SortField.NAME,
    val ascending: Boolean = true,
    val foldersFirst: Boolean = true,
)

/**
 * Compares names the way people expect: case does not matter and numbers count as numbers,
 * so "IMG_2.jpg" comes before "IMG_10.jpg".
 */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val startA = i
                val startB = j
                while (i < a.length && a[i].isDigit()) i++
                while (j < b.length && b[j].isDigit()) j++
                val numA = a.substring(startA, i).trimStart('0')
                val numB = b.substring(startB, j).trimStart('0')
                if (numA.length != numB.length) return numA.length - numB.length
                val cmp = numA.compareTo(numB)
                if (cmp != 0) return cmp
                // Same number value: fewer leading zeros first ("1" before "01").
                val zeros = (i - startA) - (j - startB)
                if (zeros != 0) return zeros
            } else {
                val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (cmp != 0) return cmp
                i++
                j++
            }
        }
        val rest = (a.length - i) - (b.length - j)
        if (rest != 0) return rest
        // Fully equal ignoring case: keep the order stable and predictable.
        return a.compareTo(b)
    }
}

fun comparatorFor(spec: SortSpec): Comparator<FileItem> {
    val byName = Comparator<FileItem> { x, y -> NaturalOrder.compare(x.name, y.name) }
    val primary: Comparator<FileItem> = when (spec.field) {
        SortField.NAME -> byName
        SortField.DATE -> compareBy<FileItem> { it.lastModified }.then(byName)
        SortField.SIZE -> Comparator<FileItem> { x, y ->
            val sx = if (x.isDirectory) x.childCount.toLong() else x.size
            val sy = if (y.isDirectory) y.childCount.toLong() else y.size
            sx.compareTo(sy)
        }.then(byName)
        SortField.TYPE -> compareBy<FileItem> { it.extension }.then(byName)
    }
    val ordered = if (spec.ascending) primary else primary.reversed()
    return if (spec.foldersFirst) compareBy<FileItem> { !it.isDirectory }.then(ordered) else ordered
}

fun List<FileItem>.sortedWith(spec: SortSpec): List<FileItem> = sortedWith(comparatorFor(spec))
