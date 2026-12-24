package com.moyue.reader.core.comic

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect

/**
 * Pure margin-trimming detector for scanned manga pages.
 * Detects uniform near-white or near-black borders along all 4 edges,
 * capped safely so artwork and speech bubbles are never clipped.
 */
object MarginTrimmer {

    private const val WHITE_THRESHOLD = 236
    private const val BLACK_THRESHOLD = 22
    private const val MAX_TRIM_FRACTION = 0.18f
    private const val MAX_NON_BG_RATIO = 0.015f

    data class TrimBounds(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    ) {
        val width: Int get() = (right - left).coerceAtLeast(0)
        val height: Int get() = (bottom - top).coerceAtLeast(0)
    }

    /**
     * Pure pixel-array version (unit-testable on JVM without Android Bitmap).
     */
    fun detectTrimBounds(
        pixels: IntArray,
        width: Int,
        height: Int,
    ): TrimBounds {
        if (width < 32 || height < 32 || pixels.size < width * height) {
            return TrimBounds(0, 0, width, height)
        }

        // Sample the 4 corners to determine if border is light (paper) or dark (black scan)
        val cornerLumas = intArrayOf(
            luma(pixels[0]),
            luma(pixels[width - 1]),
            luma(pixels[(height - 1) * width]),
            luma(pixels[(height - 1) * width + (width - 1)]),
        )
        val isWhiteBg = cornerLumas.count { it >= WHITE_THRESHOLD } >= 3
        val isBlackBg = !isWhiteBg && cornerLumas.count { it <= BLACK_THRESHOLD } >= 3
        if (!isWhiteBg && !isBlackBg) {
            return TrimBounds(0, 0, width, height)
        }

        fun isBgPixel(argb: Int): Boolean {
            val l = luma(argb)
            return if (isWhiteBg) l >= WHITE_THRESHOLD else l <= BLACK_THRESHOLD
        }

        val maxTrimX = (width * MAX_TRIM_FRACTION).toInt()
        val maxTrimY = (height * MAX_TRIM_FRACTION).toInt()
        val stepX = maxOf(1, width / 96)
        val stepY = maxOf(1, height / 96)

        fun isRowBlank(y: Int): Boolean {
            val rowOffset = y * width
            var sampled = 0
            var nonBg = 0
            var x = 0
            while (x < width) {
                sampled++
                if (!isBgPixel(pixels[rowOffset + x])) nonBg++
                x += stepX
            }
            return sampled > 0 && nonBg.toFloat() / sampled <= MAX_NON_BG_RATIO
        }

        fun isColBlank(x: Int, top: Int, bottom: Int): Boolean {
            var sampled = 0
            var nonBg = 0
            var y = top
            while (y < bottom) {
                sampled++
                if (!isBgPixel(pixels[y * width + x])) nonBg++
                y += stepY
            }
            return sampled > 0 && nonBg.toFloat() / sampled <= MAX_NON_BG_RATIO
        }

        var top = 0
        while (top < maxTrimY && isRowBlank(top)) top++

        var bottom = height
        while (bottom > height - maxTrimY && isRowBlank(bottom - 1)) bottom--

        var left = 0
        while (left < maxTrimX && isColBlank(left, top, bottom)) left++

        var right = width
        while (right > width - maxTrimX && isColBlank(right - 1, top, bottom)) right--

        // Leave a tiny 4px breathing cushion if trimmed
        if (top > 4) top -= 4
        if (bottom < height - 4) bottom += 4
        if (left > 4) left -= 4
        if (right < width - 4) right += 4

        if (right - left < width * 0.6f || bottom - top < height * 0.6f) {
            return TrimBounds(0, 0, width, height)
        }
        return TrimBounds(left, top, right, bottom)
    }

    fun trimBitmapIfNeeded(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        if (w < 64 || h < 64) return source

        // Downscale to a lightweight analysis bitmap (~256px max side) for <2ms edge detection
        val scale = (256f / maxOf(w, h)).coerceAtMost(1f)
        val sampleW = (w * scale).toInt().coerceAtLeast(32)
        val sampleH = (h * scale).toInt().coerceAtLeast(32)
        val small = if (scale < 1f) {
            Bitmap.createScaledBitmap(source, sampleW, sampleH, false)
        } else {
            source
        }

        val pixels = IntArray(sampleW * sampleH)
        small.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        if (small !== source) {
            small.recycle()
        }

        val smallBounds = detectTrimBounds(pixels, sampleW, sampleH)
        val isMeaningfulTrim = smallBounds.left > 2 ||
            smallBounds.top > 2 ||
            smallBounds.right < sampleW - 2 ||
            smallBounds.bottom < sampleH - 2
        if (!isMeaningfulTrim) return source

        val cropRect = Rect(
            ((smallBounds.left.toFloat() / sampleW) * w).toInt().coerceIn(0, w - 1),
            ((smallBounds.top.toFloat() / sampleH) * h).toInt().coerceIn(0, h - 1),
            ((smallBounds.right.toFloat() / sampleW) * w).toInt().coerceIn(1, w),
            ((smallBounds.bottom.toFloat() / sampleH) * h).toInt().coerceIn(1, h),
        )
        if (cropRect.width() < w * 0.6f || cropRect.height() < h * 0.6f) return source

        return Bitmap.createBitmap(
            source,
            cropRect.left,
            cropRect.top,
            cropRect.width(),
            cropRect.height(),
        )
    }

    private fun luma(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000
    }
}
