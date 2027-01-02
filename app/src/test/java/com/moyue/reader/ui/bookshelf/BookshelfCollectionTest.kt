package com.moyue.reader.ui.bookshelf

import android.content.SharedPreferences
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.moyue.reader.core.chinese.OpenCcChineseConverter
import com.moyue.reader.data.local.ReaderPreferencesStore
import com.moyue.reader.data.local.toDomain
import com.moyue.reader.data.local.toEntity
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.BookCollection
import com.moyue.reader.domain.model.BookFormat
import com.moyue.reader.domain.model.BookshelfLayoutMode
import com.moyue.reader.domain.model.ReaderSettings
import com.moyue.reader.domain.model.collectSubtreeCollectionIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookshelfCollectionTest {

    private val converter = OpenCcChineseConverter.instance

    private fun sampleBook(
        id: String,
        title: String,
        author: String = "佚名",
        addedTime: Long = 1_000L,
        lastReadTime: Long = 0L,
        collectionId: String? = null,
    ): Book = Book(
        id = id,
        title = title,
        author = author,
        format = BookFormat.TXT,
        sourceFilePath = "/tmp/$id.txt",
        contentFilePath = "/tmp/$id.content",
        addedTime = addedTime,
        lastReadTime = lastReadTime,
        collectionId = collectionId,
    )

    @Test
    fun `entity mappers preserve collectionId and BookCollection fields`() {
        val collection = BookCollection(
            id = "col-1",
            name = "武俠經典",
            createdAt = 100L,
            updatedAt = 200L,
        )
        val roundTrippedCollection = collection.toEntity().toDomain()
        assertEquals(collection, roundTrippedCollection)

        val bookWithCollection = sampleBook(
            id = "book-1",
            title = "劍影江湖",
            collectionId = "col-1",
        )
        val roundTrippedBook = bookWithCollection.toEntity().toDomain()
        assertEquals("col-1", roundTrippedBook.collectionId)

        val ungroupedBook = sampleBook(id = "book-2", title = "墨閱指南")
        assertNull(ungroupedBook.toEntity().toDomain().collectionId)
    }

    @Test
    fun `preferences store defaults to GRID layout mode and persists switches`() {
        val prefs = InMemorySharedPreferences()
        val store1 = ReaderPreferencesStore(prefs)
        assertEquals(BookshelfLayoutMode.GRID, store1.currentSettings.bookshelfLayoutMode)

        store1.setBookshelfLayoutMode(BookshelfLayoutMode.LIST)
        assertEquals(BookshelfLayoutMode.LIST, store1.currentSettings.bookshelfLayoutMode)

        val store2 = ReaderPreferencesStore(prefs)
        assertEquals(BookshelfLayoutMode.LIST, store2.currentSettings.bookshelfLayoutMode)
    }

    @Test
    fun `buildBookshelfUiState separates collections and ungrouped books and sorts by activity`() {
        val col1 = BookCollection(id = "col-1", name = "武俠合集", createdAt = 100L, updatedAt = 300L)
        val col2 = BookCollection(id = "col-2", name = "科幻書架", createdAt = 200L, updatedAt = 900L)

        val b1 = sampleBook(id = "b1", title = "天龍八部", addedTime = 150L, lastReadTime = 500L, collectionId = "col-1")
        val b2 = sampleBook(id = "b2", title = "笑傲江湖", addedTime = 160L, lastReadTime = 0L, collectionId = "col-1")
        val b3 = sampleBook(id = "b3", title = "三體", addedTime = 170L, lastReadTime = 0L, collectionId = "col-2")
        val b4 = sampleBook(id = "b4", title = "散落筆記", addedTime = 400L, lastReadTime = 700L, collectionId = null)

        val state = BookshelfViewModel.buildBookshelfUiState(
            allBooks = listOf(b1, b2, b3, b4),
            collections = listOf(col1, col2),
            settings = ReaderSettings(convertToSimplified = true, bookshelfLayoutMode = BookshelfLayoutMode.GRID),
            sortMode = BookshelfSortMode.RECENTLY_READ,
            query = "",
            isSearchActive = false,
            activeCollectionId = null,
            isImporting = false,
            importingMessage = "",
            chineseConverter = converter,
        )

        assertEquals(4, state.totalBookCount)
        assertEquals(1, state.ungroupedBooks.size)
        assertEquals("b4", state.ungroupedBooks.single().book.id)

        // col-2 (latestActivity=900) > b4 (lastRead=700) > col-1 (latestActivity=max(300, 500)=500)
        assertEquals(3, state.shelfEntries.size)
        assertEquals("collection_col-2", state.shelfEntries[0].key)
        assertEquals("book_b4", state.shelfEntries[1].key)
        assertEquals("collection_col-1", state.shelfEntries[2].key)

        val folder1 = state.shelfEntries[2] as BookshelfEntry.CollectionFolder
        assertEquals("武侠合集", folder1.displayName)
        assertEquals(listOf("b1", "b2"), folder1.books.map { it.book.id })
        assertEquals(500L, folder1.latestActivityTime)
    }

    @Test
    fun `search finds books inside collections and inside active collection exposes ungrouped books`() {
        val col = BookCollection(id = "col-1", name = "武俠經典", createdAt = 100L, updatedAt = 200L)
        val inCol = sampleBook(id = "b1", title = "劍影江湖", author = "墨客", collectionId = "col-1")
        val ungrouped = sampleBook(id = "b2", title = "墨閱指南", author = "墨閱團隊", collectionId = null)

        val searchingState = BookshelfViewModel.buildBookshelfUiState(
            allBooks = listOf(inCol, ungrouped),
            collections = listOf(col),
            settings = ReaderSettings(),
            sortMode = BookshelfSortMode.RECENTLY_READ,
            query = "剑影",
            isSearchActive = true,
            activeCollectionId = "col-1",
            isImporting = false,
            importingMessage = "",
            chineseConverter = converter,
        )

        assertEquals(1, searchingState.searchResults.size)
        assertEquals("b1", searchingState.searchResults.single().book.id)
        assertEquals("col-1", searchingState.activeCollection?.id)
        assertEquals(listOf("b1"), searchingState.activeCollectionBooks.map { it.book.id })
        assertEquals(listOf("b2"), searchingState.ungroupedBooks.map { it.book.id })
    }

    @Test
    fun `books referencing missing collection fallback gracefully to main shelf`() {
        val orphaned = sampleBook(id = "b1", title = "孤本", collectionId = "deleted-col")

        val state = BookshelfViewModel.buildBookshelfUiState(
            allBooks = listOf(orphaned),
            collections = emptyList(),
            settings = ReaderSettings(),
            sortMode = BookshelfSortMode.RECENTLY_READ,
            query = "",
            isSearchActive = false,
            activeCollectionId = "deleted-col",
            isImporting = false,
            importingMessage = "",
            chineseConverter = converter,
        )

        assertNull(state.activeCollection)
        assertTrue(state.activeCollectionBooks.isEmpty())
        assertEquals(1, state.ungroupedBooks.size)
        assertEquals(1, state.shelfEntries.size)
        assertEquals("book_b1", state.shelfEntries.single().key)
    }

    @Test
    fun `multi-level collections build tree entries, breadcrumbs, recursive counts, and path labels`() {
        val rootCol = BookCollection(
            id = "col-root",
            name = "日漫合集",
            createdAt = 100L,
            updatedAt = 100L,
            shelfType = com.moyue.reader.domain.model.BookshelfTab.COMIC.name,
            parentId = null,
        )
        val midCol = BookCollection(
            id = "col-mid",
            name = "进击的巨人",
            createdAt = 110L,
            updatedAt = 110L,
            shelfType = com.moyue.reader.domain.model.BookshelfTab.COMIC.name,
            parentId = "col-root",
        )
        val leafCol = BookCollection(
            id = "col-leaf",
            name = "第一卷",
            createdAt = 120L,
            updatedAt = 120L,
            shelfType = com.moyue.reader.domain.model.BookshelfTab.COMIC.name,
            parentId = "col-mid",
        )
        assertEquals("col-mid", leafCol.toEntity().toDomain().parentId)

        fun comic(id: String, title: String, colId: String?, added: Long) = Book(
            id = id,
            title = title,
            author = "本地图集",
            format = BookFormat.COMIC_FOLDER,
            sourceFilePath = "",
            contentFilePath = "/tmp/$id/manifest.json",
            totalChapters = 20,
            addedTime = added,
            collectionId = colId,
        )

        val c1 = comic("c1", "第1话", "col-leaf", 300L)
        val c2 = comic("c2", "第2话", "col-leaf", 290L)
        val c10 = comic("c10", "第10话", "col-mid", 280L)

        // 1. Root shelf shows only root collection with recursive count=3 and preview covers from descendants
        val rootState = BookshelfViewModel.buildBookshelfUiState(
            allBooks = listOf(c1, c2, c10),
            collections = listOf(rootCol, midCol, leafCol),
            settings = ReaderSettings(),
            sortMode = BookshelfSortMode.NAME,
            query = "",
            isSearchActive = false,
            activeCollectionId = null,
            isImporting = false,
            importingMessage = "",
            chineseConverter = converter,
            activeTab = com.moyue.reader.domain.model.BookshelfTab.COMIC,
        )
        assertEquals(1, rootState.shelfEntries.size)
        val rootFolder = rootState.shelfEntries.single() as BookshelfEntry.CollectionFolder
        assertEquals("col-root", rootFolder.collection.id)
        assertEquals(1, rootFolder.subCollectionCount)
        assertEquals(3, rootFolder.totalBookCount)
        assertEquals(3, rootFolder.previewBooks.size)
        assertEquals("日漫合集 / 进击的巨人 / 第一卷", rootState.collectionPathLabels["col-leaf"])
        assertEquals(setOf("col-mid", "col-leaf"), rootState.collectionDescendantIds["col-root"])
        assertEquals(listOf(0, 1, 2), rootState.collectionHierarchyOptions.map { it.depth })

        // 2. Inside midCol: breadcrumbs = [root, mid], entries = [leafCol, c10]
        val midState = BookshelfViewModel.buildBookshelfUiState(
            allBooks = listOf(c1, c2, c10),
            collections = listOf(rootCol, midCol, leafCol),
            settings = ReaderSettings(),
            sortMode = BookshelfSortMode.NAME,
            query = "",
            isSearchActive = false,
            activeCollectionId = "col-mid",
            isImporting = false,
            importingMessage = "",
            chineseConverter = converter,
            activeTab = com.moyue.reader.domain.model.BookshelfTab.COMIC,
        )
        assertEquals(listOf("col-root", "col-mid"), midState.collectionBreadcrumbs.map { it.id })
        assertEquals(1, midState.activeCollectionSubCollectionCount)
        assertEquals(3, midState.activeCollectionTotalBookCount)
        assertEquals(listOf("collection_col-leaf", "book_c10"), midState.activeCollectionEntries.map { it.key })

        // 3. Inside leafCol with NAME sort: natural ordering puts 第1话 before 第2话
        val leafState = BookshelfViewModel.buildBookshelfUiState(
            allBooks = listOf(c2, c1, c10),
            collections = listOf(rootCol, midCol, leafCol),
            settings = ReaderSettings(),
            sortMode = BookshelfSortMode.NAME,
            query = "",
            isSearchActive = false,
            activeCollectionId = "col-leaf",
            isImporting = false,
            importingMessage = "",
            chineseConverter = converter,
            activeTab = com.moyue.reader.domain.model.BookshelfTab.COMIC,
        )
        assertEquals(listOf("col-root", "col-mid", "col-leaf"), leafState.collectionBreadcrumbs.map { it.id })
        assertEquals(listOf("book_c1", "book_c2"), leafState.activeCollectionEntries.map { it.key })
    }

    @Test
    fun `cyclic or dangling parentId collections degrade safely to root without crashing`() {
        val colA = BookCollection(id = "a", name = "A", parentId = "b")
        val colB = BookCollection(id = "b", name = "B", parentId = "a")
        val colDangling = BookCollection(id = "c", name = "C", parentId = "missing")

        val state = BookshelfViewModel.buildBookshelfUiState(
            allBooks = emptyList(),
            collections = listOf(colA, colB, colDangling),
            settings = ReaderSettings(),
            sortMode = BookshelfSortMode.NAME,
            query = "",
            isSearchActive = false,
            activeCollectionId = "a",
            isImporting = false,
            importingMessage = "",
            chineseConverter = converter,
        )

        // All 3 should appear safely at root instead of disappearing or infinite looping
        assertEquals(3, state.shelfEntries.size)
        assertEquals(listOf("a"), state.collectionBreadcrumbs.map { it.id })
    }

    @Test
    fun `preferences store persists packComicFolderToCbz toggle defaulting to false`() {
        val prefs = InMemorySharedPreferences()
        val store1 = ReaderPreferencesStore(prefs)
        assertEquals(false, store1.currentSettings.packComicFolderToCbz)

        store1.setPackComicFolderToCbz(true)
        assertEquals(true, store1.currentSettings.packComicFolderToCbz)

        val store2 = ReaderPreferencesStore(prefs)
        assertEquals(true, store2.currentSettings.packComicFolderToCbz)
    }

    @Test
    fun `selection mode tracks valid selected books, comic folder count, and collection scopes`() {
        val rootCol = BookCollection(
            id = "col-root",
            name = "漫画大合集",
            shelfType = com.moyue.reader.domain.model.BookshelfTab.COMIC.name,
        )
        val subCol = BookCollection(
            id = "col-sub",
            name = "子系列",
            shelfType = com.moyue.reader.domain.model.BookshelfTab.COMIC.name,
            parentId = "col-root",
        )
        val folderComic = Book(
            id = "c-folder",
            title = "散图第1话",
            author = "本地图集",
            format = BookFormat.COMIC_FOLDER,
            sourceFilePath = "",
            contentFilePath = "/tmp/c1.json",
            collectionId = "col-sub",
        )
        val cbzComic = Book(
            id = "c-cbz",
            title = "已打包第2话",
            author = "本地漫画",
            format = BookFormat.CBZ,
            sourceFilePath = "",
            contentFilePath = "/tmp/c2.json",
            collectionId = null,
        )
        val novel = sampleBook(id = "n1", title = "小说")

        val state = BookshelfViewModel.buildBookshelfUiState(
            allBooks = listOf(folderComic, cbzComic, novel),
            collections = listOf(rootCol, subCol),
            settings = ReaderSettings(),
            sortMode = BookshelfSortMode.NAME,
            query = "",
            isSearchActive = false,
            activeCollectionId = "col-root",
            isImporting = false,
            importingMessage = "",
            chineseConverter = converter,
            activeTab = com.moyue.reader.domain.model.BookshelfTab.COMIC,
            isSelectionMode = true,
            selectedBookIds = setOf("c-folder", "c-cbz", "n1", "deleted-id"),
        )

        assertTrue(state.isSelectionMode)
        // Filters out novel from other tab and non-existent book IDs
        assertEquals(setOf("c-folder", "c-cbz"), state.selectedBookIds)
        assertEquals(1, state.selectedComicFolderCount)
        assertEquals(setOf("c-folder"), state.currentScopeBookIds)
        assertEquals(setOf("c-folder"), state.collectionAllBookIds["col-root"])
        assertEquals(1, state.collectionComicFolderCounts["col-root"])
    }

    @Test
    fun `collectSubtreeCollectionIds collects nested descendants and handles cycles safely`() {
        val root = BookCollection(id = "root", name = "总集", parentId = null)
        val childA = BookCollection(id = "child-a", name = "分卷A", parentId = "root")
        val childB = BookCollection(id = "child-b", name = "分卷B", parentId = "root")
        val grandChild = BookCollection(id = "grand", name = "番外", parentId = "child-a")
        val sibling = BookCollection(id = "sibling", name = "其他书集", parentId = null)
        val all = listOf(root, childA, childB, grandChild, sibling)

        assertEquals(setOf("root", "child-a", "child-b", "grand"), collectSubtreeCollectionIds("root", all))
        assertEquals(setOf("child-a", "grand"), collectSubtreeCollectionIds("child-a", all))
        assertEquals(setOf("sibling"), collectSubtreeCollectionIds("sibling", all))
        assertTrue(collectSubtreeCollectionIds("non-existent", all).isEmpty())

        // Cyclic collections must terminate without infinite loop
        val cycA = BookCollection(id = "cyc-a", name = "A", parentId = "cyc-b")
        val cycB = BookCollection(id = "cyc-b", name = "B", parentId = "cyc-a")
        assertEquals(setOf("cyc-a", "cyc-b"), collectSubtreeCollectionIds("cyc-a", listOf(cycA, cycB)))
    }

    @Test
    fun `drag target resolver validates book and collection drop rules and prevents cycles`() {
        val rootCol = BookCollection(id = "col-root", name = "总集", parentId = null)
        val subCol = BookCollection(id = "col-sub", name = "子集", parentId = "col-root")
        val otherCol = BookCollection(id = "col-other", name = "其他集", parentId = null)
        val descendants = mapOf(
            "col-root" to setOf("col-sub"),
            "col-sub" to emptySet(),
            "col-other" to emptySet(),
        )

        val ungroupedBook = DraggedShelfItem.BookItem(
            BookshelfBookItem(
                book = sampleBook(id = "b1", title = "散落书", collectionId = null),
                displayTitle = "散落书",
                displayAuthor = "佚名",
                effectiveSimplified = false,
            ),
        )
        val groupedBook = DraggedShelfItem.BookItem(
            BookshelfBookItem(
                book = sampleBook(id = "b2", title = "集内书", collectionId = "col-sub"),
                displayTitle = "集内书",
                displayAuthor = "佚名",
                effectiveSimplified = false,
            ),
        )
        val rootFolder = DraggedShelfItem.CollectionItem(
            BookshelfEntry.CollectionFolder(
                collection = rootCol,
                displayName = "总集",
                books = emptyList(),
                latestActivityTime = 100L,
            ),
        )
        val subFolder = DraggedShelfItem.CollectionItem(
            BookshelfEntry.CollectionFolder(
                collection = subCol,
                displayName = "子集",
                books = emptyList(),
                latestActivityTime = 100L,
            ),
        )

        // Book drop rules
        assertFalse(BookshelfDragTargetResolver.canDropInto(ungroupedBook, null, descendants))
        assertTrue(BookshelfDragTargetResolver.canDropInto(ungroupedBook, "col-root", descendants))
        assertTrue(BookshelfDragTargetResolver.canDropInto(groupedBook, null, descendants))
        assertTrue(BookshelfDragTargetResolver.canDropInto(groupedBook, "col-root", descendants))
        assertFalse(BookshelfDragTargetResolver.canDropInto(groupedBook, "col-sub", descendants))

        // Collection drop rules (self, current parent, and descendants are rejected)
        assertFalse(BookshelfDragTargetResolver.canDropInto(rootFolder, "col-root", descendants))
        assertFalse(BookshelfDragTargetResolver.canDropInto(rootFolder, "col-sub", descendants))
        assertFalse(BookshelfDragTargetResolver.canDropInto(rootFolder, null, descendants))
        assertTrue(BookshelfDragTargetResolver.canDropInto(rootFolder, "col-other", descendants))

        assertTrue(BookshelfDragTargetResolver.canDropInto(subFolder, null, descendants))
        assertFalse(BookshelfDragTargetResolver.canDropInto(subFolder, "col-root", descendants))
        assertTrue(BookshelfDragTargetResolver.canDropInto(subFolder, "col-other", descendants))

        // Hit-testing with BookshelfDragState
        val dragState = BookshelfDragState()
        dragState.registerDropTarget(
            CollectionDropTarget(
                key = "folder_col-root",
                targetCollectionId = "col-root",
                label = "总集",
                boundsInRoot = Rect(0f, 0f, 100f, 100f),
            ),
        )
        dragState.registerDropTarget(
            CollectionDropTarget(
                key = "folder_col-other",
                targetCollectionId = "col-other",
                label = "其他集",
                boundsInRoot = Rect(120f, 0f, 220f, 100f),
            ),
        )

        dragState.startDrag(rootFolder, Offset(50f, 50f), descendants)
        // Hovering over self yields null
        assertNull(dragState.hoveredTarget)
        // Moving into sibling target yields true and sets hoveredTarget
        assertTrue(dragState.updateDrag(Offset(150f, 50f), descendants))
        assertEquals("col-other", dragState.hoveredTarget?.targetCollectionId)
        // Staying in same target returns false (no redundant haptic)
        assertFalse(dragState.updateDrag(Offset(160f, 55f), descendants))
        // Dropping returns dragged item & target and resets state
        val result = dragState.endDrag()
        assertEquals("col-other", result?.second?.targetCollectionId)
        assertFalse(dragState.isDragging)
        assertNull(dragState.hoveredTarget)
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = LinkedHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(data)
        override fun getString(key: String?, defValue: String?): String? =
            (data[key] as? String) ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (data[key] as? Set<String>)?.toMutableSet() ?: defValues

        override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (data[key] as? Boolean) ?: defValue

        override fun contains(key: String?): Boolean = data.containsKey(key)

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply {
                if (key != null) pending[key] = value
            }

            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
                if (key != null) pending[key] = values?.toSet()
            }

            override fun putInt(key: String?, value: Int) = apply {
                if (key != null) pending[key] = value
            }

            override fun putLong(key: String?, value: Long) = apply {
                if (key != null) pending[key] = value
            }

            override fun putFloat(key: String?, value: Float) = apply {
                if (key != null) pending[key] = value
            }

            override fun putBoolean(key: String?, value: Boolean) = apply {
                if (key != null) pending[key] = value
            }

            override fun remove(key: String?) = apply {
                if (key != null) pending[key] = null
            }

            override fun clear() = apply { clearAll = true }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) data.clear()
                pending.forEach { (k, v) ->
                    if (v == null) data.remove(k) else data[k] = v
                }
            }
        }

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit
    }
}
