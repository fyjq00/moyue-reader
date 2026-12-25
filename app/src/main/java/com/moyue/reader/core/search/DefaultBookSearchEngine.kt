package com.moyue.reader.core.search

import com.moyue.reader.core.chinese.ChineseConverter
import com.moyue.reader.core.chinese.OpenCcChineseConverter
import com.moyue.reader.core.parser.EpubImageMarkup
import com.moyue.reader.core.storage.BookContentStore
import com.moyue.reader.domain.model.Chapter
import com.moyue.reader.domain.model.SearchMatch
import com.moyue.reader.domain.model.SearchQuery
import com.moyue.reader.domain.model.SearchSortMode
import com.moyue.reader.domain.model.SearchState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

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

        val keywordHasCjk = OpenCcChineseConverter.containsCjk(trimmedKeyword)
        val needSimplified = query.convertOutputToSimplified || (query.crossScriptMatch && keywordHasCjk)

        val needle = if (query.crossScriptMatch) {
            chineseConverter.toSimplified(trimmedKeyword).lowercase()
        } else {
            trimmedKeyword.lowercase()
        }

        if (needle.isEmpty()) {
            emit(SearchState(isSearching = false, totalChapters = totalChapters))
            return@flow
        }

        // Ensure lazy OpenCC dictionaries finish initializing once on a single thread before parallel workers fan out.
        if (needSimplified && (!query.crossScriptMatch || !keywordHasCjk)) {
            chineseConverter.toSimplified("繁")
        }

        val parallelism = Runtime.getRuntime().availableProcessors().coerceIn(MIN_PARALLELISM, MAX_PARALLELISM)
        val maxBatchChapters = parallelism * BATCH_CHAPTERS_PER_WORKER
        val needleHasAsciiLetter = needle.any { it.code < 128 && it.isLetter() }
        val canSplitGiantChapters = !needle.contains('\n')
        val giantChapterThreshold = if (needSimplified) {
            GIANT_CHAPTER_CHAR_THRESHOLD
        } else {
            GIANT_CHAPTER_EXACT_THRESHOLD
        }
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

        suspend fun scanLoadedBatch(
            loadedBatch: List<LoadedChapter>,
            batchChars: Long,
        ): List<List<SearchMatch>> {
            if (loadedBatch.isEmpty()) return emptyList()

            val workUnits = ArrayList<ScanWorkUnit>(loadedBatch.size * 2)
            val chapterUnitStart = IntArray(loadedBatch.size)
            val chapterUnitCount = IntArray(loadedBatch.size)

            for (i in loadedBatch.indices) {
                val loaded = loadedBatch[i]
                val rawText = loaded.rawText
                chapterUnitStart[i] = workUnits.size
                if (rawText.isEmpty()) {
                    chapterUnitCount[i] = 0
                    continue
                }

                val displayTitle = if (query.convertOutputToSimplified) {
                    chineseConverter.toSimplified(loaded.chapter.title)
                } else {
                    loaded.chapter.title
                }

                val shouldSplitChapter = canSplitGiantChapters && rawText.length >= giantChapterThreshold
                if (shouldSplitChapter) {
                    val ranges = splitIntoLineAlignedRanges(rawText, CHUNK_TARGET_CHARS)
                    chapterUnitCount[i] = ranges.size
                    for (range in ranges) {
                        workUnits.add(
                            ScanWorkUnit(
                                chapter = loaded.chapter,
                                rawText = rawText,
                                sliceStart = range.first,
                                sliceEnd = range.last + 1,
                                displayTitle = displayTitle,
                            ),
                        )
                    }
                } else {
                    chapterUnitCount[i] = 1
                    workUnits.add(
                        ScanWorkUnit(
                            chapter = loaded.chapter,
                            rawText = rawText,
                            sliceStart = 0,
                            sliceEnd = rawText.length,
                            displayTitle = displayTitle,
                        ),
                    )
                }
            }

            if (workUnits.isEmpty()) {
                return List(loadedBatch.size) { emptyList() }
            }

            val unitResults = arrayOfNulls<List<SearchMatch>>(workUnits.size)
            val useParallel = workUnits.size > 1 && batchChars >= MIN_PARALLEL_BATCH_CHARS

            if (!useParallel) {
                for (idx in workUnits.indices) {
                    currentCoroutineContext().ensureActive()
                    val unit = workUnits[idx]
                    unitResults[idx] = findMatchesInSlice(
                        chapter = unit.chapter,
                        rawText = unit.rawText,
                        sliceStart = unit.sliceStart,
                        sliceEnd = unit.sliceEnd,
                        displayTitle = unit.displayTitle,
                        needle = needle,
                        needleHasAsciiLetter = needleHasAsciiLetter,
                        needSimplified = needSimplified,
                        query = query,
                    )
                }
            } else {
                val workerCount = minOf(parallelism, workUnits.size)
                val nextIndex = AtomicInteger(0)
                coroutineScope {
                    repeat(workerCount) {
                        launch(Dispatchers.Default) {
                            while (true) {
                                ensureActive()
                                val idx = nextIndex.getAndIncrement()
                                if (idx >= workUnits.size) break
                                val unit = workUnits[idx]
                                unitResults[idx] = findMatchesInSlice(
                                    chapter = unit.chapter,
                                    rawText = unit.rawText,
                                    sliceStart = unit.sliceStart,
                                    sliceEnd = unit.sliceEnd,
                                    displayTitle = unit.displayTitle,
                                    needle = needle,
                                    needleHasAsciiLetter = needleHasAsciiLetter,
                                    needSimplified = needSimplified,
                                    query = query,
                                )
                            }
                        }
                    }
                }
            }

            val perChapterMatches = ArrayList<List<SearchMatch>>(loadedBatch.size)
            for (i in loadedBatch.indices) {
                val start = chapterUnitStart[i]
                val count = chapterUnitCount[i]
                when (count) {
                    0 -> perChapterMatches.add(emptyList())
                    1 -> perChapterMatches.add(unitResults[start] ?: emptyList())
                    else -> {
                        var totalSize = 0
                        for (u in start until start + count) {
                            totalSize += unitResults[u]?.size ?: 0
                        }
                        if (totalSize == 0) {
                            perChapterMatches.add(emptyList())
                        } else {
                            val merged = ArrayList<SearchMatch>(totalSize)
                            for (u in start until start + count) {
                                unitResults[u]?.let { merged.addAll(it) }
                            }
                            perChapterMatches.add(merged)
                        }
                    }
                }
            }
            return perChapterMatches
        }

        suspend fun scanChaptersInBatches(
            session: BookContentStore.ReadSession,
            chaptersToScan: List<Chapter>,
            reverseChapterMatches: Boolean,
            filterBeforeOnly: Boolean,
            hasWorkAfterList: Boolean,
        ) {
            var cursor = 0
            while (cursor < chaptersToScan.size && !truncated) {
                currentCoroutineContext().ensureActive()

                val batch = ArrayList<LoadedChapter>(minOf(maxBatchChapters, chaptersToScan.size - cursor))
                var batchChars = 0L
                while (cursor < chaptersToScan.size && batch.size < maxBatchChapters) {
                    val chapter = chaptersToScan[cursor]
                    val estimatedChars = chapter.charCount.toLong().coerceAtLeast(1L)
                    if (batch.isNotEmpty() && batchChars + estimatedChars > MAX_BATCH_CHARS) {
                        break
                    }
                    val rawText = session.readChapter(chapter)
                    batch.add(LoadedChapter(chapter, rawText))
                    batchChars += rawText.length
                    cursor++
                    if (batchChars >= MAX_BATCH_CHARS) {
                        break
                    }
                }

                val batchResults = scanLoadedBatch(batch, batchChars)

                for (i in batch.indices) {
                    val chapter = batch[i].chapter
                    val rawMatches = batchResults[i]
                    val filteredMatches = if (filterBeforeOnly && chapter.index == query.currentChapterIndex) {
                        rawMatches.filter { it.isBeforeOrAtCurrent }
                    } else {
                        rawMatches
                    }
                    val orderedMatches = if (reverseChapterMatches) {
                        filteredMatches.asReversed()
                    } else {
                        filteredMatches
                    }

                    scannedChapters++
                    chaptersSinceLastEmit++

                    val hasMoreWork = (i < batch.lastIndex) || (cursor < chaptersToScan.size) || hasWorkAfterList
                    if (appendMatches(orderedMatches, hasMoreWork)) {
                        break
                    }
                }
                if (!truncated) {
                    maybeEmitProgress()
                }
            }
        }

        suspend fun collectIntoListInBatches(
            session: BookContentStore.ReadSession,
            chaptersToScan: List<Chapter>,
            reverseChapterMatches: Boolean,
            target: ArrayList<SearchMatch>,
            limit: Int,
            hasWorkAfterList: Boolean,
            onBatchProgress: suspend () -> Unit,
        ): Boolean {
            var hitCap = false
            var cursor = 0
            while (cursor < chaptersToScan.size && !hitCap) {
                currentCoroutineContext().ensureActive()

                val batch = ArrayList<LoadedChapter>(minOf(maxBatchChapters, chaptersToScan.size - cursor))
                var batchChars = 0L
                while (cursor < chaptersToScan.size && batch.size < maxBatchChapters) {
                    val chapter = chaptersToScan[cursor]
                    val estimatedChars = chapter.charCount.toLong().coerceAtLeast(1L)
                    if (batch.isNotEmpty() && batchChars + estimatedChars > MAX_BATCH_CHARS) {
                        break
                    }
                    val rawText = session.readChapter(chapter)
                    batch.add(LoadedChapter(chapter, rawText))
                    batchChars += rawText.length
                    cursor++
                    if (batchChars >= MAX_BATCH_CHARS) {
                        break
                    }
                }

                val batchResults = scanLoadedBatch(batch, batchChars)

                for (i in batch.indices) {
                    val rawMatches = batchResults[i]
                    val orderedMatches = if (reverseChapterMatches) {
                        rawMatches.asReversed()
                    } else {
                        rawMatches
                    }

                    scannedChapters++
                    chaptersSinceLastEmit++

                    val hasMoreWork = (i < batch.lastIndex) || (cursor < chaptersToScan.size) || hasWorkAfterList
                    for (idx in orderedMatches.indices) {
                        if (target.size >= limit) {
                            hitCap = true
                            break
                        }
                        target.add(orderedMatches[idx])
                        if (target.size >= limit && (idx < orderedMatches.lastIndex || hasMoreWork)) {
                            hitCap = true
                            break
                        }
                    }
                    if (hitCap) break
                }

                if (!hitCap && chaptersSinceLastEmit >= PROGRESS_EMIT_CHAPTER_INTERVAL) {
                    chaptersSinceLastEmit = 0
                    onBatchProgress()
                }
            }
            return hitCap
        }

        BookContentStore(contentFile).openReadSession().use { session ->
            when (query.sortMode) {
                SearchSortMode.FIRST_OCCURRENCE -> {
                    val targetChapters = if (!query.includeAfterCurrent && hasReadingProgress) {
                        orderedChapters.filter { it.index <= query.currentChapterIndex }
                    } else {
                        orderedChapters
                    }

                    scanChaptersInBatches(
                        session = session,
                        chaptersToScan = targetChapters,
                        reverseChapterMatches = false,
                        filterBeforeOnly = !query.includeAfterCurrent && hasReadingProgress,
                        hasWorkAfterList = false,
                    )
                }

                SearchSortMode.MOST_RECENT -> {
                    if (!hasReadingProgress) {
                        // Case 2B: At book start (0, 0), collect up to maxResults latest mentions
                        // from the end of the book, then emit in strict ascending book forward order.
                        val latestDescending = ArrayList<SearchMatch>()
                        val hitCap = collectIntoListInBatches(
                            session = session,
                            chaptersToScan = orderedChapters.asReversed(),
                            reverseChapterMatches = true,
                            target = latestDescending,
                            limit = query.maxResults,
                            hasWorkAfterList = false,
                            onBatchProgress = {
                                emit(
                                    SearchState(
                                        matches = emptyList(),
                                        scannedChapters = scannedChapters,
                                        totalChapters = totalChapters,
                                        isSearching = true,
                                    ),
                                )
                            },
                        )
                        truncated = hitCap
                        for (i in latestDescending.lastIndex downTo 0) {
                            val match = latestDescending[i]
                            results.add(match)
                            if (match.isBeforeOrAtCurrent) {
                                beforeCurrentCount++
                            } else {
                                afterCurrentCount++
                            }
                        }
                    } else {
                        // Case 2A: Mid-book reading progress.
                        // Collect nearest matches before/at and after the current reading position,
                        // balancing the window around the current position if maxResults is exceeded,
                        // and always emit in strict ascending book forward order (prior above, upcoming below).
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

                        val beforeDescending = ArrayList<SearchMatch>()
                        val afterAscending = ArrayList<SearchMatch>()
                        var currentAfterMatches: List<SearchMatch> = emptyList()
                        var beforeHitCap = false
                        var afterHitCap = false

                        // Phase 1A: Current chapter matches partitioned around currentCharOffset.
                        if (currentChapter != null) {
                            currentCoroutineContext().ensureActive()
                            val rawText = session.readChapter(currentChapter)
                            val allCurrentMatches = scanLoadedBatch(
                                loadedBatch = listOf(LoadedChapter(currentChapter, rawText)),
                                batchChars = rawText.length.toLong(),
                            ).first()
                            val (beforeOrAt, after) = allCurrentMatches.partition { it.isBeforeOrAtCurrent }
                            currentAfterMatches = after

                            scannedChapters++
                            chaptersSinceLastEmit++

                            val beforeRev = beforeOrAt.asReversed()
                            val hasMoreBefore = priorChapters.isNotEmpty()
                            for (idx in beforeRev.indices) {
                                if (beforeDescending.size >= query.maxResults) {
                                    beforeHitCap = true
                                    break
                                }
                                beforeDescending.add(beforeRev[idx])
                                if (beforeDescending.size >= query.maxResults && (idx < beforeRev.lastIndex || hasMoreBefore)) {
                                    beforeHitCap = true
                                    break
                                }
                            }
                        }

                        // Phase 1B: Prior chapters (scanning backward from currentChapter - 1 so truncation keeps nearest).
                        if (!beforeHitCap && priorChapters.isNotEmpty()) {
                            beforeHitCap = collectIntoListInBatches(
                                session = session,
                                chaptersToScan = priorChapters,
                                reverseChapterMatches = true,
                                target = beforeDescending,
                                limit = query.maxResults,
                                hasWorkAfterList = false,
                                onBatchProgress = {
                                    emit(
                                        SearchState(
                                            matches = emptyList(),
                                            scannedChapters = scannedChapters,
                                            totalChapters = totalChapters,
                                            isSearching = true,
                                        ),
                                    )
                                },
                            )
                        }

                        // Phase 2: Upcoming chapters (only if includeAfterCurrent == true).
                        if (query.includeAfterCurrent) {
                            val half = query.maxResults / 2
                            val reservedBefore = minOf(beforeDescending.size, query.maxResults - half)
                            val maxAfterNeeded = (query.maxResults - reservedBefore).coerceAtLeast(0)

                            if (maxAfterNeeded == 0) {
                                if (currentAfterMatches.isNotEmpty() || upcomingChapters.isNotEmpty()) {
                                    afterHitCap = true
                                }
                            } else {
                                val hasMoreUpcoming = upcomingChapters.isNotEmpty()
                                for (idx in currentAfterMatches.indices) {
                                    if (afterAscending.size >= maxAfterNeeded) {
                                        afterHitCap = true
                                        break
                                    }
                                    afterAscending.add(currentAfterMatches[idx])
                                    if (afterAscending.size >= maxAfterNeeded && (idx < currentAfterMatches.lastIndex || hasMoreUpcoming)) {
                                        afterHitCap = true
                                        break
                                    }
                                }

                                if (!afterHitCap && upcomingChapters.isNotEmpty()) {
                                    afterHitCap = collectIntoListInBatches(
                                        session = session,
                                        chaptersToScan = upcomingChapters,
                                        reverseChapterMatches = false,
                                        target = afterAscending,
                                        limit = maxAfterNeeded,
                                        hasWorkAfterList = false,
                                        onBatchProgress = {
                                            emit(
                                                SearchState(
                                                    matches = emptyList(),
                                                    scannedChapters = scannedChapters,
                                                    totalChapters = totalChapters,
                                                    isSearching = true,
                                                ),
                                            )
                                        },
                                    )
                                }
                            }
                        }

                        // Balance before/after counts around current reading position when combined size exceeds maxResults.
                        val keptAfter: Int
                        val keptBefore: Int
                        if (!query.includeAfterCurrent) {
                            keptAfter = 0
                            keptBefore = minOf(beforeDescending.size, query.maxResults)
                        } else if (beforeDescending.size + afterAscending.size <= query.maxResults) {
                            keptBefore = beforeDescending.size
                            keptAfter = afterAscending.size
                        } else {
                            val half = query.maxResults / 2
                            keptAfter = when {
                                afterAscending.size <= half -> afterAscending.size
                                beforeDescending.size <= query.maxResults - half ->
                                    minOf(afterAscending.size, query.maxResults - beforeDescending.size)
                                else -> half
                            }
                            keptBefore = minOf(beforeDescending.size, query.maxResults - keptAfter)
                        }

                        truncated = beforeHitCap ||
                            afterHitCap ||
                            (beforeDescending.size + afterAscending.size > query.maxResults)

                        // Assemble in strict ascending book forward order:
                        // [earliest kept prior ... nearest prior] + [nearest upcoming ... latest kept upcoming]
                        for (i in (keptBefore - 1) downTo 0) {
                            results.add(beforeDescending[i])
                        }
                        for (i in 0 until keptAfter) {
                            results.add(afterAscending[i])
                        }
                        beforeCurrentCount = keptBefore
                        afterCurrentCount = keptAfter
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

    private fun findMatchesInSlice(
        chapter: Chapter,
        rawText: String,
        sliceStart: Int,
        sliceEnd: Int,
        displayTitle: String,
        needle: String,
        needleHasAsciiLetter: Boolean,
        needSimplified: Boolean,
        query: SearchQuery,
    ): List<SearchMatch> {
        val isFullChapter = sliceStart == 0 && sliceEnd == rawText.length
        val rawSlice = if (isFullChapter) rawText else rawText.substring(sliceStart, sliceEnd)
        if (rawSlice.isEmpty()) return emptyList()

        val simplifiedSlice = if (needSimplified) chineseConverter.toSimplified(rawSlice) else rawSlice
        val matchSource = if (query.crossScriptMatch || query.convertOutputToSimplified) simplifiedSlice else rawSlice
        val matchText = if (needleHasAsciiLetter) matchSource.lowercase() else matchSource
        val displaySlice = if (query.convertOutputToSimplified) simplifiedSlice else rawSlice

        val matches = ArrayList<SearchMatch>()
        var searchFrom = 0
        val sameLengthMapping = displaySlice.length == matchText.length

        while (searchFrom <= matchText.length - needle.length) {
            val matchStart = matchText.indexOf(needle, searchFrom)
            if (matchStart < 0) break
            val matchEnd = matchStart + needle.length

            // Skip matches that fall inside an inline EPUB image marker (`\uFFF9MOYUE_IMG|...\uFFFB`)
            val markerOpen = matchText.lastIndexOf(EpubImageMarkup.MARKER_OPEN, matchStart)
            if (markerOpen >= 0) {
                val markerClose = matchText.indexOf(EpubImageMarkup.MARKER_CLOSE, markerOpen)
                if (markerClose < 0 || matchStart <= markerClose) {
                    searchFrom = if (markerClose >= 0) markerClose + 1 else matchText.length
                    continue
                }
            }

            val localDisplayStart: Int
            val localDisplayEnd: Int
            if (sameLengthMapping) {
                localDisplayStart = matchStart
                localDisplayEnd = matchEnd
            } else {
                localDisplayStart = matchStart.coerceIn(0, displaySlice.length)
                localDisplayEnd = matchEnd.coerceIn(localDisplayStart, displaySlice.length)
            }

            val absDisplayStart = sliceStart + localDisplayStart
            val absDisplayEnd = sliceStart + localDisplayEnd

            val snippetResult = when {
                isFullChapter -> buildSnippet(displaySlice, localDisplayStart, localDisplayEnd)
                !query.convertOutputToSimplified -> buildSnippet(
                    text = rawText,
                    matchStart = absDisplayStart.coerceIn(0, rawText.length),
                    matchEnd = absDisplayEnd.coerceIn(0, rawText.length),
                )
                localDisplayStart > SNIPPET_BEFORE_CHARS &&
                    localDisplayEnd + SNIPPET_AFTER_CHARS < displaySlice.length -> {
                    buildSnippet(displaySlice, localDisplayStart, localDisplayEnd)
                }
                else -> {
                    // Near a chunk edge with simplified output enabled: convert a small raw context window
                    // so snippet characters and ellipsis match full-chapter rendering.
                    val ctxStart = (absDisplayStart - SNIPPET_BEFORE_CHARS - 8).coerceAtLeast(0)
                    val ctxEnd = (absDisplayEnd + SNIPPET_AFTER_CHARS + 8).coerceAtMost(rawText.length)
                    val ctxSimplified = chineseConverter.toSimplified(rawText.substring(ctxStart, ctxEnd))
                    val relStart = (absDisplayStart - ctxStart).coerceIn(0, ctxSimplified.length)
                    val relEnd = (absDisplayEnd - ctxStart).coerceIn(relStart, ctxSimplified.length)
                    buildSnippet(
                        text = ctxSimplified,
                        matchStart = relStart,
                        matchEnd = relEnd,
                        hasMoreBefore = ctxStart > 0,
                        hasMoreAfter = ctxEnd < rawText.length,
                    )
                }
            }

            val isBeforeOrAtCurrent = isBeforeOrAt(chapter.index, absDisplayStart, query)
            val chapterDelta = chapter.index - query.currentChapterIndex

            matches.add(
                SearchMatch(
                    bookId = query.bookId,
                    chapterIndex = chapter.index,
                    chapterTitle = displayTitle,
                    charOffsetInChapter = absDisplayStart,
                    globalCharOffset = chapter.globalCharStart + absDisplayStart.toLong(),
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

    private fun splitIntoLineAlignedRanges(text: String, targetChunkChars: Int): List<IntRange> {
        val len = text.length
        if (len <= targetChunkChars) return listOf(0 until len)
        val ranges = ArrayList<IntRange>((len / targetChunkChars) + 2)
        var start = 0
        while (start < len) {
            val idealEnd = (start + targetChunkChars).coerceAtMost(len)
            val end = if (idealEnd >= len) {
                len
            } else {
                val maxLookahead = (idealEnd + MAX_NEWLINE_LOOKAHEAD).coerceAtMost(len)
                val nextNewline = text.indexOf('\n', idealEnd)
                if (nextNewline in idealEnd until maxLookahead) {
                    nextNewline + 1
                } else {
                    val prevNewline = text.lastIndexOf('\n', idealEnd)
                    if (prevNewline > start) {
                        prevNewline + 1
                    } else {
                        len
                    }
                }
            }
            ranges.add(start until end)
            start = end
        }
        return ranges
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
        hasMoreBefore: Boolean = false,
        hasMoreAfter: Boolean = false,
    ): SnippetResult {
        val safeStart = matchStart.coerceIn(0, text.length)
        val safeEnd = matchEnd.coerceIn(safeStart, text.length)

        val windowStart = (safeStart - SNIPPET_BEFORE_CHARS).coerceAtLeast(0)
        val windowEnd = (safeEnd + SNIPPET_AFTER_CHARS).coerceAtMost(text.length)

        val hasLeadingTruncation = windowStart > 0 || hasMoreBefore
        val hasTrailingTruncation = windowEnd < text.length || hasMoreAfter

        val cleaned = StringBuilder(windowEnd - windowStart + 2)
        if (hasLeadingTruncation) {
            cleaned.append('…')
        }

        var prevWasSpace = false
        var cleanMatchStart = -1
        var cleanMatchEnd = -1
        var insideMarker = false

        for (i in windowStart until windowEnd) {
            if (i == safeStart) {
                cleanMatchStart = cleaned.length
            }
            val ch = text[i]
            if (ch == EpubImageMarkup.MARKER_OPEN) {
                insideMarker = true
                continue
            }
            if (insideMarker) {
                if (ch == EpubImageMarkup.MARKER_CLOSE) {
                    insideMarker = false
                    if (!prevWasSpace && cleaned.isNotEmpty()) {
                        cleaned.append(' ')
                        prevWasSpace = true
                    }
                }
                continue
            }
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

    private data class LoadedChapter(
        val chapter: Chapter,
        val rawText: String,
    )

    private data class ScanWorkUnit(
        val chapter: Chapter,
        val rawText: String,
        val sliceStart: Int,
        val sliceEnd: Int,
        val displayTitle: String,
    )

    private data class SnippetResult(
        val snippet: String,
        val matchStartInSnippet: Int,
        val matchEndInSnippet: Int,
    )

    private companion object {
        const val SNIPPET_BEFORE_CHARS = 24
        const val SNIPPET_AFTER_CHARS = 48
        const val PROGRESS_EMIT_CHAPTER_INTERVAL = 10

        const val MIN_PARALLELISM = 2
        const val MAX_PARALLELISM = 6
        const val BATCH_CHAPTERS_PER_WORKER = 3
        const val MAX_BATCH_CHARS = 1_000_000L
        const val MIN_PARALLEL_BATCH_CHARS = 8_000L
        const val GIANT_CHAPTER_CHAR_THRESHOLD = 40_000
        const val GIANT_CHAPTER_EXACT_THRESHOLD = 160_000
        const val CHUNK_TARGET_CHARS = 32_000
        const val MAX_NEWLINE_LOOKAHEAD = 4_096
    }
}

