package com.moyue.reader.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "chapters",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["bookId", "chapter_index"], unique = true),
    ],
)
data class ChapterEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: String,
    @ColumnInfo(name = "chapter_index")
    val index: Int,
    val title: String,
    val byteStart: Long,
    val byteLength: Int,
    val globalCharStart: Long,
    val charCount: Int,
    val depth: Int = 0,
    val href: String? = null,
    @ColumnInfo(name = "volume_title")
    val volumeTitle: String? = null,
)
