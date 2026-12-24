package com.moyue.reader.domain.model

data class Chapter(
    val id: Long = 0L,
    val bookId: String,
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
