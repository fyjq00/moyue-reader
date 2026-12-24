package com.moyue.reader.domain.model

data class Bookmark(
    val id: Long = 0L,
    val bookId: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val excerpt: String,
    val createdAt: Long = System.currentTimeMillis(),
)
