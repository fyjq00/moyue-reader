package com.moyue.reader.domain.model

data class BookCollection(
    val id: String,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val shelfType: String = BookshelfTab.NOVEL.name,
    val parentId: String? = null,
)
