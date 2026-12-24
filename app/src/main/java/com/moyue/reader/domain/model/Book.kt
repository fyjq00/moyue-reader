package com.moyue.reader.domain.model

data class Book(
    val id: String,
    val title: String,
    val author: String,
    val format: BookFormat,
    val sourceFilePath: String,
    val contentFilePath: String,
    val coverPath: String? = null,
    val detectedCharset: String = "UTF-8",
    val totalChapters: Int = 0,
    val totalCharCount: Long = 0L,
    val currentChapterIndex: Int = 0,
    val currentCharOffset: Int = 0,
    val lastReadTime: Long = 0L,
    val addedTime: Long = System.currentTimeMillis(),
    val convertToSimplifiedOverride: Boolean? = null,
    val customChapterRegex: String? = null,
    val collectionId: String? = null,
    val sourceUri: String? = null,
    val comicReadingMode: String? = null,
) {
    val isComic: Boolean get() = format.isComic
}
