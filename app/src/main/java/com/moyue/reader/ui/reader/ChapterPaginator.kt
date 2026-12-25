package com.moyue.reader.ui.reader

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import com.moyue.reader.core.parser.EpubImageMarkup
import kotlin.math.ceil

data class PageParagraphSlice(
    val paragraphIndex: Int,
    val text: String,
    val startCharOffset: Int,
    val endCharOffset: Int,
    val isFirstLineOfParagraph: Boolean,
    val isLastLineOfParagraph: Boolean,
    val imageRef: EpubImageMarkup.InlineImageRef? = null,
    val imageHeightPx: Int = 0,
)

data class ReaderPage(
    val pageIndex: Int,
    val totalPages: Int,
    val showChapterHeader: Boolean,
    val slices: List<PageParagraphSlice>,
    val startCharOffset: Int,
    val endCharOffset: Int,
)

data class PaginationCacheKey(
    val chapterIndex: Int,
    val chapterTitle: String,
    val chapterProgressHeader: String,
    val paragraphCount: Int,
    val firstParaHash: Int,
    val lastParaHash: Int,
    val chapterCharCount: Int,
    val contentWidthPx: Int,
    val contentHeightPx: Int,
    val fontSizeSp: Float,
    val lineHeightSp: Float,
    val firstLineIndent: Boolean,
    val paragraphSpacingPx: Int,
    val headerExtraHeightPx: Int,
)

object ChapterPaginator {
    private const val PAGINATION_CACHE_CAPACITY = 6

