package com.moyue.reader.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import com.moyue.reader.core.comic.ComicArchiveIndexer
import com.moyue.reader.core.comic.ComicFormatDetector
import com.moyue.reader.core.comic.ComicManifest
import com.moyue.reader.core.comic.ComicManifestStore
import com.moyue.reader.core.parser.BookParser
import com.moyue.reader.core.parser.EpubImageMarkup
import com.moyue.reader.core.search.BookSearchEngine
import com.moyue.reader.core.storage.BookContentStore
import com.moyue.reader.data.local.MoYueDatabase
import com.moyue.reader.data.local.entity.BookCollectionEntity
import com.moyue.reader.data.local.entity.BookEntity
import com.moyue.reader.data.local.toDomain
import com.moyue.reader.data.local.toEntity
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.BookCollection
import com.moyue.reader.domain.model.BookFormat
import com.moyue.reader.domain.model.Bookmark
import com.moyue.reader.domain.model.Chapter
import com.moyue.reader.domain.model.SearchHistory
import com.moyue.reader.domain.model.SearchQuery
import com.moyue.reader.domain.model.SearchState
import com.moyue.reader.domain.repository.BookRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.UUID

class BookRepositoryImpl(
    private val context: Context,
    private val database: MoYueDatabase,
    private val bookParser: BookParser,
    private val searchEngine: BookSearchEngine,
) : BookRepository {

    private data class ChapterCacheKey(
        val bookId: String,
        val chapterIndex: Int,
    )

    private val cacheLock = Any()
    private val chapterContentCache =
        object : LinkedHashMap<ChapterCacheKey, String>(CHAPTER_CACHE_CAPACITY, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<ChapterCacheKey, String>?,
            ): Boolean = size > CHAPTER_CACHE_CAPACITY
        }

    override fun observeBooks(): Flow<List<Book>> =
        database.bookDao().observeAll().map { entities -> entities.map { it.toDomain() } }

    override fun observeBook(bookId: String): Flow<Book?> =
        database.bookDao().observeById(bookId).map { it?.toDomain() }

    override suspend fun getBook(bookId: String): Book? = withContext(Dispatchers.IO) {
        database.bookDao().getById(bookId)?.toDomain()
    }

    override fun observeCollections(): Flow<List<BookCollection>> =
        database.bookCollectionDao().observeAll().map { entities -> entities.map { it.toDomain() } }

    override suspend fun createCollection(
        name: String,
        shelfType: String,
    ): BookCollection = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "书集名称不能为空" }
        val now = System.currentTimeMillis()
        val entity = BookCollectionEntity(
            id = UUID.randomUUID().toString(),
            name = trimmed,
            createdAt = now,
            updatedAt = now,
            shelfType = shelfType,
        )
        database.bookCollectionDao().upsert(entity)
        entity.toDomain()
    }

    override suspend fun renameCollection(collectionId: String, newName: String) {
        withContext(Dispatchers.IO) {
            val trimmed = newName.trim()
            require(trimmed.isNotEmpty()) { "书集名称不能为空" }
            database.bookCollectionDao().rename(
                id = collectionId,
                name = trimmed,
                updatedAt = System.currentTimeMillis(),
            )
        }
    }

    override suspend fun deleteCollection(collectionId: String) {
        withContext(Dispatchers.IO) {
            database.withTransaction {
                database.bookDao().clearCollectionForBooks(collectionId)
                database.bookCollectionDao().deleteById(collectionId)
            }
        }
    }

    override suspend fun moveBookToCollection(bookId: String, collectionId: String?) {
        withContext(Dispatchers.IO) {
            database.withTransaction {
                database.bookDao().updateCollectionId(bookId, collectionId)
                if (collectionId != null) {
                    database.bookCollectionDao().updateUpdatedAt(
                        id = collectionId,
                        updatedAt = System.currentTimeMillis(),
                    )
                }
            }
        }
    }

    override suspend fun moveBooksToCollection(bookIds: List<String>, collectionId: String?) {
        val distinctIds = bookIds.distinct()
        if (distinctIds.isEmpty()) return
        withContext(Dispatchers.IO) {
            database.withTransaction {
                distinctIds.forEach { bookId ->
                    database.bookDao().updateCollectionId(bookId, collectionId)
                }
                if (collectionId != null) {
                    database.bookCollectionDao().updateUpdatedAt(
                        id = collectionId,
                        updatedAt = System.currentTimeMillis(),
                    )
                }
            }
        }
    }

    override suspend fun importBook(
        inputStream: InputStream,
        fileName: String,
        customChapterRegex: String?,
    ): Book = withContext(Dispatchers.IO) {
        val bookId = UUID.randomUUID().toString()
        val bookDir = File(context.filesDir, "books/$bookId")
        try {
            if (!bookDir.exists() && !bookDir.mkdirs()) {
                throw IllegalStateException("Failed to create book directory: ${bookDir.absolutePath}")
            }

            val safeName = sanitizeFileName(fileName)
            val sourceFile = File(bookDir, safeName)
            sourceFile.outputStream().use { output ->
                inputStream.copyTo(output)
            }

            val parsed = bookParser.parse(sourceFile, bookDir, customChapterRegex)
            val now = System.currentTimeMillis()
            val bookEntity = BookEntity(
                id = bookId,
                title = parsed.title,
                author = parsed.author,
                format = parsed.format.name,
                sourceFilePath = sourceFile.absolutePath,
                contentFilePath = parsed.contentFilePath,
                coverPath = parsed.coverPath,
                detectedCharset = parsed.detectedCharset,
                totalChapters = parsed.chapters.size,
                totalCharCount = parsed.totalCharCount,
                currentChapterIndex = 0,
                currentCharOffset = 0,
                lastReadTime = 0L,
                addedTime = now,
                convertToSimplifiedOverride = null,
                customChapterRegex = customChapterRegex,
            )
            val chapterEntities = parsed.chapters.map { it.toEntity(bookId) }

            database.withTransaction {
                database.bookDao().upsert(bookEntity)
                if (chapterEntities.isNotEmpty()) {
                    database.chapterDao().insertAll(chapterEntities)
                }
            }

            bookEntity.toDomain()
        } catch (t: Throwable) {
            bookDir.deleteRecursively()
            throw t
        }
    }

    override suspend fun importBook(
        uri: Uri,
        customChapterRegex: String?,
    ): Book = withContext(Dispatchers.IO) {
        val displayName = resolveDisplayName(uri)
        val fileSize = resolveFileSize(uri)
        val header = ByteArray(16)
        val headerLen = context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.read(header)
        } ?: throw IllegalArgumentException("无法读取所选文件流：$uri")

        val basicFormat = ComicFormatDetector.detectBasicFormat(displayName, header, headerLen)
        val resolvedFormat = if (basicFormat == BookFormat.EPUB) {
            val isComicEpub = runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    java.io.FileInputStream(pfd.fileDescriptor).channel.use { ch ->
                        ComicFormatDetector.isComicEpub(ch)
                    }
                } ?: false
            }.getOrDefault(false)
            if (isComicEpub) BookFormat.COMIC_EPUB else BookFormat.EPUB
        } else {
            basicFormat
        }

        if (resolvedFormat != null && resolvedFormat.isComic) {
            return@withContext importComicUri(
                uri = uri,
                displayName = displayName,
                format = resolvedFormat,
                fileSize = fileSize,
            )
        }

        val inputStream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("Unable to open input stream for URI: $uri")
        inputStream.use { stream ->
            importBook(stream, displayName, customChapterRegex)
        }
    }

    override suspend fun importBook(
        file: File,
        customChapterRegex: String?,
    ): Book = withContext(Dispatchers.IO) {
        val header = ByteArray(16)
        val headerLen = file.inputStream().use { it.read(header) }.coerceAtLeast(0)
        val basicFormat = ComicFormatDetector.detectBasicFormat(file.name, header, headerLen)
        val resolvedFormat = if (basicFormat == BookFormat.EPUB) {
            val isComicEpub = runCatching {
                java.nio.channels.FileChannel.open(
                    file.toPath(),
                    java.nio.file.StandardOpenOption.READ,
                ).use { ch -> ComicFormatDetector.isComicEpub(ch) }
            }.getOrDefault(false)
            if (isComicEpub) BookFormat.COMIC_EPUB else BookFormat.EPUB
        } else {
            basicFormat
        }

        if (resolvedFormat != null && resolvedFormat.isComic) {
            val bookId = UUID.randomUUID().toString()
            val bookDir = File(context.filesDir, "books/$bookId")
            try {
                bookDir.mkdirs()
                val safeName = sanitizeFileName(file.name)
                val localCopy = File(bookDir, safeName)
                file.copyTo(localCopy, overwrite = true)
                val fallbackTitle = safeName.substringBeforeLast('.').ifBlank { safeName }
                val indexed = ComicArchiveIndexer.indexFile(
                    file = localCopy,
                    outputDir = bookDir,
                    format = resolvedFormat,
                    fallbackTitle = fallbackTitle,
                )
                return@withContext persistIndexedComic(
                    bookId = bookId,
                    bookDir = bookDir,
                    indexed = indexed,
                    sourceFilePath = localCopy.absolutePath,
                    sourceUri = null,
                )
            } catch (t: Throwable) {
                bookDir.deleteRecursively()
                throw t
            }
        }

        file.inputStream().use { stream ->
            importBook(stream, file.name, customChapterRegex)
        }
    }

    override suspend fun importComicFolder(treeUri: Uri): Book = withContext(Dispatchers.IO) {
        val bookId = UUID.randomUUID().toString()
        val bookDir = File(context.filesDir, "books/$bookId")
        try {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val indexed = ComicArchiveIndexer.indexFolder(
                context = context,
                treeUri = treeUri,
                outputDir = bookDir,
            )
            persistIndexedComic(
                bookId = bookId,
                bookDir = bookDir,
                indexed = indexed,
                sourceFilePath = "",
                sourceUri = treeUri.toString(),
            )
        } catch (t: Throwable) {
            bookDir.deleteRecursively()
            throw t
        }
    }

    override suspend fun updateComicReadingMode(bookId: String, mode: String?) {
        withContext(Dispatchers.IO) {
            database.bookDao().updateComicReadingMode(bookId = bookId, mode = mode)
        }
    }

    override suspend fun updateBookMetadata(bookId: String, title: String, author: String) {
        withContext(Dispatchers.IO) {
            val cleanTitle = title.trim()
            require(cleanTitle.isNotEmpty()) { "书名不能为空" }
            val cleanAuthor = author.trim().ifEmpty { "未知作者" }
            database.bookDao().updateBookMetadata(
                bookId = bookId,
                title = cleanTitle,
                author = cleanAuthor,
            )
        }
    }

    override suspend fun createTxtBook(
        title: String,
        author: String,
        initialChapterTitle: String,
        initialBody: String,
    ): Book = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        require(cleanTitle.isNotEmpty()) { "书名不能为空" }
        val cleanAuthor = author.trim().ifEmpty { "未知作者" }
        val cleanChapterTitle = initialChapterTitle.trim().ifEmpty { "第一章" }
        val cleanBody = initialBody.replace("\r\n", "\n").replace('\r', '\n').trimEnd()

        val bookId = UUID.randomUUID().toString()
        val bookDir = File(context.filesDir, "books/$bookId")
        try {
            if (!bookDir.exists() && !bookDir.mkdirs()) {
                throw IllegalStateException("无法创建书籍目录")
            }
            val safeFileName = sanitizeFileName("$cleanTitle.txt")
            val sourceFile = File(bookDir, safeFileName)
            val fullText = buildString {
                append(cleanChapterTitle)
                if (cleanBody.isNotEmpty()) {
                    append('\n')
                    append(cleanBody)
                }
                append('\n')
            }
            sourceFile.writeText(fullText, Charsets.UTF_8)

            val contentFile = File(bookDir, "content.utf8")
            val chapterContent = fullText.trimEnd('\n')
            val writtenMeta = BookContentStore(contentFile).openWriter().use { writer ->
                writer.writeChapter(
                    index = 0,
                    title = cleanChapterTitle,
                    content = chapterContent,
                )
            }

            val now = System.currentTimeMillis()
            val bookEntity = BookEntity(
                id = bookId,
                title = cleanTitle,
                author = cleanAuthor,
                format = BookFormat.TXT.name,
                sourceFilePath = sourceFile.absolutePath,
                contentFilePath = contentFile.absolutePath,
                coverPath = null,
                detectedCharset = Charsets.UTF_8.name(),
                totalChapters = 1,
                totalCharCount = writtenMeta.charCount.toLong(),
                currentChapterIndex = 0,
                currentCharOffset = 0,
                lastReadTime = 0L,
                addedTime = now,
                convertToSimplifiedOverride = null,
                customChapterRegex = null,
            )
            database.withTransaction {
                database.bookDao().upsert(bookEntity)
                database.chapterDao().insertAll(listOf(writtenMeta.toEntity(bookId)))
            }
            bookEntity.toDomain()
        } catch (t: Throwable) {
            bookDir.deleteRecursively()
            throw t
        }
    }

    override suspend fun saveTxtChapterEdit(
        bookId: String,
        chapterIndex: Int,
        newTitle: String,
        newBody: String,
    ): List<Chapter> = withContext(Dispatchers.IO) {
        val bookEntity = database.bookDao().getById(bookId)
            ?: throw IllegalArgumentException("未找到该书籍")
        require(bookEntity.format == BookFormat.TXT.name) { "仅支持编辑 TXT 格式书籍" }

        val cleanTitle = newTitle.trim().ifEmpty { "第 ${chapterIndex + 1} 章" }
        val normalizedBody = newBody.replace("\r\n", "\n").replace('\r', '\n').trim('\n')

        val existingChapters = database.chapterDao().getByBookId(bookId).map { it.toDomain() }
        val store = BookContentStore(File(bookEntity.contentFilePath))
        val editableList = existingChapters.map { ch ->
            Triple(ch.title, store.readChapter(ch), ch.volumeTitle)
        }.toMutableList()

        val updatedContent = if (normalizedBody.isEmpty()) {
            cleanTitle
        } else {
            "$cleanTitle\n$normalizedBody"
        }

        if (chapterIndex in editableList.indices) {
            val prevVolume = editableList[chapterIndex].third
            editableList[chapterIndex] = Triple(cleanTitle, updatedContent, prevVolume)
        } else {
            editableList.add(Triple(cleanTitle, updatedContent, null))
        }

        rewriteTxtBookFromChapters(bookEntity, editableList)
    }

    override suspend fun appendTxtChapter(
        bookId: String,
        chapterTitle: String,
        body: String,
    ): List<Chapter> = withContext(Dispatchers.IO) {
        val bookEntity = database.bookDao().getById(bookId)
            ?: throw IllegalArgumentException("未找到该书籍")
        require(bookEntity.format == BookFormat.TXT.name) { "仅支持编辑 TXT 格式书籍" }

        val existingChapters = database.chapterDao().getByBookId(bookId).map { it.toDomain() }
        val cleanTitle = chapterTitle.trim().ifEmpty { "第 ${existingChapters.size + 1} 章" }
        val normalizedBody = body.replace("\r\n", "\n").replace('\r', '\n').trim('\n')
        val newContent = if (normalizedBody.isEmpty()) cleanTitle else "$cleanTitle\n$normalizedBody"

        val store = BookContentStore(File(bookEntity.contentFilePath))
        val editableList = existingChapters.map { ch ->
            Triple(ch.title, store.readChapter(ch), ch.volumeTitle)
        }.toMutableList()
        val lastVolume = editableList.lastOrNull()?.third
        editableList.add(Triple(cleanTitle, newContent, lastVolume))

        rewriteTxtBookFromChapters(bookEntity, editableList)
    }

    override suspend fun deleteTxtChapter(
        bookId: String,
        chapterIndex: Int,
    ): List<Chapter> = withContext(Dispatchers.IO) {
        val bookEntity = database.bookDao().getById(bookId)
            ?: throw IllegalArgumentException("未找到该书籍")
        require(bookEntity.format == BookFormat.TXT.name) { "仅支持编辑 TXT 格式书籍" }

        val existingChapters = database.chapterDao().getByBookId(bookId).map { it.toDomain() }
        require(existingChapters.size > 1) { "至少需保留一个章节，无法删除最后一章" }
        require(chapterIndex in existingChapters.indices) { "章节索引无效" }

        val store = BookContentStore(File(bookEntity.contentFilePath))
        val editableList = existingChapters.mapIndexedNotNull { idx, ch ->
            if (idx == chapterIndex) null else Triple(ch.title, store.readChapter(ch), ch.volumeTitle)
        }

        rewriteTxtBookFromChapters(bookEntity, editableList)
    }

    override suspend fun exportTxtToUri(bookId: String, destinationUri: Uri) {
        withContext(Dispatchers.IO) {
            val bookEntity = database.bookDao().getById(bookId)
                ?: throw IllegalArgumentException("未找到该书籍")
            require(bookEntity.format == BookFormat.TXT.name) { "仅支持导出 TXT 格式书籍" }

            val sourceFile = File(bookEntity.sourceFilePath)
            val fallbackContentFile = File(bookEntity.contentFilePath)
            val fileToExport = when {
                sourceFile.exists() && sourceFile.isFile -> sourceFile
                fallbackContentFile.exists() && fallbackContentFile.isFile -> fallbackContentFile
                else -> throw IllegalStateException("找不到可导出的 TXT 源文件")
            }

            val outStream = context.contentResolver.openOutputStream(destinationUri)
                ?: throw IllegalStateException("无法写入目标文件位置")
            outStream.use { out ->
                fileToExport.inputStream().use { input ->
                    input.copyTo(out)
                }
            }
        }
    }

    private suspend fun rewriteTxtBookFromChapters(
        bookEntity: BookEntity,
        chaptersData: List<Triple<String, String, String?>>,
    ): List<Chapter> {
        val bookId = bookEntity.id
        val bookDir = File(bookEntity.contentFilePath).parentFile
            ?: File(context.filesDir, "books/$bookId")
        bookDir.mkdirs()

        // 1. Atomically rewrite content.utf8 via BookContentStore
        val contentFile = File(bookEntity.contentFilePath)
        val tmpContent = File(bookDir, "content.utf8.tmp")
        val writtenMetas = ArrayList<com.moyue.reader.core.parser.ParsedChapterMeta>(chaptersData.size)
        val totalChars: Long
        BookContentStore(tmpContent).openWriter().use { writer ->
            chaptersData.forEachIndexed { idx, (title, rawContent, volTitle) ->
                val textToWrite = if (idx < chaptersData.lastIndex && !rawContent.endsWith('\n')) {
                    rawContent + '\n'
                } else {
                    rawContent
                }
                writtenMetas.add(
                    writer.writeChapter(
                        index = idx,
                        title = title,
                        content = textToWrite,
                        volumeTitle = volTitle,
                    ),
                )
            }
            totalChars = writer.totalCharsWritten
        }
        replaceFileAtomically(tmpContent, contentFile)

        // 2. Atomically rewrite source .txt file in UTF-8 so sourceFile stays in sync with edits
        val sourceFile = if (bookEntity.sourceFilePath.isNotBlank()) {
            File(bookEntity.sourceFilePath)
        } else {
            File(bookDir, sanitizeFileName("${bookEntity.title}.txt"))
        }
        val tmpSource = File(bookDir, "source.txt.tmp")
        tmpSource.bufferedWriter(Charsets.UTF_8).use { bw ->
            var lastVolume: String? = null
            chaptersData.forEachIndexed { idx, (_, rawContent, volTitle) ->
                if (!volTitle.isNullOrBlank() && volTitle != lastVolume) {
                    if (idx > 0) bw.write("\n\n")
                    bw.write(volTitle)
                    bw.write("\n\n")
                    lastVolume = volTitle
                } else if (idx > 0) {
                    bw.write("\n\n")
                }
                bw.write(rawContent.trimEnd('\n'))
            }
            bw.write("\n")
        }
        replaceFileAtomically(tmpSource, sourceFile)

        // 3. Update Room chapters + metadata (preserving custom book title, author, collectionId!)
        val newChapterEntities = writtenMetas.map { it.toEntity(bookId) }
        val clampedChapterIdx = if (newChapterEntities.isEmpty()) {
            0
        } else {
            bookEntity.currentChapterIndex.coerceIn(0, newChapterEntities.lastIndex)
        }
        val maxOffset = newChapterEntities.getOrNull(clampedChapterIdx)?.charCount ?: 0
        val clampedOffset = bookEntity.currentCharOffset.coerceIn(0, maxOffset)

        database.withTransaction {
            database.bookDao().updateChapterMetadata(
                bookId = bookId,
                totalChapters = newChapterEntities.size,
                totalCharCount = totalChars,
                customChapterRegex = bookEntity.customChapterRegex,
            )
            if (clampedChapterIdx != bookEntity.currentChapterIndex ||
                clampedOffset != bookEntity.currentCharOffset
            ) {
                database.bookDao().updateReadingProgress(
                    bookId = bookId,
                    chapterIndex = clampedChapterIdx,
                    charOffset = clampedOffset,
                    lastReadTime = bookEntity.lastReadTime,
                )
            }
            database.chapterDao().replaceBookChapters(bookId, newChapterEntities)
        }

        evictBookFromCache(bookId)
        return database.chapterDao().getByBookId(bookId).map { it.toDomain() }
    }

    private fun replaceFileAtomically(tempFile: File, targetFile: File) {
        if (targetFile.exists() && !targetFile.delete()) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        } else if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }
    }

    private suspend fun importComicUri(
        uri: Uri,
        displayName: String,
        format: BookFormat,
        fileSize: Long,
    ): Book {
        val bookId = UUID.randomUUID().toString()
        val bookDir = File(context.filesDir, "books/$bookId")
        val safeName = sanitizeFileName(displayName)
        val fallbackTitle = safeName.substringBeforeLast('.').ifBlank { safeName }

        try {
            bookDir.mkdirs()

            val hasPersistablePermission = runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
                true
            }.getOrDefault(false)

            if (hasPersistablePermission) {
                val directIndexed = runCatching {
                    ComicArchiveIndexer.indexUri(
                        context = context,
                        uri = uri,
                        outputDir = bookDir,
                        format = format,
                        fallbackTitle = fallbackTitle,
                        knownSizeBytes = fileSize,
                    )
                }
                if (directIndexed.isSuccess) {
                    return persistIndexedComic(
                        bookId = bookId,
                        bookDir = bookDir,
                        indexed = directIndexed.getOrThrow(),
                        sourceFilePath = "",
                        sourceUri = uri.toString(),
                    )
                }
            }

            // Fallback: copy transient/non-seekable external URI into private storage
            val localCopy = File(bookDir, safeName)
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("无法读取外部漫画文件流")
            stream.use { input ->
                localCopy.outputStream().use { output -> input.copyTo(output) }
            }
            val indexed = ComicArchiveIndexer.indexFile(
                file = localCopy,
                outputDir = bookDir,
                format = format,
                fallbackTitle = fallbackTitle,
            )
            return persistIndexedComic(
                bookId = bookId,
                bookDir = bookDir,
                indexed = indexed,
                sourceFilePath = localCopy.absolutePath,
                sourceUri = null,
            )
        } catch (t: Throwable) {
            bookDir.deleteRecursively()
            throw t
        }
    }

    private suspend fun persistIndexedComic(
        bookId: String,
        bookDir: File,
        indexed: com.moyue.reader.core.comic.IndexedComicResult,
        sourceFilePath: String,
        sourceUri: String?,
    ): Book {
        val manifestFile = File(bookDir, ComicManifest.MANIFEST_FILE_NAME)
        ComicManifestStore.write(manifestFile, indexed.manifest)
        val now = System.currentTimeMillis()
        val bookEntity = BookEntity(
            id = bookId,
            title = indexed.manifest.title,
            author = indexed.manifest.author,
            format = indexed.manifest.format.name,
            sourceFilePath = sourceFilePath,
            contentFilePath = manifestFile.absolutePath,
            coverPath = indexed.coverPath,
            detectedCharset = "BINARY",
            totalChapters = indexed.manifest.pages.size,
            totalCharCount = indexed.fileSizeBytes,
            currentChapterIndex = 0,
            currentCharOffset = 0,
            lastReadTime = 0L,
            addedTime = now,
            convertToSimplifiedOverride = null,
            customChapterRegex = null,
            sourceUri = sourceUri,
            comicReadingMode = null,
        )
        database.bookDao().upsert(bookEntity)
        return bookEntity.toDomain()
    }

    override fun observeChapters(bookId: String): Flow<List<Chapter>> =
        database.chapterDao().observeByBookId(bookId).map { entities -> entities.map { it.toDomain() } }

    override suspend fun getChapters(bookId: String): List<Chapter> = withContext(Dispatchers.IO) {
        database.chapterDao().getByBookId(bookId).map { it.toDomain() }
    }

    override suspend fun getChapterContent(bookId: String, chapterIndex: Int): String =
        withContext(Dispatchers.IO) {
            val cacheKey = ChapterCacheKey(bookId, chapterIndex)
            synchronized(cacheLock) {
                chapterContentCache[cacheKey]
            }?.let { return@withContext it }

            val book = database.bookDao().getById(bookId) ?: return@withContext ""
            val chapter = database.chapterDao().getChapter(bookId, chapterIndex)?.toDomain()
                ?: return@withContext ""

            val content = BookContentStore(File(book.contentFilePath)).readChapter(chapter)
            synchronized(cacheLock) {
                chapterContentCache[cacheKey] = content
            }
            content
        }

    override suspend fun getChapterContent(chapter: Chapter): String = withContext(Dispatchers.IO) {
        val cacheKey = ChapterCacheKey(chapter.bookId, chapter.index)
        synchronized(cacheLock) {
            chapterContentCache[cacheKey]
        }?.let { return@withContext it }

        val book = database.bookDao().getById(chapter.bookId) ?: return@withContext ""
        val content = BookContentStore(File(book.contentFilePath)).readChapter(chapter)
        synchronized(cacheLock) {
            chapterContentCache[cacheKey] = content
        }
        content
    }

    override suspend fun updateReadingProgress(bookId: String, chapterIndex: Int, charOffset: Int) {
        withContext(Dispatchers.IO) {
            database.bookDao().updateReadingProgress(
                bookId = bookId,
                chapterIndex = chapterIndex,
                charOffset = charOffset,
                lastReadTime = System.currentTimeMillis(),
            )
        }
    }

    override suspend fun toggleBookSimplifiedOverride(bookId: String, override: Boolean?) {
        withContext(Dispatchers.IO) {
            database.bookDao().updateSimplifiedOverride(bookId = bookId, override = override)
        }
    }

    override suspend fun reparseTxtChapters(bookId: String, customRegex: String?): List<Chapter> =
        withContext(Dispatchers.IO) {
            val bookEntity = database.bookDao().getById(bookId)
                ?: throw IllegalArgumentException("Book not found: $bookId")
            val effectiveRegex = if (bookEntity.format == BookFormat.TXT.name) customRegex else null

            val sourceFile = File(bookEntity.sourceFilePath)
            val bookDir = File(bookEntity.contentFilePath).parentFile
                ?: File(context.filesDir, "books/$bookId")

            val parsed = bookParser.parse(sourceFile, bookDir, effectiveRegex)
            val chapterEntities = parsed.chapters.map { it.toEntity(bookId) }

            val clampedChapterIndex = if (chapterEntities.isEmpty()) {
                0
            } else {
                bookEntity.currentChapterIndex.coerceIn(0, chapterEntities.lastIndex)
            }
            val newChapterCharCount = chapterEntities.getOrNull(clampedChapterIndex)?.charCount ?: 0
            val clampedCharOffset = if (clampedChapterIndex != bookEntity.currentChapterIndex) {
                0
            } else {
                bookEntity.currentCharOffset.coerceIn(0, newChapterCharCount)
            }

            database.withTransaction {
                database.bookDao().updateChapterMetadata(
                    bookId = bookId,
                    totalChapters = chapterEntities.size,
                    totalCharCount = parsed.totalCharCount,
                    customChapterRegex = customRegex,
                )
                if (clampedChapterIndex != bookEntity.currentChapterIndex ||
                    clampedCharOffset != bookEntity.currentCharOffset
                ) {
                    database.bookDao().updateReadingProgress(
                        bookId = bookId,
                        chapterIndex = clampedChapterIndex,
                        charOffset = clampedCharOffset,
                        lastReadTime = bookEntity.lastReadTime,
                    )
                }
                database.chapterDao().replaceBookChapters(bookId, chapterEntities)
            }

            evictBookFromCache(bookId)
            database.chapterDao().getByBookId(bookId).map { it.toDomain() }
        }

    override suspend fun upgradeEpubImagesIfNeeded(bookId: String): Boolean =
        withContext(Dispatchers.IO) {
            val bookEntity = database.bookDao().getById(bookId) ?: return@withContext false
            if (bookEntity.format != BookFormat.EPUB.name) return@withContext false

            val sourceFile = File(bookEntity.sourceFilePath)
            if (!sourceFile.exists() || !sourceFile.isFile) return@withContext false

            val bookDir = File(bookEntity.contentFilePath).parentFile
                ?: File(context.filesDir, "books/$bookId")
            val markerFile = File(bookDir, EpubImageMarkup.EPUB_IMAGE_VERSION_MARKER)
            if (markerFile.exists()) return@withContext false

            val oldChapters = database.chapterDao().getByBookId(bookId)
            val oldCurrent = oldChapters.getOrNull(bookEntity.currentChapterIndex)

            val parsed = bookParser.parse(sourceFile, bookDir, null)
            val newChapterEntities = parsed.chapters.map { it.toEntity(bookId) }

            val mappedChapterIndex = when {
                newChapterEntities.isEmpty() -> 0
                oldCurrent == null -> bookEntity.currentChapterIndex.coerceIn(0, newChapterEntities.lastIndex)
                else -> {
                    val byHref = if (!oldCurrent.href.isNullOrBlank()) {
                        newChapterEntities.indexOfFirst { it.href == oldCurrent.href }
                    } else {
                        -1
                    }
                    when {
                        byHref >= 0 -> byHref
                        else -> {
                            val byTitle = newChapterEntities.indexOfFirst { it.title == oldCurrent.title }
                            if (byTitle >= 0) byTitle else bookEntity.currentChapterIndex.coerceIn(0, newChapterEntities.lastIndex)
                        }
                    }
                }
            }
            val newChapterCharCount = newChapterEntities.getOrNull(mappedChapterIndex)?.charCount ?: 0
            val mappedOffset = bookEntity.currentCharOffset.coerceIn(0, newChapterCharCount)

            database.withTransaction {
                database.bookDao().updateChapterMetadata(
                    bookId = bookId,
                    totalChapters = newChapterEntities.size,
                    totalCharCount = parsed.totalCharCount,
                    customChapterRegex = null,
                )
                if (mappedChapterIndex != bookEntity.currentChapterIndex ||
                    mappedOffset != bookEntity.currentCharOffset
                ) {
                    database.bookDao().updateReadingProgress(
                        bookId = bookId,
                        chapterIndex = mappedChapterIndex,
                        charOffset = mappedOffset,
                        lastReadTime = bookEntity.lastReadTime,
                    )
                }
                database.chapterDao().replaceBookChapters(bookId, newChapterEntities)
            }

            evictBookFromCache(bookId)
            true
        }

    override suspend fun deleteBook(bookId: String) {
        withContext(Dispatchers.IO) {
            val book = database.bookDao().getById(bookId)
            database.bookDao().deleteById(bookId)
            evictBookFromCache(bookId)

            val privateRoot = context.filesDir.absolutePath
            if (book != null) {
                if (book.contentFilePath.isNotBlank() && book.contentFilePath.startsWith(privateRoot)) {
                    File(book.contentFilePath).parentFile?.deleteRecursively()
                }
                if (book.sourceFilePath.isNotBlank() && book.sourceFilePath.startsWith(privateRoot)) {
                    File(book.sourceFilePath).parentFile?.deleteRecursively()
                }
            }
            File(context.filesDir, "books/$bookId").deleteRecursively()
            File(context.cacheDir, "comic_pages/$bookId").deleteRecursively()
        }
    }

    override fun observeBookmarks(bookId: String): Flow<List<Bookmark>> =
        database.bookmarkDao().observeByBookId(bookId).map { entities -> entities.map { it.toDomain() } }

    override suspend fun getBookmarks(bookId: String): List<Bookmark> = withContext(Dispatchers.IO) {
        database.bookmarkDao().getByBookId(bookId).map { it.toDomain() }
    }

    override suspend fun addBookmark(bookmark: Bookmark): Long = withContext(Dispatchers.IO) {
        database.bookmarkDao().insert(bookmark.toEntity())
    }

    override suspend fun deleteBookmark(bookmarkId: Long) {
        withContext(Dispatchers.IO) {
            database.bookmarkDao().deleteById(bookmarkId)
        }
    }

    override fun observeSearchHistory(bookId: String, limit: Int): Flow<List<SearchHistory>> =
        database.searchHistoryDao().observeByBookId(bookId, limit).map { entities ->
            entities.map { it.toDomain() }
        }

    override suspend fun saveSearchHistory(bookId: String, keyword: String) {
        withContext(Dispatchers.IO) {
            val trimmed = keyword.trim()
            if (trimmed.isEmpty()) return@withContext

            database.withTransaction {
                database.searchHistoryDao().recordSearch(bookId = bookId, keyword = trimmed)
                val entries = database.searchHistoryDao().getByBookId(
                    bookId = bookId,
                    limit = MAX_SEARCH_HISTORY_PER_BOOK + 50,
                )
                if (entries.size > MAX_SEARCH_HISTORY_PER_BOOK) {
                    entries.drop(MAX_SEARCH_HISTORY_PER_BOOK).forEach { old ->
                        database.searchHistoryDao().deleteById(old.id)
                    }
                }
            }
        }
    }

    override suspend fun deleteSearchHistoryItem(id: Long) {
        withContext(Dispatchers.IO) {
            database.searchHistoryDao().deleteById(id)
        }
    }

    override suspend fun clearSearchHistory(bookId: String) {
        withContext(Dispatchers.IO) {
            database.searchHistoryDao().clearByBookId(bookId)
        }
    }

    override fun searchInBook(query: SearchQuery): Flow<SearchState> = flow {
        val book = withContext(Dispatchers.IO) {
            database.bookDao().getById(query.bookId)
        }
        if (book == null) {
            emit(SearchState(isSearching = false, totalChapters = 0))
            return@flow
        }

        val chapters = withContext(Dispatchers.IO) {
            database.chapterDao().getByBookId(query.bookId).map { it.toDomain() }
        }
        emitAll(searchEngine.search(File(book.contentFilePath), chapters, query))
    }

    private fun resolveFileSize(uri: Uri): Long {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && !cursor.isNull(idx)) {
                    return cursor.getLong(idx).coerceAtLeast(0L)
                }
            }
        }
        return 0L
    }

    private fun resolveDisplayName(uri: Uri): String {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val columnIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (columnIndex >= 0) {
                    val name = cursor.getString(columnIndex)
                    if (!name.isNullOrBlank()) {
                        return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.takeIf { it.isNotBlank() } ?: "imported_book.txt"
    }

    private fun sanitizeFileName(fileName: String): String {
        val baseName = fileName.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = baseName
            .replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_")
            .trimStart('.', ' ')
            .trimEnd()
        return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") {
            "imported_book.txt"
        } else {
            cleaned
        }
    }

    private fun evictBookFromCache(bookId: String) {
        synchronized(cacheLock) {
            val iterator = chapterContentCache.keys.iterator()
            while (iterator.hasNext()) {
                if (iterator.next().bookId == bookId) {
                    iterator.remove()
                }
            }
        }
    }

    private companion object {
        const val CHAPTER_CACHE_CAPACITY = 16
        const val MAX_SEARCH_HISTORY_PER_BOOK = 50
    }
}
