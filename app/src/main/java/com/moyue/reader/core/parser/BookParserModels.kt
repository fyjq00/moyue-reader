package com.moyue.reader.core.parser

import com.moyue.reader.domain.model.BookFormat
import java.io.File

data class ParsedChapterMeta(
    val index: Int,
    val title: String,
    val byteStart: Long,
    val byteLength: Int,
    val globalCharStart: Long,
    val charCount: Int,
    val depth: Int = 0,
    val href: String? = null,
    val volumeTitle: String? = null,
)

data class ParsedBookResult(
    val title: String,
    val author: String,
    val format: BookFormat,
    val detectedCharset: String,
    val coverPath: String?,
    val contentFilePath: String,
    val chapters: List<ParsedChapterMeta>,
    val totalCharCount: Long,
)

interface BookParser {
    fun parse(
        sourceFile: File,
        outputDir: File,
        customChapterRegex: String? = null,
    ): ParsedBookResult
}
