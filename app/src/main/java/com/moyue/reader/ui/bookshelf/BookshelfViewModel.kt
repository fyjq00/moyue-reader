package com.moyue.reader.ui.bookshelf

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.moyue.reader.core.chinese.ChineseConverter
import com.moyue.reader.core.comic.NaturalOrderComparator
import com.moyue.reader.data.SampleBooksImporter
import com.moyue.reader.data.local.ReaderPreferencesStore
import com.moyue.reader.domain.model.BatchExportResult
import com.moyue.reader.domain.model.BatchImportResult
import com.moyue.reader.domain.model.BatchPackCbzResult
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.BookCollection
import com.moyue.reader.domain.model.BookFormat
import com.moyue.reader.domain.model.BookshelfLayoutMode
import com.moyue.reader.domain.model.BookshelfTab
import com.moyue.reader.domain.model.PreparedSharePayload
import com.moyue.reader.domain.model.ReaderSettings
import com.moyue.reader.domain.model.collectSubtreeCollectionIds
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
    NAME("按名称"),
}

data class ImportProgressState(
    val isImporting: Boolean = false,
    val title: String = "正在导入…",
    val detail: String = "",
    val completedCount: Int = 0,
    val totalCount: Int = 0,
)

data class BookshelfBookItem(
    val book: Book,
    val displayTitle: String,
    val displayAuthor: String,
    val effectiveSimplified: Boolean,
)

data class CollectionHierarchyOption(
    val collection: BookCollection,
    val displayName: String,
    val pathLabel: String,
    val depth: Int,
    val totalBookCount: Int,
    val subCollectionCount: Int,
)

sealed interface BookshelfEntry {
    val key: String

