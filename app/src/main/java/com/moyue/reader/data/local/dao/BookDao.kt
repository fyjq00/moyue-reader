package com.moyue.reader.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.moyue.reader.data.local.entity.BookEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {

    @Query("SELECT * FROM books ORDER BY CASE WHEN lastReadTime > 0 THEN lastReadTime ELSE addedTime END DESC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books")
    suspend fun getAll(): List<BookEntity>

    @Query("SELECT * FROM books WHERE id = :bookId")
    fun observeById(bookId: String): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE id = :bookId")
    suspend fun getById(bookId: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(book: BookEntity)

    @Query(
        "UPDATE books SET currentChapterIndex = :chapterIndex, currentCharOffset = :charOffset, lastReadTime = :lastReadTime WHERE id = :bookId",
    )
    suspend fun updateReadingProgress(
        bookId: String,
        chapterIndex: Int,
        charOffset: Int,
        lastReadTime: Long,
    )

    @Query("UPDATE books SET convertToSimplifiedOverride = :override WHERE id = :bookId")
    suspend fun updateSimplifiedOverride(
        bookId: String,
        override: Boolean?,
    )

    @Query("UPDATE books SET comic_reading_mode = :mode WHERE id = :bookId")
    suspend fun updateComicReadingMode(
        bookId: String,
        mode: String?,
    )

    @Query(
        "UPDATE books SET totalChapters = :totalChapters, totalCharCount = :totalCharCount, customChapterRegex = :customChapterRegex WHERE id = :bookId",
    )
    suspend fun updateChapterMetadata(
        bookId: String,
        totalChapters: Int,
        totalCharCount: Long,
        customChapterRegex: String?,
    )

    @Query("UPDATE books SET title = :title, author = :author WHERE id = :bookId")
    suspend fun updateBookMetadata(
        bookId: String,
        title: String,
        author: String,
    )

    @Query(
        """
        UPDATE books
        SET format = :format,
            sourceFilePath = :sourceFilePath,
            contentFilePath = :contentFilePath,
            coverPath = :coverPath,
            totalChapters = :totalChapters,
            totalCharCount = :totalCharCount,
            source_uri = :sourceUri
        WHERE id = :bookId
        """,
    )
    suspend fun updateBookSourceAndFormat(
        bookId: String,
        format: String,
        sourceFilePath: String,
        contentFilePath: String,
        coverPath: String?,
        totalChapters: Int,
        totalCharCount: Long,
        sourceUri: String?,
    )

    @Query("UPDATE books SET collection_id = :collectionId WHERE id = :bookId")
    suspend fun updateCollectionId(bookId: String, collectionId: String?)

    @Query("UPDATE books SET collection_id = NULL WHERE collection_id = :collectionId")
    suspend fun clearCollectionForBooks(collectionId: String)

    @Query("UPDATE books SET collection_id = :newCollectionId WHERE collection_id = :oldCollectionId")
    suspend fun reassignCollectionForBooks(oldCollectionId: String, newCollectionId: String?)

    @Query("DELETE FROM books WHERE id = :bookId")
    suspend fun deleteById(bookId: String)
}
