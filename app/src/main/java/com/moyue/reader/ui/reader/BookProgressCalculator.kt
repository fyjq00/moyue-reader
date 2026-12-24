package com.moyue.reader.ui.reader

import java.util.Locale

object BookProgressCalculator {
    fun computeBookProgressPercent(
        totalBookCharCount: Long,
        chapterGlobalCharStart: Long,
        chapterCharCount: Int,
        readCharsInChapter: Int,
        chapterIndex: Int,
        totalChapters: Int,
    ): Float {
        if (totalBookCharCount > 0L) {
            val clampedInChapter = readCharsInChapter.coerceIn(0, maxOf(0, chapterCharCount))
            val readTotal = (chapterGlobalCharStart + clampedInChapter.toLong())
                .coerceIn(0L, totalBookCharCount)
            return ((readTotal.toDouble() / totalBookCharCount.toDouble()) * 100.0)
                .toFloat()
                .coerceIn(0f, 100f)
        }
        if (totalChapters > 0) {
            return (((chapterIndex + 1).toFloat() / totalChapters.toFloat()) * 100f)
                .coerceIn(0f, 100f)
        }
        return 0f
    }

    fun formatPercent(percent: Float): String {
        val safePercent = if (percent.isNaN()) 0f else percent.coerceIn(0f, 100f)
        return String.format(Locale.US, "%.1f%%", safePercent)
    }
}
