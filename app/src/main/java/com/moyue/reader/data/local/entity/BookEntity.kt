package com.moyue.reader.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey
    val id: String,
    val title: String,
    val author: String,
    val format: String,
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
    @ColumnInfo(name = "collection_id")
    val collectionId: String? = null,
    @ColumnInfo(name = "source_uri")
    val sourceUri: String? = null,
    @ColumnInfo(name = "comic_reading_mode")
    val comicReadingMode: String? = null,
)
