package com.moyue.reader.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.moyue.reader.data.local.entity.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SearchHistoryDao {

    @Query("SELECT * FROM search_history WHERE bookId = :bookId ORDER BY searchedAt DESC LIMIT :limit")
    fun observeByBookId(bookId: String, limit: Int = 20): Flow<List<SearchHistoryEntity>>

    @Query("SELECT * FROM search_history WHERE bookId = :bookId ORDER BY searchedAt DESC LIMIT :limit")
    suspend fun getByBookId(bookId: String, limit: Int = 20): List<SearchHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: SearchHistoryEntity): Long

    @Query("DELETE FROM search_history WHERE bookId = :bookId AND keyword = :keyword")
    suspend fun deleteByBookIdAndKeyword(bookId: String, keyword: String)

    @Transaction
    suspend fun recordSearch(
        bookId: String,
        keyword: String,
        searchedAt: Long = System.currentTimeMillis(),
    ): Long {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return -1L
        deleteByBookIdAndKeyword(bookId, trimmed)
        return insert(
            SearchHistoryEntity(
                bookId = bookId,
                keyword = trimmed,
                searchedAt = searchedAt,
            ),
        )
    }

    @Query("DELETE FROM search_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM search_history WHERE bookId = :bookId")
    suspend fun clearByBookId(bookId: String)
}
