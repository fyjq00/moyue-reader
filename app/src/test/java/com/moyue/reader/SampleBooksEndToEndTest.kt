package com.moyue.reader

import com.moyue.reader.core.chinese.OpenCcChineseConverter
import com.moyue.reader.core.parser.CompositeBookParser
import com.moyue.reader.core.storage.BookContentStore
import com.moyue.reader.core.search.DefaultBookSearchEngine
import com.moyue.reader.data.local.toDomain
import com.moyue.reader.domain.model.BookFormat
import com.moyue.reader.domain.model.SearchQuery
import com.moyue.reader.domain.model.SearchSortMode
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SampleBooksEndToEndTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val parser = CompositeBookParser()
    private val converter = OpenCcChineseConverter.instance
    private val searchEngine = DefaultBookSearchEngine(converter)

    private fun resolveSampleAsset(fileName: String): File {
        val candidates = listOf(
            File("src/main/assets/samples/$fileName"),
            File("app/src/main/assets/samples/$fileName"),
        )
        return candidates.firstOrNull { it.exists() && it.isFile }
            ?: error("Sample asset not found: $fileName (tried ${candidates.map { it.absolutePath }})")
    }

    @Test
    fun parseSampleTxtAndEpub_verifySmartChaptersCoverAndOpenCc() {
        val txtSource = resolveSampleAsset("剑影江湖_繁体示例.txt")
        val txtOutDir = tempFolder.newFolder("txt_out")
        val txtResult = parser.parse(txtSource, txtOutDir)

        assertEquals(BookFormat.TXT, txtResult.format)
        assertEquals("劍影江湖", txtResult.title)
        assertEquals("墨客", txtResult.author)
        assertEquals(8, txtResult.chapters.size)
        assertEquals("楔子 風雪夜歸人", txtResult.chapters.first().title)
        assertEquals(null, txtResult.chapters.first().volumeTitle)
        assertEquals("第壹章 青霜初鳴", txtResult.chapters[1].title)
        assertEquals("第壹卷 青霜初鳴", txtResult.chapters[1].volumeTitle)
        assertEquals("第肆章 幽冥暗襲", txtResult.chapters[4].title)
        assertEquals("第貳卷 江湖暗湧", txtResult.chapters[4].volumeTitle)
        assertEquals("番外篇 藏書閣舊事", txtResult.chapters.last().title)
        assertEquals("第貳卷 江湖暗湧", txtResult.chapters.last().volumeTitle)
        assertTrue(txtResult.totalCharCount > 0L)
        assertTrue(File(txtResult.contentFilePath).exists())

        // Verify OpenCC conversion on real Traditional sample text
        assertEquals("剑影江湖", converter.toSimplified(txtResult.title))
        assertEquals("软件密匣", converter.toSimplified("軟體密匣"))
        assertEquals("白鹤楼", converter.toSimplified("白鶴樓"))

        val txtContentFile = File(txtResult.contentFilePath)
        val prologueRaw = BookContentStore(txtContentFile).openReadSession().use { session ->
            session.readChapter(txtResult.chapters[0].toDomain("sample-txt"))
        }
        val prologueSimplified = converter.toSimplified(prologueRaw)
        assertTrue(prologueSimplified.contains("软件密匣"))
        assertTrue(prologueSimplified.contains("青霜剑"))
        assertFalse(prologueSimplified.contains("軟體密匣"))
        assertFalse(prologueSimplified.contains("青霜劍"))

        // Parse real EPUB sample
        val epubSource = resolveSampleAsset("墨阅使用指南.epub")
        val epubOutDir = tempFolder.newFolder("epub_out")
        val epubResult = parser.parse(epubSource, epubOutDir)

        assertEquals(BookFormat.EPUB, epubResult.format)
        assertEquals("墨阅使用指南", epubResult.title)
        assertEquals("墨阅团队", epubResult.author)
        assertEquals(7, epubResult.chapters.size)
        assertEquals(1, epubResult.chapters[4].depth)
        assertEquals(1, epubResult.chapters[5].depth)
        assertEquals(epubResult.chapters[3].title, epubResult.chapters[4].volumeTitle)
        assertEquals(epubResult.chapters[3].title, epubResult.chapters[5].volumeTitle)
        assertTrue(epubResult.totalCharCount > 0L)
        assertTrue(File(epubResult.contentFilePath).exists())
        assertNotNull(epubResult.coverPath)
        val coverFile = File(epubResult.coverPath!!)
        assertTrue(coverFile.exists() && coverFile.length() > 0L)
    }

    @Test
    fun searchSampleTraditionalTxtWithSimplifiedKeyword_bothModesWorkEndToEnd() = runTest {
        val txtSource = resolveSampleAsset("剑影江湖_繁体示例.txt")
        val txtOutDir = tempFolder.newFolder("txt_search")
        val parsed = parser.parse(txtSource, txtOutDir)
        val contentFile = File(parsed.contentFilePath)
        val chapters = parsed.chapters.map { it.toDomain("sample-txt") }

        // Mode 1: FIRST_OCCURRENCE with Simplified keyword "软件密匣" against Traditional TXT
        val firstState = searchEngine.search(
            contentFile = contentFile,
            chapters = chapters,
            query = SearchQuery(
                bookId = "sample-txt",
                keyword = "软件密匣",
                sortMode = SearchSortMode.FIRST_OCCURRENCE,
                currentChapterIndex = 4,
                currentCharOffset = 200,
                convertOutputToSimplified = true,
                crossScriptMatch = true,
                includeAfterCurrent = true,
            ),
        ).last()

        assertFalse(firstState.isSearching)
        assertEquals(chapters.size, firstState.scannedChapters)
        assertTrue("Expected multiple matches for 软件密匣", firstState.matches.size >= 8)
        assertEquals(0, firstState.matches.first().chapterIndex)
        assertEquals("楔子 风雪夜归人", firstState.matches.first().chapterTitle)

        // Verify strictly ascending order in FIRST_OCCURRENCE
        for (i in 1 until firstState.matches.size) {
            val prev = firstState.matches[i - 1]
            val curr = firstState.matches[i]
            assertTrue(
                prev.chapterIndex < curr.chapterIndex ||
                    (prev.chapterIndex == curr.chapterIndex && prev.charOffsetInChapter < curr.charOffsetInChapter),
            )
        }
        // Verify snippet offsets & Simplified output conversion
        for (match in firstState.matches) {
            val highlighted = match.snippet.substring(match.matchStartInSnippet, match.matchEndInSnippet)
            assertEquals("软件密匣", highlighted)
        }

        // Mode 2: MOST_RECENT with mid-book progress (chapter 4, offset 200)
        val recentState = searchEngine.search(
            contentFile = contentFile,
            chapters = chapters,
            query = SearchQuery(
                bookId = "sample-txt",
                keyword = "软件密匣",
                sortMode = SearchSortMode.MOST_RECENT,
                currentChapterIndex = 4,
                currentCharOffset = 200,
                convertOutputToSimplified = true,
                crossScriptMatch = true,
                includeAfterCurrent = true,
            ),
        ).last()

        assertFalse(recentState.isSearching)
        assertEquals(firstState.matches.size, recentState.matches.size)
        assertTrue(recentState.beforeCurrentCount > 0)
        assertTrue(recentState.afterCurrentCount > 0)
        assertEquals(
            recentState.matches.size,
            recentState.beforeCurrentCount + recentState.afterCurrentCount,
        )

        val firstAfterIdx = recentState.matches.indexOfFirst { !it.isBeforeOrAtCurrent }
        assertTrue(firstAfterIdx > 0)
        val beforeSection = recentState.matches.subList(0, firstAfterIdx)
        val afterSection = recentState.matches.subList(firstAfterIdx, recentState.matches.size)

        assertTrue(beforeSection.all { it.isBeforeOrAtCurrent })
        assertTrue(afterSection.none { it.isBeforeOrAtCurrent })

        // Verify ascending book forward order in beforeSection (earliest at top, nearest at boundary)
        for (i in 1 until beforeSection.size) {
            val prev = beforeSection[i - 1]
            val curr = beforeSection[i]
            assertTrue(
                prev.chapterIndex < curr.chapterIndex ||
                    (prev.chapterIndex == curr.chapterIndex && prev.charOffsetInChapter < curr.charOffsetInChapter),
            )
        }

        // Verify ascending order in afterSection (unread spoiler zone)
        for (i in 1 until afterSection.size) {
            val prev = afterSection[i - 1]
            val curr = afterSection[i]
            assertTrue(
                prev.chapterIndex < curr.chapterIndex ||
                    (prev.chapterIndex == curr.chapterIndex && prev.charOffsetInChapter < curr.charOffsetInChapter),
            )
        }

        // Zero-spoiler mode (includeAfterCurrent = false)
        val spoilerFreeState = searchEngine.search(
            contentFile = contentFile,
            chapters = chapters,
            query = SearchQuery(
                bookId = "sample-txt",
                keyword = "软件密匣",
                sortMode = SearchSortMode.MOST_RECENT,
                currentChapterIndex = 4,
                currentCharOffset = 200,
                convertOutputToSimplified = true,
                crossScriptMatch = true,
                includeAfterCurrent = false,
            ),
        ).last()

        assertEquals(0, spoilerFreeState.afterCurrentCount)
        assertEquals(beforeSection.size, spoilerFreeState.matches.size)
        assertTrue(spoilerFreeState.matches.all { it.isBeforeOrAtCurrent })
    }

    @Test
    fun searchSampleEpub_bothModesWorkEndToEnd() = runTest {
        val epubSource = resolveSampleAsset("墨阅使用指南.epub")
        val epubOutDir = tempFolder.newFolder("epub_search")
        val parsed = parser.parse(epubSource, epubOutDir)
        val contentFile = File(parsed.contentFilePath)
        val chapters = parsed.chapters.map { it.toDomain("sample-epub") }

        val firstState = searchEngine.search(
            contentFile = contentFile,
            chapters = chapters,
            query = SearchQuery(
                bookId = "sample-epub",
                keyword = "青霜剑",
                sortMode = SearchSortMode.FIRST_OCCURRENCE,
                currentChapterIndex = 3,
                currentCharOffset = 100,
                convertOutputToSimplified = false,
                crossScriptMatch = true,
                includeAfterCurrent = true,
            ),
        ).last()

        assertTrue(firstState.matches.isNotEmpty())
        assertEquals(0, firstState.matches.first().chapterIndex)

        val recentState = searchEngine.search(
            contentFile = contentFile,
            chapters = chapters,
            query = SearchQuery(
                bookId = "sample-epub",
                keyword = "青霜剑",
                sortMode = SearchSortMode.MOST_RECENT,
                currentChapterIndex = 3,
                currentCharOffset = 100,
                convertOutputToSimplified = false,
                crossScriptMatch = true,
                includeAfterCurrent = true,
            ),
        ).last()

        assertEquals(firstState.matches.size, recentState.matches.size)
        assertTrue(recentState.beforeCurrentCount > 0)
    }
}
