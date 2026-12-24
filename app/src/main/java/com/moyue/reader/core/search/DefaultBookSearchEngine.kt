package com.moyue.reader.core.search

import com.moyue.reader.core.chinese.ChineseConverter
import com.moyue.reader.core.storage.BookContentStore
import com.moyue.reader.domain.model.Chapter
import com.moyue.reader.domain.model.SearchMatch
import com.moyue.reader.domain.model.SearchQuery
import com.moyue.reader.domain.model.SearchSortMode
import com.moyue.reader.domain.model.SearchState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File

class DefaultBookSearchEngine(
    private val chineseConverter: ChineseConverter,
) : BookSearchEngine {

    override fun search(
        contentFile: File,
        chapters: List<Chapter>,
        query: SearchQuery,
    ): Flow<SearchState> = flow {
        val orderedChapters = chapters.sortedBy { it.index }
        val totalChapters = orderedChapters.size
        val trimmedKeyword = query.keyword.trim()

        if (trimmedKeyword.isEmpty() || orderedChapters.isEmpty() || !contentFile.exists() || query.maxResults <= 0) {
            emit(SearchState(isSearching = false, totalChapters = totalChapters))
            return@flow
        }

        val needle = if (query.crossScriptMatch) {
            chineseConverter.toSimplified(trimmedKeyword).lowercase()
        } else {
            trimmedKeyword.lowercase()
        }

        if (needle.isEmpty()) {
            emit(SearchState(isSearching = false, totalChapters = totalChapters))
            return@flow
        }

        val needleHasAsciiLetter = needle.any { it.code < 128 && it.isLetter() }
        val hasReadingProgress = query.currentChapterIndex > 0 || query.currentCharOffset > 0
        val results = ArrayList<SearchMatch>()
        var scannedChapters = 0
        var beforeCurrentCount = 0
        var afterCurrentCount = 0
        var truncated = false
        var hasEmittedFirstBatch = false
        var chaptersSinceLastEmit = 0
        var lastEmittedMatches: List<SearchMatch> = emptyList()

        emit(
            SearchState(
                isSearching = true,
                scannedChapters = 0,
                totalChapters = totalChapters,
            ),
        )

        suspend fun maybeEmitProgress(force: Boolean = false) {
            if (force || (!hasEmittedFirstBatch && results.isNotEmpty()) || chaptersSinceLastEmit >= PROGRESS_EMIT_CHAPTER_INTERVAL) {
                if (results.isNotEmpty()) {
                    hasEmittedFirstBatch = true
                }
                chaptersSinceLastEmit = 0
                val matchesSnapshot = if (results.size == lastEmittedMatches.size) {
                    lastEmittedMatches
                } else {
                    results.toList().also { lastEmittedMatches = it }
                }
                emit(
                    SearchState(
                        matches = matchesSnapshot,
                        scannedChapters = scannedChapters,
                        totalChapters = totalChapters,
                        isSearching = true,
                        beforeCurrentCount = beforeCurrentCount,
                        afterCurrentCount = afterCurrentCount,
                        truncated = truncated,
                    ),
                )
            }
        }

        fun appendMatches(matchesToAdd: List<SearchMatch>, hasMoreWorkAfterThisList: Boolean): Boolean {
            for (index in matchesToAdd.indices) {
                if (results.size >= query.maxResults) {
                    truncated = true
                    return true
                }
                val match = matchesToAdd[index]
                results.add(match)
                if (match.isBeforeOrAtCurrent) {
                    beforeCurrentCount++
                } else {
                    afterCurrentCount++
                }
                if (results.size >= query.maxResults && (index < matchesToAdd.lastIndex || hasMoreWorkAfterThisList)) {
                    truncated = true
                    return true
                }
            }
            return false
        }

        BookContentStore(contentFile).openReadSession().use { session ->
            when (query.sortMode) {
                SearchSortMode.FIRST_OCCURRENCE -> {
                    val targetChapters = if (!query.includeAfterCurrent && hasReadingProgress) {
                        orderedChapters.filter { it.index <= query.currentChapterIndex }
                    } else {
                        orderedChapters
                    }

                    for (i in targetChapters.indices) {
                        currentCoroutineContext().ensureActive()
                        val chapter = targetChapters[i]
                        val rawText = session.readChapter(chapter)
                        val rawMatches = findMatchesInChapter(chapter, rawText, needle, needleHasAsciiLetter, query)
                        val filteredMatches = if (!query.includeAfterCurrent && hasReadingProgress) {
                            rawMatches.filter { it.isBeforeOrAtCurrent }
                        } else {
                            rawMatches
                        }

                        scannedChapters++
                        chaptersSinceLastEmit++

                        val hasMoreChapters = i < targetChapters.lastIndex
                        if (appendMatches(filteredMatches, hasMoreChapters)) {
                            break
                        }
                        maybeEmitProgress()
                    }
                }

                SearchSortMode.MOST_RECENT -> {
                    if (!hasReadingProgress) {
                        // Case 2B: At book start (0, 0), scan from last chapter down to chapter 0 (descending offsets).
                        for (i in orderedChapters.lastIndex downTo 0) {
                            currentCoroutineContext().ensureActive()
                            val chapter = orderedChapters[i]
                            val rawText = session.readChapter(chapter)
                            val descendingMatches = findMatchesInChapter(
                                chapter,
                                rawText,
                                needle,
                                needleHasAsciiLetter,
                                query,
                            ).asReversed()

                            scannedChapters++
                            chaptersSinceLastEmit++

                            val hasMoreChapters = i > 0
                            if (appendMatches(descendingMatches, hasMoreChapters)) {
                                break
                            }
                            maybeEmitProgress()
                        }
                    } else {
                        // Case 2A: Mid-book reading progress.
                        val currentChapter = orderedChapters.firstOrNull { it.index == query.currentChapterIndex }
                        val priorChapters = orderedChapters
                            .filter { it.index < query.currentChapterIndex }
                            .sortedByDescending { it.index }
                        val upcomingChapters = if (query.includeAfterCurrent) {
                            orderedChapters
                                .filter { it.index > query.currentChapterIndex }
                                .sortedBy { it.index }
                        } else {
                            emptyList()
                        }

                        var currentAfterMatches: List<SearchMatch> = emptyList()

                        // Phase 1A: Current chapter matches at or before currentCharOffset (descending).
                        if (currentChapter != null) {
                            currentCoroutineContext().ensureActive()
                            val rawText = session.readChapter(currentChapter)
                            val allCurrentMatches = findMatchesInChapter(
                                currentChapter,
                                rawText,
                                needle,
                                needleHasAsciiLetter,
                                query,
                            )
                            val (beforeOrAt, after) = allCurrentMatches.partition { it.isBeforeOrAtCurrent }
                            currentAfterMatches = after

                            scannedChapters++
                            chaptersSinceLastEmit++

                            val hasMoreAfterCurrentBefore = priorChapters.isNotEmpty() ||
                                (query.includeAfterCurrent && (currentAfterMatches.isNotEmpty() || upcomingChapters.isNotEmpty()))
                            if (appendMatches(beforeOrAt.asReversed(), hasMoreAfterCurrentBefore)) {
                                // Stop early
                            } else {
                                maybeEmitProgress()
                            }
                        }

                        // Phase 1B: Prior chapters from currentChapterIndex - 1 down to 0 (descending offsets).
                        if (!truncated) {
                            for (i in priorChapters.indices) {
                                currentCoroutineContext().ensureActive()
                                val chapter = priorChapters[i]
                                val rawText = session.readChapter(chapter)
                                val descendingMatches = findMatchesInChapter(
                                    chapter,
                                    rawText,
                                    needle,
                                    needleHasAsciiLetter,
                                    query,
                                ).asReversed()

                                scannedChapters++
                                chaptersSinceLastEmit++

                                val hasMoreWork = i < priorChapters.lastIndex ||
                                    (query.includeAfterCurrent && (currentAfterMatches.isNotEmpty() || upcomingChapters.isNotEmpty()))
                                if (appendMatches(descendingMatches, hasMoreWork)) {
                                    break
                                }
                                maybeEmitProgress()
                            }
                        }

                        // Phase 2: Upcoming mentions (only if includeAfterCurrent == true).
                        if (!truncated && query.includeAfterCurrent) {
                            if (currentAfterMatches.isNotEmpty()) {
                                val hasMoreChapters = upcomingChapters.isNotEmpty()
                                if (!appendMatches(currentAfterMatches, hasMoreChapters)) {
                                    maybeEmitProgress()
                                }
                            }

                            if (!truncated) {
                                for (i in upcomingChapters.indices) {
                                    currentCoroutineContext().ensureActive()
                                    val chapter = upcomingChapters[i]
                                    val rawText = session.readChapter(chapter)
                                    val ascendingMatches = findMatchesInChapter(
                                        chapter,
                                        rawText,
                                        needle,
                                        needleHasAsciiLetter,
                                        query,
                                    )

                                    scannedChapters++
                                    chaptersSinceLastEmit++

                                    val hasMoreChapters = i < upcomingChapters.lastIndex
                                    if (appendMatches(ascendingMatches, hasMoreChapters)) {
                                        break
                                    }
                                    maybeEmitProgress()
                                }
                            }
                        }
                    }
                }
            }
        }

        val finalMatches = if (results.size == lastEmittedMatches.size) {
            lastEmittedMatches
        } else {
            results.toList()
        }
        emit(
            SearchState(
                matches = finalMatches,
                scannedChapters = scannedChapters,
                totalChapters = totalChapters,
                isSearching = false,
                beforeCurrentCount = beforeCurrentCount,
                afterCurrentCount = afterCurrentCount,
                truncated = truncated,
            ),
        )
    }.flowOn(Dispatchers.Default)

    private fun findMatchesInChapter(
        chapter: Chapter,
        rawText: String,
        needle: String,
        needleHasAsciiLetter: Boolean,
        query: SearchQuery,
    ): List<SearchMatch> {
        if (rawText.isEmpty()) return emptyList()

        val needSimplified = query.crossScriptMatch || query.convertOutputToSimplified
        val simplifiedText = if (needSimplified) chineseConverter.toSimplified(rawText) else rawText
        val matchSource = if (query.crossScriptMatch || query.convertOutputToSimplified) simplifiedText else rawText
        val matchText = if (needleHasAsciiLetter) matchSource.lowercase() else matchSource

        val displayText = if (query.convertOutputToSimplified) simplifiedText else rawText
        val displayTitle = if (query.convertOutputToSimplified) {
            chineseConverter.toSimplified(chapter.title)
        } else {
            chapter.title
        }

        val matches = ArrayList<SearchMatch>()
        var searchFrom = 0
        val sameLengthMapping = displayText.length == matchText.length

        while (searchFrom <= matchText.length - needle.length) {
            val matchStart = matchText.indexOf(needle, searchFrom)
            if (matchStart < 0) break
            val matchEnd = matchStart + needle.length

            val displayStart: Int
            val displayEnd: Int
            if (sameLengthMapping) {
                displayStart = matchStart
                displayEnd = matchEnd
            } else {
                displayStart = matchStart.coerceIn(0, displayText.length)
                displayEnd = matchEnd.coerceIn(displayStart, displayText.length)
            }

            val snippetResult = buildSnippet(displayText, displayStart, displayEnd)
            val isBeforeOrAtCurrent = isBeforeOrAt(chapter.index, displayStart, query)
            val chapterDelta = chapter.index - query.currentChapterIndex

            matches.add(
                SearchMatch(
                    bookId = query.bookId,
                    chapterIndex = chapter.index,
                    chapterTitle = displayTitle,
                    charOffsetInChapter = displayStart,
                    globalCharOffset = chapter.globalCharStart + displayStart.toLong(),
                    snippet = snippetResult.snippet,
                    matchStartInSnippet = snippetResult.matchStartInSnippet,
                    matchEndInSnippet = snippetResult.matchEndInSnippet,
                    chapterDeltaFromCurrent = chapterDelta,
                    isBeforeOrAtCurrent = isBeforeOrAtCurrent,
                ),
            )

            searchFrom = matchEnd
        }

        return matches
    }

    private fun isBeforeOrAt(
        chapterIndex: Int,
        charOffset: Int,
        query: SearchQuery,
    ): Boolean {
        return chapterIndex < query.currentChapterIndex ||
            (chapterIndex == query.currentChapterIndex && charOffset <= query.currentCharOffset)
    }

    private fun buildSnippet(
        text: String,
        matchStart: Int,
        matchEnd: Int,
    ): SnippetResult {
        val safeStart = matchStart.coerceIn(0, text.length)
        val safeEnd = matchEnd.coerceIn(safeStart, text.length)

        val windowStart = (safeStart - SNIPPET_BEFORE_CHARS).coerceAtLeast(0)
        val windowEnd = (safeEnd + SNIPPET_AFTER_CHARS).coerceAtMost(text.length)

        val hasLeadingTruncation = windowStart > 0
        val hasTrailingTruncation = windowEnd < text.length

        val cleaned = StringBuilder(windowEnd - windowStart + 2)
        if (hasLeadingTruncation) {
            cleaned.append('…')
        }

        var prevWasSpace = false
        var cleanMatchStart = -1
        var cleanMatchEnd = -1

        for (i in windowStart until windowEnd) {
            if (i == safeStart) {
                cleanMatchStart = cleaned.length
            }
            val ch = text[i]
            val isCollapsibleSpace = ch == '\n' || ch == '\r' || ch == '\t' || ch == ' '
            if (isCollapsibleSpace) {
                if (!prevWasSpace) {
                    cleaned.append(' ')
                    prevWasSpace = true
                }
            } else {
                cleaned.append(ch)
                prevWasSpace = false
            }
            if (i + 1 == safeEnd) {
                cleanMatchEnd = cleaned.length
            }
        }

        if (cleanMatchStart == -1) {
            cleanMatchStart = cleaned.length
        }
        if (cleanMatchEnd == -1) {
            cleanMatchEnd = cleanMatchStart
        }

        if (hasTrailingTruncation) {
            cleaned.append('…')
        }

        val snippet = cleaned.toString()
        val finalStart = cleanMatchStart.coerceIn(0, snippet.length)
        val finalEnd = cleanMatchEnd.coerceIn(finalStart, snippet.length)

        return SnippetResult(
            snippet = snippet,
            matchStartInSnippet = finalStart,
            matchEndInSnippet = finalEnd,
        )
    }

    private data class SnippetResult(
        val snippet: String,
        val matchStartInSnippet: Int,
        val matchEndInSnippet: Int,
    )

    private companion object {
        const val SNIPPET_BEFORE_CHARS = 24
        const val SNIPPET_AFTER_CHARS = 48
        const val PROGRESS_EMIT_CHAPTER_INTERVAL = 10
    }
}
