package com.moyue.reader.ui.bookshelf

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.moyue.reader.core.chinese.ChineseConverter
import com.moyue.reader.data.SampleBooksImporter
import com.moyue.reader.data.local.ReaderPreferencesStore
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.BookCollection
import com.moyue.reader.domain.model.BookshelfLayoutMode
import com.moyue.reader.domain.model.BookshelfTab
import com.moyue.reader.domain.model.ReaderSettings
import com.moyue.reader.domain.repository.BookRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class BookshelfSortMode(val label: String) {
    RECENTLY_READ("最近阅读"),
    RECENTLY_ADDED("最近添加"),
}

data class BookshelfBookItem(
    val book: Book,
    val displayTitle: String,
    val displayAuthor: String,
    val effectiveSimplified: Boolean,
)

sealed interface BookshelfEntry {
    val key: String

    data class CollectionFolder(
        val collection: BookCollection,
        val displayName: String,
        val books: List<BookshelfBookItem>,
        val latestActivityTime: Long,
    ) : BookshelfEntry {
        override val key: String get() = "collection_${collection.id}"
    }

    data class SingleBook(
        val item: BookshelfBookItem,
    ) : BookshelfEntry {
        override val key: String get() = "book_${item.book.id}"
    }
}

data class BookshelfUiState(
    val activeTab: BookshelfTab = BookshelfTab.NOVEL,
    val shelfEntries: List<BookshelfEntry> = emptyList(),
    val searchResults: List<BookshelfBookItem> = emptyList(),
    val activeCollection: BookCollection? = null,
    val activeCollectionDisplayName: String = "",
    val activeCollectionBooks: List<BookshelfBookItem> = emptyList(),
    val ungroupedBooks: List<BookshelfBookItem> = emptyList(),
    val collections: List<BookCollection> = emptyList(),
    val collectionDisplayNames: Map<String, String> = emptyMap(),
    val collectionBookCounts: Map<String, Int> = emptyMap(),
    val totalBookCount: Int = 0,
    val novelCount: Int = 0,
    val comicCount: Int = 0,
    val sortMode: BookshelfSortMode = BookshelfSortMode.RECENTLY_READ,
    val layoutMode: BookshelfLayoutMode = BookshelfLayoutMode.GRID,
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val isImporting: Boolean = false,
    val importingMessage: String = "正在导入书籍…",
    val settings: ReaderSettings = ReaderSettings(),
)

