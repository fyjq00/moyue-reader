package com.moyue.reader.ui.reader

import kotlin.math.abs

data class ReturnProgressSnapshot(
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val sourceLabel: String, // "目录跳转前", "搜索跳转前", "书签跳转前", "进度条跳转前"
    val pagesTurnedSinceJump: Int = 0,
    val charsScrolledSinceJump: Int = 0,
) {
    val remainingPageTurns: Int
        get() = (PAGE_MODE_EXPIRE_TURNS - pagesTurnedSinceJump).coerceAtLeast(0)

    val remainingScrollChars: Int
        get() = (SCROLL_MODE_EXPIRE_CHARS - charsScrolledSinceJump).coerceAtLeast(0)

    companion object {
        const val PAGE_MODE_EXPIRE_TURNS = 10
        /** Equivalent to ~10 phone screens (~400 Chinese chars per screen). */
        const val SCROLL_MODE_EXPIRE_CHARS = 4_000
    }
}

object ReturnProgressTracker {
    private const val NEGLIGIBLE_SAME_CHAPTER_OFFSET_DELTA = 100

    fun captureIfNeeded(
        existing: ReturnProgressSnapshot?,
        fromChapterIndex: Int,
        fromChapterTitle: String,
        fromCharOffset: Int,
        toChapterIndex: Int,
        toCharOffset: Int,
        sourceLabel: String,
    ): ReturnProgressSnapshot? {
        if (existing != null) return existing
        if (fromChapterIndex == toChapterIndex &&
            abs(toCharOffset - fromCharOffset) <= NEGLIGIBLE_SAME_CHAPTER_OFFSET_DELTA
        ) {
            return null
        }
        return ReturnProgressSnapshot(
            chapterIndex = fromChapterIndex.coerceAtLeast(0),
            chapterTitle = fromChapterTitle,
            charOffset = fromCharOffset.coerceAtLeast(0),
            sourceLabel = sourceLabel,
        )
    }

    fun recordPageTurn(
        snapshot: ReturnProgressSnapshot?,
        pageSteps: Int,
    ): ReturnProgressSnapshot? {
        if (snapshot == null || pageSteps <= 0) return snapshot
        val nextTurns = snapshot.pagesTurnedSinceJump + pageSteps
        return if (nextTurns >= ReturnProgressSnapshot.PAGE_MODE_EXPIRE_TURNS) {
            null
        } else {
            snapshot.copy(pagesTurnedSinceJump = nextTurns)
        }
    }

    fun recordScrollProgress(
        snapshot: ReturnProgressSnapshot?,
        deltaChars: Int,
    ): ReturnProgressSnapshot? {
        if (snapshot == null || deltaChars <= 0) return snapshot
        val nextChars = snapshot.charsScrolledSinceJump + deltaChars
        return if (nextChars >= ReturnProgressSnapshot.SCROLL_MODE_EXPIRE_CHARS) {
            null
        } else {
            snapshot.copy(charsScrolledSinceJump = nextChars)
        }
    }
}
