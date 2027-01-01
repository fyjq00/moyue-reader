package com.moyue.reader.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.moyue.reader.data.local.dao.BookCollectionDao
import com.moyue.reader.data.local.dao.BookDao
import com.moyue.reader.data.local.dao.BookmarkDao
import com.moyue.reader.data.local.dao.ChapterDao
import com.moyue.reader.data.local.dao.SearchHistoryDao
import com.moyue.reader.data.local.entity.BookCollectionEntity
import com.moyue.reader.data.local.entity.BookEntity
import com.moyue.reader.data.local.entity.BookmarkEntity
import com.moyue.reader.data.local.entity.ChapterEntity
import com.moyue.reader.data.local.entity.SearchHistoryEntity

@Database(
    entities = [
        BookEntity::class,
        ChapterEntity::class,
        BookmarkEntity::class,
        SearchHistoryEntity::class,
        BookCollectionEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class MoYueDatabase : RoomDatabase() {

    abstract fun bookDao(): BookDao
    abstract fun chapterDao(): ChapterDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun bookCollectionDao(): BookCollectionDao

    companion object {
        private const val DATABASE_NAME = "moyue_reader.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chapters ADD COLUMN volume_title TEXT")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN collection_id TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `book_collections` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN source_uri TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN comic_reading_mode TEXT")
                db.execSQL("ALTER TABLE book_collections ADD COLUMN shelf_type TEXT NOT NULL DEFAULT 'NOVEL'")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE book_collections ADD COLUMN parent_id TEXT")
            }
        }

        @Volatile
        private var instance: MoYueDatabase? = null

        fun getInstance(context: Context): MoYueDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MoYueDatabase::class.java,
                    DATABASE_NAME,
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
