package com.moyue.reader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class BookProgressCalculatorTest {

    @Test
    fun `start of book reports zero percent`() {
        val percent = BookProgressCalculator.computeBookProgressPercent(
            totalBookCharCount = 100_000L,
            chapterGlobalCharStart = 0L,
            chapterCharCount = 2_000,
            readCharsInChapter = 0,
            chapterIndex = 0,
            totalChapters = 50,
        )
        assertEquals(0.0f, percent, 0.001f)
        assertEquals("0.0%", BookProgressCalculator.formatPercent(percent))
    }

    @Test
    fun `page by page progression inside a chapter updates smoothly`() {
        val totalBook = 10_000L
        val chStart = 2_000L
        val chCount = 1_000

        val page0 = BookProgressCalculator.computeBookProgressPercent(
            totalBookCharCount = totalBook,
            chapterGlobalCharStart = chStart,
            chapterCharCount = chCount,
            readCharsInChapter = 250,
            chapterIndex = 2,
            totalChapters = 10,
        )
        val page1 = BookProgressCalculator.computeBookProgressPercent(
            totalBookCharCount = totalBook,
            chapterGlobalCharStart = chStart,
            chapterCharCount = chCount,
            readCharsInChapter = 500,
            chapterIndex = 2,
            totalChapters = 10,
        )
        val page2 = BookProgressCalculator.computeBookProgressPercent(
            totalBookCharCount = totalBook,
            chapterGlobalCharStart = chStart,
            chapterCharCount = chCount,
            readCharsInChapter = 1_000,
            chapterIndex = 2,
            totalChapters = 10,
        )

        assertEquals(22.5f, page0, 0.01f)
        assertEquals(25.0f, page1, 0.01f)
        assertEquals(30.0f, page2, 0.01f)
        assertEquals("22.5%", BookProgressCalculator.formatPercent(page0))
    }

    @Test
    fun `uneven chapter lengths reflect true character ratios`() {
        // Short prologue (500 chars) + huge chapter 1 (9500 chars) = 10000 chars total
        val endOfPrologue = BookProgressCalculator.computeBookProgressPercent(
            totalBookCharCount = 10_000L,
            chapterGlobalCharStart = 0L,
            chapterCharCount = 500,
            readCharsInChapter = 500,
            chapterIndex = 0,
            totalChapters = 2,
        )
        val midChapter1 = BookProgressCalculator.computeBookProgressPercent(
            totalBookCharCount = 10_000L,
            chapterGlobalCharStart = 500L,
            chapterCharCount = 9_500,
            readCharsInChapter = 4_750,
            chapterIndex = 1,
            totalChapters = 2,
        )

        assertEquals(5.0f, endOfPrologue, 0.01f)
        assertEquals("5.0%", BookProgressCalculator.formatPercent(endOfPrologue))
        assertEquals(52.5f, midChapter1, 0.01f)
        assertEquals("52.5%", BookProgressCalculator.formatPercent(midChapter1))
    }

    @Test
    fun `last page of last chapter hits 100 percent`() {
        val percent = BookProgressCalculator.computeBookProgressPercent(
            totalBookCharCount = 54_321L,
            chapterGlobalCharStart = 50_000L,
            chapterCharCount = 4_321,
            readCharsInChapter = 4_321,
            chapterIndex = 19,
            totalChapters = 20,
        )
        assertEquals(100.0f, percent, 0.001f)
        assertEquals("100.0%", BookProgressCalculator.formatPercent(percent))
    }

    @Test
    fun `clamps negative and overflowing readCharsInChapter`() {
        val negativeRead = BookProgressCalculator.computeBookProgressPercent(
            totalBookCharCount = 1_000L,
            chapterGlobalCharStart = 200L,
            chapterCharCount = 300,
            readCharsInChapter = -50,
            chapterIndex = 1,
            totalChapters = 5,
        )
        val overflowRead = BookProgressCalculator.computeBookProgressPercent(
            totalBookCharCount = 1_000L,
            chapterGlobalCharStart = 200L,
            chapterCharCount = 300,
            readCharsInChapter = 9_999,
            chapterIndex = 1,
            totalChapters = 5,
        )

        assertEquals(20.0f, negativeRead, 0.01f)
        assertEquals(50.0f, overflowRead, 0.01f)
    }

    @Test
    fun `zero char count falls back to chapter index ratio`() {
        val firstChapter = BookProgressCalculator.computeBookProgressPercent(
            totalBookCharCount = 0L,
            chapterGlobalCharStart = 0L,
            chapterCharCount = 0,
            readCharsInChapter = 0,
            chapterIndex = 0,
            totalChapters = 4,
        )
        val lastChapter = BookProgressCalculator.computeBookProgressPercent(
            totalBookCharCount = 0L,
            chapterGlobalCharStart = 0L,
            chapterCharCount = 0,
            readCharsInChapter = 0,
            chapterIndex = 3,
            totalChapters = 4,
        )
        val emptyBook = BookProgressCalculator.computeBookProgressPercent(
            totalBookCharCount = 0L,
            chapterGlobalCharStart = 0L,
            chapterCharCount = 0,
            readCharsInChapter = 0,
            chapterIndex = 0,
            totalChapters = 0,
        )

        assertEquals(25.0f, firstChapter, 0.01f)
        assertEquals(100.0f, lastChapter, 0.01f)
        assertEquals(0.0f, emptyBook, 0.01f)
    }

    @Test
    fun `formatPercent formats decimals and clamps bounds`() {
        assertEquals("0.0%", BookProgressCalculator.formatPercent(0f))
        assertEquals("0.2%", BookProgressCalculator.formatPercent(0.24f))
        assertEquals("14.8%", BookProgressCalculator.formatPercent(14.84f))
        assertEquals("100.0%", BookProgressCalculator.formatPercent(100f))
        assertEquals("0.0%", BookProgressCalculator.formatPercent(-5f))
        assertEquals("100.0%", BookProgressCalculator.formatPercent(120f))
        assertEquals("0.0%", BookProgressCalculator.formatPercent(Float.NaN))
    }

    @Test
    fun `findPageIndexForOffset handles empty, zero, mid-chapter, header-only, and overflow offsets`() {
        assertEquals(0, findPageIndexForOffset(emptyList(), 0))
        assertEquals(0, findPageIndexForOffset(emptyList(), 500))

        val pages = listOf(
            ReaderPage(pageIndex = 0, totalPages = 4, showChapterHeader = true, slices = emptyList(), startCharOffset = 0, endCharOffset = 0),
            ReaderPage(pageIndex = 1, totalPages = 4, showChapterHeader = false, slices = emptyList(), startCharOffset = 0, endCharOffset = 200),
            ReaderPage(pageIndex = 2, totalPages = 4, showChapterHeader = false, slices = emptyList(), startCharOffset = 200, endCharOffset = 450),
            ReaderPage(pageIndex = 3, totalPages = 4, showChapterHeader = false, slices = emptyList(), startCharOffset = 450, endCharOffset = 700),
        )

        assertEquals(0, findPageIndexForOffset(pages, -10))
        assertEquals(0, findPageIndexForOffset(pages, 0))
        assertEquals(1, findPageIndexForOffset(pages, 1))
        assertEquals(1, findPageIndexForOffset(pages, 200))
        assertEquals(2, findPageIndexForOffset(pages, 201))
        assertEquals(2, findPageIndexForOffset(pages, 350))
        assertEquals(3, findPageIndexForOffset(pages, 600))
        assertEquals(3, findPageIndexForOffset(pages, 9_999))
    }
}
