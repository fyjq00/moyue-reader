package com.moyue.reader.core.search

import com.moyue.reader.core.chinese.ChineseConverter
import com.moyue.reader.core.storage.BookContentStore
import com.moyue.reader.data.local.toDomain
import com.moyue.reader.domain.model.Chapter
import com.moyue.reader.domain.model.SearchQuery
import com.moyue.reader.domain.model.SearchSortMode
import com.moyue.reader.domain.model.SearchState
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DefaultBookSearchEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class StubChineseConverter(
        private val extraSimplifiedMap: Map<String, String> = emptyMap(),
    ) : ChineseConverter {

        private val tradToSimp = mapOf(
            '劍' to '剑',
            '軟' to '软',
            '體' to '体',
            '無' to '无',
            '雙' to '双',
            '師' to '师',
            '傳' to '传',
            '說' to '说',
            '門' to '门',
            '風' to '风',
            '雲' to '云',
            '書' to '书',
            '簡' to '简',
            '聞' to '闻',
            '第' to '第',
            '章' to '章',
        )

        private val simpToTrad = tradToSimp.entries.associate { (k, v) -> v to k }

        override fun toSimplified(text: String): String {
            var result = text.replace("軟體", "软件")
            for ((k, v) in extraSimplifiedMap) {
                result = result.replace(k, v)
            }
            return buildString(result.length) {
                for (ch in result) {
                    append(tradToSimp[ch] ?: ch)
                }
            }
        }

        override fun toTraditional(text: String): String {
            return buildString(text.length) {
                for (ch in text) {
                    append(simpToTrad[ch] ?: ch)
                }
            }
        }
    }

    private val converter = StubChineseConverter()
    private val engine = DefaultBookSearchEngine(converter)

    private fun writeBook(
        chapterPairs: List<Pair<String, String>>,
        bookId: String = "book-1",
    ): Pair<File, List<Chapter>> {
        val contentFile = tempFolder.newFile("content-${System.nanoTime()}.utf8")
        val store = BookContentStore(contentFile)
        val metas = store.openWriter().use { writer ->
            chapterPairs.mapIndexed { index, (title, content) ->
                writer.writeChapter(index = index, title = title, content = content)
            }
        }
        return contentFile to metas.map { it.toDomain(bookId) }
    }

    private fun buildSixChapterBook(): Pair<File, List<Chapter>> {
        // Every chapter has known occurrences of "江湖".
        // Chapter 3 has three occurrences at offsets: 5, 25, 45.
        return writeBook(
            listOf(
                "第0章 启程" to "少年初入江湖，心中满怀豪情。随后再次听闻江湖传闻。",
                "第1章 拜师" to "拜入师门后，他听说江湖险恶，需勤练武艺。",
                "第2章 试剑" to "比武大会上，江湖群雄齐聚，各显神通。江湖夜雨十年灯。",
                "第3章 风起" to "01234江湖789012345678901234江湖789012345678901234江湖尾声",
                "第4章 决战" to "决战之日，江湖震动。",
                "第5章 归隐" to "从此退出江湖，隐居山林。再不过问江湖事。",
            ),
        )
    }

    @Test
    fun firstOccurrence_ordersStrictlyAscendingWithAccurateDeltasAndCounts() = runTest {
        val (contentFile, chapters) = buildSixChapterBook()
        val query = SearchQuery(
            bookId = "book-1",
            keyword = "江湖",
            sortMode = SearchSortMode.FIRST_OCCURRENCE,
            currentChapterIndex = 3,
            currentCharOffset = 25,
            includeAfterCurrent = true,
        )

        val emissions: List<SearchState> = engine.search(contentFile, chapters, query).toList()
        val finalState = emissions.last()

        assertFalse(finalState.isSearching)
        assertFalse(finalState.truncated)
        assertEquals(6, finalState.totalChapters)
        assertEquals(6, finalState.scannedChapters)

        // Expected occurrences:
        // ch0: 2, ch1: 1, ch2: 2, ch3: 3 (offsets 5, 25, 45), ch4: 1, ch5: 2 -> total 11
        assertEquals(11, finalState.matches.size)
        // Before or at (3, 25): ch0(2) + ch1(1) + ch2(2) + ch3(5, 25 -> 2) = 7
        assertEquals(7, finalState.beforeCurrentCount)
        // After (3, 25): ch3(45 -> 1) + ch4(1) + ch5(2) = 4
        assertEquals(4, finalState.afterCurrentCount)

        // Verify strictly ascending globalCharOffset and (chapterIndex, charOffsetInChapter)
        val matches = finalState.matches
        for (i in 1 until matches.size) {
            assertTrue(matches[i].globalCharOffset > matches[i - 1].globalCharOffset)
        }
        assertEquals(listOf(0, 0, 1, 2, 2, 3, 3, 3, 4, 5, 5), matches.map { it.chapterIndex })
        assertEquals(listOf(-3, -3, -2, -1, -1, 0, 0, 0, 1, 2, 2), matches.map { it.chapterDeltaFromCurrent })
        assertEquals(
            listOf(true, true, true, true, true, true, true, false, false, false, false),
            matches.map { it.isBeforeOrAtCurrent },
        )
        assertEquals(listOf(5, 25, 45), matches.filter { it.chapterIndex == 3 }.map { it.charOffsetInChapter })
    }

    @Test
    fun firstOccurrence_excludeAfterCurrent_filtersOutUpcomingMatches() = runTest {
        val (contentFile, chapters) = buildSixChapterBook()
        val query = SearchQuery(
            bookId = "book-1",
            keyword = "江湖",
            sortMode = SearchSortMode.FIRST_OCCURRENCE,
            currentChapterIndex = 3,
            currentCharOffset = 25,
            includeAfterCurrent = false,
        )

        val finalState = engine.search(contentFile, chapters, query).toList().last()

        assertFalse(finalState.isSearching)
        assertEquals(7, finalState.matches.size)
        assertEquals(7, finalState.beforeCurrentCount)
        assertEquals(0, finalState.afterCurrentCount)
        assertTrue(finalState.matches.all { it.isBeforeOrAtCurrent })
        assertEquals(listOf(0, 0, 1, 2, 2, 3, 3), finalState.matches.map { it.chapterIndex })
        assertEquals(listOf(5, 25), finalState.matches.filter { it.chapterIndex == 3 }.map { it.charOffsetInChapter })
    }

    @Test
    fun mostRecent_midBook_keepsStrictBookOrderWithBoundaryAtCurrentProgress() = runTest {
        val (contentFile, chapters) = buildSixChapterBook()
        val query = SearchQuery(
            bookId = "book-1",
            keyword = "江湖",
            sortMode = SearchSortMode.MOST_RECENT,
            currentChapterIndex = 3,
            currentCharOffset = 25,
            includeAfterCurrent = true,
        )

        val finalState = engine.search(contentFile, chapters, query).toList().last()

        assertFalse(finalState.isSearching)
        assertFalse(finalState.truncated)
        assertEquals(11, finalState.matches.size)
        assertEquals(7, finalState.beforeCurrentCount)
        assertEquals(4, finalState.afterCurrentCount)

        // Strict ascending book forward order: earlier before, later after (NOT near-to-far descending).
        assertEquals(listOf(0, 0, 1, 2, 2, 3, 3, 3, 4, 5, 5), finalState.matches.map { it.chapterIndex })
        for (i in 1 until finalState.matches.size) {
            assertTrue(finalState.matches[i].globalCharOffset > finalState.matches[i - 1].globalCharOffset)
        }

        // The boundary item (index beforeCurrentCount - 1) is the exact most recent match at/before (3, 25).
        val nearestBefore = finalState.matches[finalState.beforeCurrentCount - 1]
        assertEquals(3, nearestBefore.chapterIndex)
        assertEquals(25, nearestBefore.charOffsetInChapter)
        assertTrue(nearestBefore.isBeforeOrAtCurrent)

        // Immediately after the boundary is the nearest upcoming match at (3, 45).
        val nearestAfter = finalState.matches[finalState.beforeCurrentCount]
        assertEquals(3, nearestAfter.chapterIndex)
        assertEquals(45, nearestAfter.charOffsetInChapter)
        assertFalse(nearestAfter.isBeforeOrAtCurrent)

        // Balanced truncation around current reading position when maxResults < totalMatches (e.g. maxResults = 5):
        // Keeps 3 nearest before (ch2 second, ch3@5, ch3@25) + 2 nearest after (ch3@45, ch4) in strict book order.
        val truncatedState = engine.search(
            contentFile,
            chapters,
            query.copy(maxResults = 5),
        ).toList().last()
        assertTrue(truncatedState.truncated)
        assertEquals(5, truncatedState.matches.size)
        assertEquals(3, truncatedState.beforeCurrentCount)
        assertEquals(2, truncatedState.afterCurrentCount)
        assertEquals(listOf(2, 3, 3, 3, 4), truncatedState.matches.map { it.chapterIndex })
        assertEquals(25, truncatedState.matches[2].charOffsetInChapter)
        assertEquals(45, truncatedState.matches[3].charOffsetInChapter)
        for (i in 1 until truncatedState.matches.size) {
            assertTrue(truncatedState.matches[i].globalCharOffset > truncatedState.matches[i - 1].globalCharOffset)
        }
    }

    @Test
    fun mostRecent_excludeAfterCurrent_returnsZeroSpoilersInBookOrder() = runTest {
        val (contentFile, chapters) = buildSixChapterBook()
        val query = SearchQuery(
            bookId = "book-1",
            keyword = "江湖",
            sortMode = SearchSortMode.MOST_RECENT,
            currentChapterIndex = 3,
            currentCharOffset = 25,
            includeAfterCurrent = false,
        )

        val finalState = engine.search(contentFile, chapters, query).toList().last()

        assertFalse(finalState.isSearching)
        assertEquals(7, finalState.matches.size)
        assertEquals(7, finalState.beforeCurrentCount)
        assertEquals(0, finalState.afterCurrentCount)
        assertTrue(finalState.matches.all { it.isBeforeOrAtCurrent })
        assertEquals(listOf(0, 0, 1, 2, 2, 3, 3), finalState.matches.map { it.chapterIndex })
        assertEquals(listOf(5, 25), finalState.matches.takeLast(2).map { it.charOffsetInChapter })
    }

    @Test
    fun mostRecent_atBookStartZeroZero_keepsBookOrderAndLatestMatchesOnTruncation() = runTest {
        val (contentFile, chapters) = buildSixChapterBook()
        val query = SearchQuery(
            bookId = "book-1",
            keyword = "江湖",
            sortMode = SearchSortMode.MOST_RECENT,
            currentChapterIndex = 0,
            currentCharOffset = 0,
            includeAfterCurrent = true,
        )

        val finalState = engine.search(contentFile, chapters, query).toList().last()

        assertFalse(finalState.isSearching)
        assertEquals(11, finalState.matches.size)
        assertEquals(0, finalState.beforeCurrentCount)
        assertEquals(11, finalState.afterCurrentCount)
        assertEquals(listOf(0, 0, 1, 2, 2, 3, 3, 3, 4, 5, 5), finalState.matches.map { it.chapterIndex })
        assertEquals(
            listOf(5, 25, 45),
            finalState.matches.filter { it.chapterIndex == 3 }.map { it.charOffsetInChapter },
        )

        // When truncated at (0, 0), keeps the latest 4 matches in strict book forward order: ch3@45, ch4, ch5@first, ch5@second
        val truncatedState = engine.search(contentFile, chapters, query.copy(maxResults = 4)).toList().last()
        assertTrue(truncatedState.truncated)
        assertEquals(4, truncatedState.matches.size)
        assertEquals(listOf(3, 4, 5, 5), truncatedState.matches.map { it.chapterIndex })
        assertEquals(45, truncatedState.matches.first().charOffsetInChapter)
    }

    @Test
    fun crossScriptSearch_matchesTraditionalFromSimplifiedAndRespectsConvertOutputFlag() = runTest {
        val (contentFile, chapters) = writeBook(
            listOf(
                "第1章 無雙劍傳說" to "江湖傳聞，師父手中有一柄無雙劍，威震武林。",
            ),
        )

        // 1. convertOutputToSimplified = false -> Traditional snippet & title
        val tradQuery = SearchQuery(
            bookId = "book-1",
            keyword = "无双剑",
            sortMode = SearchSortMode.FIRST_OCCURRENCE,
            currentChapterIndex = 0,
            currentCharOffset = 0,
            convertOutputToSimplified = false,
            crossScriptMatch = true,
        )
        val tradState = engine.search(contentFile, chapters, tradQuery).toList().last()
        assertEquals(1, tradState.matches.size)
        val tradMatch = tradState.matches.single()
        assertEquals("第1章 無雙劍傳說", tradMatch.chapterTitle)
        assertEquals(
            "無雙劍",
            tradMatch.snippet.substring(tradMatch.matchStartInSnippet, tradMatch.matchEndInSnippet),
        )
        assertTrue(tradMatch.snippet.contains("江湖傳聞"))

        // 2. convertOutputToSimplified = true -> Simplified snippet & title
        val simpQuery = tradQuery.copy(convertOutputToSimplified = true)
        val simpState = engine.search(contentFile, chapters, simpQuery).toList().last()
        assertEquals(1, simpState.matches.size)
        val simpMatch = simpState.matches.single()
        assertEquals("第1章 无双剑传说", simpMatch.chapterTitle)
        assertEquals(
            "无双剑",
            simpMatch.snippet.substring(simpMatch.matchStartInSnippet, simpMatch.matchEndInSnippet),
        )
        assertTrue(simpMatch.snippet.contains("江湖传闻"))

        // 3. crossScriptMatch = false -> Simplified keyword does NOT match Traditional raw text
        val strictQuery = tradQuery.copy(crossScriptMatch = false)
        val strictState = engine.search(contentFile, chapters, strictQuery).toList().last()
        assertTrue(strictState.matches.isEmpty())
    }

    @Test
    fun edgeCases_blankKeywordNoMatchMultipleOnLineMaxResultsAndSnippetBoundaries() = runTest {
        val longPrefix = "甲".repeat(40)
        val longSuffix = "乙".repeat(60)
        val (contentFile, chapters) = writeBook(
            listOf(
                "第0章 边界" to "劍出鞘，劍氣如虹，劍劍相連。\n\n\t   ${longPrefix}軟體${longSuffix}劍",
                "第1章 多匹配" to "劍 劍 劍 劍 劍",
            ),
        )

        // 1. Blank keyword
        val blankEmissions = engine.search(
            contentFile,
            chapters,
            SearchQuery(
                bookId = "book-1",
                keyword = "   \t\n ",
                sortMode = SearchSortMode.FIRST_OCCURRENCE,
                currentChapterIndex = 0,
                currentCharOffset = 0,
            ),
        ).toList()
        assertEquals(1, blankEmissions.size)
        assertFalse(blankEmissions.single().isSearching)
        assertTrue(blankEmissions.single().matches.isEmpty())
        assertEquals(2, blankEmissions.single().totalChapters)

        // 2. No matches
        val noMatchState = engine.search(
            contentFile,
            chapters,
            SearchQuery(
                bookId = "book-1",
                keyword = "不存在的词",
                sortMode = SearchSortMode.FIRST_OCCURRENCE,
                currentChapterIndex = 0,
                currentCharOffset = 0,
            ),
        ).toList().last()
        assertFalse(noMatchState.isSearching)
        assertTrue(noMatchState.matches.isEmpty())
        assertEquals(2, noMatchState.scannedChapters)

        // 3. Multiple matches on the same line + start/end boundary snippets
        val swordState = engine.search(
            contentFile,
            chapters,
            SearchQuery(
                bookId = "book-1",
                keyword = "剑",
                sortMode = SearchSortMode.FIRST_OCCURRENCE,
                currentChapterIndex = 0,
                currentCharOffset = 0,
            ),
        ).toList().last()
        // ch0 has 5 occurrences ("劍出鞘", "劍氣", "劍", "劍", trailing "劍"), ch1 has 5 -> 10 total
        assertEquals(10, swordState.matches.size)
        val firstMatch = swordState.matches.first()
        assertEquals(0, firstMatch.charOffsetInChapter)
        assertFalse(firstMatch.snippet.startsWith("…"))
        assertEquals(0, firstMatch.matchStartInSnippet)
        assertEquals("劍", firstMatch.snippet.substring(firstMatch.matchStartInSnippet, firstMatch.matchEndInSnippet))
        // Verify whitespace collapse in snippet
        assertFalse(firstMatch.snippet.contains('\n'))
        assertFalse(firstMatch.snippet.contains('\t'))
        assertFalse(firstMatch.snippet.contains("  "))

        val fifthMatch = swordState.matches[4]
        assertTrue(fifthMatch.snippet.startsWith("…"))
        assertFalse(fifthMatch.snippet.endsWith("…"))
        assertEquals(fifthMatch.snippet.length, fifthMatch.matchEndInSnippet)
        assertEquals("劍", fifthMatch.snippet.substring(fifthMatch.matchStartInSnippet, fifthMatch.matchEndInSnippet))

        // 4. Snippet with both leading & trailing ellipsis and collapsed spaces
        val softwareState = engine.search(
            contentFile,
            chapters,
            SearchQuery(
                bookId = "book-1",
                keyword = "软件",
                sortMode = SearchSortMode.FIRST_OCCURRENCE,
                currentChapterIndex = 0,
                currentCharOffset = 0,
            ),
        ).toList().last()
        val softwareMatch = softwareState.matches.single()
        assertTrue(softwareMatch.snippet.startsWith("…"))
        assertTrue(softwareMatch.snippet.endsWith("…"))
        assertEquals(
            "軟體",
            softwareMatch.snippet.substring(softwareMatch.matchStartInSnippet, softwareMatch.matchEndInSnippet),
        )

        // 5. maxResults truncation
        val truncatedState = engine.search(
            contentFile,
            chapters,
            SearchQuery(
                bookId = "book-1",
                keyword = "剑",
                sortMode = SearchSortMode.FIRST_OCCURRENCE,
                currentChapterIndex = 0,
                currentCharOffset = 0,
                maxResults = 3,
            ),
        ).toList().last()
        assertTrue(truncatedState.truncated)
        assertEquals(3, truncatedState.matches.size)
        assertEquals(1, truncatedState.scannedChapters)
    }

    @Test
    fun lengthChangingConversion_clampsSafelyWithoutIndexOutOfBounds() = runTest {
        // Simulates a rare OpenCC variant where 1 character maps to 2 characters.
        val variantConverter = StubChineseConverter(extraSimplifiedMap = mapOf("臺" to "台台"))
        val variantEngine = DefaultBookSearchEngine(variantConverter)
        val (contentFile, chapters) = writeBook(
            listOf(
                "第0章 异体" to "臺北風雲，江湖劍影。",
            ),
        )

        val state = variantEngine.search(
            contentFile,
            chapters,
            SearchQuery(
                bookId = "book-1",
                keyword = "剑",
                sortMode = SearchSortMode.FIRST_OCCURRENCE,
                currentChapterIndex = 0,
                currentCharOffset = 0,
                convertOutputToSimplified = false,
                crossScriptMatch = true,
            ),
        ).toList().last()

        assertEquals(1, state.matches.size)
        val match = state.matches.single()
        assertTrue(match.matchStartInSnippet in 0..match.matchEndInSnippet)
        assertTrue(match.matchEndInSnippet <= match.snippet.length)
    }

    @Test
    fun multiCoreParallelBatchAndGiantChapterChunking_preserveExactDeterministicOrder() = runTest {
        // 30 normal chapters (~600 chars each, > 18k total) to exercise parallel multi-chapter batching,
        // plus 2 giant chapters (~90k chars each) to exercise intra-chapter newline chunking.
        val fillerLine = "風雲際會，群雄逐鹿中原，江山如畫英雄輩出。\n"
        val chapterPairs = ArrayList<Pair<String, String>>(32)

        for (i in 0 until 30) {
            val body = buildString {
                append(fillerLine.repeat(12))
                append("第${i}回開篇：無雙劍初現江湖。\n")
                append(fillerLine.repeat(12))
                append("第${i}回尾聲：再論無雙劍傳說。\n")
            }
            chapterPairs.add("第${i}章 並列測試" to body)
        }

        // Giant chapter 30 (~90,000 chars): place matches near start, chunk boundaries (~32k, ~64k), and end.
        val giantBody30 = buildString {
            append("開頭處便見無雙劍光芒。\n")
            append(fillerLine.repeat(1450)) // ~32,000 chars -> right near chunk 0/1 boundary
            append("中段邊界處亦有無雙劍現身。\n")
            append(fillerLine.repeat(1450)) // ~64,000 chars -> right near chunk 1/2 boundary
            append("後段深處藏有無雙劍秘聞。\n")
            append(fillerLine.repeat(1200))
            append("結尾處收束於無雙劍。")
        }
        chapterPairs.add("第30章 巨章上" to giantBody30)

        // Giant chapter 31 (~90,000 chars)
        val giantBody31 = buildString {
            append(fillerLine.repeat(1450))
            append("巨章下中段再見無雙劍影。\n")
            append(fillerLine.repeat(1450))
            append("巨章下終局再提無雙劍。")
        }
        chapterPairs.add("第31章 巨章下" to giantBody31)

        val (contentFile, chapters) = writeBook(chapterPairs)
        // Total matches: 30 * 2 + 4 + 2 = 66
        val firstState = engine.search(
            contentFile,
            chapters,
            SearchQuery(
                bookId = "book-1",
                keyword = "无双剑",
                sortMode = SearchSortMode.FIRST_OCCURRENCE,
                currentChapterIndex = 20,
                currentCharOffset = 0,
                convertOutputToSimplified = true,
                crossScriptMatch = true,
            ),
        ).toList().last()

        assertFalse(firstState.isSearching)
        assertFalse(firstState.truncated)
        assertEquals(32, firstState.scannedChapters)
        assertEquals(66, firstState.matches.size)
        for (i in 1 until firstState.matches.size) {
            assertTrue(
                "Expected strictly ascending globalCharOffset at index $i",
                firstState.matches[i].globalCharOffset > firstState.matches[i - 1].globalCharOffset,
            )
        }
        for (m in firstState.matches) {
            assertEquals(
                "无双剑",
                m.snippet.substring(m.matchStartInSnippet, m.matchEndInSnippet),
            )
        }

        // Verify MOST_RECENT anchored inside giant chapter 30 (middle offset)
        val ch30MidOffset = giantBody30.indexOf("後段深處")
        val recentState = engine.search(
            contentFile,
            chapters,
            SearchQuery(
                bookId = "book-1",
                keyword = "无双剑",
                sortMode = SearchSortMode.MOST_RECENT,
                currentChapterIndex = 30,
                currentCharOffset = ch30MidOffset,
                includeAfterCurrent = true,
                convertOutputToSimplified = false,
                crossScriptMatch = true,
            ),
        ).toList().last()

        assertFalse(recentState.isSearching)
        assertFalse(recentState.truncated)
        assertEquals(66, recentState.matches.size)
        // Before/at (30, ch30MidOffset): ch30 first 2 matches + ch0..29 (60) = 62
        assertEquals(62, recentState.beforeCurrentCount)
        // After: ch30 last 2 matches + ch31 (2) = 4
        assertEquals(4, recentState.afterCurrentCount)

        // All matches (before and after current position) must be in strict ascending book forward order
        for (i in 1 until recentState.matches.size) {
            assertTrue(
                "Expected strictly ascending book order at index $i",
                recentState.matches[i].globalCharOffset > recentState.matches[i - 1].globalCharOffset,
            )
        }
        assertTrue(recentState.matches.take(62).all { it.isBeforeOrAtCurrent })
        assertTrue(recentState.matches.drop(62).all { !it.isBeforeOrAtCurrent })
        assertEquals(30, recentState.matches[61].chapterIndex)
        assertEquals(30, recentState.matches[62].chapterIndex)
        // Traditional display snippets preserved when convertOutputToSimplified = false
        for (m in recentState.matches) {
            assertEquals(
                "無雙劍",
                m.snippet.substring(m.matchStartInSnippet, m.matchEndInSnippet),
            )
        }

        // Truncation across multi-core batches must cap at exact maxResults
        val truncatedState = engine.search(
            contentFile,
            chapters,
            SearchQuery(
                bookId = "book-1",
                keyword = "无双剑",
                sortMode = SearchSortMode.FIRST_OCCURRENCE,
                currentChapterIndex = 0,
                currentCharOffset = 0,
                maxResults = 15,
            ),
        ).toList().last()
        assertTrue(truncatedState.truncated)
        assertEquals(15, truncatedState.matches.size)
        assertEquals(firstState.matches.take(15).map { it.globalCharOffset }, truncatedState.matches.map { it.globalCharOffset })
    }
}