    private val paginationCacheLock = Any()
    private val paginationCache = object : LinkedHashMap<PaginationCacheKey, List<ReaderPage>>(
        PAGINATION_CACHE_CAPACITY,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<PaginationCacheKey, List<ReaderPage>>?,
        ): Boolean = size > PAGINATION_CACHE_CAPACITY
    }

    fun clearCache() {
        synchronized(paginationCacheLock) {
            paginationCache.clear()
        }
    }

    fun getCached(
        chapterIndex: Int,
        chapterTitle: String,
        chapterProgressHeader: String,
        bodyParagraphs: List<ParagraphItem>,
        contentWidthPx: Int,
        contentHeightPx: Int,
        bodyStyle: TextStyle,
        firstLineIndent: Boolean,
        paragraphSpacingPx: Int,
        headerExtraHeightPx: Int,
        chapterCharCount: Int = bodyParagraphs.lastOrNull()?.endCharOffset ?: 0,
    ): List<ReaderPage>? {
        if (contentWidthPx <= 0 || contentHeightPx <= 0) return null
        val key = PaginationCacheKey(
            chapterIndex = chapterIndex,
            chapterTitle = chapterTitle,
            chapterProgressHeader = chapterProgressHeader,
            paragraphCount = bodyParagraphs.size,
            firstParaHash = bodyParagraphs.firstOrNull()?.text?.hashCode() ?: 0,
            lastParaHash = bodyParagraphs.lastOrNull()?.text?.hashCode() ?: 0,
            chapterCharCount = chapterCharCount,
            contentWidthPx = contentWidthPx,
            contentHeightPx = contentHeightPx,
            fontSizeSp = bodyStyle.fontSize.value,
            lineHeightSp = bodyStyle.lineHeight.value,
            firstLineIndent = firstLineIndent,
            paragraphSpacingPx = paragraphSpacingPx,
            headerExtraHeightPx = headerExtraHeightPx,
        )
        return synchronized(paginationCacheLock) {
            paginationCache[key]
        }
    }

    fun getOrPaginate(
        chapterIndex: Int,
        textMeasurer: TextMeasurer,
        chapterTitle: String,
        chapterProgressHeader: String,
        bodyParagraphs: List<ParagraphItem>,
        contentWidthPx: Int,
        contentHeightPx: Int,
        headerTitleStyle: TextStyle,
        headerMetaStyle: TextStyle,
        bodyStyle: TextStyle,
        firstLineIndent: Boolean,
        paragraphSpacingPx: Int,
        headerExtraHeightPx: Int,
        chapterCharCount: Int = bodyParagraphs.lastOrNull()?.endCharOffset ?: 0,
    ): List<ReaderPage> {
        val canCache = contentWidthPx > 0 && contentHeightPx > 0
        val key = if (canCache) {
            PaginationCacheKey(
                chapterIndex = chapterIndex,
                chapterTitle = chapterTitle,
                chapterProgressHeader = chapterProgressHeader,
                paragraphCount = bodyParagraphs.size,
                firstParaHash = bodyParagraphs.firstOrNull()?.text?.hashCode() ?: 0,
                lastParaHash = bodyParagraphs.lastOrNull()?.text?.hashCode() ?: 0,
                chapterCharCount = chapterCharCount,
                contentWidthPx = contentWidthPx,
                contentHeightPx = contentHeightPx,
                fontSizeSp = bodyStyle.fontSize.value,
                lineHeightSp = bodyStyle.lineHeight.value,
                firstLineIndent = firstLineIndent,
                paragraphSpacingPx = paragraphSpacingPx,
                headerExtraHeightPx = headerExtraHeightPx,
            )
        } else {
            null
        }

        if (key != null) {
            synchronized(paginationCacheLock) {
                paginationCache[key]?.let { return it }
            }
        }

        val pages = paginateChapter(
            textMeasurer = textMeasurer,
            chapterTitle = chapterTitle,
            chapterProgressHeader = chapterProgressHeader,
            bodyParagraphs = bodyParagraphs,
            contentWidthPx = contentWidthPx,
            contentHeightPx = contentHeightPx,
            headerTitleStyle = headerTitleStyle,
            headerMetaStyle = headerMetaStyle,
            bodyStyle = bodyStyle,
            firstLineIndent = firstLineIndent,
            paragraphSpacingPx = paragraphSpacingPx,
            headerExtraHeightPx = headerExtraHeightPx,
            chapterCharCount = chapterCharCount,
        )

        if (key != null) {
            synchronized(paginationCacheLock) {
                paginationCache[key] = pages
            }
        }

        return pages
    }

    fun paginateChapter(
        textMeasurer: TextMeasurer,
        chapterTitle: String,
        chapterProgressHeader: String,
        bodyParagraphs: List<ParagraphItem>,
        contentWidthPx: Int,
        contentHeightPx: Int,
        headerTitleStyle: TextStyle,
        headerMetaStyle: TextStyle,
        bodyStyle: TextStyle,
        firstLineIndent: Boolean,
        paragraphSpacingPx: Int,
        headerExtraHeightPx: Int,
        chapterCharCount: Int = bodyParagraphs.lastOrNull()?.endCharOffset ?: 0,
    ): List<ReaderPage> {
        val maxChapterOffset = maxOf(
            chapterCharCount,
            bodyParagraphs.lastOrNull()?.endCharOffset ?: 0,
        )

        if (contentWidthPx <= 0 || contentHeightPx <= 0) {
            val fallbackSlices = bodyParagraphs.map { para ->
                if (para.imageRef != null) {
                    PageParagraphSlice(
                        paragraphIndex = para.index,
                        text = "",
                        startCharOffset = para.startCharOffset,
                        endCharOffset = para.endCharOffset,
                        isFirstLineOfParagraph = true,
                        isLastLineOfParagraph = true,
                        imageRef = para.imageRef,
                        imageHeightPx = 400,
                    )
                } else {
                    val indentPrefix = if (firstLineIndent && !para.text.startsWith('\u3000')) "\u3000\u3000" else ""
                    PageParagraphSlice(
                        paragraphIndex = para.index,
                        text = indentPrefix + para.text,
                        startCharOffset = para.startCharOffset,
                        endCharOffset = para.endCharOffset,
                        isFirstLineOfParagraph = true,
                        isLastLineOfParagraph = true,
                    )
                }
            }
            return listOf(
                ReaderPage(
                    pageIndex = 0,
                    totalPages = 1,
                    showChapterHeader = true,
                    slices = fallbackSlices,
                    startCharOffset = fallbackSlices.firstOrNull()?.startCharOffset ?: 0,
                    endCharOffset = maxOf(fallbackSlices.lastOrNull()?.endCharOffset ?: 0, maxChapterOffset),
                ),
            )
        }

        val effectiveContentHeightPx = (contentHeightPx - 4).coerceAtLeast(1)
        val constraints = Constraints(maxWidth = contentWidthPx)
        val metaLayout = textMeasurer.measure(
            text = AnnotatedString(chapterProgressHeader),
            style = headerMetaStyle,
            constraints = constraints,
        )
        val titleLayout = textMeasurer.measure(
            text = AnnotatedString(chapterTitle),
            style = headerTitleStyle,
            constraints = constraints,
        )
        val measuredHeaderHeight = metaLayout.size.height + titleLayout.size.height + headerExtraHeightPx

        data class DraftPage(
            val showChapterHeader: Boolean,
            val slices: List<PageParagraphSlice>,
        )

        val draftPages = mutableListOf<DraftPage>()
        var currentPageShowHeader = true
        var currentSlices = mutableListOf<PageParagraphSlice>()
        var usedHeight = measuredHeaderHeight

        fun flushPage() {
            draftPages.add(
                DraftPage(
                    showChapterHeader = currentPageShowHeader,
                    slices = currentSlices.toList(),
                ),
            )
            currentPageShowHeader = false
            currentSlices = mutableListOf()
            usedHeight = 0
        }

        val isPureImageChapter = bodyParagraphs.isNotEmpty() && bodyParagraphs.all { it.imageRef != null }

        for (para in bodyParagraphs) {
            val imageRef = para.imageRef
            if (imageRef != null) {
                // Calculate desired height from aspect ratio, clamped to fit cleanly inside page bounds
                val naturalHeight = (contentWidthPx.toFloat() / imageRef.aspectRatio).toInt()
                val availableOnFreshPage = (effectiveContentHeightPx - paragraphSpacingPx).coerceAtLeast(120)
                val availableWithHeader = (effectiveContentHeightPx - measuredHeaderHeight - paragraphSpacingPx).coerceAtLeast(120)

                val isFullPageArt = isPureImageChapter ||
                    naturalHeight >= (effectiveContentHeightPx * 0.58f).toInt()

                if (isFullPageArt) {
                    // Start full-page illustration cleanly on its own page if text/image already sits on current page
                    if (currentSlices.isNotEmpty()) {
                        flushPage()
                    }
                    val maxH = if (currentPageShowHeader) availableWithHeader else availableOnFreshPage
                    val allocH = naturalHeight.coerceIn(160, maxH)
                    currentSlices.add(
                        PageParagraphSlice(
                            paragraphIndex = para.index,
                            text = "",
                            startCharOffset = para.startCharOffset,
                            endCharOffset = para.endCharOffset,
                            isFirstLineOfParagraph = true,
                            isLastLineOfParagraph = true,
                            imageRef = imageRef,
                            imageHeightPx = allocH,
                        ),
                    )
                    // Give each full-page illustration its own clean page
                    flushPage()
                } else {
                    val allocH = naturalHeight.coerceIn(100, (availableOnFreshPage * 0.72f).toInt().coerceAtLeast(120))
                    if ((currentSlices.isNotEmpty() || currentPageShowHeader) &&
                        usedHeight + allocH > effectiveContentHeightPx
                    ) {
                        flushPage()
                    }
                    currentSlices.add(
                        PageParagraphSlice(
                            paragraphIndex = para.index,
                            text = "",
                            startCharOffset = para.startCharOffset,
                            endCharOffset = para.endCharOffset,
                            isFirstLineOfParagraph = true,
                            isLastLineOfParagraph = true,
                            imageRef = imageRef,
                            imageHeightPx = allocH,
                        ),
                    )
                    usedHeight += allocH + paragraphSpacingPx
                }
                continue
            }

            val indentPrefix = if (firstLineIndent && !para.text.startsWith('\u3000')) "\u3000\u3000" else ""
            val fullParaText = indentPrefix + para.text
            if (fullParaText.isEmpty()) continue

            val layoutResult = textMeasurer.measure(
                text = AnnotatedString(fullParaText),
                style = bodyStyle,
                constraints = constraints,
            )
            val lineCount = layoutResult.lineCount
            if (lineCount <= 0) continue

            var sliceLineStart = 0
            while (sliceLineStart < lineCount) {
                val firstLineHeight = ceil(
                    layoutResult.getLineBottom(sliceLineStart) - layoutResult.getLineTop(sliceLineStart),
                ).toInt() + 1

                // Flush if the page already has content (header or previous slices) and even 1 line won't fit.
                // Never flush an empty non-header page so pagination is guaranteed to make progress.
                if ((currentSlices.isNotEmpty() || currentPageShowHeader) &&
                    usedHeight + firstLineHeight > effectiveContentHeightPx
                ) {
                    flushPage()
                }

                val sliceTopBase = layoutResult.getLineTop(sliceLineStart)
                var sliceLineEnd = sliceLineStart
                while (sliceLineEnd + 1 < lineCount) {
                    val candidateLine = sliceLineEnd + 1
                    val candidateHeight = ceil(
                        layoutResult.getLineBottom(candidateLine) - sliceTopBase,
                    ).toInt() + 1
                    if (usedHeight + candidateHeight <= effectiveContentHeightPx) {
                        sliceLineEnd = candidateLine
                    } else {
                        break
                    }
                }

                val sliceHeight = ceil(
                    layoutResult.getLineBottom(sliceLineEnd) - sliceTopBase,
                ).toInt() + 1

                val sliceCharStart = layoutResult.getLineStart(sliceLineStart)
                    .coerceIn(0, fullParaText.length)
                val sliceCharEnd = layoutResult.getLineEnd(sliceLineEnd)
                    .coerceIn(sliceCharStart, fullParaText.length)
                val sliceText = fullParaText.substring(sliceCharStart, sliceCharEnd)

                val indentLen = indentPrefix.length
                val rawStart = (para.startCharOffset + maxOf(0, sliceCharStart - indentLen))
                    .coerceIn(para.startCharOffset, para.endCharOffset)
                val rawEnd = (para.startCharOffset + maxOf(0, sliceCharEnd - indentLen))
                    .coerceIn(rawStart, para.endCharOffset)

                val isFirstLine = sliceLineStart == 0
                val isLastLine = sliceLineEnd == lineCount - 1

                currentSlices.add(
                    PageParagraphSlice(
                        paragraphIndex = para.index,
                        text = sliceText,
                        startCharOffset = rawStart,
                        endCharOffset = rawEnd,
                        isFirstLineOfParagraph = isFirstLine,
                        isLastLineOfParagraph = isLastLine,
                    ),
                )

                usedHeight += sliceHeight
                if (isLastLine) {
                    usedHeight += paragraphSpacingPx
                }

                if (!isLastLine) {
                    flushPage()
                }

                sliceLineStart = sliceLineEnd + 1
            }
        }

        if (currentSlices.isNotEmpty() || draftPages.isEmpty()) {
            flushPage()
        }

        val total = draftPages.size
        return draftPages.mapIndexed { idx, draft ->
            val fallbackStart = if (idx == 0) {
                0
            } else {
                draftPages.getOrNull(idx - 1)?.slices?.lastOrNull()?.endCharOffset ?: 0
            }
            val pageStart = draft.slices.firstOrNull()?.startCharOffset ?: fallbackStart
            val rawPageEnd = draft.slices.lastOrNull()?.endCharOffset ?: pageStart
            val pageEnd = if (idx == draftPages.lastIndex) {
                maxOf(rawPageEnd, maxChapterOffset)
            } else {
                rawPageEnd
            }
            ReaderPage(
                pageIndex = idx,
                totalPages = total,
                showChapterHeader = draft.showChapterHeader,
                slices = draft.slices,
                startCharOffset = pageStart,
                endCharOffset = pageEnd,
            )
        }
    }

    fun findPageIndexForOffset(pages: List<ReaderPage>, charOffset: Int): Int {
        if (pages.isEmpty() || charOffset <= 0) return 0
        val idx = pages.indexOfFirst { it.endCharOffset >= charOffset }
        return if (idx >= 0) idx else pages.lastIndex
    }
}

fun findPageIndexForOffset(pages: List<ReaderPage>, charOffset: Int): Int =
    ChapterPaginator.findPageIndexForOffset(pages, charOffset)
