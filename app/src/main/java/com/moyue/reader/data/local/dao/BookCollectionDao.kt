package com.moyue.reader.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.moyue.reader.data.local.entity.BookCollectionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BookCollectionDao {

    @Query("SELECT * FROM book_collections ORDER BY updated_at DESC, created_at DESC")
    fun observeAll(): Flow<List<BookCollectionEntity>>

    @Query("SELECT * FROM book_collections ORDER BY updated_at DESC, created_at DESC")
    suspend fun getAll(): List<BookCollectionEntity>

    @Query("SELECT * FROM book_collections WHERE id = :id")
    suspend fun getById(id: String): BookCollectionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(collection: BookCollectionEntity)

    @Query("UPDATE book_collections SET name = :name, updated_at = :updatedAt WHERE id = :id")
    suspend fun rename(id: String, name: String, updatedAt: Long)

    @Query("UPDATE book_collections SET updated_at = :updatedAt WHERE id = :id")
    suspend fun updateUpdatedAt(id: String, updatedAt: Long)

    @Query("UPDATE book_collections SET parent_id = :parentId, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateParentId(id: String, parentId: String?, updatedAt: Long)

    @Query("UPDATE book_collections SET parent_id = :newParentId, updated_at = :updatedAt WHERE parent_id = :oldParentId")
    suspend fun reparentChildren(oldParentId: String, newParentId: String?, updatedAt: Long)

    @Query("DELETE FROM book_collections WHERE id = :id")
    suspend fun deleteById(id: String)
}