    data class CollectionFolder(
        val collection: BookCollection,
        val displayName: String,
        val books: List<BookshelfBookItem>,
        val latestActivityTime: Long,
        val previewBooks: List<BookshelfBookItem> = books.take(4),
        val subCollectionCount: Int = 0,
        val totalBookCount: Int = books.size,
        val comicFolderBookCount: Int = books.count { it.book.format == BookFormat.COMIC_FOLDER },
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
    val collectionBreadcrumbs: List<BookCollection> = emptyList(),
    val activeCollectionEntries: List<BookshelfEntry> = emptyList(),
    val activeCollectionBooks: List<BookshelfBookItem> = emptyList(),
    val activeCollectionSubCollectionCount: Int = 0,
    val activeCollectionTotalBookCount: Int = 0,
    val ungroupedBooks: List<BookshelfBookItem> = emptyList(),
    val collections: List<BookCollection> = emptyList(),
    val collectionHierarchyOptions: List<CollectionHierarchyOption> = emptyList(),
    val collectionDisplayNames: Map<String, String> = emptyMap(),
    val collectionPathLabels: Map<String, String> = emptyMap(),
    val collectionBookCounts: Map<String, Int> = emptyMap(),
    val collectionAllBookIds: Map<String, Set<String>> = emptyMap(),
    val collectionComicFolderCounts: Map<String, Int> = emptyMap(),
    val collectionDescendantIds: Map<String, Set<String>> = emptyMap(),
    val totalBookCount: Int = 0,
    val novelCount: Int = 0,
    val comicCount: Int = 0,
    val sortMode: BookshelfSortMode = BookshelfSortMode.RECENTLY_READ,
    val layoutMode: BookshelfLayoutMode = BookshelfLayoutMode.GRID,
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val isSelectionMode: Boolean = false,
    val selectedBookIds: Set<String> = emptySet(),
    val selectedComicFolderCount: Int = 0,
    val currentScopeBookIds: Set<String> = emptySet(),
    val isImporting: Boolean = false,
    val importingMessage: String = "正在导入书籍…",
    val importProgress: ImportProgressState = ImportProgressState(),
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
    private val importProgressFlow = MutableStateFlow(ImportProgressState())
    private val selectionStateFlow = MutableStateFlow<Pair<Boolean, Set<String>>>(false to emptySet())

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val _shareEvents = MutableSharedFlow<PreparedSharePayload>(extraBufferCapacity = 4)
    val shareEvents: SharedFlow<PreparedSharePayload> = _shareEvents.asSharedFlow()

    val uiState: StateFlow<BookshelfUiState> = combine(
        bookRepository.observeBooks(),
        bookRepository.observeCollections(),
        preferencesStore.settings,
        activeTabFlow,
        sortModeFlow,
        searchQueryFlow,
        isSearchActiveFlow,
        activeCollectionIdFlow,
        importProgressFlow,
        selectionStateFlow,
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
        val importProgress = values[8] as ImportProgressState
        @Suppress("UNCHECKED_CAST")
        val selectionPair = values[9] as Pair<Boolean, Set<String>>

        buildBookshelfUiState(
            allBooks = allBooks,
            collections = collections,
            settings = settings,
            sortMode = sortMode,
            query = query,
            isSearchActive = isSearchActive,
            activeCollectionId = activeCollectionId,
            isImporting = importProgress.isImporting,
            importingMessage = importProgress.detail.ifBlank { importProgress.title },
            chineseConverter = chineseConverter,
            activeTab = activeTab,
            importProgress = importProgress,
            isSelectionMode = selectionPair.first,
            selectedBookIds = selectionPair.second,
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
        exitSelectionMode()
    }

    fun toggleSearchActive(active: Boolean) {
        isSearchActiveFlow.value = active
        if (!active) {
            searchQueryFlow.value = ""
        } else {
            exitSelectionMode()
        }
    }

    fun updateSearchQuery(query: String) {
        searchQueryFlow.value = query
    }

    fun setSortMode(mode: BookshelfSortMode) {
        sortModeFlow.value = mode
    }

    fun toggleSortMode() {
        sortModeFlow.value = when (sortModeFlow.value) {
            BookshelfSortMode.RECENTLY_READ -> BookshelfSortMode.RECENTLY_ADDED
            BookshelfSortMode.RECENTLY_ADDED -> BookshelfSortMode.NAME
            BookshelfSortMode.NAME -> BookshelfSortMode.RECENTLY_READ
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

    fun setPackComicFolderToCbz(enabled: Boolean) {
        preferencesStore.setPackComicFolderToCbz(enabled)
    }

    // ---- Multi-select mode ----

    fun enterSelectionMode(initialBookId: String? = null) {
        val initial = if (initialBookId != null) setOf(initialBookId) else emptySet()
        selectionStateFlow.value = true to initial
    }

    fun exitSelectionMode() {
        if (selectionStateFlow.value.first || selectionStateFlow.value.second.isNotEmpty()) {
            selectionStateFlow.value = false to emptySet()
        }
    }

    fun toggleBookSelection(bookId: String) {
        val (active, current) = selectionStateFlow.value
        val next = if (bookId in current) current - bookId else current + bookId
        selectionStateFlow.value = (active || next.isNotEmpty()) to next
    }

    fun toggleCollectionSelection(collectionId: String) {
        val colBookIds = uiState.value.collectionAllBookIds[collectionId].orEmpty()
        if (colBookIds.isEmpty()) {
            _events.tryEmit("该书集暂无可选择的书籍")
            return
        }
        val (_, current) = selectionStateFlow.value
        val allSelected = colBookIds.all { it in current }
        val next = if (allSelected) current - colBookIds else current + colBookIds
        selectionStateFlow.value = true to next
    }

    fun toggleSelectAllInCurrentScope() {
        val scopeIds = uiState.value.currentScopeBookIds
        if (scopeIds.isEmpty()) return
        val (_, current) = selectionStateFlow.value
        val allSelected = scopeIds.all { it in current }
        val next = if (allSelected) current - scopeIds else current + scopeIds
        selectionStateFlow.value = true to next
    }

    // ---- Collection navigation & management ----

    fun openCollection(collectionId: String) {
        activeCollectionIdFlow.value = collectionId
    }

    fun navigateUpCollection() {
        val current = uiState.value.activeCollection
        if (current == null) {
            activeCollectionIdFlow.value = null
            return
        }
        val breadcrumbs = uiState.value.collectionBreadcrumbs
        activeCollectionIdFlow.value = if (breadcrumbs.size >= 2) {
            breadcrumbs[breadcrumbs.size - 2].id
        } else {
            null
        }
    }

    fun closeCollection() {
        activeCollectionIdFlow.value = null
    }

    fun createCollection(
        name: String,
        initialBookId: String? = null,
        parentId: String? = null,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _events.tryEmit("书集名称不能为空")
            return
        }
        val shelfType = activeTabFlow.value.name
        viewModelScope.launch {
            runCatching {
                val created = bookRepository.createCollection(
                    name = trimmed,
                    shelfType = shelfType,
                    parentId = parentId,
                )
                if (initialBookId != null) {
                    bookRepository.moveBookToCollection(initialBookId, created.id)
                }
                created
            }.onSuccess { created ->
                val message = when {
                    initialBookId != null -> "已新建书集「${created.name}」并移入书籍"
                    parentId != null -> "已新建子书集「${created.name}」"
                    else -> "已新建书集「${created.name}」"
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

    fun moveCollectionToParent(collectionId: String, parentId: String?) {
        val state = uiState.value
        val sourceName = state.collectionDisplayNames[collectionId]
            ?: state.collections.firstOrNull { it.id == collectionId }?.name
        val targetName = parentId?.let { pid ->
            state.collectionDisplayNames[pid]
                ?: state.collections.firstOrNull { it.id == pid }?.name
        }
        viewModelScope.launch {
            runCatching {
                bookRepository.moveCollectionToParent(collectionId, parentId)
            }.onSuccess {
                val msg = when {
                    parentId == null && sourceName != null -> "已将「$sourceName」移回主书架"
                    parentId == null -> "已将书集移回主书架"
                    sourceName != null && targetName != null -> "已将「$sourceName」移入「$targetName」"
                    targetName != null -> "已移入「$targetName」"
                    else -> "已移入目标书集"
                }
                _events.tryEmit(msg)
            }.onFailure { error ->
                _events.tryEmit("移动书集失败：${error.message ?: "未知错误"}")
            }
        }
    }

    fun deleteCollection(collectionId: String) {
        val currentCollections = uiState.value.collections
        val targetParentId = currentCollections.firstOrNull { it.id == collectionId }?.parentId
        val hasValidParent = targetParentId != null && currentCollections.any { it.id == targetParentId }
        viewModelScope.launch {
            runCatching {
                bookRepository.deleteCollection(collectionId)
            }.onSuccess {
                if (activeCollectionIdFlow.value == collectionId) {
                    activeCollectionIdFlow.value = if (hasValidParent) targetParentId else null
                }
                val msg = if (hasValidParent) {
                    "已解散书集，内容已移回上级书集"
                } else {
                    "已解散书集，内容已回到主书架"
                }
                _events.tryEmit(msg)
            }.onFailure { error ->
                _events.tryEmit("解散书集失败：${error.message ?: "未知错误"}")
            }
        }
    }

    fun deleteCollectionWithContents(collectionId: String) {
        val state = uiState.value
        val currentCollections = state.collections
        val target = currentCollections.firstOrNull { it.id == collectionId }
        val targetName = state.collectionDisplayNames[collectionId] ?: target?.name ?: "书集"
        val subtreeIds = collectSubtreeCollectionIds(collectionId, currentCollections)
        val targetParentId = target?.parentId
        val hasValidParent = targetParentId != null &&
            targetParentId !in subtreeIds &&
            currentCollections.any { it.id == targetParentId }
        viewModelScope.launch {
            runCatching {
                bookRepository.deleteCollectionWithContents(collectionId)
            }.onSuccess { result ->
                if (activeCollectionIdFlow.value in subtreeIds) {
                    activeCollectionIdFlow.value = if (hasValidParent) targetParentId else null
                }
                if (selectionStateFlow.value.first) {
                    val deletedBookIds = state.collectionAllBookIds[collectionId].orEmpty()
                    if (deletedBookIds.isNotEmpty()) {
                        val remaining = selectionStateFlow.value.second - deletedBookIds
                        selectionStateFlow.value = selectionStateFlow.value.first to remaining
                    }
                }
                val subCount = (result.deletedCollectionCount - 1).coerceAtLeast(0)
                val msg = when {
                    subCount > 0 && result.deletedBookCount > 0 ->
                        "已删除书集「$targetName」（含 $subCount 个子书集、${result.deletedBookCount} 本书籍）"
                    result.deletedBookCount > 0 ->
                        "已删除书集「$targetName」及其中 ${result.deletedBookCount} 本书籍"
                    subCount > 0 ->
                        "已删除书集「$targetName」及 $subCount 个子书集"
                    else ->
                        "已删除书集「$targetName」"
                }
                _events.tryEmit(msg)
            }.onFailure { error ->
                _events.tryEmit("删除书集失败：${error.message ?: "未知错误"}")
            }
        }
    }

    fun moveBookToCollection(bookId: String, collectionId: String?) {
        val state = uiState.value
        val targetName = collectionId?.let { cid ->
            state.collectionDisplayNames[cid]
                ?: state.collections.firstOrNull { it.id == cid }?.name
        }
        viewModelScope.launch {
            runCatching {
                bookRepository.moveBookToCollection(bookId, collectionId)
            }.onSuccess {
                val msg = when {
                    collectionId == null -> "已移出书集，放回主书架"
                    targetName != null -> "已移入「$targetName」"
                    else -> "已移入书集"
                }
                _events.tryEmit(msg)
            }.onFailure { error ->
                _events.tryEmit("移动书籍失败：${error.message ?: "未知错误"}")
            }
        }
    }

    fun moveSelectedBooksToCollection(bookIds: List<String>, collectionId: String?) {
        val distinctIds = bookIds.distinct()
        if (distinctIds.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                bookRepository.moveBooksToCollection(distinctIds, collectionId)
            }.onSuccess {
                exitSelectionMode()
                val msg = if (collectionId == null) {
                    "已将 ${distinctIds.size} 本书移回主书架"
                } else {
                    "已将 ${distinctIds.size} 本书移入书集"
                }
                _events.tryEmit(msg)
            }.onFailure { error ->
                _events.tryEmit("批量移动失败：${error.message ?: "未知错误"}")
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

    // ---- Import / Pack CBZ / Export / Share / Batch Delete ----

    fun importBookUri(uri: Uri, targetCollectionId: String? = activeCollectionIdFlow.value) {
        importBookUris(listOf(uri), targetCollectionId)
    }

    fun importBookUris(
        uris: List<Uri>,
        targetCollectionId: String? = activeCollectionIdFlow.value,
    ) {
        if (uris.isEmpty() || importProgressFlow.value.isImporting) return
        viewModelScope.launch {
            val isBatch = uris.size > 1
            importProgressFlow.value = ImportProgressState(
                isImporting = true,
                title = if (isBatch) "正在批量导入（共 ${uris.size} 个文件）…" else "正在解析并导入…",
                detail = "",
                completedCount = 0,
                totalCount = uris.size,
            )
            runCatching {
                bookRepository.importBooks(
                    uris = uris,
                    targetCollectionId = targetCollectionId,
                    onProgress = { progress ->
                        importProgressFlow.value = ImportProgressState(
                            isImporting = true,
                            title = if (isBatch) "正在批量导入…" else "正在解析并导入…",
                            detail = progress.currentLabel,
                            completedCount = progress.completedCount,
                            totalCount = progress.totalCount,
                        )
                    },
                )
            }.onSuccess { result ->
                if (targetCollectionId == null && result.importedBooks.isNotEmpty()) {
                    val allComics = result.importedBooks.all { it.isComic }
                    val allNovels = result.importedBooks.all { !it.isComic }
                    if (allComics) activeTabFlow.value = BookshelfTab.COMIC
                    if (allNovels) activeTabFlow.value = BookshelfTab.NOVEL
                }
                _events.tryEmit(formatFileBatchResultMessage(result))
            }.onFailure { error ->
                _events.tryEmit("导入失败：${error.message ?: "无法解析所选文件"}")
            }
            importProgressFlow.value = ImportProgressState()
        }
    }

    fun importComicFolderUri(
        treeUri: Uri,
        targetParentCollectionId: String? = activeCollectionIdFlow.value,
        packToCbz: Boolean = preferencesStore.currentSettings.packComicFolderToCbz,
    ) {
        if (importProgressFlow.value.isImporting) return
        val parentForComic = if (activeTabFlow.value == BookshelfTab.COMIC) {
            targetParentCollectionId
        } else {
            null
        }
        viewModelScope.launch {
            importProgressFlow.value = ImportProgressState(
                isImporting = true,
                title = if (packToCbz) "正在扫描并打包为 CBZ…" else "正在导入本地漫画文件夹…",
                detail = "正在扫描文件夹结构…",
                completedCount = 0,
                totalCount = 0,
            )
            runCatching {
                bookRepository.importComicFolderBatch(
                    treeUri = treeUri,
                    targetParentCollectionId = parentForComic,
                    packToCbz = packToCbz,
                    onProgress = { progress ->
                        importProgressFlow.value = ImportProgressState(
                            isImporting = true,
                            title = when {
                                packToCbz -> "正在打包散图文件夹为 CBZ…"
                                progress.totalCount > 1 -> "正在批量导入漫画…"
                                else -> "正在导入漫画文件夹…"
                            },
                            detail = progress.currentLabel,
                            completedCount = progress.completedCount,
                            totalCount = progress.totalCount,
                        )
                    },
                )
            }.onSuccess { result ->
                activeTabFlow.value = BookshelfTab.COMIC
                _events.tryEmit(formatFolderBatchResultMessage(result, isComic = true))
            }.onFailure { error ->
                _events.tryEmit("导入文件夹失败：${error.message ?: "无法读取所选目录"}")
            }
            importProgressFlow.value = ImportProgressState()
        }
    }

    fun importNovelFolderUri(
        treeUri: Uri,
        targetParentCollectionId: String? = activeCollectionIdFlow.value,
    ) {
        if (importProgressFlow.value.isImporting) return
        val parentForNovel = if (activeTabFlow.value == BookshelfTab.NOVEL) {
            targetParentCollectionId
        } else {
            null
        }
        viewModelScope.launch {
            importProgressFlow.value = ImportProgressState(
                isImporting = true,
                title = "正在导入本地小说文件夹…",
                detail = "正在扫描文件夹结构…",
                completedCount = 0,
                totalCount = 0,
            )
            runCatching {
                bookRepository.importNovelFolderBatch(
                    treeUri = treeUri,
                    targetParentCollectionId = parentForNovel,
                    onProgress = { progress ->
                        importProgressFlow.value = ImportProgressState(
                            isImporting = true,
                            title = if (progress.totalCount > 1) "正在批量导入小说…" else "正在导入小说文件夹…",
                            detail = progress.currentLabel,
                            completedCount = progress.completedCount,
                            totalCount = progress.totalCount,
                        )
                    },
                )
            }.onSuccess { result ->
                activeTabFlow.value = BookshelfTab.NOVEL
                _events.tryEmit(formatFolderBatchResultMessage(result, isComic = false))
            }.onFailure { error ->
                _events.tryEmit("导入文件夹失败：${error.message ?: "无法读取所选目录"}")
            }
            importProgressFlow.value = ImportProgressState()
        }
    }

    fun packComicFoldersToCbz(bookIds: List<String>) {
        val distinctIds = bookIds.distinct()
        if (distinctIds.isEmpty() || importProgressFlow.value.isImporting) return
        viewModelScope.launch {
            importProgressFlow.value = ImportProgressState(
                isImporting = true,
                title = "正在将散图文件夹打包为 CBZ…",
                detail = "",
                completedCount = 0,
                totalCount = distinctIds.size,
            )
            runCatching {
                bookRepository.packComicFoldersToCbz(
                    bookIds = distinctIds,
                    onProgress = { progress ->
                        importProgressFlow.value = ImportProgressState(
                            isImporting = true,
                            title = "正在打包为 CBZ…",
                            detail = progress.currentLabel,
                            completedCount = progress.completedCount,
                            totalCount = progress.totalCount,
                        )
                    },
                )
            }.onSuccess { result ->
                exitSelectionMode()
                _events.tryEmit(formatPackCbzResultMessage(result))
            }.onFailure { error ->
                _events.tryEmit("打包 CBZ 失败：${error.message ?: "未知错误"}")
            }
            importProgressFlow.value = ImportProgressState()
        }
    }

    fun packCollectionComicFoldersToCbz(collectionId: String) {
        val bookIds = uiState.value.collectionAllBookIds[collectionId].orEmpty().toList()
        if (bookIds.isEmpty()) {
            _events.tryEmit("该书集内暂无可打包的散图文件夹")
            return
        }
        packComicFoldersToCbz(bookIds)
    }

    fun exportBooksToFolder(bookIds: List<String>, destTreeUri: Uri) {
        val distinctIds = bookIds.distinct()
        if (distinctIds.isEmpty() || importProgressFlow.value.isImporting) return
        viewModelScope.launch {
            importProgressFlow.value = ImportProgressState(
                isImporting = true,
                title = if (distinctIds.size > 1) "正在批量导出书籍…" else "正在导出书籍…",
                detail = "",
                completedCount = 0,
                totalCount = distinctIds.size,
            )
            runCatching {
                bookRepository.exportBooksToTree(
                    bookIds = distinctIds,
                    destTreeUri = destTreeUri,
                    onProgress = { progress ->
                        importProgressFlow.value = ImportProgressState(
                            isImporting = true,
                            title = if (distinctIds.size > 1) "正在批量导出书籍…" else "正在导出书籍…",
                            detail = progress.currentLabel,
                            completedCount = progress.completedCount,
                            totalCount = progress.totalCount,
                        )
                    },
                )
            }.onSuccess { result ->
                exitSelectionMode()
                _events.tryEmit(formatExportResultMessage(result))
            }.onFailure { error ->
                _events.tryEmit("导出失败：${error.message ?: "无法写入目标文件夹"}")
            }
            importProgressFlow.value = ImportProgressState()
        }
    }

    fun shareBooks(bookIds: List<String>) {
        val distinctIds = bookIds.distinct()
        if (distinctIds.isEmpty() || importProgressFlow.value.isImporting) return
        viewModelScope.launch {
            importProgressFlow.value = ImportProgressState(
                isImporting = true,
                title = "正在准备分享文件…",
                detail = "",
                completedCount = 0,
                totalCount = distinctIds.size,
            )
            runCatching {
                bookRepository.prepareBooksForShare(
                    bookIds = distinctIds,
                    onProgress = { progress ->
                        importProgressFlow.value = ImportProgressState(
                            isImporting = true,
                            title = "正在准备分享文件…",
                            detail = progress.currentLabel,
                            completedCount = progress.completedCount,
                            totalCount = progress.totalCount,
                        )
                    },
                )
            }.onSuccess { payload ->
                if (payload.uris.isEmpty()) {
                    _events.tryEmit("无法准备分享文件，请确认原文件仍可访问")
                } else {
                    exitSelectionMode()
                    if (payload.failedCount > 0) {
                        _events.tryEmit("已准备 ${payload.uris.size} 个文件分享（${payload.failedCount} 个失败）")
                    }
                    _shareEvents.tryEmit(payload)
                }
            }.onFailure { error ->
                _events.tryEmit("分享准备失败：${error.message ?: "未知错误"}")
            }
            importProgressFlow.value = ImportProgressState()
        }
    }

    fun deleteSelectedBooks(bookIds: List<String>) {
        val distinctIds = bookIds.distinct()
        if (distinctIds.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                bookRepository.deleteBooks(distinctIds)
            }.onSuccess { deleted ->
                exitSelectionMode()
                _events.tryEmit("已删除 $deleted 本书籍")
            }.onFailure { error ->
                _events.tryEmit("批量删除失败：${error.message ?: "未知错误"}")
            }
        }
    }

    fun importSampleBooks() {
        if (importProgressFlow.value.isImporting) return
        viewModelScope.launch {
            importProgressFlow.value = ImportProgressState(
                isImporting = true,
                title = "正在导入内置示例书籍…",
                detail = "",
            )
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
            importProgressFlow.value = ImportProgressState()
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

    private fun formatFileBatchResultMessage(result: BatchImportResult): String {
        if (result.importedCount == 0) {
            val firstErr = result.failedItems.firstOrNull()?.second ?: "无法解析所选文件"
            return if (result.failedCount > 1) {
                "批量导入失败（${result.failedCount} 个文件）：$firstErr"
            } else {
                "导入失败：$firstErr"
            }
        }
        if (result.importedCount == 1 && result.failedCount == 0) {
            val book = result.importedBooks.first()
            return if (book.isComic) {
                "已导入漫画《${book.title}》（共 ${book.totalChapters} 页）"
            } else {
                "已导入《${book.title}》（共 ${book.totalChapters} 章）"
            }
        }
        val base = "批量导入完成：成功导入 ${result.importedCount} 本"
        return if (result.failedCount > 0) {
            "$base，${result.failedCount} 个文件失败"
        } else {
            base
        }
    }

    private fun formatFolderBatchResultMessage(
        result: BatchImportResult,
        isComic: Boolean,
    ): String {
        val unit = if (isComic) "部漫画" else "本小说"
        if (result.importedCount == 0) {
            val firstErr = result.failedItems.firstOrNull()?.second ?: "未成功导入任何文件"
            return "导入失败：$firstErr"
        }
        if (result.importedCount == 1 && result.createdCollectionCount == 0 && result.failedCount == 0) {
            val book = result.importedBooks.first()
            return when {
                isComic && result.packedCbzCount > 0 ->
                    "已打包为 CBZ 并导入《${book.title}》（共 ${book.totalChapters} 页）"
                isComic ->
                    "已导入图集《${book.title}》（共 ${book.totalChapters} 页）"
                else ->
                    "已导入《${book.title}》（共 ${book.totalChapters} 章）"
            }
        }
        val parts = mutableListOf<String>()
        if (result.createdCollectionCount > 0) {
            parts.add("新建 ${result.createdCollectionCount} 个书集")
        }
        parts.add("导入 ${result.importedCount} $unit")
        if (result.packedCbzCount > 0) {
            parts.add("打包 ${result.packedCbzCount} 个 CBZ")
        }
        if (result.failedCount > 0) {
            parts.add("${result.failedCount} 项失败")
        }
        return "批量导入完成：${parts.joinToString("，")}"
    }

    private fun formatPackCbzResultMessage(result: BatchPackCbzResult): String {
        if (result.packedCount == 0) {
            val err = result.failedItems.firstOrNull()?.second ?: "所选项目中没有散图文件夹漫画"
            return "打包 CBZ 未执行：$err"
        }
        val parts = mutableListOf<String>()
        parts.add("已将 ${result.packedCount} 部散图漫画打包为 CBZ")
        when {
            result.replacedOriginalCount > 0 && result.localFallbackCount == 0 ->
                parts.add("原文件夹已同步替换")
            result.replacedOriginalCount > 0 && result.localFallbackCount > 0 ->
                parts.add("${result.replacedOriginalCount} 部已替换原文件，${result.localFallbackCount} 部因目录无写入权限已转存应用内")
            result.localFallbackCount > 0 ->
                parts.add("原目录无写入权限，已转存至应用内 CBZ")
        }
        if (result.failedCount > 0) {
            parts.add("${result.failedCount} 部失败")
        }
        return parts.joinToString("，")
    }

    private fun formatExportResultMessage(result: BatchExportResult): String {
        if (result.exportedCount == 0) {
            val err = result.failedItems.firstOrNull()?.second ?: "未能导出所选书籍"
            return "导出失败：$err"
        }
        val base = "导出完成：成功导出 ${result.exportedCount} 本书籍"
        return if (result.failedCount > 0) "$base，${result.failedCount} 本失败" else base
    }

    companion object {
        private data class CollectionAggregate(
            val totalBookCount: Int,
            val comicFolderBookCount: Int,
            val allBookIds: Set<String>,
            val previewBooks: List<BookshelfBookItem>,
            val latestActivityTime: Long,
            val latestAddedTime: Long,
            val descendantIds: Set<String>,
        )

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
            importProgress: ImportProgressState = ImportProgressState(
                isImporting = isImporting,
                title = importingMessage.ifEmpty { "正在导入书籍…" },
            ),
            isSelectionMode: Boolean = false,
            selectedBookIds: Set<String> = emptySet(),
        ): BookshelfUiState {
            val novelCount = allBooks.count { !it.isComic }
            val comicCount = allBooks.size - novelCount

            val tabBooks = allBooks.filter { book ->
                if (activeTab == BookshelfTab.COMIC) book.isComic else !book.isComic
            }
            val tabBookIds = tabBooks.mapTo(HashSet()) { it.id }
            val tabCollections = collections.filter { col ->
                col.shelfType == activeTab.name
            }
            val tabCollectionsById = tabCollections.associateBy { it.id }

            // Compute cycle-safe effective parentId for every collection in this tab
            val effectiveParentMap = HashMap<String, String?>(tabCollections.size)
            for (col in tabCollections) {
                val rawParent = col.parentId
                if (rawParent == null || rawParent !in tabCollectionsById || rawParent == col.id) {
                    effectiveParentMap[col.id] = null
                } else {
                    val visited = hashSetOf(col.id)
                    var cursor: String? = rawParent
                    var hasCycle = false
                    while (cursor != null) {
                        if (!visited.add(cursor)) {
                            hasCycle = true
                            break
                        }
                        val nextParent = tabCollectionsById[cursor]?.parentId
                        cursor = if (nextParent != null && nextParent in tabCollectionsById) nextParent else null
                    }
                    effectiveParentMap[col.id] = if (hasCycle) null else rawParent
                }
            }

            val childrenByParent = HashMap<String?, MutableList<BookCollection>>()
            for (col in tabCollections) {
                val effParent = effectiveParentMap[col.id]
                childrenByParent.getOrPut(effParent) { ArrayList() }.add(col)
            }

            val allBookItemsRaw = tabBooks.map { book ->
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

            val allBookItems = sortBookItems(allBookItemsRaw, sortMode)

            val validCollectionIds = tabCollectionsById.keys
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

            val collectionPathLabels = HashMap<String, String>(tabCollections.size)
            for (col in tabCollections) {
                val parts = ArrayList<String>()
                var cursor: String? = col.id
                val seen = HashSet<String>()
                while (cursor != null && seen.add(cursor)) {
                    parts.add(collectionDisplayNames[cursor] ?: tabCollectionsById[cursor]?.name.orEmpty())
                    cursor = effectiveParentMap[cursor]
                }
                parts.reverse()
                collectionPathLabels[col.id] = parts.joinToString(" / ")
            }

            val aggregates = HashMap<String, CollectionAggregate>(tabCollections.size)
            fun computeAggregate(colId: String): CollectionAggregate {
                aggregates[colId]?.let { return it }
                val col = tabCollectionsById[colId]!!
                val directBooks = booksByCollection[colId].orEmpty()
                val directChildren = childrenByParent[colId].orEmpty()

                var totalCount = directBooks.size
                var comicFolderCount = directBooks.count { it.book.format == BookFormat.COMIC_FOLDER }
                val allIds = LinkedHashSet<String>(directBooks.size)
                directBooks.forEach { allIds.add(it.book.id) }

                val previews = ArrayList<BookshelfBookItem>(4)
                for (b in directBooks) {
                    if (previews.size < 4) previews.add(b) else break
                }
                var latestActivity = maxOf(
                    col.updatedAt,
                    directBooks.maxOfOrNull { maxOf(it.book.lastReadTime, it.book.addedTime) } ?: 0L,
                )
                var latestAdded = maxOf(
                    col.createdAt,
                    col.updatedAt,
                    directBooks.maxOfOrNull { it.book.addedTime } ?: 0L,
                )
                val descendants = HashSet<String>()

                for (child in directChildren) {
                    descendants.add(child.id)
                    val childAgg = computeAggregate(child.id)
                    descendants.addAll(childAgg.descendantIds)
                    totalCount += childAgg.totalBookCount
                    comicFolderCount += childAgg.comicFolderBookCount
                    allIds.addAll(childAgg.allBookIds)
                    if (previews.size < 4) {
                        for (b in childAgg.previewBooks) {
                            if (previews.size < 4) previews.add(b) else break
                        }
                    }
                    latestActivity = maxOf(latestActivity, childAgg.latestActivityTime)
                    latestAdded = maxOf(latestAdded, childAgg.latestAddedTime)
                }

                return CollectionAggregate(
                    totalBookCount = totalCount,
                    comicFolderBookCount = comicFolderCount,
                    allBookIds = allIds,
                    previewBooks = previews,
                    latestActivityTime = latestActivity,
                    latestAddedTime = latestAdded,
                    descendantIds = descendants,
                ).also { aggregates[colId] = it }
            }

            for (col in tabCollections) {
                computeAggregate(col.id)
            }

            val collectionBookCounts = tabCollections.associate { col ->
                col.id to (aggregates[col.id]?.totalBookCount ?: 0)
            }
            val collectionAllBookIds = tabCollections.associate { col ->
                col.id to (aggregates[col.id]?.allBookIds ?: emptySet())
            }
            val collectionComicFolderCounts = tabCollections.associate { col ->
                col.id to (aggregates[col.id]?.comicFolderBookCount ?: 0)
            }
            val collectionDescendantIds = tabCollections.associate { col ->
                col.id to (aggregates[col.id]?.descendantIds ?: emptySet())
            }

            fun toFolderEntry(col: BookCollection): BookshelfEntry.CollectionFolder {
                val agg = aggregates[col.id]!!
                val directBooks = booksByCollection[col.id].orEmpty()
                val directSubCount = childrenByParent[col.id].orEmpty().size
                return BookshelfEntry.CollectionFolder(
                    collection = col,
                    displayName = collectionDisplayNames[col.id] ?: col.name,
                    books = directBooks,
                    latestActivityTime = agg.latestActivityTime,
                    previewBooks = agg.previewBooks,
                    subCollectionCount = directSubCount,
                    totalBookCount = agg.totalBookCount,
                    comicFolderBookCount = agg.comicFolderBookCount,
                )
            }

            fun sortEntries(entries: List<BookshelfEntry>): List<BookshelfEntry> {
                return when (sortMode) {
                    BookshelfSortMode.RECENTLY_READ -> entries.sortedByDescending { entry ->
                        when (entry) {
                            is BookshelfEntry.CollectionFolder -> entry.latestActivityTime
                            is BookshelfEntry.SingleBook -> {
                                val book = entry.item.book
                                if (book.lastReadTime > 0L) book.lastReadTime else book.addedTime
                            }
                        }
                    }
                    BookshelfSortMode.RECENTLY_ADDED -> entries.sortedByDescending { entry ->
                        when (entry) {
                            is BookshelfEntry.CollectionFolder ->
                                aggregates[entry.collection.id]?.latestAddedTime ?: entry.collection.createdAt
                            is BookshelfEntry.SingleBook -> entry.item.book.addedTime
                        }
                    }
                    BookshelfSortMode.NAME -> entries.sortedWith { a, b ->
                        val groupA = if (a is BookshelfEntry.CollectionFolder) 0 else 1
                        val groupB = if (b is BookshelfEntry.CollectionFolder) 0 else 1
                        if (groupA != groupB) {
                            groupA.compareTo(groupB)
                        } else {
                            val nameA = when (a) {
                                is BookshelfEntry.CollectionFolder -> a.displayName
                                is BookshelfEntry.SingleBook -> a.item.displayTitle
                            }
                            val nameB = when (b) {
                                is BookshelfEntry.CollectionFolder -> b.displayName
                                is BookshelfEntry.SingleBook -> b.item.displayTitle
                            }
                            NaturalOrderComparator.compare(nameA, nameB)
                        }
                    }
                }
            }

            val rootCollections = childrenByParent[null].orEmpty()
            val shelfEntries = sortEntries(
                rootCollections.map(::toFolderEntry) + ungroupedBooks.map { BookshelfEntry.SingleBook(it) },
            )

            val hierarchyOptions = ArrayList<CollectionHierarchyOption>(tabCollections.size)
            fun appendHierarchy(parentId: String?, depth: Int) {
                val kids = childrenByParent[parentId].orEmpty().sortedWith(
                    compareBy(NaturalOrderComparator) { collectionDisplayNames[it.id] ?: it.name },
                )
                for (kid in kids) {
                    val agg = aggregates[kid.id]!!
                    hierarchyOptions.add(
                        CollectionHierarchyOption(
                            collection = kid,
                            displayName = collectionDisplayNames[kid.id] ?: kid.name,
                            pathLabel = collectionPathLabels[kid.id] ?: kid.name,
                            depth = depth,
                            totalBookCount = agg.totalBookCount,
                            subCollectionCount = childrenByParent[kid.id].orEmpty().size,
                        ),
                    )
                    appendHierarchy(kid.id, depth + 1)
                }
            }
            appendHierarchy(null, 0)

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

            val activeCollection = activeCollectionId?.let { tabCollectionsById[it] }
            val activeCollectionDisplayName = activeCollection?.let {
                collectionDisplayNames[it.id] ?: it.name
            }.orEmpty()

            val collectionBreadcrumbs = if (activeCollection != null) {
                val chain = ArrayList<BookCollection>()
                var cursor: String? = activeCollection.id
                val seen = HashSet<String>()
                while (cursor != null && seen.add(cursor)) {
                    tabCollectionsById[cursor]?.let { chain.add(it) }
                    cursor = effectiveParentMap[cursor]
                }
                chain.reverse()
                chain
            } else {
                emptyList()
            }

            val activeCollectionBooks = activeCollection?.let {
                booksByCollection[it.id].orEmpty()
            }.orEmpty()
            val activeChildCollections = activeCollection?.let {
                childrenByParent[it.id].orEmpty()
            }.orEmpty()
            val activeCollectionEntries = if (activeCollection != null) {
                sortEntries(
                    activeChildCollections.map(::toFolderEntry) +
                        activeCollectionBooks.map { BookshelfEntry.SingleBook(it) },
                )
            } else {
                emptyList()
            }
            val activeCollectionTotalBookCount = activeCollection?.let {
                aggregates[it.id]?.totalBookCount ?: 0
            } ?: 0

            val validSelectedBookIds = if (isSelectionMode) {
                selectedBookIds.filterTo(LinkedHashSet()) { it in tabBookIds }
            } else {
                emptySet()
            }
            val selectedComicFolderCount = tabBooks.count {
                it.id in validSelectedBookIds && it.format == BookFormat.COMIC_FOLDER
            }
            val currentScopeBookIds = if (activeCollection != null) {
                collectionAllBookIds[activeCollection.id].orEmpty()
            } else {
                tabBookIds
            }

            return BookshelfUiState(
                activeTab = activeTab,
                shelfEntries = shelfEntries,
                searchResults = searchResults,
                activeCollection = activeCollection,
                activeCollectionDisplayName = activeCollectionDisplayName,
                collectionBreadcrumbs = collectionBreadcrumbs,
                activeCollectionEntries = activeCollectionEntries,
                activeCollectionBooks = activeCollectionBooks,
                activeCollectionSubCollectionCount = activeChildCollections.size,
                activeCollectionTotalBookCount = activeCollectionTotalBookCount,
                ungroupedBooks = ungroupedBooks,
                collections = tabCollections,
                collectionHierarchyOptions = hierarchyOptions,
                collectionDisplayNames = collectionDisplayNames,
                collectionPathLabels = collectionPathLabels,
                collectionBookCounts = collectionBookCounts,
                collectionAllBookIds = collectionAllBookIds,
                collectionComicFolderCounts = collectionComicFolderCounts,
                collectionDescendantIds = collectionDescendantIds,
                totalBookCount = tabBooks.size,
                novelCount = novelCount,
                comicCount = comicCount,
                sortMode = sortMode,
                layoutMode = settings.bookshelfLayoutMode,
                searchQuery = query,
                isSearchActive = isSearchActive,
                isSelectionMode = isSelectionMode,
                selectedBookIds = validSelectedBookIds,
                selectedComicFolderCount = selectedComicFolderCount,
                currentScopeBookIds = currentScopeBookIds,
                isImporting = isImporting,
                importingMessage = importingMessage.ifEmpty { "正在导入书籍…" },
                importProgress = importProgress,
                settings = settings,
            )
        }

        private fun sortBookItems(
            items: List<BookshelfBookItem>,
            sortMode: BookshelfSortMode,
        ): List<BookshelfBookItem> = when (sortMode) {
            BookshelfSortMode.RECENTLY_READ -> items.sortedByDescending { item ->
                val book = item.book
                if (book.lastReadTime > 0L) book.lastReadTime else book.addedTime
            }
            BookshelfSortMode.RECENTLY_ADDED -> items.sortedByDescending { it.book.addedTime }
            BookshelfSortMode.NAME -> items.sortedWith(
                compareBy(NaturalOrderComparator) { it.displayTitle },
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
