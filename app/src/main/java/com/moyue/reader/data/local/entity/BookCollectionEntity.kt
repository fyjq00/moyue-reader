package com.moyue.reader.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "book_collections")
data class BookCollectionEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "shelf_type")
    val shelfType: String = "NOVEL",
    @ColumnInfo(name = "parent_id")
    val parentId: String? = null,
)
