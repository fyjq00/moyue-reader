package com.moyue.reader.core.parser

import java.io.InputStream

/**
 * Compact, collision-free inline image marker protocol stored on its own line in `content.utf8`
 * for EPUB color pages and in-chapter illustrations.
 *
 * Format: `\u001EIMG|<zipEntryPath>|<width>|<height>\u001F`
 *
 * Using ASCII RS (`\u001E`) and US (`\u001F`) control characters ensures zero collision with
 * normal book prose and trivial O(1) detection during pagination, OpenCC conversion, and search.
 */
object EpubImageMarkup {

    const val MARKER_OPEN = '\uFFF9'
    const val MARKER_CLOSE = '\uFFFB'
    const val PREFIX = "\uFFF9MOYUE_IMG|"
    const val SUFFIX = "\uFFFB"
    const val EPUB_IMAGE_VERSION_MARKER = ".epub_img_v1"

    data class InlineImageRef(
        val zipEntryPath: String,
        val width: Int = 0,
        val height: Int = 0,
    ) {
        val aspectRatio: Float
            get() = if (width > 0 && height > 0) {
                (width.toFloat() / height.toFloat()).coerceIn(0.25f, 3.5f)
            } else {
                0.72f
            }
    }

    fun encode(zipEntryPath: String, width: Int = 0, height: Int = 0): String {
        val safePath = zipEntryPath.replace('|', '_').replace('\n', ' ').trim()
        return "$PREFIX$safePath|${width.coerceAtLeast(0)}|${height.coerceAtLeast(0)}$SUFFIX"
    }

    fun isImageLine(line: String): Boolean {
        return line.startsWith(PREFIX) && line.endsWith(SUFFIX)
    }

    fun parseLine(line: String): InlineImageRef? {
        if (!isImageLine(line)) return null
        val payload = line.substring(PREFIX.length, line.length - SUFFIX.length)
        val parts = payload.split('|')
        if (parts.isEmpty() || parts[0].isBlank()) return null
        val path = parts[0]
        val w = parts.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val h = parts.getOrNull(2)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        return InlineImageRef(zipEntryPath = path, width = w, height = h)
    }

    fun stripImageMarkers(text: String): String {
        if (!text.contains(PREFIX)) return text
        return text
            .lineSequence()
            .filterNot { isImageLine(it.trim()) }
            .joinToString("\n")
            .trim()
    }

    /**
     * Pure-JVM fast image dimension reader (PNG / JPEG / GIF / WebP).
     * Reads only the leading header bytes — zero Android Bitmap dependency and O(1) memory.
     */
    fun readImageDimensions(stream: InputStream): Pair<Int, Int> {
        val buf = readUpTo(stream, 65536)
        return readImageDimensions(buf, buf.size)
    }

    fun readImageDimensions(data: ByteArray, len: Int = data.size): Pair<Int, Int> {
        if (len < 10) return 0 to 0

        // PNG: 89 50 4E 47 0D 0A 1A 0A, IHDR width@16, height@20 (big-endian)
        if (len >= 24 &&
            data[0] == 0x89.toByte() && data[1] == 0x50.toByte() &&
            data[2] == 0x4E.toByte() && data[3] == 0x47.toByte()
        ) {
            val w = readIntBE(data, 16)
            val h = readIntBE(data, 20)
            if (w in 1..65535 && h in 1..65535) return w to h
        }

        // GIF: "GIF87a" / "GIF89a", width@6, height@8 (little-endian 16-bit)
        if (data[0] == 0x47.toByte() && data[1] == 0x49.toByte() && data[2] == 0x46.toByte()) {
            val w = readUShortLE(data, 6)
            val h = readUShortLE(data, 8)
            if (w in 1..65535 && h in 1..65535) return w to h
        }

        // WebP: "RIFF".... "WEBP"
        if (len >= 30 &&
            data[0] == 0x52.toByte() && data[1] == 0x49.toByte() &&
            data[2] == 0x46.toByte() && data[3] == 0x46.toByte() &&
            data[8] == 0x57.toByte() && data[9] == 0x45.toByte() &&
            data[10] == 0x42.toByte() && data[11] == 0x50.toByte()
        ) {
            val chunk = String(data, 12, 4, Charsets.US_ASCII)
            when (chunk) {
                "VP8 " -> if (len >= 30) {
                    val w = readUShortLE(data, 26) and 0x3FFF
                    val h = readUShortLE(data, 28) and 0x3FFF
                    if (w > 0 && h > 0) return w to h
                }
                "VP8L" -> if (len >= 25) {
                    val b0 = data[21].toInt() and 0xFF
                    val b1 = data[22].toInt() and 0xFF
                    val b2 = data[23].toInt() and 0xFF
                    val b3 = data[24].toInt() and 0xFF
                    val w = (b0 or ((b1 and 0x3F) shl 8)) + 1
                    val h = (((b1 and 0xC0) ushr 6) or (b2 shl 2) or ((b3 and 0x0F) shl 10)) + 1
                    if (w > 0 && h > 0) return w to h
                }
                "VP8X" -> if (len >= 30) {
                    val w = ((data[24].toInt() and 0xFF) or
                        ((data[25].toInt() and 0xFF) shl 8) or
                        ((data[26].toInt() and 0xFF) shl 16)) + 1
                    val h = ((data[27].toInt() and 0xFF) or
                        ((data[28].toInt() and 0xFF) shl 8) or
                        ((data[29].toInt() and 0xFF) shl 16)) + 1
                    if (w > 0 && h > 0) return w to h
                }
            }
        }

        // JPEG: FF D8 ... scan for SOF0..SOF3, SOF5..SOF7, SOF9..SOF11, SOF13..SOF15
        if (data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte()) {
            var offset = 2
            while (offset + 4 < len) {
                while (offset < len && data[offset] != 0xFF.toByte()) offset++
                while (offset < len && data[offset] == 0xFF.toByte()) offset++
                if (offset >= len) break
                val marker = data[offset].toInt() and 0xFF
                offset++
                if (marker == 0xD9 || marker == 0xDA) break // EOI or SOS
                if (marker == 0x01 || marker in 0xD0..0xD8) continue
                if (offset + 2 > len) break
                val segLen = readUShortBE(data, offset)
                if (segLen < 2) break
                val isSof = marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC
                if (isSof && offset + 7 <= len) {
                    val h = readUShortBE(data, offset + 3)
                    val w = readUShortBE(data, offset + 5)
                    if (w in 1..65535 && h in 1..65535) return w to h
                }
                offset += segLen
            }
        }

        return 0 to 0
    }

    private fun readUpTo(stream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val n = stream.read(out, total, maxBytes - total)
            if (n <= 0) break
            total += n
        }
        return if (total == maxBytes) out else out.copyOf(total)
    }

    private fun readIntBE(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)
    }

    private fun readUShortBE(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
    }

    private fun readUShortLE(data: ByteArray, offset: Int): Int {
        return (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
    }
}
