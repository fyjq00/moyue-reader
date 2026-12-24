package com.moyue.reader.core.comic

/**
 * Path-aware natural order comparator for comic pages and chapter folders.
 * Ensures e.g. `ch2/page2.jpg` < `ch2/page10.jpg` < `ch10/page1.jpg`,
 * without integer overflow on long numeric sequences.
 */
object NaturalOrderComparator : Comparator<String> {

    private val IMAGE_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "avif", "heic",
    )

    fun isSupportedImageName(entryPath: String): Boolean {
        val normalized = entryPath.replace('\\', '/')
        if (normalized.isBlank() || normalized.endsWith('/')) return false
        val segments = normalized.split('/')
        if (segments.any { seg ->
                seg == "__MACOSX" ||
                    seg.startsWith(".") ||
                    seg.equals("Thumbs.db", ignoreCase = true) ||
                    seg.equals("desktop.ini", ignoreCase = true)
            }
        ) {
            return false
        }
        val fileName = segments.last()
        val dot = fileName.lastIndexOf('.')
        if (dot <= 0 || dot == fileName.lastIndex) return false
        val ext = fileName.substring(dot + 1).lowercase()
        return ext in IMAGE_EXTENSIONS
    }

    override fun compare(a: String, b: String): Int {
        val segsA = a.replace('\\', '/').trim('/').split('/')
        val segsB = b.replace('\\', '/').trim('/').split('/')
        val minSegs = minOf(segsA.size, segsB.size)
        for (i in 0 until minSegs) {
            val cmp = compareNaturalSegment(segsA[i], segsB[i])
            if (cmp != 0) return cmp
        }
        return segsA.size.compareTo(segsB.size)
    }

    fun compareNaturalSegment(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        val lenA = a.length
        val lenB = b.length

        while (ia < lenA && ib < lenB) {
            val ca = a[ia]
            val cb = b[ib]

            if (ca.isDigit() && cb.isDigit()) {
                val startA = ia
                while (ia < lenA && a[ia].isDigit()) ia++
                val startB = ib
                while (ib < lenB && b[ib].isDigit()) ib++

                val cmp = compareDigitRuns(a, startA, ia, b, startB, ib)
                if (cmp != 0) return cmp
            } else {
                val la = ca.lowercaseChar()
                val lb = cb.lowercaseChar()
                if (la != lb) return la.compareTo(lb)
                ia++
                ib++
            }
        }
        return (lenA - ia).compareTo(lenB - ib)
    }

    private fun compareDigitRuns(
        a: String,
        startA: Int,
        endA: Int,
        b: String,
        startB: Int,
        endB: Int,
    ): Int {
        var nzA = startA
        while (nzA < endA - 1 && a[nzA] == '0') nzA++
        var nzB = startB
        while (nzB < endB - 1 && b[nzB] == '0') nzB++

        val sigLenA = endA - nzA
        val sigLenB = endB - nzB
        if (sigLenA != sigLenB) return sigLenA.compareTo(sigLenB)

        for (offset in 0 until sigLenA) {
            val da = a[nzA + offset]
            val db = b[nzB + offset]
            if (da != db) return da.compareTo(db)
        }

        // Numeric values are equal; prefer fewer leading zeros first (e.g. "1" before "01")
        return (endA - startA).compareTo(endB - startB)
    }
}
