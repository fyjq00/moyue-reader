package com.moyue.reader.core.storage

import com.moyue.reader.core.parser.ParsedChapterMeta
import com.moyue.reader.domain.model.Chapter
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/**
 * Pure-JVM unified UTF-8 content store for a single book (`content.utf8`).
 *
 * Writes chapters sequentially into one UTF-8 file while recording exact byte offsets
 * (`byteStart`, `byteLength`) and character offsets (`globalCharStart`, `charCount`),
 * enabling O(1) random-access chapter reads and fast single-descriptor bulk streaming for search.
 */
class BookContentStore(val contentFile: File) {

    /**
     * Opens a sequential writer that overwrites [contentFile] and appends chapters one by one.
     */
    fun openWriter(bufferSize: Int = DEFAULT_BUFFER_SIZE): Writer = Writer(contentFile, bufferSize)

    /**
     * Opens a reusable random-access read session backed by a single [RandomAccessFile].
     * Preferred when reading multiple chapters (e.g. search or prefetch) to avoid repeated open/close syscalls.
     */
    fun openReadSession(): ReadSession = ReadSession(contentFile)

    /**
     * Reads a single chapter by exact UTF-8 byte range in O(1).
     */
    fun readChapter(byteStart: Long, byteLength: Int): String {
        if (byteLength <= 0) return ""
        require(byteStart >= 0L) { "byteStart must be >= 0, got $byteStart" }
        if (!contentFile.exists()) return ""
        RandomAccessFile(contentFile, "r").use { raf ->
            val buffer = ByteArray(byteLength)
            raf.seek(byteStart)
            raf.readFully(buffer, 0, byteLength)
            return String(buffer, Charsets.UTF_8)
        }
    }

    fun readChapter(chapter: Chapter): String = readChapter(chapter.byteStart, chapter.byteLength)

    fun readChapter(meta: ParsedChapterMeta): String = readChapter(meta.byteStart, meta.byteLength)

    /**
     * Streams chapters in the given order using a single [RandomAccessFile].
     * Stops early if [onChapter] returns `false`.
     */
    inline fun forEachChapter(
        chapters: List<Chapter>,
        onChapter: (chapter: Chapter, content: String) -> Boolean,
    ) {
        if (chapters.isEmpty() || !contentFile.exists()) return
        openReadSession().use { session ->
            for (chapter in chapters) {
                val content = session.readChapter(chapter.byteStart, chapter.byteLength)
                if (!onChapter(chapter, content)) {
                    break
                }
            }
        }
    }

    class Writer(
        private val contentFile: File,
        bufferSize: Int = DEFAULT_BUFFER_SIZE,
    ) : Closeable {
        private val outputStream: BufferedOutputStream
        private var currentByteOffset: Long = 0L
        private var currentGlobalCharOffset: Long = 0L

        init {
            contentFile.parentFile?.let { parent ->
                if (!parent.exists()) {
                    parent.mkdirs()
                }
            }
            outputStream = BufferedOutputStream(FileOutputStream(contentFile, false), bufferSize)
        }

        val totalBytesWritten: Long
            get() = currentByteOffset

        val totalCharsWritten: Long
            get() = currentGlobalCharOffset

        fun writeChapter(
            index: Int,
            title: String,
            content: String,
            depth: Int = 0,
            href: String? = null,
            volumeTitle: String? = null,
        ): ParsedChapterMeta {
            val bytes = content.toByteArray(Charsets.UTF_8)
            val byteStart = currentByteOffset
            val byteLength = bytes.size
            val globalCharStart = currentGlobalCharOffset
            val charCount = content.length

            if (byteLength > 0) {
                outputStream.write(bytes)
            }

            currentByteOffset += byteLength.toLong()
            currentGlobalCharOffset += charCount.toLong()

            return ParsedChapterMeta(
                index = index,
                title = title,
                byteStart = byteStart,
                byteLength = byteLength,
                globalCharStart = globalCharStart,
                charCount = charCount,
                depth = depth,
                href = href,
                volumeTitle = volumeTitle,
            )
        }

        fun flush() {
            outputStream.flush()
        }

        override fun close() {
            outputStream.flush()
            outputStream.close()
        }
    }

    class ReadSession(contentFile: File) : Closeable {
        private val raf = RandomAccessFile(contentFile, "r")
        private var reusableBuffer = ByteArray(0)

        fun readChapter(byteStart: Long, byteLength: Int): String {
            if (byteLength <= 0) return ""
            require(byteStart >= 0L) { "byteStart must be >= 0, got $byteStart" }
            if (reusableBuffer.size < byteLength) {
                reusableBuffer = ByteArray(byteLength)
            }
            raf.seek(byteStart)
            raf.readFully(reusableBuffer, 0, byteLength)
            return String(reusableBuffer, 0, byteLength, Charsets.UTF_8)
        }

        fun readChapter(chapter: Chapter): String = readChapter(chapter.byteStart, chapter.byteLength)

        override fun close() {
            raf.close()
        }
    }

    companion object {
        private const val DEFAULT_BUFFER_SIZE = 64 * 1024

        fun readChapter(contentFile: File, byteStart: Long, byteLength: Int): String =
            BookContentStore(contentFile).readChapter(byteStart, byteLength)
    }
}