class BookshelfViewModel(
    private val bookRepository: BookRepository,
    private val preferencesStore: ReaderPreferencesStore,
    private val chineseConverter: ChineseConverter,
    private val sampleBooksImporter: SampleBooksImporter,
) : ViewModel() {

    private val activeTabFlow = MutableStateFlow(BookshelfTab.NOVEL)
    private val sortModeFlow = MutableStateFlow(BookshelfSortMode.RECENTLY_READ)
    private val searchQueryFlow = MutableStateFlow("")
    private val isSearchActiveFlow = MutableStateFlow(false)
    private val activeCollectionIdFlow = MutableStateFlow<String?>(null)
    private val importingStateFlow = MutableStateFlow<Pair<Boolean, String>>(false to "")

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val uiState: StateFlow<BookshelfUiState> = combine(
        bookRepository.observeBooks(),
        bookRepository.observeCollections(),
        preferencesStore.settings,
        activeTabFlow,
        sortModeFlow,
        searchQueryFlow,
        isSearchActiveFlow,
        activeCollectionIdFlow,
        importingStateFlow,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val allBooks = values[0] as List<Book>
        @Suppress("UNCHECKED_CAST")
        val collections = values[1] as List<BookCollection>
        val settings = values[2] as ReaderSettings
        val activeTab = values[3] as BookshelfTab
        val sortMode = values[4] as BookshelfSortMode
        val query = values[5] as String
        val isSearchActive = values[6] as Boolean
        val activeCollectionId = values[7] as String?
        @Suppress("UNCHECKED_CAST")
        val importingPair = values[8] as Pair<Boolean, String>

        buildBookshelfUiState(
            allBooks = allBooks,
            collections = collections,
            settings = settings,
            sortMode = sortMode,
            query = query,
            isSearchActive = isSearchActive,
            activeCollectionId = activeCollectionId,
            isImporting = importingPair.first,
            importingMessage = importingPair.second,
            chineseConverter = chineseConverter,
            activeTab = activeTab,
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BookshelfUiState(
            layoutMode = preferencesStore.currentSettings.bookshelfLayoutMode,
            settings = preferencesStore.currentSettings,
        ),
    )

    fun selectTab(tab: BookshelfTab) {
        if (activeTabFlow.value == tab) return
        activeTabFlow.value = tab
        activeCollectionIdFlow.value = null
        isSearchActiveFlow.value = false
        searchQueryFlow.value = ""
    }

    fun toggleSearchActive(active: Boolean) {
        isSearchActiveFlow.value = active
        if (!active) {
            searchQueryFlow.value = ""
        }
    }

    fun updateSearchQuery(query: String) {
        searchQueryFlow.value = query
    }

    fun setSortMode(mode: BookshelfSortMode) {
        sortModeFlow.value = mode
    }

    fun toggleSortMode() {
        sortModeFlow.value = if (sortModeFlow.value == BookshelfSortMode.RECENTLY_READ) {
            BookshelfSortMode.RECENTLY_ADDED
        } else {
            BookshelfSortMode.RECENTLY_READ
        }
    }

    fun toggleLayoutMode() {
        val current = preferencesStore.currentSettings.bookshelfLayoutMode
        val next = if (current == BookshelfLayoutMode.GRID) {
            BookshelfLayoutMode.LIST
        } else {
            BookshelfLayoutMode.GRID
        }
        preferencesStore.setBookshelfLayoutMode(next)
    }

    fun openCollection(collectionId: String) {
        activeCollectionIdFlow.value = collectionId
    }

    fun closeCollection() {
        activeCollectionIdFlow.value = null
    }

    fun createCollection(name: String, initialBookId: String? = null) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _events.tryEmit("书集名称不能为空")
            return
        }
        val shelfType = activeTabFlow.value.name
        viewModelScope.launch {
            runCatching {
                val created = bookRepository.createCollection(trimmed, shelfType)
                if (initialBookId != null) {
                    bookRepository.moveBookToCollection(initialBookId, created.id)
                }
                created
            }.onSuccess { created ->
                val message = if (initialBookId != null) {
                    "已新建书集「${created.name}」并移入书籍"
                } else {
                    "已新建书集「${created.name}」"
                }
                _events.tryEmit(message)
            }.onFailure { error ->
                _events.tryEmit("新建书集失败：${error.message ?: "未知错误"}")
            }
        }
    }

    fun renameCollection(collectionId: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            _events.tryEmit("书集名称不能为空")
            return
        }
        viewModelScope.launch {
            runCatching {
                bookRepository.renameCollection(collectionId, trimmed)
            }.onSuccess {
                _events.tryEmit("已重命名为「$trimmed」")
            }.onFailure { error ->
                _events.tryEmit("重命名失败：${error.message ?: "未知错误"}")
            }
        }
    }

    fun deleteCollection(collectionId: String) {
        viewModelScope.launch {
            runCatching {
                bookRepository.deleteCollection(collectionId)
            }.onSuccess {
                if (activeCollectionIdFlow.value == collectionId) {
                    activeCollectionIdFlow.value = null
                }
                _events.tryEmit("已解散书集，书籍已回到主书架")
            }.onFailure { error ->
                _events.tryEmit("解散书集失败：${error.message ?: "未知错误"}")
            }
        }
    }

    fun moveBookToCollection(bookId: String, collectionId: String?) {
        viewModelScope.launch {
            runCatching {
                bookRepository.moveBookToCollection(bookId, collectionId)
            }.onSuccess {
                val msg = if (collectionId == null) {
                    "已移出书集，放回主书架"
                } else {
                    "已移入书集"
                }
                _events.tryEmit(msg)
            }.onFailure { error ->
                _events.tryEmit("移动书籍失败：${error.message ?: "未知错误"}")
            }
        }
    }

    fun addBooksToActiveCollection(bookIds: List<String>) {
        val targetCollectionId = activeCollectionIdFlow.value ?: return
        addBooksToCollection(targetCollectionId, bookIds)
    }

    fun addBooksToCollection(collectionId: String, bookIds: List<String>) {
        val distinctIds = bookIds.distinct()
        if (distinctIds.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                bookRepository.moveBooksToCollection(distinctIds, collectionId)
            }.onSuccess {
                _events.tryEmit("已添加 ${distinctIds.size} 本书到书集")
            }.onFailure { error ->
                _events.tryEmit("添加书籍失败：${error.message ?: "未知错误"}")
            }
        }
    }

    fun importBookUri(uri: Uri) {
        if (importingStateFlow.value.first) return
        viewModelScope.launch {
            importingStateFlow.value = true to "正在解析并导入…"
            runCatching {
                bookRepository.importBook(uri)
            }.onSuccess { imported ->
                if (imported.isComic) {
                    activeTabFlow.value = BookshelfTab.COMIC
                    _events.tryEmit("已导入漫画《${imported.title}》（共 ${imported.totalChapters} 页）")
                } else {
                    activeTabFlow.value = BookshelfTab.NOVEL
                    _events.tryEmit("已导入《${imported.title}》（共 ${imported.totalChapters} 章）")
                }
            }.onFailure { error ->
                _events.tryEmit("导入失败：${error.message ?: "无法解析该文件"}")
            }
            importingStateFlow.value = false to ""
        }
    }

    fun importComicFolderUri(treeUri: Uri) {
        if (importingStateFlow.value.first) return
        viewModelScope.launch {
            importingStateFlow.value = true to "正在扫描本地漫画文件夹…"
            runCatching {
                bookRepository.importComicFolder(treeUri)
            }.onSuccess { imported ->
                activeTabFlow.value = BookshelfTab.COMIC
                _events.tryEmit("已导入图集《${imported.title}》（共 ${imported.totalChapters} 页）")
            }.onFailure { error ->
                _events.tryEmit("导入文件夹失败：${error.message ?: "无法读取所选目录"}")
            }
            importingStateFlow.value = false to ""
        }
    }

    fun importSampleBooks() {
        if (importingStateFlow.value.first) return
        viewModelScope.launch {
            importingStateFlow.value = true to "正在导入内置示例书籍…"
            runCatching {
                sampleBooksImporter.importBundledSamples()
            }.onSuccess { result ->
                val msg = when {
                    result.importedBooks.isNotEmpty() -> {
                        val names = result.importedBooks.joinToString("、") { "《${it.title}》" }
                        "已导入示例书籍：$names"
                    }
                    result.skippedCount > 0 -> "内置示例书籍已在书架中"
                    else -> "未找到示例书籍资源"
                }
                _events.tryEmit(msg)
            }.onFailure { error ->
                _events.tryEmit("导入示例失败：${error.message ?: "未知错误"}")
            }
            importingStateFlow.value = false to ""
        }
    }

    fun setBookSimplifiedOverride(bookId: String, override: Boolean?) {
        viewModelScope.launch {
            bookRepository.toggleBookSimplifiedOverride(bookId, override)
        }
    }

    fun setGlobalConvertToSimplified(enabled: Boolean) {
        preferencesStore.setConvertToSimplified(enabled)
    }

    fun setGlobalCrossScriptSearch(enabled: Boolean) {
        preferencesStore.setCrossScriptSearch(enabled)
    }

    fun deleteBook(book: Book) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                bookRepository.deleteBook(book.id)
            }
            _events.tryEmit("已删除《${book.title}》")
        }
    }

    fun updateBookMetadata(bookId: String, newTitle: String, newAuthor: String) {
        val cleanTitle = newTitle.trim()
        if (cleanTitle.isEmpty()) {
            _events.tryEmit("书名不能为空")
            return
        }
        val cleanAuthor = newAuthor.trim().ifEmpty { "未知作者" }
        viewModelScope.launch {
            runCatching {
                bookRepository.updateBookMetadata(bookId, cleanTitle, cleanAuthor)
            }.onSuccess {
                _events.tryEmit("已更新为《$cleanTitle》· $cleanAuthor")
            }.onFailure { error ->
                _events.tryEmit("修改失败：${error.message ?: "未知错误"}")
            }
        }
    }

    fun createTxtBook(
        title: String,
        author: String,
        initialChapterTitle: String,
        initialBody: String,
        onCreated: ((Book) -> Unit)? = null,
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            _events.tryEmit("书名不能为空")
            return
        }
        viewModelScope.launch {
            runCatching {
                bookRepository.createTxtBook(
                    title = cleanTitle,
                    author = author,
                    initialChapterTitle = initialChapterTitle,
                    initialBody = initialBody,
                )
            }.onSuccess { created ->
                activeTabFlow.value = BookshelfTab.NOVEL
                _events.tryEmit("已创建 TXT 书籍《${created.title}》")
                onCreated?.invoke(created)
            }.onFailure { error ->
                _events.tryEmit("创建 TXT 失败：${error.message ?: "未知错误"}")
            }
        }
    }

    companion object {
        internal fun buildBookshelfUiState(
            allBooks: List<Book>,
            collections: List<BookCollection>,
            settings: ReaderSettings,
            sortMode: BookshelfSortMode,
            query: String,
            isSearchActive: Boolean,
            activeCollectionId: String?,
            isImporting: Boolean,
            importingMessage: String,
            chineseConverter: ChineseConverter,
            activeTab: BookshelfTab = BookshelfTab.NOVEL,
        ): BookshelfUiState {
            val novelCount = allBooks.count { !it.isComic }
            val comicCount = allBooks.size - novelCount

            val tabBooks = allBooks.filter { book ->
                if (activeTab == BookshelfTab.COMIC) book.isComic else !book.isComic
            }
            val tabCollections = collections.filter { col ->
                col.shelfType == activeTab.name
            }

            val sortedBooks = when (sortMode) {
                BookshelfSortMode.RECENTLY_READ -> tabBooks.sortedByDescending { book ->
                    if (book.lastReadTime > 0L) book.lastReadTime else book.addedTime
                }
                BookshelfSortMode.RECENTLY_ADDED -> tabBooks.sortedByDescending { it.addedTime }
            }

            val allBookItems = sortedBooks.map { book ->
                val effectiveSimplified = if (book.isComic) {
                    false
                } else {
                    book.convertToSimplifiedOverride ?: settings.convertToSimplified
                }
                val displayTitle = if (effectiveSimplified) {
                    chineseConverter.toSimplified(book.title)
                } else {
                    book.title
                }
                val displayAuthor = if (effectiveSimplified) {
                    chineseConverter.toSimplified(book.author)
                } else {
                    book.author
                }
                BookshelfBookItem(
                    book = book,
                    displayTitle = displayTitle,
                    displayAuthor = displayAuthor,
                    effectiveSimplified = effectiveSimplified,
                )
            }

            val validCollectionIds = tabCollections.mapTo(HashSet()) { it.id }
            val booksByCollection = allBookItems
                .filter { item ->
                    val colId = item.book.collectionId
                    colId != null && colId in validCollectionIds
                }
                .groupBy { it.book.collectionId!! }

            val ungroupedBooks = allBookItems.filter { item ->
                val colId = item.book.collectionId
                colId == null || colId !in validCollectionIds
            }

            val collectionDisplayNames = tabCollections.associate { col ->
                val displayName = if (activeTab == BookshelfTab.NOVEL && settings.convertToSimplified) {
                    chineseConverter.toSimplified(col.name)
                } else {
                    col.name
                }
                col.id to displayName
            }

            val collectionBookCounts = tabCollections.associate { col ->
                col.id to booksByCollection[col.id].orEmpty().size
            }

            val collectionEntries = tabCollections.map { col ->
                val colBooks = booksByCollection[col.id].orEmpty()
                val latestActivityTime = maxOf(
                    col.updatedAt,
                    colBooks.maxOfOrNull { maxOf(it.book.lastReadTime, it.book.addedTime) } ?: 0L,
                )
                BookshelfEntry.CollectionFolder(
                    collection = col,
                    displayName = collectionDisplayNames[col.id] ?: col.name,
                    books = colBooks,
                    latestActivityTime = latestActivityTime,
                )
            }

            val singleBookEntries = ungroupedBooks.map { BookshelfEntry.SingleBook(it) }

            val shelfEntries = (collectionEntries + singleBookEntries).sortedByDescending { entry ->
                when (sortMode) {
                    BookshelfSortMode.RECENTLY_READ -> when (entry) {
                        is BookshelfEntry.CollectionFolder -> entry.latestActivityTime
                        is BookshelfEntry.SingleBook -> {
                            val book = entry.item.book
                            if (book.lastReadTime > 0L) book.lastReadTime else book.addedTime
                        }
                    }
                    BookshelfSortMode.RECENTLY_ADDED -> when (entry) {
                        is BookshelfEntry.CollectionFolder -> maxOf(
                            entry.collection.createdAt,
                            entry.collection.updatedAt,
                            entry.books.maxOfOrNull { it.book.addedTime } ?: 0L,
                        )
                        is BookshelfEntry.SingleBook -> entry.item.book.addedTime
                    }
                }
            }

            val normalizedQuery = query.trim().let {
                if (it.isEmpty()) "" else chineseConverter.toSimplified(it).lowercase()
            }

            val searchResults = if (normalizedQuery.isNotEmpty()) {
                allBookItems.filter { item ->
                    val titleSimp = chineseConverter.toSimplified(item.book.title).lowercase()
                    val authorSimp = chineseConverter.toSimplified(item.book.author).lowercase()
                    titleSimp.contains(normalizedQuery) || authorSimp.contains(normalizedQuery)
                }
            } else {
                emptyList()
            }

            val activeCollection = activeCollectionId?.let { id ->
                tabCollections.firstOrNull { it.id == id }
            }
            val activeCollectionDisplayName = activeCollection?.let {
                collectionDisplayNames[it.id] ?: it.name
            }.orEmpty()
            val activeCollectionBooks = activeCollection?.let {
                booksByCollection[it.id].orEmpty()
            }.orEmpty()

            return BookshelfUiState(
                activeTab = activeTab,
                shelfEntries = shelfEntries,
                searchResults = searchResults,
                activeCollection = activeCollection,
                activeCollectionDisplayName = activeCollectionDisplayName,
                activeCollectionBooks = activeCollectionBooks,
                ungroupedBooks = ungroupedBooks,
                collections = tabCollections,
                collectionDisplayNames = collectionDisplayNames,
                collectionBookCounts = collectionBookCounts,
                totalBookCount = tabBooks.size,
                novelCount = novelCount,
                comicCount = comicCount,
                sortMode = sortMode,
                layoutMode = settings.bookshelfLayoutMode,
                searchQuery = query,
                isSearchActive = isSearchActive,
                isImporting = isImporting,
                importingMessage = importingMessage.ifEmpty { "正在导入书籍…" },
                settings = settings,
            )
        }

        fun factory(
            bookRepository: BookRepository,
            preferencesStore: ReaderPreferencesStore,
            chineseConverter: ChineseConverter,
            sampleBooksImporter: SampleBooksImporter,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return BookshelfViewModel(
                    bookRepository = bookRepository,
                    preferencesStore = preferencesStore,
                    chineseConverter = chineseConverter,
                    sampleBooksImporter = sampleBooksImporter,
                ) as T
            }
        }
    }
}
