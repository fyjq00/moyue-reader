package com.moyue.reader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollStreamHelperTest {

    private fun sampleChapter(
        chapterIndex: Int,
        paragraphCount: Int,
        headerEndCharOffset: Int = 12,
    ): LoadedScrollChapter {
        val paragraphs = (0 until paragraphCount).map { idx ->
            val start = 20 + idx * 100
            ParagraphItem(
                index = idx,
                startCharOffset = start,
                endCharOffset = start + 80,
                text = "第${chapterIndex + 1}章 第${idx + 1}段内容",
            )
        }
        return LoadedScrollChapter(
            chapterIndex = chapterIndex,
            rawTitle = "第${chapterIndex + 1}章",
            displayTitle = "第${chapterIndex + 1}章",
            globalCharStart = chapterIndex * 1000L,
            charCount = 500,
            bodyParagraphs = paragraphs,
            headerEndCharOffset = headerEndCharOffset,
        )
    }

    @Test
    fun `buildScrollStreamItems produces flat ordered stream with unique keys and exact item counts`() {
        val ch3 = sampleChapter(chapterIndex = 3, paragraphCount = 3)
        val ch4 = sampleChapter(chapterIndex = 4, paragraphCount = 2)
        val ch5 = sampleChapter(chapterIndex = 5, paragraphCount = 0)

        val stream = buildScrollStreamItems(
            scrollChapters = listOf(ch3, ch4, ch5),
            totalChapters = 10,
            bookTitle = "测试小说",
        )

        // (1 + 3) + (1 + 2) + (1 + 0) = 8 items
        assertEquals(8, stream.size)
        assertEquals(stream.size, stream.map { it.key }.distinct().size)

        val hdr3 = stream[0] as ScrollStreamItem.ChapterHeader
        assertEquals(3, hdr3.chapterIndex)
        assertTrue(hdr3.isFirstInStream)
        assertEquals("ch_hdr_3", hdr3.key)

        val hdr4 = stream[4] as ScrollStreamItem.ChapterHeader
        assertEquals(4, hdr4.chapterIndex)
        assertFalse(hdr4.isFirstInStream)
        assertEquals("ch_hdr_4", hdr4.key)

        val hdr5 = stream[7] as ScrollStreamItem.ChapterHeader
        assertEquals(5, hdr5.chapterIndex)
        assertFalse(hdr5.isFirstInStream)
    }

    @Test
    fun `resolveStreamItemIndex locates header and paragraph offsets in multi-chapter stream`() {
        val ch2 = sampleChapter(chapterIndex = 2, paragraphCount = 3, headerEndCharOffset = 15)
        val ch3 = sampleChapter(chapterIndex = 3, paragraphCount = 3, headerEndCharOffset = 15)
        val ch4 = sampleChapter(chapterIndex = 4, paragraphCount = 0, headerEndCharOffset = 0)

        val stream = buildScrollStreamItems(
            scrollChapters = listOf(ch2, ch3, ch4),
            totalChapters = 10,
            bookTitle = "测试小说",
        )
        // Indices:
        // 0: ch_hdr_2
        // 1: ch_2_p_0 (20..100)
        // 2: ch_2_p_1 (120..200)
        // 3: ch_2_p_2 (220..300)
        // 4: ch_hdr_3
        // 5: ch_3_p_0 (20..100)
        // 6: ch_3_p_1 (120..200)
        // 7: ch_3_p_2 (220..300)
        // 8: ch_hdr_4

        assertEquals(0, resolveStreamItemIndex(stream, chapterIndex = 2, charOffset = 0, headerEndCharOffset = 15))
        assertEquals(0, resolveStreamItemIndex(stream, chapterIndex = 2, charOffset = 15, headerEndCharOffset = 15))
        assertEquals(2, resolveStreamItemIndex(stream, chapterIndex = 2, charOffset = 150, headerEndCharOffset = 15))

        assertEquals(4, resolveStreamItemIndex(stream, chapterIndex = 3, charOffset = 0, headerEndCharOffset = 15))
        assertEquals(5, resolveStreamItemIndex(stream, chapterIndex = 3, charOffset = 50, headerEndCharOffset = 15))
        assertEquals(7, resolveStreamItemIndex(stream, chapterIndex = 3, charOffset = 250, headerEndCharOffset = 15))
        assertEquals(7, resolveStreamItemIndex(stream, chapterIndex = 3, charOffset = 999, headerEndCharOffset = 15))

        assertEquals(8, resolveStreamItemIndex(stream, chapterIndex = 4, charOffset = 40, headerEndCharOffset = 0))
        assertEquals(0, resolveStreamItemIndex(stream, chapterIndex = 99, charOffset = 40, headerEndCharOffset = 0))
    }
}
