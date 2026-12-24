package com.moyue.reader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ReturnProgressTrackerTest {

    @Test
    fun `captureIfNeeded captures cross-chapter jumps for TOC, search, and bookmark`() {
        val tocJump = ReturnProgressTracker.captureIfNeeded(
            existing = null,
            fromChapterIndex = 2,
            fromChapterTitle = "第三章 风起",
            fromCharOffset = 450,
            toChapterIndex = 10,
            toCharOffset = 0,
            sourceLabel = "目录跳转前",
        )
        assertNotNull(tocJump)
        assertEquals(2, tocJump!!.chapterIndex)
        assertEquals("第三章 风起", tocJump.chapterTitle)
        assertEquals(450, tocJump.charOffset)
        assertEquals("目录跳转前", tocJump.sourceLabel)
        assertEquals(ReturnProgressSnapshot.PAGE_MODE_EXPIRE_TURNS, tocJump.remainingPageTurns)
        assertEquals(ReturnProgressSnapshot.SCROLL_MODE_EXPIRE_CHARS, tocJump.remainingScrollChars)

        val searchJump = ReturnProgressTracker.captureIfNeeded(
            existing = null,
            fromChapterIndex = 5,
            fromChapterTitle = "第六章 暗流",
            fromCharOffset = 120,
            toChapterIndex = 18,
            toCharOffset = 880,
            sourceLabel = "搜索跳转前",
        )
        assertEquals("搜索跳转前", searchJump?.sourceLabel)

        val bookmarkJump = ReturnProgressTracker.captureIfNeeded(
            existing = null,
            fromChapterIndex = 1,
            fromChapterTitle = "第二章 归途",
            fromCharOffset = 300,
            toChapterIndex = 0,
            toCharOffset = 50,
            sourceLabel = "书签跳转前",
        )
        assertEquals("书签跳转前", bookmarkJump?.sourceLabel)
    }

    @Test
    fun `captureIfNeeded ignores negligible same-chapter offset jumps at or below 100 chars`() {
        val exactBoundary = ReturnProgressTracker.captureIfNeeded(
            existing = null,
            fromChapterIndex = 3,
            fromChapterTitle = "第四章",
            fromCharOffset = 500,
            toChapterIndex = 3,
            toCharOffset = 600,
            sourceLabel = "搜索跳转前",
        )
        assertNull(exactBoundary)

        val backwardBoundary = ReturnProgressTracker.captureIfNeeded(
            existing = null,
            fromChapterIndex = 3,
            fromChapterTitle = "第四章",
            fromCharOffset = 500,
            toChapterIndex = 3,
            toCharOffset = 400,
            sourceLabel = "书签跳转前",
        )
        assertNull(backwardBoundary)

        val overBoundary = ReturnProgressTracker.captureIfNeeded(
            existing = null,
            fromChapterIndex = 3,
            fromChapterTitle = "第四章",
            fromCharOffset = 500,
            toChapterIndex = 3,
            toCharOffset = 601,
            sourceLabel = "搜索跳转前",
        )
        assertNotNull(overBoundary)
        assertEquals(500, overBoundary!!.charOffset)
    }

    @Test
    fun `captureIfNeeded preserves original anchor across consecutive jumps`() {
        val original = ReturnProgressTracker.captureIfNeeded(
            existing = null,
            fromChapterIndex = 4,
            fromChapterTitle = "第五章 原始进度",
            fromCharOffset = 920,
            toChapterIndex = 20,
            toCharOffset = 0,
            sourceLabel = "目录跳转前",
        )!!

        val afterSecondJump = ReturnProgressTracker.captureIfNeeded(
            existing = original,
            fromChapterIndex = 20,
            fromChapterTitle = "第二十一章",
            fromCharOffset = 0,
            toChapterIndex = 35,
            toCharOffset = 320,
            sourceLabel = "搜索跳转前",
        )

        assertSame(original, afterSecondJump)
        assertEquals(4, afterSecondJump!!.chapterIndex)
        assertEquals("第五章 原始进度", afterSecondJump.chapterTitle)
        assertEquals(920, afterSecondJump.charOffset)
        assertEquals("目录跳转前", afterSecondJump.sourceLabel)
    }

    @Test
    fun `recordPageTurn stays alive for turns 1 to 9 and expires at turn 10`() {
        var snapshot: ReturnProgressSnapshot? = ReturnProgressSnapshot(
            chapterIndex = 1,
            chapterTitle = "第二章",
            charOffset = 200,
            sourceLabel = "目录跳转前",
        )

        // Zero or negative steps do not change snapshot
        assertSame(snapshot, ReturnProgressTracker.recordPageTurn(snapshot, 0))
        assertSame(snapshot, ReturnProgressTracker.recordPageTurn(snapshot, -2))

        for (turn in 1..9) {
            snapshot = ReturnProgressTracker.recordPageTurn(snapshot, 1)
            assertNotNull("Expected snapshot alive at turn $turn", snapshot)
            assertEquals(turn, snapshot!!.pagesTurnedSinceJump)
            assertEquals(10 - turn, snapshot.remainingPageTurns)
        }

        // Turn 10 expires
        val expired = ReturnProgressTracker.recordPageTurn(snapshot, 1)
        assertNull(expired)
        assertNull(ReturnProgressTracker.recordPageTurn(null, 1))
    }

    @Test
    fun `recordPageTurn expires on multi-step jumps reaching or exceeding 10`() {
        val start = ReturnProgressSnapshot(
            chapterIndex = 0,
            chapterTitle = "第一章",
            charOffset = 0,
            sourceLabel = "搜索跳转前",
        )

        val afterFive = ReturnProgressTracker.recordPageTurn(start, 5)
        assertNotNull(afterFive)
        assertEquals(5, afterFive!!.remainingPageTurns)

        val afterFourMore = ReturnProgressTracker.recordPageTurn(afterFive, 4)
        assertNotNull(afterFourMore)
        assertEquals(1, afterFourMore!!.remainingPageTurns)

        val overshoot = ReturnProgressTracker.recordPageTurn(afterFourMore, 3)
        assertNull(overshoot)

        val exactTenInTwoSteps = ReturnProgressTracker.recordPageTurn(afterFive, 5)
        assertNull(exactTenInTwoSteps)
    }

    @Test
    fun `recordScrollProgress stays alive below 4000 chars and expires at or above 4000 chars`() {
        var snapshot: ReturnProgressSnapshot? = ReturnProgressSnapshot(
            chapterIndex = 7,
            chapterTitle = "第八章",
            charOffset = 100,
            sourceLabel = "书签跳转前",
        )

        // Zero or negative deltas do not change snapshot
        assertSame(snapshot, ReturnProgressTracker.recordScrollProgress(snapshot, 0))
        assertSame(snapshot, ReturnProgressTracker.recordScrollProgress(snapshot, -150))

        snapshot = ReturnProgressTracker.recordScrollProgress(snapshot, 1_500)
        assertNotNull(snapshot)
        assertEquals(1_500, snapshot!!.charsScrolledSinceJump)
        assertEquals(2_500, snapshot.remainingScrollChars)

        snapshot = ReturnProgressTracker.recordScrollProgress(snapshot, 2_499)
        assertNotNull(snapshot)
        assertEquals(3_999, snapshot!!.charsScrolledSinceJump)
        assertEquals(1, snapshot.remainingScrollChars)

        // Reaching exact 4,000 expires
        val exactExpired = ReturnProgressTracker.recordScrollProgress(snapshot, 1)
        assertNull(exactExpired)

        // Exceeding 4,000 in one jump also expires
        val bigJumpExpired = ReturnProgressTracker.recordScrollProgress(
            ReturnProgressSnapshot(
                chapterIndex = 2,
                chapterTitle = "第三章",
                charOffset = 0,
                sourceLabel = "进度条跳转前",
            ),
            4_200,
        )
        assertNull(bigJumpExpired)
        assertNull(ReturnProgressTracker.recordScrollProgress(null, 500))
    }
}
