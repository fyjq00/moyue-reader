package com.moyue.reader.core.parser

import com.moyue.reader.core.charset.CharsetDetector
import com.moyue.reader.core.storage.BookContentStore
import com.moyue.reader.domain.model.BookFormat
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.nio.charset.Charset

/**
 * Parser for plain-text (.txt) e-books with automatic Chinese charset detection,
 * metadata sniffing, smart chapter splitting, and unified [BookContentStore] output.
 */
class TxtBookParser(
    private val charsetDetector: CharsetDetector = CharsetDetector(),
) : BookParser {

    override fun parse(
        sourceFile: File,
        outputDir: File,
        customChapterRegex: String?,
    ): ParsedBookResult {
        require(sourceFile.exists() && sourceFile.isFile) {
            "TXT source file does not exist: ${sourceFile.absolutePath}"
        }
        if (!outputDir.exists()) {
            outputDir.mkdirs()
        }

        val detectedCharset: Charset = charsetDetector.detect(sourceFile)
        val lines = readNormalizedLines(sourceFile, detectedCharset)

        val (sniffedTitle, sniffedAuthor) = sniffMetadata(lines)
        val title = sniffedTitle ?: sourceFile.nameWithoutExtension.trim().ifEmpty { "未命名书籍" }
        val author = sniffedAuthor ?: DEFAULT_AUTHOR

        val detectedChapters = SmartChapterDetector.detect(lines, customChapterRegex)
        val contentFile = File(outputDir, CONTENT_FILE_NAME)
        val (writtenChapters, totalChars) = writeChapters(contentFile, detectedChapters)

        return ParsedBookResult(
            title = title,
            author = author,
            format = BookFormat.TXT,
            detectedCharset = detectedCharset.name(),
            coverPath = null,
            contentFilePath = contentFile.absolutePath,
            chapters = writtenChapters,
            totalCharCount = totalChars,
        )
    }

    /**
     * Re-splits an already-imported `content.utf8` file using a new [customChapterRegex]
     * (or default smart detection if null) and atomically replaces `content.utf8` in [outputDir].
     */
    fun reparseFromContentFile(
        contentFile: File,
        outputDir: File,
        customChapterRegex: String? = null,
    ): List<ParsedChapterMeta> {
        require(contentFile.exists() && contentFile.isFile) {
            "Content file does not exist: ${contentFile.absolutePath}"
        }
        if (!outputDir.exists()) {
            outputDir.mkdirs()
        }

        val lines = readNormalizedLines(contentFile, Charsets.UTF_8)
        val detectedChapters = SmartChapterDetector.detect(lines, customChapterRegex)

        val targetFile = File(outputDir, CONTENT_FILE_NAME)
        val tempFile = File(outputDir, "$CONTENT_FILE_NAME.tmp")
        val (writtenChapters, _) = writeChapters(tempFile, detectedChapters)

        if (targetFile.exists() && !targetFile.delete()) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        } else if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }

        return writtenChapters
    }

    fun reparseFromSourceFile(
        sourceFile: File,
        outputDir: File,
        customChapterRegex: String? = null,
    ): ParsedBookResult = parse(sourceFile, outputDir, customChapterRegex)

    private fun writeChapters(
        targetFile: File,
        chapters: List<DetectedChapter>,
    ): Pair<List<ParsedChapterMeta>, Long> {
        val store = BookContentStore(targetFile)
        val metas = ArrayList<ParsedChapterMeta>(chapters.size)
        val totalChars: Long
        store.openWriter().use { writer ->
            for (i in chapters.indices) {
                val chapter = chapters[i]
                // Ensure chapters are separated by a newline in content.utf8 so re-parsing
                // from content.utf8 preserves every chapter header on its own line.
                val textToWrite = if (i < chapters.lastIndex && !chapter.content.endsWith('\n')) {
                    chapter.content + '\n'
                } else {
                    chapter.content
                }
                metas.add(
                    writer.writeChapter(
                        index = i,
                        title = chapter.title,
                        content = textToWrite,
                        depth = chapter.depth,
                        volumeTitle = chapter.volumeTitle,
                    )
                )
            }
            totalChars = writer.totalCharsWritten
        }
        return metas to totalChars
    }

    /**
     * Streams [file] line-by-line with [charset], stripping a leading UTF BOM on line 0,
     * trimming trailing whitespace on each line, dropping leading/trailing blank lines,
     * and collapsing consecutive blank lines to a single empty string.
     */
    private fun readNormalizedLines(file: File, charset: Charset): List<String> {
        val lines = ArrayList<String>()
        var isFirstLine = true
        var seenNonBlank = false
        var pendingBlankLine = false

        BufferedReader(InputStreamReader(FileInputStream(file), charset), STREAM_BUFFER_BYTES).use { reader ->
            while (true) {
                var line = reader.readLine() ?: break
                if (isFirstLine) {
                    isFirstLine = false
                    if (line.isNotEmpty() && line[0] == '\uFEFF') {
                        line = line.substring(1)
                    }
                }
                val trimmedEnd = line.trimEnd()
                if (trimmedEnd.isEmpty()) {
                    if (seenNonBlank) {
                        pendingBlankLine = true
                    }
                } else {
                    if (pendingBlankLine) {
                        lines.add("")
                        pendingBlankLine = false
                    }
                    lines.add(trimmedEnd)
                    seenNonBlank = true
                }
            }
        }
        return lines
    }

    private fun sniffMetadata(lines: List<String>): Pair<String?, String?> {
        var title: String? = null
        var author: String? = null
        var fallbackBracketTitle: String? = null
        val limit = minOf(lines.size, METADATA_SNIFF_LINES)
        for (i in 0 until limit) {
            val line = lines[i].trim()
            if (line.isEmpty()) continue
            if (title == null) {
                TITLE_PREFIX_REGEX.matchEntire(line)?.let { match ->
                    val candidate = match.groupValues[1]
                        .trim()
                        .removeSurrounding("《", "》")
                        .removeSurrounding("<", ">")
                        .trim()
                    if (candidate.isNotEmpty() && candidate.length <= 80) {
                        title = candidate
                    }
                }
            }
            if (title == null && fallbackBracketTitle == null && i < 12) {
                BRACKET_TITLE_REGEX.matchEntire(line)?.let { match ->
                    val candidate = match.groupValues[1]
                        .ifEmpty { match.groupValues[2] }
                        .ifEmpty { match.groupValues[3] }
                        .trim()
                    if (candidate.isNotEmpty() &&
                        candidate.length <= 60 &&
                        !isWatermarkOrNonTitle(candidate)
                    ) {
                        fallbackBracketTitle = candidate
                    }
                }
            }
            if (author == null) {
                AUTHOR_PREFIX_REGEX.matchEntire(line)?.let { match ->
                    val candidate = match.groupValues[1].trim()
                    if (candidate.isNotEmpty() && candidate.length <= 60) {
                        author = candidate
                    }
                }
            }
            if (title != null && author != null) break
        }
        return (title ?: fallbackBracketTitle) to author
    }

    private fun isWatermarkOrNonTitle(candidate: String): Boolean {
        val lower = candidate.lowercase()
        val blocked = listOf(
            "轻小说文库", "輕小說文庫", "wenku8", "http://", "https://", "www.",
            "简介", "簡介", "目录", "目錄", "内容简介", "內容簡介", "版权", "版權",
            "制作信息", "製作信息", "声明", "聲明", "楔子", "序章", "前言",
        )
        return blocked.any { lower.contains(it) }
    }

    companion object {
        private const val CONTENT_FILE_NAME = "content.utf8"
        private const val DEFAULT_AUTHOR = "未知作者"
        private const val METADATA_SNIFF_LINES = 40
        private const val STREAM_BUFFER_BYTES = 64 * 1024

        private val TITLE_PREFIX_REGEX = Regex("""^(?:书名|書名)\s*[：:]\s*(.+)$""")
        private val BRACKET_TITLE_REGEX = Regex("""^(?:<([^<>]{1,60})>|《([^《》]{1,60})》|〈([^〈〉]{1,60})〉)$""")
        private val AUTHOR_PREFIX_REGEX = Regex("""^(?:作者|著)\s*[：:]\s*(.+)$""")
    }
}
