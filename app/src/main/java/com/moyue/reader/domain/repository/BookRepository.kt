package com.moyue.reader.domain.repository

import android.net.Uri
import com.moyue.reader.domain.model.BatchExportResult
import com.moyue.reader.domain.model.BatchImportProgress
import com.moyue.reader.domain.model.BatchImportResult
import com.moyue.reader.domain.model.BatchPackCbzResult
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.BookCollection
import com.moyue.reader.domain.model.DeleteCollectionResult
import com.moyue.reader.domain.model.Bookmark
import com.moyue.reader.domain.model.Chapter
import com.moyue.reader.domain.model.PreparedSharePayload
import com.moyue.reader.domain.model.SearchHistory
import com.moyue.reader.domain.model.SearchQuery
import com.moyue.reader.domain.model.SearchState
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.io.InputStream

interface BookRepository {

    fun observeBooks(): Flow<List<Book>>

    fun observeBook(bookId: String): Flow<Book?>

    suspend fun getBook(bookId: String): Book?

    fun observeCollections(): Flow<List<BookCollection>>

    suspend fun createCollection(
        name: String,
        shelfType: String = "NOVEL",
        parentId: String? = null,
    ): BookCollection

    suspend fun renameCollection(collectionId: String, newName: String)

    suspend fun moveCollectionToParent(collectionId: String, parentId: String?)

    suspend fun deleteCollection(collectionId: String)

    suspend fun deleteCollectionWithContents(collectionId: String): DeleteCollectionResult

    suspend fun moveBookToCollection(bookId: String, collectionId: String?)

    suspend fun moveBooksToCollection(bookIds: List<String>, collectionId: String?)

    suspend fun importBook(
        inputStream: InputStream,
        fileName: String,
        customChapterRegex: String? = null,
    ): Book

    suspend fun importBook(
        uri: Uri,
        customChapterRegex: String? = null,
    ): Book

    suspend fun importBook(
        file: File,
        customChapterRegex: String? = null,
    ): Book

    suspend fun importComicFolder(treeUri: Uri): Book

    suspend fun importBooks(
        uris: List<Uri>,
        targetCollectionId: String? = null,
        onProgress: (BatchImportProgress) -> Unit = {},
    ): BatchImportResult

    suspend fun importComicFolderBatch(
        treeUri: Uri,
        targetParentCollectionId: String? = null,
        packToCbz: Boolean = false,
        onProgress: (BatchImportProgress) -> Unit = {},
    ): BatchImportResult

    suspend fun packComicFoldersToCbz(
        bookIds: List<String>,
        onProgress: (BatchImportProgress) -> Unit = {},
    ): BatchPackCbzResult

    suspend fun exportBooksToTree(
        bookIds: List<String>,
        destTreeUri: Uri,
        onProgress: (BatchImportProgress) -> Unit = {},
    ): BatchExportResult

    suspend fun prepareBooksForShare(
        bookIds: List<String>,
        onProgress: (BatchImportProgress) -> Unit = {},
    ): PreparedSharePayload

    suspend fun deleteBooks(bookIds: List<String>): Int

    suspend fun importNovelFolderBatch(
        treeUri: Uri,
        targetParentCollectionId: String? = null,
        onProgress: (BatchImportProgress) -> Unit = {},
    ): BatchImportResult

    suspend fun updateComicReadingMode(bookId: String, mode: String?)

    suspend fun updateBookMetadata(bookId: String, title: String, author: String)

    suspend fun createTxtBook(
        title: String,
        author: String,
        initialChapterTitle: String = "第一章",
        initialBody: String = "",
    ): Book

    suspend fun saveTxtChapterEdit(
        bookId: String,
        chapterIndex: Int,
        newTitle: String,
        newBody: String,
    ): List<Chapter>

    suspend fun appendTxtChapter(
        bookId: String,
        chapterTitle: String,
        body: String,
    ): List<Chapter>

    suspend fun deleteTxtChapter(
        bookId: String,
        chapterIndex: Int,
    ): List<Chapter>

    suspend fun exportTxtToUri(bookId: String, destinationUri: Uri)

    fun observeChapters(bookId: String): Flow<List<Chapter>>

    suspend fun getChapters(bookId: String): List<Chapter>

    suspend fun getChapterContent(bookId: String, chapterIndex: Int): String

    suspend fun getChapterContent(chapter: Chapter): String

    suspend fun updateReadingProgress(bookId: String, chapterIndex: Int, charOffset: Int)

    suspend fun toggleBookSimplifiedOverride(bookId: String, override: Boolean?)

    suspend fun reparseTxtChapters(bookId: String, customRegex: String?): List<Chapter>

    suspend fun upgradeEpubImagesIfNeeded(bookId: String): Boolean

    suspend fun deleteBook(bookId: String)

    fun observeBookmarks(bookId: String): Flow<List<Bookmark>>

    suspend fun getBookmarks(bookId: String): List<Bookmark>

    suspend fun addBookmark(bookmark: Bookmark): Long

    suspend fun deleteBookmark(bookmarkId: Long)

    fun observeSearchHistory(bookId: String, limit: Int = 20): Flow<List<SearchHistory>>

    suspend fun saveSearchHistory(bookId: String, keyword: String)

    suspend fun deleteSearchHistoryItem(id: Long)

    suspend fun clearSearchHistory(bookId: String)

    fun searchInBook(query: SearchQuery): Flow<SearchState>
}
