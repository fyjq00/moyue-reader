package com.moyue.reader.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.room.withTransaction
import com.moyue.reader.core.comic.CbzSourceEntry
import com.moyue.reader.core.comic.ComicArchiveIndexer
import com.moyue.reader.core.comic.ComicCbzPacker
import com.moyue.reader.core.comic.ComicFormatDetector
import com.moyue.reader.core.comic.ComicManifest
import com.moyue.reader.core.comic.ComicManifestStore
import com.moyue.reader.core.comic.FolderImportPlanner
import com.moyue.reader.core.comic.ImportPlanNode
import com.moyue.reader.core.comic.ScannedDirectory
import com.moyue.reader.core.comic.ScannedFile
import com.moyue.reader.core.parser.BookParser
import com.moyue.reader.core.parser.EpubImageMarkup
import com.moyue.reader.core.search.BookSearchEngine
import com.moyue.reader.core.storage.BookContentStore
import com.moyue.reader.data.local.MoYueDatabase
import com.moyue.reader.data.local.entity.BookCollectionEntity
import com.moyue.reader.data.local.entity.BookEntity
import com.moyue.reader.data.local.toDomain
import com.moyue.reader.data.local.toEntity
import com.moyue.reader.domain.model.BatchExportResult
import com.moyue.reader.domain.model.BatchImportProgress
import com.moyue.reader.domain.model.BatchImportResult
import com.moyue.reader.domain.model.BatchPackCbzResult
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.BookCollection
import com.moyue.reader.domain.model.BookFormat
import com.moyue.reader.domain.model.BookshelfTab
import com.moyue.reader.domain.model.Bookmark
import com.moyue.reader.domain.model.Chapter
import com.moyue.reader.domain.model.DeleteCollectionResult
import com.moyue.reader.domain.model.PreparedSharePayload
import com.moyue.reader.domain.model.SearchHistory
import com.moyue.reader.domain.model.SearchQuery
import com.moyue.reader.domain.model.SearchState
import com.moyue.reader.domain.model.collectSubtreeCollectionIds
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
        parentId: String?,
    ): BookCollection = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "书集名称不能为空" }
        val resolvedParentId = if (parentId != null) {
            val parent = database.bookCollectionDao().getById(parentId)
                ?: throw IllegalArgumentException("上级书集不存在")
            require(parent.shelfType == shelfType) { "不能跨书架类型创建子书集" }
            parent.id
        } else {
            null
        }
        val now = System.currentTimeMillis()
        val entity = BookCollectionEntity(
            id = UUID.randomUUID().toString(),
            name = trimmed,
            createdAt = now,
            updatedAt = now,
            shelfType = shelfType,
            parentId = resolvedParentId,
        )
        database.withTransaction {
            database.bookCollectionDao().upsert(entity)
            if (resolvedParentId != null) {
                database.bookCollectionDao().updateUpdatedAt(resolvedParentId, now)
            }
        }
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

    override suspend fun moveCollectionToParent(collectionId: String, parentId: String?) {
        withContext(Dispatchers.IO) {
            require(collectionId != parentId) { "不能将书集移动到自身内部" }
            val allCollections = database.bookCollectionDao().getAll()
            val byId = allCollections.associateBy { it.id }
            val target = byId[collectionId] ?: throw IllegalArgumentException("未找到该书集")
            if (parentId != null) {
                val parent = byId[parentId] ?: throw IllegalArgumentException("目标书集不存在")
                require(parent.shelfType == target.shelfType) { "不能跨书架类型移动书集" }
                // Prevent cycles: walk upwards from target parent
                val visited = HashSet<String>()
                var cursor: String? = parent.id
                while (cursor != null && visited.add(cursor)) {
                    require(cursor != collectionId) { "不能将书集移动到其子书集中" }
                    cursor = byId[cursor]?.parentId
                }
            }
            val now = System.currentTimeMillis()
            database.withTransaction {
                database.bookCollectionDao().updateParentId(collectionId, parentId, now)
                if (parentId != null) {
                    database.bookCollectionDao().updateUpdatedAt(parentId, now)
                }
            }
        }
    }

    override suspend fun deleteCollection(collectionId: String) {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            database.withTransaction {
                val target = database.bookCollectionDao().getById(collectionId)
                val parentId = target?.parentId?.takeIf { pid ->
                    pid != collectionId && database.bookCollectionDao().getById(pid) != null
                }
                database.bookDao().reassignCollectionForBooks(
                    oldCollectionId = collectionId,
                    newCollectionId = parentId,
                )
                database.bookCollectionDao().reparentChildren(
                    oldParentId = collectionId,
                    newParentId = parentId,
                    updatedAt = now,
                )
                database.bookCollectionDao().deleteById(collectionId)
                if (parentId != null) {
                    database.bookCollectionDao().updateUpdatedAt(parentId, now)
                }
            }
        }
    }

    override suspend fun deleteCollectionWithContents(collectionId: String): DeleteCollectionResult =
        withContext(Dispatchers.IO) {
            val allCollections = database.bookCollectionDao().getAll().map { it.toDomain() }
            val target = allCollections.firstOrNull { it.id == collectionId }
                ?: return@withContext DeleteCollectionResult(
                    deletedCollectionCount = 0,
                    deletedBookCount = 0,
                )

            val subtreeIds = collectSubtreeCollectionIds(collectionId, allCollections)
            val parentId = target.parentId?.takeIf { pid ->
                pid !in subtreeIds && allCollections.any { it.id == pid }
            }
            val booksToDelete = database.bookDao().getAll().filter { book ->
                book.collectionId != null && book.collectionId in subtreeIds
            }
            val now = System.currentTimeMillis()

            database.withTransaction {
                for (book in booksToDelete) {
                    database.bookDao().deleteById(book.id)
                }
                for (colId in subtreeIds) {
                    database.bookCollectionDao().deleteById(colId)
                }
                if (parentId != null) {
                    database.bookCollectionDao().updateUpdatedAt(parentId, now)
                }
            }

            for (book in booksToDelete) {
                evictBookFromCache(book.id)
                cleanupPrivateBookFiles(book.id, book)
            }

            DeleteCollectionResult(
                deletedCollectionCount = subtreeIds.size,
                deletedBookCount = booksToDelete.size,
            )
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
    ): Book = importBookInternal(
        inputStream = inputStream,
        fileName = fileName,
        customChapterRegex = customChapterRegex,
        collectionId = null,
        addedTime = System.currentTimeMillis(),
    )

    private suspend fun importBookInternal(
        inputStream: InputStream,
        fileName: String,
        customChapterRegex: String?,
        collectionId: String?,
        addedTime: Long,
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
                addedTime = addedTime,
                convertToSimplifiedOverride = null,
                customChapterRegex = customChapterRegex,
                collectionId = collectionId,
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
    ): Book = importBookUriInternal(
        uri = uri,
        customChapterRegex = customChapterRegex,
        collectionId = null,
        addedTime = System.currentTimeMillis(),
        assumePersistablePermission = false,
    )

    private suspend fun importBookUriInternal(
        uri: Uri,
        customChapterRegex: String?,
        collectionId: String?,
        addedTime: Long,
        assumePersistablePermission: Boolean,
        knownDisplayName: String? = null,
        knownFileSize: Long = 0L,
    ): Book = withContext(Dispatchers.IO) {
        val displayName = knownDisplayName?.takeIf { it.isNotBlank() } ?: resolveDisplayName(uri)
        val fileSize = if (knownFileSize > 0L) knownFileSize else resolveFileSize(uri)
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
                collectionId = collectionId,
                addedTime = addedTime,
                assumePersistablePermission = assumePersistablePermission,
            )
        }

        val inputStream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("Unable to open input stream for URI: $uri")
        inputStream.use { stream ->
            importBookInternal(
                inputStream = stream,
                fileName = displayName,
                customChapterRegex = customChapterRegex,
                collectionId = collectionId,
                addedTime = addedTime,
            )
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

    override suspend fun importBooks(
        uris: List<Uri>,
        targetCollectionId: String?,
        onProgress: (BatchImportProgress) -> Unit,
    ): BatchImportResult = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) {
            return@withContext BatchImportResult(emptyList(), emptyList())
        }
        val targetCollection = targetCollectionId?.let { database.bookCollectionDao().getById(it) }
        val baseTime = System.currentTimeMillis()
        val importedBooks = ArrayList<Book>(uris.size)
        val failedItems = ArrayList<Pair<String, String>>()

        uris.forEachIndexed { index, uri ->
            val displayName = resolveDisplayName(uri)
            onProgress(
                BatchImportProgress(
                    completedCount = index,
                    totalCount = uris.size,
                    currentLabel = displayName,
                ),
            )
            runCatching {
                val book = importBookUriInternal(
                    uri = uri,
                    customChapterRegex = null,
                    collectionId = null,
                    addedTime = baseTime - index,
                    assumePersistablePermission = false,
                    knownDisplayName = displayName,
                )
                val expectedShelfType = if (book.isComic) BookshelfTab.COMIC.name else BookshelfTab.NOVEL.name
                if (targetCollection != null && targetCollection.shelfType == expectedShelfType) {
                    database.bookDao().updateCollectionId(book.id, targetCollection.id)
                    database.bookCollectionDao().updateUpdatedAt(targetCollection.id, baseTime)
                    book.copy(collectionId = targetCollection.id)
                } else {
                    book
                }
            }.onSuccess { book ->
                importedBooks.add(book)
            }.onFailure { err ->
                failedItems.add(displayName to (err.message ?: "无法解析该文件"))
            }
        }

        onProgress(
            BatchImportProgress(
                completedCount = uris.size,
                totalCount = uris.size,
                currentLabel = "导入完成",
            ),
        )

        BatchImportResult(
            importedBooks = importedBooks,
            createdCollections = emptyList(),
            failedItems = failedItems,
        )
    }

    override suspend fun importComicFolderBatch(
        treeUri: Uri,
        targetParentCollectionId: String?,
        packToCbz: Boolean,
        onProgress: (BatchImportProgress) -> Unit,
    ): BatchImportResult = withContext(Dispatchers.IO) {
        takePersistableReadWritePermission(treeUri)

        onProgress(BatchImportProgress(0, 0, "正在扫描文件夹结构…"))
        val scannedRoot = scanDocumentTree(treeUri, fallbackRootName = "本地漫画文件夹")
        val plan = FolderImportPlanner.planComicFolder(
            root = scannedRoot,
            isExtraComicArchive = { file ->
                if (file.name.endsWith(".epub", ignoreCase = true)) {
                    isUriComicEpub(Uri.parse(file.uri))
                } else {
                    false
                }
            },
        ) ?: throw IllegalArgumentException("所选文件夹内未找到可识别的漫画图片（JPG/PNG/WebP）或漫画文件")

        val validParentId = targetParentCollectionId?.let { pid ->
            database.bookCollectionDao().getById(pid)
                ?.takeIf { it.shelfType == BookshelfTab.COMIC.name }
                ?.id
        }

        executeFolderImportPlan(
            plan = plan,
            treeUri = treeUri,
            shelfType = BookshelfTab.COMIC.name,
            initialParentId = validParentId,
            packToCbz = packToCbz,
            onProgress = onProgress,
        )
    }

    override suspend fun importNovelFolderBatch(
        treeUri: Uri,
        targetParentCollectionId: String?,
        onProgress: (BatchImportProgress) -> Unit,
    ): BatchImportResult = withContext(Dispatchers.IO) {
        takePersistableReadWritePermission(treeUri)

        onProgress(BatchImportProgress(0, 0, "正在扫描小说文件夹结构…"))
        val scannedRoot = scanDocumentTree(treeUri, fallbackRootName = "本地小说文件夹")
        val plan = FolderImportPlanner.planNovelFolder(
            root = scannedRoot,
            isSupportedNovelFile = { file ->
                if (!FolderImportPlanner.isNovelFileName(file.name)) {
                    false
                } else if (file.name.endsWith(".epub", ignoreCase = true)) {
                    !isUriComicEpub(Uri.parse(file.uri))
                } else {
                    true
                }
            },
        ) ?: throw IllegalArgumentException("所选文件夹内未找到可识别的 TXT / EPUB 小说文件")

        val validParentId = targetParentCollectionId?.let { pid ->
            database.bookCollectionDao().getById(pid)
                ?.takeIf { it.shelfType == BookshelfTab.NOVEL.name }
                ?.id
        }

        executeFolderImportPlan(
            plan = plan,
            treeUri = treeUri,
            shelfType = BookshelfTab.NOVEL.name,
            initialParentId = validParentId,
            packToCbz = false,
            onProgress = onProgress,
        )
    }

    private suspend fun executeFolderImportPlan(
        plan: ImportPlanNode,
        treeUri: Uri,
        shelfType: String,
        initialParentId: String?,
        packToCbz: Boolean,
        onProgress: (BatchImportProgress) -> Unit,
    ): BatchImportResult {
        val totalBooks = FolderImportPlanner.countBooks(plan)
        val baseTime = System.currentTimeMillis()
        var completedBooks = 0
        var bookOrderIndex = 0
        var collectionOrderIndex = 0
        var packedCbzCount = 0

        val importedBooks = ArrayList<Book>(totalBooks)
        val createdCollections = ArrayList<BookCollection>()
        val failedItems = ArrayList<Pair<String, String>>()

        suspend fun executeNode(
            node: ImportPlanNode,
            parentCollectionId: String?,
        ): Int {
            return when (node) {
                is ImportPlanNode.CollectionNode -> {
                    val colTimestamp = baseTime - collectionOrderIndex
                    collectionOrderIndex++
                    val entity = BookCollectionEntity(
                        id = UUID.randomUUID().toString(),
                        name = node.name.trim().ifEmpty { "未命名书集" },
                        createdAt = colTimestamp,
                        updatedAt = colTimestamp,
                        shelfType = shelfType,
                        parentId = parentCollectionId,
                    )
                    database.bookCollectionDao().upsert(entity)
                    val created = entity.toDomain()

                    var importedUnderThis = 0
                    for (child in node.children) {
                        importedUnderThis += executeNode(child, created.id)
                    }

                    if (importedUnderThis > 0) {
                        createdCollections.add(created)
                    } else {
                        // Clean up empty collection if every child failed
                        database.bookCollectionDao().deleteById(created.id)
                    }
                    importedUnderThis
                }

                is ImportPlanNode.ImageComicNode -> {
                    onProgress(
                        BatchImportProgress(
                            completedCount = completedBooks,
                            totalCount = totalBooks,
                            currentLabel = if (packToCbz) "正在打包《${node.title}》为 CBZ…" else "《${node.title}》",
                        ),
                    )
                    val bookTime = baseTime - bookOrderIndex
                    bookOrderIndex++
                    val bookId = UUID.randomUUID().toString()
                    val bookDir = File(context.filesDir, "books/$bookId")
                    val succeeded = runCatching {
                        if (packToCbz) {
                            val packed = packScannedImagesToCbzInPlace(
                                treeUri = treeUri,
                                title = node.title,
                                images = node.images,
                                folderDocId = node.folderDocId,
                                parentFolderDocId = node.parentFolderDocId,
                                outputDir = bookDir,
                            )
                            packedCbzCount++
                            persistIndexedComic(
                                bookId = bookId,
                                bookDir = bookDir,
                                indexed = packed.indexed,
                                sourceFilePath = packed.localFilePath,
                                sourceUri = packed.cbzUri?.toString(),
                                collectionId = parentCollectionId,
                                addedTime = bookTime,
                            )
                        } else {
                            val indexed = ComicArchiveIndexer.indexImageFiles(
                                context = context,
                                title = node.title,
                                images = node.images,
                                outputDir = bookDir,
                                folderDocId = node.folderDocId,
                                parentFolderDocId = node.parentFolderDocId,
                            )
                            persistIndexedComic(
                                bookId = bookId,
                                bookDir = bookDir,
                                indexed = indexed,
                                sourceFilePath = "",
                                sourceUri = treeUri.toString(),
                                collectionId = parentCollectionId,
                                addedTime = bookTime,
                            )
                        }
                    }.onSuccess { book ->
                        importedBooks.add(book)
                    }.onFailure { err ->
                        bookDir.deleteRecursively()
                        failedItems.add(node.title to (err.message ?: "索引图集失败"))
                    }.isSuccess
                    completedBooks++
                    if (succeeded) 1 else 0
                }

                is ImportPlanNode.FileBookNode -> {
                    onProgress(
                        BatchImportProgress(
                            completedCount = completedBooks,
                            totalCount = totalBooks,
                            currentLabel = node.file.name,
                        ),
                    )
                    val bookTime = baseTime - bookOrderIndex
                    bookOrderIndex++
                    val succeeded = runCatching {
                        importBookUriInternal(
                            uri = Uri.parse(node.file.uri),
                            customChapterRegex = null,
                            collectionId = parentCollectionId,
                            addedTime = bookTime,
                            assumePersistablePermission = true,
                            knownDisplayName = node.file.name,
                            knownFileSize = node.file.sizeBytes,
                        )
                    }.onSuccess { book ->
                        importedBooks.add(book)
                    }.onFailure { err ->
                        failedItems.add(node.file.name to (err.message ?: "导入文件失败"))
                    }.isSuccess
                    completedBooks++
                    if (succeeded) 1 else 0
                }
            }
        }

        executeNode(plan, initialParentId)
        if (initialParentId != null && importedBooks.isNotEmpty()) {
            database.bookCollectionDao().updateUpdatedAt(initialParentId, baseTime)
        }

        onProgress(
            BatchImportProgress(
                completedCount = totalBooks,
                totalCount = totalBooks,
                currentLabel = "导入完成",
            ),
        )

        return BatchImportResult(
            importedBooks = importedBooks,
            createdCollections = createdCollections,
            failedItems = failedItems,
            packedCbzCount = packedCbzCount,
        )
    }

    override suspend fun packComicFoldersToCbz(
        bookIds: List<String>,
        onProgress: (BatchImportProgress) -> Unit,
    ): BatchPackCbzResult = withContext(Dispatchers.IO) {
        val targetBooks = bookIds.distinct()
            .mapNotNull { database.bookDao().getById(it)?.toDomain() }
            .filter { it.format == BookFormat.COMIC_FOLDER }

        if (targetBooks.isEmpty()) {
            return@withContext BatchPackCbzResult(0, 0, 0, emptyList())
        }

        var packedCount = 0
        var replacedOriginalCount = 0
        var localFallbackCount = 0
        val failedItems = ArrayList<Pair<String, String>>()

        targetBooks.forEachIndexed { index, book ->
            onProgress(
                BatchImportProgress(
                    completedCount = index,
                    totalCount = targetBooks.size,
                    currentLabel = "正在打包《${book.title}》…",
                ),
            )
            runCatching {
                val manifestFile = File(book.contentFilePath)
                if (!manifestFile.exists()) {
                    throw IllegalStateException("找不到图集索引文件")
                }
                val manifest = ComicManifestStore.read(manifestFile)
                if (manifest.pages.isEmpty()) {
                    throw IllegalStateException("该图集不包含任何图片页面")
                }

                val scannedImages = manifest.pages.map { page ->
                    ScannedFile(
                        name = page.displayName.ifBlank { "page_${page.index + 1}.jpg" },
                        uri = page.locator,
                        sizeBytes = 0L,
                    )
                }

                val bookDir = manifestFile.parentFile ?: File(context.filesDir, "books/${book.id}")
                val treeUri = book.sourceUri?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                if (treeUri != null) {
                    takePersistableReadWritePermission(treeUri)
                }

                var folderDocId = manifest.folderDocId
                var parentFolderDocId = manifest.parentFolderDocId
                if (folderDocId == null && treeUri != null) {
                    val derived = runCatching {
                        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
                        val firstPageDocId = DocumentsContract.getDocumentId(Uri.parse(manifest.pages.first().locator))
                        ComicCbzPacker.deriveFolderDocIds(treeDocId, firstPageDocId)
                    }.getOrNull()
                    if (derived != null) {
                        folderDocId = derived.first
                        parentFolderDocId = derived.second
                    }
                }

                val packed = if (treeUri != null) {
                    packScannedImagesToCbzInPlace(
                        treeUri = treeUri,
                        title = book.title,
                        images = scannedImages,
                        folderDocId = folderDocId,
                        parentFolderDocId = parentFolderDocId,
                        outputDir = bookDir,
                    )
                } else {
                    packScannedImagesToLocalCbz(
                        title = book.title,
                        images = scannedImages,
                        outputDir = bookDir,
                    )
                }

                // Preserve user's customized title and author in the new CBZ manifest
                val preservedManifest = packed.indexed.manifest.copy(
                    title = book.title,
                    author = book.author,
                )
                val newManifestFile = File(bookDir, ComicManifest.MANIFEST_FILE_NAME)
                ComicManifestStore.write(newManifestFile, preservedManifest)

                // Clear stale decoded page cache for this comic
                File(context.cacheDir, "comic_pages/${book.id}").deleteRecursively()

                database.bookDao().updateBookSourceAndFormat(
                    bookId = book.id,
                    format = BookFormat.CBZ.name,
                    sourceFilePath = packed.localFilePath,
                    contentFilePath = newManifestFile.absolutePath,
                    coverPath = packed.indexed.coverPath ?: book.coverPath,
                    totalChapters = preservedManifest.pages.size,
                    totalCharCount = packed.indexed.fileSizeBytes,
                    sourceUri = packed.cbzUri?.toString(),
                )
                packed.replacedOriginal
            }.onSuccess { replacedOriginal ->
                packedCount++
                if (replacedOriginal) replacedOriginalCount++ else localFallbackCount++
            }.onFailure { err ->
                failedItems.add(book.title to (err.message ?: "打包 CBZ 失败"))
            }
        }

        onProgress(
            BatchImportProgress(
                completedCount = targetBooks.size,
                totalCount = targetBooks.size,
                currentLabel = "打包完成",
            ),
        )

        BatchPackCbzResult(
            packedCount = packedCount,
            replacedOriginalCount = replacedOriginalCount,
            localFallbackCount = localFallbackCount,
            failedItems = failedItems,
        )
    }

    override suspend fun exportBooksToTree(
        bookIds: List<String>,
        destTreeUri: Uri,
        onProgress: (BatchImportProgress) -> Unit,
    ): BatchExportResult = withContext(Dispatchers.IO) {
        val books = bookIds.distinct().mapNotNull { database.bookDao().getById(it)?.toDomain() }
        if (books.isEmpty()) {
            return@withContext BatchExportResult(0, emptyList())
        }

        val destRootDocId = DocumentsContract.getTreeDocumentId(destTreeUri)
        val destRootUri = DocumentsContract.buildDocumentUriUsingTree(destTreeUri, destRootDocId)
        var exportedCount = 0
        val failedItems = ArrayList<Pair<String, String>>()

        books.forEachIndexed { index, book ->
            val fileName = ComicCbzPacker.exportFileNameForBook(book)
            onProgress(
                BatchImportProgress(
                    completedCount = index,
                    totalCount = books.size,
                    currentLabel = "正在导出《${book.title}》…",
                ),
            )
            var createdDocUri: Uri? = null
            runCatching {
                createdDocUri = DocumentsContract.createDocument(
                    context.contentResolver,
                    destRootUri,
                    "application/octet-stream",
                    fileName,
                ) ?: throw IllegalStateException("无法在目标目录创建文件：$fileName")

                val outStream = context.contentResolver.openOutputStream(createdDocUri!!, "w")
                    ?: throw IllegalStateException("无法写入目标文件：$fileName")
                outStream.use { output ->
                    writeBookToOutputStream(book, output)
                }
            }.onSuccess {
                exportedCount++
            }.onFailure { err ->
                createdDocUri?.let { uri ->
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                }
                failedItems.add(book.title to (err.message ?: "导出失败"))
            }
        }

        onProgress(
            BatchImportProgress(
                completedCount = books.size,
                totalCount = books.size,
                currentLabel = "导出完成",
            ),
        )

        BatchExportResult(
            exportedCount = exportedCount,
            failedItems = failedItems,
        )
    }

    override suspend fun prepareBooksForShare(
        bookIds: List<String>,
        onProgress: (BatchImportProgress) -> Unit,
    ): PreparedSharePayload = withContext(Dispatchers.IO) {
        val books = bookIds.distinct().mapNotNull { database.bookDao().getById(it)?.toDomain() }
        if (books.isEmpty()) {
            return@withContext PreparedSharePayload(emptyList(), "*/*", emptyList(), 0)
        }

        val shareRoot = File(context.cacheDir, "shared_books")
        cleanupStaleShareCache(shareRoot)
        val sessionDir = File(shareRoot, "share_${System.currentTimeMillis()}").apply { mkdirs() }

        val uris = ArrayList<Uri>(books.size)
        val sharedBooks = ArrayList<Book>(books.size)
        val usedFileNames = HashSet<String>(books.size)
        var failedCount = 0

        books.forEachIndexed { index, book ->
            onProgress(
                BatchImportProgress(
                    completedCount = index,
                    totalCount = books.size,
                    currentLabel = "正在准备分享《${book.title}》…",
                ),
            )
            runCatching {
                val desiredName = ComicCbzPacker.exportFileNameForBook(book)
                val uniqueName = makeUniqueFileName(desiredName, usedFileNames)
                usedFileNames.add(uniqueName)
                val stagedFile = File(sessionDir, uniqueName)
                stagedFile.outputStream().use { out ->
                    writeBookToOutputStream(book, out)
                }
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    stagedFile,
                )
            }.onSuccess { uri ->
                uris.add(uri)
                sharedBooks.add(book)
            }.onFailure {
                failedCount++
            }
        }

        onProgress(
            BatchImportProgress(
                completedCount = books.size,
                totalCount = books.size,
                currentLabel = "准备完成",
            ),
        )

        PreparedSharePayload(
            uris = uris,
            mimeType = ComicCbzPacker.shareMimeTypeForBooks(sharedBooks),
            bookTitles = sharedBooks.map { it.title },
            failedCount = failedCount,
        )
    }

    override suspend fun deleteBooks(bookIds: List<String>): Int = withContext(Dispatchers.IO) {
        val distinctIds = bookIds.distinct()
        var deletedCount = 0
        for (bookId in distinctIds) {
            deleteBook(bookId)
            deletedCount++
        }
        deletedCount
    }

    private data class PackedCbzResult(
        val indexed: com.moyue.reader.core.comic.IndexedComicResult,
        val cbzUri: Uri?,
        val localFilePath: String,
        val replacedOriginal: Boolean,
    )

    private fun packScannedImagesToCbzInPlace(
        treeUri: Uri,
        title: String,
        images: List<ScannedFile>,
        folderDocId: String?,
        parentFolderDocId: String?,
        outputDir: File,
    ): PackedCbzResult {
        val cbzFileName = ComicCbzPacker.sanitizeCbzFileName(title)
        val entries = images.map { file ->
            CbzSourceEntry(
                entryName = file.name,
                openInputStream = { context.contentResolver.openInputStream(Uri.parse(file.uri)) },
            )
        }

        // Try writing directly into phone storage via SAF and replacing original loose images
        val inPlaceAttempt = runCatching {
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val destDirDocId = parentFolderDocId ?: folderDocId ?: treeDocId
            val destDirUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, destDirDocId)
            val deleteLeafFolderAfter = parentFolderDocId != null &&
                folderDocId != null &&
                folderDocId != treeDocId

            val createdCbzUri = DocumentsContract.createDocument(
                context.contentResolver,
                destDirUri,
                "application/octet-stream",
                cbzFileName,
            ) ?: throw SecurityException("无法在原文件夹创建 CBZ 文件")

            try {
                val outStream = context.contentResolver.openOutputStream(createdCbzUri, "w")
                    ?: throw IllegalStateException("无法写入新建的 CBZ 文件")
                outStream.use { out ->
                    ComicCbzPacker.packStreamsToCbz(entries, out)
                }

                // Verify the created CBZ is readable & valid before deleting any original files!
                val cbzSize = resolveFileSize(createdCbzUri)
                val indexed = ComicArchiveIndexer.indexUri(
                    context = context,
                    uri = createdCbzUri,
                    outputDir = outputDir,
                    format = BookFormat.CBZ,
                    fallbackTitle = title,
                    knownSizeBytes = cbzSize,
                )

                // Now safely delete original loose image files
                for (img in images) {
                    runCatching {
                        DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(img.uri))
                    }
                }
                // Remove the leaf folder if it is a subfolder and now empty
                if (deleteLeafFolderAfter && folderDocId != null) {
                    val isLeafEmpty = isSafDirectoryEmpty(treeUri, folderDocId)
                    if (isLeafEmpty) {
                        val leafDirUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, folderDocId)
                        runCatching {
                            DocumentsContract.deleteDocument(context.contentResolver, leafDirUri)
                        }
                    }
                }

                PackedCbzResult(
                    indexed = indexed,
                    cbzUri = createdCbzUri,
                    localFilePath = "",
                    replacedOriginal = true,
                )
            } catch (t: Throwable) {
                // Clean up broken partial CBZ if packing/verification failed; original images stay untouched
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, createdCbzUri) }
                throw t
            }
        }

        if (inPlaceAttempt.isSuccess) {
            return inPlaceAttempt.getOrThrow()
        }

        val err = inPlaceAttempt.exceptionOrNull()
        // If SAF provider denied write access (e.g., legacy read-only permission), fall back to app-private CBZ
        if (err is SecurityException || err is UnsupportedOperationException) {
            return packScannedImagesToLocalCbz(title, images, outputDir)
        }
        throw err ?: IllegalStateException("打包 CBZ 失败")
    }

    private fun packScannedImagesToLocalCbz(
        title: String,
        images: List<ScannedFile>,
        outputDir: File,
    ): PackedCbzResult {
        outputDir.mkdirs()
        val cbzFileName = ComicCbzPacker.sanitizeCbzFileName(title)
        val localCbz = File(outputDir, cbzFileName)
        val tmpCbz = File(outputDir, "$cbzFileName.tmp")
        val entries = images.map { file ->
            CbzSourceEntry(
                entryName = file.name,
                openInputStream = { context.contentResolver.openInputStream(Uri.parse(file.uri)) },
            )
        }
        try {
            tmpCbz.outputStream().use { out ->
                ComicCbzPacker.packStreamsToCbz(entries, out)
            }
            replaceFileAtomically(tmpCbz, localCbz)
            val indexed = ComicArchiveIndexer.indexFile(
                file = localCbz,
                outputDir = outputDir,
                format = BookFormat.CBZ,
                fallbackTitle = title,
            )
            return PackedCbzResult(
                indexed = indexed,
                cbzUri = null,
                localFilePath = localCbz.absolutePath,
                replacedOriginal = false,
            )
        } catch (t: Throwable) {
            tmpCbz.delete()
            throw t
        }
    }

    private fun writeBookToOutputStream(book: Book, outputStream: java.io.OutputStream) {
        if (book.format == BookFormat.COMIC_FOLDER) {
            val manifestFile = File(book.contentFilePath)
            if (!manifestFile.exists()) {
                throw IllegalStateException("找不到图集索引文件")
            }
            val manifest = ComicManifestStore.read(manifestFile)
            val entries = manifest.pages.map { page ->
                CbzSourceEntry(
                    entryName = page.displayName.ifBlank { "page_${page.index + 1}.jpg" },
                    openInputStream = { context.contentResolver.openInputStream(Uri.parse(page.locator)) },
                )
            }
            ComicCbzPacker.packStreamsToCbz(entries, outputStream)
            return
        }

        if (!book.sourceUri.isNullOrBlank()) {
            val uri = Uri.parse(book.sourceUri)
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("无法读取原文件，可能原文件已被移动或删除")
            input.use { it.copyTo(outputStream, 32 * 1024) }
            return
        }

        val sourceFile = File(book.sourceFilePath)
        val fallbackFile = if (book.format == BookFormat.TXT) File(book.contentFilePath) else null
        val fileToCopy = when {
            sourceFile.exists() && sourceFile.isFile -> sourceFile
            fallbackFile != null && fallbackFile.exists() && fallbackFile.isFile -> fallbackFile
            else -> throw IllegalStateException("找不到可导出的本地文件")
        }
        fileToCopy.inputStream().use { it.copyTo(outputStream, 32 * 1024) }
    }

    private fun isSafDirectoryEmpty(treeUri: Uri, dirDocId: String): Boolean {
        return runCatching {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirDocId)
            context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            )?.use { cursor ->
                !cursor.moveToFirst()
            } ?: false
        }.getOrDefault(false)
    }

    private fun takePersistableReadWritePermission(uri: Uri) {
        val readWrite = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, readWrite)
        }.onFailure {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
    }

    private fun cleanupStaleShareCache(shareRoot: File) {
        if (!shareRoot.exists()) return
        val cutoff = System.currentTimeMillis() - 30L * 60L * 1000L
        shareRoot.listFiles()?.forEach { child ->
            if (child.lastModified() < cutoff) {
                child.deleteRecursively()
            }
        }
    }

    private fun makeUniqueFileName(candidate: String, usedNames: Set<String>): String {
        if (candidate !in usedNames) return candidate
        val dot = candidate.lastIndexOf('.')
        val stem = if (dot > 0) candidate.substring(0, dot) else candidate
        val ext = if (dot > 0) candidate.substring(dot) else ""
        var counter = 2
        while (true) {
            val next = "${stem}_$counter$ext"
            if (next !in usedNames) return next
            counter++
        }
    }

    private fun scanDocumentTree(
        treeUri: Uri,
        fallbackRootName: String,
    ): ScannedDirectory {
        val fastResult = runCatching {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val rootName = queryDocumentDisplayName(rootDocUri)
                ?: DocumentFile.fromTreeUri(context, treeUri)?.name
                ?: fallbackRootName
            val visitedDocIds = HashSet<String>()

            fun scanByDocId(
                docId: String,
                parentDocId: String?,
                dirName: String,
                depth: Int,
            ): ScannedDirectory {
                if (depth > MAX_FOLDER_SCAN_DEPTH || !visitedDocIds.add(docId)) {
                    return ScannedDirectory(name = dirName, docId = docId, parentDocId = parentDocId)
                }
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
                val files = ArrayList<ScannedFile>()
                val subDirs = ArrayList<ScannedDirectory>()

                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                )
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (cursor.moveToNext()) {
                        if (idIdx < 0 || nameIdx < 0) continue
                        val childId = cursor.getString(idIdx) ?: continue
                        val childName = cursor.getString(nameIdx)?.trim() ?: continue
                        if (childName.isEmpty() || childName.startsWith(".") || childName == "__MACOSX") {
                            continue
                        }
                        val mimeType = if (mimeIdx >= 0 && !cursor.isNull(mimeIdx)) {
                            cursor.getString(mimeIdx)
                        } else {
                            null
                        }
                        val isDirectory = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
                        if (isDirectory) {
                            subDirs.add(scanByDocId(childId, docId, childName, depth + 1))
                        } else {
                            val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                                cursor.getLong(sizeIdx).coerceAtLeast(0L)
                            } else {
                                0L
                            }
                            val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                            files.add(
                                ScannedFile(
                                    name = childName,
                                    uri = childUri.toString(),
                                    sizeBytes = size,
                                ),
                            )
                        }
                    }
                }
                return ScannedDirectory(
                    name = dirName,
                    files = files,
                    subdirectories = subDirs,
                    docId = docId,
                    parentDocId = parentDocId,
                )
            }

            scanByDocId(rootDocId, null, rootName.trim().ifEmpty { fallbackRootName }, 0)
        }

        if (fastResult.isSuccess) {
            return fastResult.getOrThrow()
        }

        // Fallback via DocumentFile API
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalArgumentException("无法访问所选文件夹，请重新授权")
        val rootName = rootDoc.name?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackRootName

        fun scanDocFile(
            dir: DocumentFile,
            parentDocId: String?,
            dirName: String,
            depth: Int,
        ): ScannedDirectory {
            val currentDocId = runCatching { DocumentsContract.getDocumentId(dir.uri) }.getOrNull()
            if (depth > MAX_FOLDER_SCAN_DEPTH) {
                return ScannedDirectory(name = dirName, docId = currentDocId, parentDocId = parentDocId)
            }
            val files = ArrayList<ScannedFile>()
            val subDirs = ArrayList<ScannedDirectory>()
            for (child in dir.listFiles()) {
                val childName = child.name?.trim() ?: continue
                if (childName.isEmpty() || childName.startsWith(".") || childName == "__MACOSX") {
                    continue
                }
                if (child.isDirectory) {
                    subDirs.add(scanDocFile(child, currentDocId, childName, depth + 1))
                } else if (child.isFile) {
                    files.add(
                        ScannedFile(
                            name = childName,
                            uri = child.uri.toString(),
                            sizeBytes = child.length().coerceAtLeast(0L),
                        ),
                    )
                }
            }
            return ScannedDirectory(
                name = dirName,
                files = files,
                subdirectories = subDirs,
                docId = currentDocId,
                parentDocId = parentDocId,
            )
        }

        return scanDocFile(rootDoc, null, rootName, 0)
    }

    private fun queryDocumentDisplayName(docUri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        cursor.getString(idx)?.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun isUriComicEpub(uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                java.io.FileInputStream(pfd.fileDescriptor).channel.use { ch ->
                    ComicFormatDetector.isComicEpub(ch)
                }
            } ?: false
        }.getOrDefault(false)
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
        collectionId: String? = null,
        addedTime: Long = System.currentTimeMillis(),
        assumePersistablePermission: Boolean = false,
    ): Book {
        val bookId = UUID.randomUUID().toString()
        val bookDir = File(context.filesDir, "books/$bookId")
        val safeName = sanitizeFileName(displayName)
        val fallbackTitle = safeName.substringBeforeLast('.').ifBlank { safeName }

        try {
            bookDir.mkdirs()

            val hasPersistablePermission = if (assumePersistablePermission) {
                true
            } else {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                    true
                }.getOrDefault(false)
            }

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
                        collectionId = collectionId,
                        addedTime = addedTime,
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
                collectionId = collectionId,
                addedTime = addedTime,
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
        collectionId: String? = null,
        addedTime: Long = System.currentTimeMillis(),
    ): Book {
        val manifestFile = File(bookDir, ComicManifest.MANIFEST_FILE_NAME)
        ComicManifestStore.write(manifestFile, indexed.manifest)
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
            addedTime = addedTime,
            convertToSimplifiedOverride = null,
            customChapterRegex = null,
            collectionId = collectionId,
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
            cleanupPrivateBookFiles(bookId, book)
        }
    }

    private fun cleanupPrivateBookFiles(bookId: String, book: BookEntity?) {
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
        const val MAX_FOLDER_SCAN_DEPTH = 16
    }
}
