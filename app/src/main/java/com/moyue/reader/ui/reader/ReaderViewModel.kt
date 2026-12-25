package com.moyue.reader.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.moyue.reader.core.chinese.ChineseConverter
import com.moyue.reader.core.parser.EpubImageMarkup
import com.moyue.reader.data.local.ReaderPreferencesStore
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.BookFormat
import com.moyue.reader.domain.model.Bookmark
import com.moyue.reader.domain.model.Chapter
import com.moyue.reader.domain.model.ReaderSettings
import com.moyue.reader.domain.model.ReaderTheme
import com.moyue.reader.domain.model.ReadingMode
import com.moyue.reader.domain.repository.BookRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

data class ParagraphItem(
    val index: Int,
    val startCharOffset: Int,
    val endCharOffset: Int,
    val text: String,
    val imageRef: EpubImageMarkup.InlineImageRef? = null,
)

data class DisplayChapterTocItem(
    val chapter: Chapter,
    val displayTitle: String,
    val displayVolumeTitle: String? = null,
)

data class PendingScrollRequest(
    val nonce: Long,
    val chapterIndex: Int,
    val charOffset: Int,
    val landOnLastPage: Boolean = false,
)

data class PrefetchedChapterPreview(
    val chapterIndex: Int,
    val chapterTitle: String,
    val bodyParagraphs: List<ParagraphItem>,
    val chapterCharCount: Int,
)

data class LoadedScrollChapter(
    val chapterIndex: Int,
    val rawTitle: String,
    val displayTitle: String,
    val globalCharStart: Long,
    val charCount: Int,
    val bodyParagraphs: List<ParagraphItem>,
    val headerEndCharOffset: Int,
)

data class ScrollPrependAdjustment(
    val nonce: Long,
    val addedChapterIndex: Int,
    val addedItemCount: Int,
)

data class ReaderUiState(
    val book: Book? = null,
    val chapters: List<DisplayChapterTocItem> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
    val settings: ReaderSettings = ReaderSettings(),
    val currentChapterIndex: Int = 0,
    val currentCharOffset: Int = 0,
    val currentChapterGlobalCharStart: Long = 0L,
    val currentChapterCharCount: Int = 0,
    val totalBookCharCount: Long = 0L,
    val rawChapterTitle: String = "",
    val displayChapterTitle: String = "",
    val bodyParagraphs: List<ParagraphItem> = emptyList(),
    val headerEndCharOffset: Int = 0,
    val scrollChapters: List<LoadedScrollChapter> = emptyList(),
    val scrollPrependEvent: ScrollPrependAdjustment? = null,
    val activeHighlightKeyword: String? = null,
    val pendingScroll: PendingScrollRequest? = null,
    val prefetchedPrevChapter: PrefetchedChapterPreview? = null,
    val prefetchedNextChapter: PrefetchedChapterPreview? = null,
    val returnProgress: ReturnProgressSnapshot? = null,
    val effectiveSimplified: Boolean = false,
    val isInitialLoading: Boolean = true,
    val isChapterLoading: Boolean = false,
    val isReparsing: Boolean = false,
    val errorMessage: String? = null,
)

class ReaderViewModel(
    private val bookId: String,
    private val initialChapterArg: Int,
    private val initialOffsetArg: Int,
    private val initialHighlightArg: String?,
    private val bookRepository: BookRepository,
    private val preferencesStore: ReaderPreferencesStore,
    private val chineseConverter: ChineseConverter,
    private val applicationScope: CoroutineScope,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ReaderUiState(
            settings = preferencesStore.currentSettings,
            activeHighlightKeyword = initialHighlightArg?.takeIf { it.isNotBlank() },
        ),
    )
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var rawChapters: List<Chapter> = emptyList()
    private var rawChapterContent: String = ""
    private var loadedChapterIndex: Int = -1
    private var initializedPosition = false
    private var loadChapterJob: Job? = null
    private var prefetchJob: Job? = null
    private var appendScrollJob: Job? = null
    private var prependScrollJob: Job? = null
    private var reformatJob: Job? = null
    private var saveProgressJob: Job? = null
    private var scrollNonceCounter = 0L
    private var isAppendingScrollChapter = false
    private var isPrependingScrollChapter = false

    private val formattedChapterCache = object : LinkedHashMap<PrefetchKey, CachedFormattedChapter>(
        FORMATTED_CHAPTER_CACHE_CAPACITY,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<PrefetchKey, CachedFormattedChapter>?,
        ): Boolean = size > FORMATTED_CHAPTER_CACHE_CAPACITY
    }

    // Avoid re-running OpenCC on all chapters/bookmarks on every reading-progress save
    private var cachedTocSource: List<Chapter>? = null
    private var cachedTocSimplified: Boolean? = null
    private var cachedDisplayToc: List<DisplayChapterTocItem> = emptyList()
    private var cachedBookmarksSource: List<Bookmark>? = null
    private var cachedBookmarksSimplified: Boolean? = null
    private var cachedDisplayBookmarks: List<Bookmark> = emptyList()
    private var deferredJump: DeferredJump? = null

    private var epubUpgradeAttempted = false

    init {
        viewModelScope.launch {
            if (!epubUpgradeAttempted) {
                epubUpgradeAttempted = true
                runCatching { bookRepository.upgradeEpubImagesIfNeeded(bookId) }
            }
            observeBookData()
        }
    }

    private fun observeBookData() {
        viewModelScope.launch {
            combine(
                bookRepository.observeBook(bookId),
                bookRepository.observeChapters(bookId),
                bookRepository.observeBookmarks(bookId),
                preferencesStore.settings,
            ) { book, chapters, bookmarks, settings ->
                Tuple4(book, chapters, bookmarks, settings)
            }.collect { (book, chapters, bookmarks, settings) ->
                if (book == null) {
                    _uiState.update {
                        it.copy(
                            book = null,
                            isInitialLoading = false,
                            errorMessage = "未找到该书籍",
                        )
                    }
                    return@collect
                }

                rawChapters = chapters
                val effectiveSimplified = book.convertToSimplifiedOverride ?: settings.convertToSimplified
                val prevEffectiveSimplified = _uiState.value.effectiveSimplified

                val displayToc = if (cachedTocSource == chapters && cachedTocSimplified == effectiveSimplified) {
                    cachedDisplayToc
                } else {
                    withContext(Dispatchers.Default) {
                        chapters.map { ch ->
                            DisplayChapterTocItem(
                                chapter = ch,
                                displayTitle = if (effectiveSimplified) {
                                    chineseConverter.toSimplified(ch.title)
                                } else {
                                    ch.title
                                },
                                displayVolumeTitle = ch.volumeTitle?.let { vol ->
                                    if (effectiveSimplified) chineseConverter.toSimplified(vol) else vol
                                },
                            )
                        }
                    }.also {
                        cachedTocSource = chapters
                        cachedTocSimplified = effectiveSimplified
                        cachedDisplayToc = it
                    }
                }

                val displayBookmarks = if (cachedBookmarksSource == bookmarks && cachedBookmarksSimplified == effectiveSimplified) {
                    cachedDisplayBookmarks
                } else {
                    withContext(Dispatchers.Default) {
                        if (!effectiveSimplified) {
                            bookmarks
                        } else {
                            bookmarks.map { bm ->
                                bm.copy(
                                    chapterTitle = chineseConverter.toSimplified(bm.chapterTitle),
                                    excerpt = chineseConverter.toSimplified(bm.excerpt),
                                )
                            }
                        }
                    }.also {
                        cachedBookmarksSource = bookmarks
                        cachedBookmarksSimplified = effectiveSimplified
                        cachedDisplayBookmarks = it
                    }
                }

                val computedTotalBookChars = if (book.totalCharCount > 0L) {
                    book.totalCharCount
                } else {
                    chapters.sumOf { it.charCount.toLong() }
                }

                _uiState.update { state ->
                    val currentCh = chapters.getOrNull(state.currentChapterIndex)
                    val updatedReturnProgress = state.returnProgress?.let { rp ->
                        val convertedTitle = displayToc.getOrNull(rp.chapterIndex)?.displayTitle ?: rp.chapterTitle
                        if (convertedTitle != rp.chapterTitle) rp.copy(chapterTitle = convertedTitle) else rp
                    }
                    state.copy(
                        book = book,
                        chapters = displayToc,
                        bookmarks = displayBookmarks,
                        settings = settings,
                        totalBookCharCount = computedTotalBookChars,
                        currentChapterGlobalCharStart = currentCh?.globalCharStart ?: state.currentChapterGlobalCharStart,
                        currentChapterCharCount = currentCh?.charCount ?: state.currentChapterCharCount,
                        returnProgress = updatedReturnProgress,
                        effectiveSimplified = effectiveSimplified,
                        isInitialLoading = false,
                        errorMessage = null,
                    )
                }

                if (!initializedPosition) {
                    initializedPosition = true
                    val pendingJump = deferredJump
                    deferredJump = null
                    val targetChapter = when {
                        pendingJump != null -> pendingJump.chapterIndex.coerceIn(0, maxOf(0, chapters.lastIndex))
                        initialChapterArg >= 0 -> initialChapterArg.coerceIn(0, maxOf(0, chapters.lastIndex))
                        else -> book.currentChapterIndex.coerceIn(0, maxOf(0, chapters.lastIndex))
                    }
                    val targetOffset = when {
                        pendingJump != null -> maxOf(0, pendingJump.charOffset)
                        initialChapterArg >= 0 -> maxOf(0, initialOffsetArg)
                        else -> maxOf(0, book.currentCharOffset)
                    }
                    val targetHighlight = when {
                        pendingJump != null -> pendingJump.highlightKeyword?.takeIf { it.isNotBlank() }
                        else -> initialHighlightArg?.takeIf { it.isNotBlank() }
                    }
                    if (pendingJump != null && chapters.isNotEmpty()) {
                        val fromChapter = book.currentChapterIndex.coerceIn(0, chapters.lastIndex)
                        val fromOffset = maxOf(0, book.currentCharOffset)
                        val fromTitle = displayToc.getOrNull(fromChapter)?.displayTitle ?: ""
                        val captured = ReturnProgressTracker.captureIfNeeded(
                            existing = _uiState.value.returnProgress,
                            fromChapterIndex = fromChapter,
                            fromChapterTitle = fromTitle,
                            fromCharOffset = fromOffset,
                            toChapterIndex = targetChapter,
                            toCharOffset = targetOffset,
                            sourceLabel = pendingJump.sourceLabel,
                        )
                        if (captured != null) {
                            _uiState.update { it.copy(returnProgress = captured) }
                        }
                    }
                    loadChapter(
                        chapterIndex = targetChapter,
                        targetCharOffset = targetOffset,
                        highlightKeyword = targetHighlight,
                        forceReload = true,
                    )
                } else if (effectiveSimplified != prevEffectiveSimplified && loadedChapterIndex >= 0) {
                    reformatLoadedChapter(effectiveSimplified)
                }
            }
        }
    }

    private fun captureReturnProgressBeforeJump(
        toChapterIndex: Int,
        toCharOffset: Int,
        sourceLabel: String,
    ) {
        if (rawChapters.isEmpty()) return
        val state = _uiState.value
        val fromChapter = state.currentChapterIndex.coerceIn(0, rawChapters.lastIndex)
        val fromTitle = state.chapters.getOrNull(fromChapter)?.displayTitle
            ?: state.displayChapterTitle.ifBlank { rawChapters.getOrNull(fromChapter)?.title.orEmpty() }
        val captured = ReturnProgressTracker.captureIfNeeded(
            existing = state.returnProgress,
            fromChapterIndex = fromChapter,
            fromChapterTitle = fromTitle,
            fromCharOffset = state.currentCharOffset,
            toChapterIndex = toChapterIndex,
            toCharOffset = toCharOffset,
            sourceLabel = sourceLabel,
        )
        if (captured != state.returnProgress) {
            _uiState.update { it.copy(returnProgress = captured) }
        }
    }

    fun jumpToLocation(
        chapterIndex: Int,
        charOffset: Int,
        highlightKeyword: String? = null,
        sourceLabel: String = "书签跳转前",
    ) {
        if (!initializedPosition && rawChapters.isEmpty()) {
            deferredJump = DeferredJump(chapterIndex, charOffset, highlightKeyword, sourceLabel)
            return
        }
        val maxChapter = maxOf(0, rawChapters.lastIndex)
        val clampedChapter = chapterIndex.coerceIn(0, maxChapter)
        val safeOffset = maxOf(0, charOffset)
        val normalizedHighlight = highlightKeyword?.takeIf { it.isNotBlank() }

        captureReturnProgressBeforeJump(
            toChapterIndex = clampedChapter,
            toCharOffset = safeOffset,
            sourceLabel = sourceLabel,
        )

        val stateSnapshot = _uiState.value
        val inScrollWindow = stateSnapshot.scrollChapters.firstOrNull { it.chapterIndex == clampedChapter }
        if (!stateSnapshot.isChapterLoading &&
            (clampedChapter == loadedChapterIndex ||
                (stateSnapshot.settings.readingMode == ReadingMode.SCROLL && inScrollWindow != null))
        ) {
            val nonce = ++scrollNonceCounter
            val targetChapterMeta = rawChapters[clampedChapter]
            loadedChapterIndex = clampedChapter
            getCachedFormattedChapter(PrefetchKey(clampedChapter, stateSnapshot.effectiveSimplified))?.let {
                rawChapterContent = it.rawContent
            }
            _uiState.update {
                it.copy(
                    currentChapterIndex = clampedChapter,
                    currentCharOffset = safeOffset,
                    currentChapterGlobalCharStart = targetChapterMeta.globalCharStart,
                    currentChapterCharCount = targetChapterMeta.charCount,
                    rawChapterTitle = targetChapterMeta.title,
                    displayChapterTitle = inScrollWindow?.displayTitle ?: it.displayChapterTitle,
                    bodyParagraphs = inScrollWindow?.bodyParagraphs ?: it.bodyParagraphs,
                    headerEndCharOffset = inScrollWindow?.headerEndCharOffset ?: it.headerEndCharOffset,
                    activeHighlightKeyword = normalizedHighlight,
                    pendingScroll = PendingScrollRequest(
                        nonce = nonce,
                        chapterIndex = clampedChapter,
                        charOffset = safeOffset,
                    ),
                )
            }
            persistProgressAsync(clampedChapter, safeOffset)
            if (clampedChapter != stateSnapshot.currentChapterIndex) {
                prefetchAdjacentChapters(clampedChapter, stateSnapshot.effectiveSimplified)
            }
        } else {
            loadChapter(
                chapterIndex = clampedChapter,
                targetCharOffset = safeOffset,
                highlightKeyword = normalizedHighlight,
                forceReload = true,
            )
        }
    }

    fun jumpToSearchResult(
        chapterIndex: Int,
        charOffset: Int,
        keyword: String?,
    ) {
        jumpToLocation(
            chapterIndex = chapterIndex,
            charOffset = charOffset,
            highlightKeyword = keyword,
            sourceLabel = "搜索跳转前",
        )
    }

    fun goToPreviousChapter(landOnLastPage: Boolean = false) {
        val state = _uiState.value
        val current = state.currentChapterIndex
        if (current > 0) {
            if (state.settings.readingMode == ReadingMode.SCROLL && state.returnProgress != null) {
                val chapterScrollDelta = maxOf(400, state.currentCharOffset)
                _uiState.update {
                    it.copy(
                        returnProgress = ReturnProgressTracker.recordScrollProgress(
                            it.returnProgress,
                            chapterScrollDelta,
                        ),
                    )
                }
            }
            saveProgressImmediately()
            loadChapter(
                chapterIndex = current - 1,
                targetCharOffset = 0,
                highlightKeyword = null,
                forceReload = true,
                landOnLastPage = landOnLastPage,
            )
        }
    }

    fun goToNextChapter() {
        val state = _uiState.value
        val current = state.currentChapterIndex
        if (current < rawChapters.lastIndex) {
            if (state.settings.readingMode == ReadingMode.SCROLL && state.returnProgress != null) {
                val chapterScrollDelta = maxOf(400, state.currentChapterCharCount - state.currentCharOffset)
                _uiState.update {
                    it.copy(
                        returnProgress = ReturnProgressTracker.recordScrollProgress(
                            it.returnProgress,
                            chapterScrollDelta,
                        ),
                    )
                }
            }
            saveProgressImmediately()
            loadChapter(
                chapterIndex = current + 1,
                targetCharOffset = 0,
                highlightKeyword = null,
                forceReload = true,
            )
        }
    }

    fun selectChapter(
        chapterIndex: Int,
        sourceLabel: String = "目录跳转前",
    ) {
        val clamped = chapterIndex.coerceIn(0, maxOf(0, rawChapters.lastIndex))
        saveProgressImmediately()
        captureReturnProgressBeforeJump(
            toChapterIndex = clamped,
            toCharOffset = 0,
            sourceLabel = sourceLabel,
        )
        loadChapter(
            chapterIndex = clamped,
            targetCharOffset = 0,
            highlightKeyword = null,
            forceReload = true,
        )
    }

    fun jumpToVolumeFirstChapter(chapterIndex: Int) =
        selectChapter(chapterIndex, sourceLabel = "按卷跳转前")

    fun returnToSavedProgress() {
        val stateSnapshot = _uiState.value
        val snapshot = stateSnapshot.returnProgress ?: return
        if (rawChapters.isEmpty()) {
            _uiState.update { it.copy(returnProgress = null) }
            return
        }
        val clampedChapter = snapshot.chapterIndex.coerceIn(0, rawChapters.lastIndex)
        val safeOffset = snapshot.charOffset.coerceAtLeast(0)
        val title = stateSnapshot.chapters.getOrNull(clampedChapter)?.displayTitle
            ?: snapshot.chapterTitle

        val inScrollWindow = stateSnapshot.scrollChapters.firstOrNull { it.chapterIndex == clampedChapter }
        if (!stateSnapshot.isChapterLoading &&
            (clampedChapter == loadedChapterIndex ||
                (stateSnapshot.settings.readingMode == ReadingMode.SCROLL && inScrollWindow != null))
        ) {
            val nonce = ++scrollNonceCounter
            val targetChapterMeta = rawChapters[clampedChapter]
            loadedChapterIndex = clampedChapter
            getCachedFormattedChapter(PrefetchKey(clampedChapter, stateSnapshot.effectiveSimplified))?.let {
                rawChapterContent = it.rawContent
            }
            _uiState.update {
                it.copy(
                    currentChapterIndex = clampedChapter,
                    currentCharOffset = safeOffset,
                    currentChapterGlobalCharStart = targetChapterMeta.globalCharStart,
                    currentChapterCharCount = targetChapterMeta.charCount,
                    rawChapterTitle = targetChapterMeta.title,
                    displayChapterTitle = inScrollWindow?.displayTitle ?: it.displayChapterTitle,
                    bodyParagraphs = inScrollWindow?.bodyParagraphs ?: it.bodyParagraphs,
                    headerEndCharOffset = inScrollWindow?.headerEndCharOffset ?: it.headerEndCharOffset,
                    activeHighlightKeyword = null,
                    returnProgress = null,
                    pendingScroll = PendingScrollRequest(
                        nonce = nonce,
                        chapterIndex = clampedChapter,
                        charOffset = safeOffset,
                    ),
                )
            }
            persistProgressAsync(clampedChapter, safeOffset)
            if (clampedChapter != stateSnapshot.currentChapterIndex) {
                prefetchAdjacentChapters(clampedChapter, stateSnapshot.effectiveSimplified)
            }
        } else {
            _uiState.update {
                it.copy(
                    returnProgress = null,
                    activeHighlightKeyword = null,
                )
            }
            loadChapter(
                chapterIndex = clampedChapter,
                targetCharOffset = safeOffset,
                highlightKeyword = null,
                forceReload = true,
            )
        }
        _events.tryEmit("已回到原进度：$title")
    }

    fun dismissReturnProgress() {
        _uiState.update { it.copy(returnProgress = null) }
    }

    fun onUserTurnedPage(pageDelta: Int) {
        if (pageDelta <= 0) return
        _uiState.update { state ->
            val updated = ReturnProgressTracker.recordPageTurn(state.returnProgress, pageDelta)
            if (updated != state.returnProgress) {
                state.copy(returnProgress = updated)
            } else {
                state
            }
        }
    }

    private fun loadChapter(
        chapterIndex: Int,
        targetCharOffset: Int,
        highlightKeyword: String?,
        forceReload: Boolean,
        landOnLastPage: Boolean = false,
    ) {
        if (rawChapters.isEmpty()) {
            _uiState.update {
                it.copy(
                    currentChapterIndex = 0,
                    currentCharOffset = 0,
                    currentChapterGlobalCharStart = 0L,
                    currentChapterCharCount = 0,
                    rawChapterTitle = it.book?.title ?: "",
                    displayChapterTitle = it.book?.title ?: "",
                    bodyParagraphs = emptyList(),
                    scrollChapters = emptyList(),
                    scrollPrependEvent = null,
                    prefetchedNextChapter = null,
                    isChapterLoading = false,
                )
            }
            return
        }

        val clampedIndex = chapterIndex.coerceIn(0, rawChapters.lastIndex)
        if (!forceReload && clampedIndex == loadedChapterIndex) return

        loadChapterJob?.cancel()
        appendScrollJob?.cancel()
        prependScrollJob?.cancel()
        isAppendingScrollChapter = false
        isPrependingScrollChapter = false

        val chapter = rawChapters[clampedIndex]
        val simplified = _uiState.value.effectiveSimplified
        val nonce = ++scrollNonceCounter
        val initialOffset = if (landOnLastPage) maxOf(0, chapter.charCount) else targetCharOffset

        val cacheKey = PrefetchKey(clampedIndex, simplified)
        val cached = getCachedFormattedChapter(cacheKey)
        if (cached != null) {
            loadedChapterIndex = clampedIndex
            rawChapterContent = cached.rawContent
            val loadedCurrent = toLoadedScrollChapter(chapter, cached.formatted)
            val cachedNextLoaded = rawChapters.getOrNull(clampedIndex + 1)?.let { nextChapter ->
                getCachedFormattedChapter(PrefetchKey(clampedIndex + 1, simplified))?.let { nextCached ->
                    toLoadedScrollChapter(nextChapter, nextCached.formatted)
                }
            }
            val cachedPrev = buildPrefetchedPreview(clampedIndex - 1, simplified)
            val cachedNext = buildPrefetchedPreview(clampedIndex + 1, simplified)
            _uiState.update {
                it.copy(
                    currentChapterIndex = clampedIndex,
                    currentCharOffset = initialOffset,
                    currentChapterGlobalCharStart = chapter.globalCharStart,
                    currentChapterCharCount = chapter.charCount,
                    rawChapterTitle = chapter.title,
                    displayChapterTitle = cached.formatted.displayTitle,
                    bodyParagraphs = cached.formatted.bodyParagraphs,
                    headerEndCharOffset = cached.formatted.headerEndCharOffset,
                    scrollChapters = listOfNotNull(loadedCurrent, cachedNextLoaded),
                    scrollPrependEvent = null,
                    activeHighlightKeyword = highlightKeyword,
                    prefetchedPrevChapter = cachedPrev,
                    prefetchedNextChapter = cachedNext,
                    isChapterLoading = false,
                    pendingScroll = PendingScrollRequest(
                        nonce = nonce,
                        chapterIndex = clampedIndex,
                        charOffset = initialOffset,
                        landOnLastPage = landOnLastPage,
                    ),
                )
            }
            persistProgressAsync(clampedIndex, initialOffset)
            prefetchAdjacentChapters(clampedIndex, simplified)
            return
        }

        loadChapterJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isChapterLoading = true,
                    currentChapterIndex = clampedIndex,
                    currentCharOffset = initialOffset,
                    currentChapterGlobalCharStart = chapter.globalCharStart,
                    currentChapterCharCount = chapter.charCount,
                    scrollChapters = emptyList(),
                    scrollPrependEvent = null,
                    activeHighlightKeyword = highlightKeyword,
                    prefetchedPrevChapter = null,
                    prefetchedNextChapter = null,
                )
            }

            val content = bookRepository.getChapterContent(chapter)
            loadedChapterIndex = clampedIndex
            rawChapterContent = content

            val formatted = withContext(Dispatchers.Default) {
                formatChapterContent(
                    rawTitle = chapter.title,
                    rawContent = content,
                    convertToSimplified = simplified,
                )
            }
            putCachedFormattedChapter(
                key = cacheKey,
                value = CachedFormattedChapter(
                    chapterIndex = clampedIndex,
                    rawTitle = chapter.title,
                    rawContent = content,
                    formatted = formatted,
                ),
            )
            val loadedCurrent = toLoadedScrollChapter(chapter, formatted)
            val cachedNextLoaded = rawChapters.getOrNull(clampedIndex + 1)?.let { nextChapter ->
                getCachedFormattedChapter(PrefetchKey(clampedIndex + 1, simplified))?.let { nextCached ->
                    toLoadedScrollChapter(nextChapter, nextCached.formatted)
                }
            }
            val cachedPrev = buildPrefetchedPreview(clampedIndex - 1, simplified)
            val cachedNext = buildPrefetchedPreview(clampedIndex + 1, simplified)

            _uiState.update {
                it.copy(
                    currentChapterIndex = clampedIndex,
                    currentCharOffset = initialOffset,
                    currentChapterGlobalCharStart = chapter.globalCharStart,
                    currentChapterCharCount = chapter.charCount,
                    rawChapterTitle = chapter.title,
                    displayChapterTitle = formatted.displayTitle,
                    bodyParagraphs = formatted.bodyParagraphs,
                    headerEndCharOffset = formatted.headerEndCharOffset,
                    scrollChapters = listOfNotNull(loadedCurrent, cachedNextLoaded),
                    scrollPrependEvent = null,
                    prefetchedPrevChapter = cachedPrev,
                    prefetchedNextChapter = cachedNext,
                    isChapterLoading = false,
                    pendingScroll = PendingScrollRequest(
                        nonce = nonce,
                        chapterIndex = clampedIndex,
                        charOffset = initialOffset,
                        landOnLastPage = landOnLastPage,
                    ),
                )
            }

            persistProgressAsync(clampedIndex, initialOffset)
            prefetchAdjacentChapters(clampedIndex, simplified)
        }
    }

    private fun prefetchAdjacentChapters(
        currentIndex: Int,
        simplified: Boolean,
    ) {
        prefetchJob?.cancel()
        val chaptersSnapshot = rawChapters
        if (chaptersSnapshot.isEmpty()) return

        prefetchJob = viewModelScope.launch(Dispatchers.Default) {
            // 1. Prefetch N + 1 first (highest priority, warms UI pre-pagination)
            val nextIndex = currentIndex + 1
            if (nextIndex in chaptersSnapshot.indices) {
                val nextPreview = loadOrFetchPreview(chaptersSnapshot[nextIndex], nextIndex, simplified)
                if (nextPreview != null) {
                    _uiState.update { state ->
                        if (state.currentChapterIndex == currentIndex &&
                            state.effectiveSimplified == simplified
                        ) {
                            state.copy(prefetchedNextChapter = nextPreview)
                        } else {
                            state
                        }
                    }
                }
            } else {
                _uiState.update { state ->
                    if (state.currentChapterIndex == currentIndex) {
                        state.copy(prefetchedNextChapter = null)
                    } else {
                        state
                    }
                }
            }

            // 2. Prefetch N - 1 for instant backward boundary page rendering & transitions
            val prevIndex = currentIndex - 1
            if (prevIndex >= 0 && prevIndex in chaptersSnapshot.indices) {
                val prevPreview = loadOrFetchPreview(chaptersSnapshot[prevIndex], prevIndex, simplified)
                if (prevPreview != null) {
                    _uiState.update { state ->
                        if (state.currentChapterIndex == currentIndex &&
                            state.effectiveSimplified == simplified
                        ) {
                            state.copy(prefetchedPrevChapter = prevPreview)
                        } else {
                            state
                        }
                    }
                }
            } else {
                _uiState.update { state ->
                    if (state.currentChapterIndex == currentIndex) {
                        state.copy(prefetchedPrevChapter = null)
                    } else {
                        state
                    }
                }
            }
        }
    }

    private suspend fun loadOrFetchPreview(
        chapter: Chapter,
        index: Int,
        simplified: Boolean,
    ): PrefetchedChapterPreview? {
        val key = PrefetchKey(index, simplified)
        val cached = getCachedFormattedChapter(key)
        val formatted = if (cached != null) {
            cached.formatted
        } else {
            try {
                val content = bookRepository.getChapterContent(chapter)
                val parsed = formatChapterContent(
                    rawTitle = chapter.title,
                    rawContent = content,
                    convertToSimplified = simplified,
                )
                putCachedFormattedChapter(
                    key = key,
                    value = CachedFormattedChapter(
                        chapterIndex = index,
                        rawTitle = chapter.title,
                        rawContent = content,
                        formatted = parsed,
                    ),
                )
                parsed
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        } ?: return null

        return PrefetchedChapterPreview(
            chapterIndex = index,
            chapterTitle = formatted.displayTitle,
            bodyParagraphs = formatted.bodyParagraphs,
            chapterCharCount = chapter.charCount,
        )
    }

    private fun buildPrefetchedPreview(
        targetIndex: Int,
        simplified: Boolean,
    ): PrefetchedChapterPreview? {
        val chapter = rawChapters.getOrNull(targetIndex) ?: return null
        val cached = getCachedFormattedChapter(PrefetchKey(targetIndex, simplified)) ?: return null
        return PrefetchedChapterPreview(
            chapterIndex = targetIndex,
            chapterTitle = cached.formatted.displayTitle,
            bodyParagraphs = cached.formatted.bodyParagraphs,
            chapterCharCount = chapter.charCount,
        )
    }

    private fun getCachedFormattedChapter(key: PrefetchKey): CachedFormattedChapter? =
        synchronized(formattedChapterCache) {
            formattedChapterCache[key]
        }

    private fun putCachedFormattedChapter(key: PrefetchKey, value: CachedFormattedChapter) {
        synchronized(formattedChapterCache) {
            formattedChapterCache[key] = value
        }
    }

    private fun clearFormattedChapterCache() {
        synchronized(formattedChapterCache) {
            formattedChapterCache.clear()
        }
    }

    private fun toLoadedScrollChapter(
        chapter: Chapter,
        formatted: FormattedChapter,
    ): LoadedScrollChapter = LoadedScrollChapter(
        chapterIndex = chapter.index,
        rawTitle = chapter.title,
        displayTitle = formatted.displayTitle,
        globalCharStart = chapter.globalCharStart,
        charCount = chapter.charCount,
        bodyParagraphs = formatted.bodyParagraphs,
        headerEndCharOffset = formatted.headerEndCharOffset,
    )

    private fun warmChapterInBackground(
        targetIndex: Int,
        simplified: Boolean,
    ) {
        val chapter = rawChapters.getOrNull(targetIndex) ?: return
        val key = PrefetchKey(targetIndex, simplified)
        if (getCachedFormattedChapter(key) != null) return
        viewModelScope.launch(Dispatchers.Default) {
            loadOrFetchPreview(chapter, targetIndex, simplified)
        }
    }

    fun loadNextScrollChapterIfNeeded() {
        val state = _uiState.value
        if (state.isChapterLoading || isAppendingScrollChapter || rawChapters.isEmpty()) return
        val lastLoaded = state.scrollChapters.lastOrNull() ?: return
        val targetIndex = lastLoaded.chapterIndex + 1
        if (targetIndex !in rawChapters.indices) return

        val simplified = state.effectiveSimplified
        val targetChapter = rawChapters[targetIndex]
        val cacheKey = PrefetchKey(targetIndex, simplified)
        val cached = getCachedFormattedChapter(cacheKey)
        if (cached != null) {
            val loadedNext = toLoadedScrollChapter(targetChapter, cached.formatted)
            appendScrollChapterAndTrimIfNeeded(loadedNext, simplified)
            return
        }

        isAppendingScrollChapter = true
        appendScrollJob = viewModelScope.launch {
            try {
                val content = bookRepository.getChapterContent(targetChapter)
                val formatted = withContext(Dispatchers.Default) {
                    formatChapterContent(
                        rawTitle = targetChapter.title,
                        rawContent = content,
                        convertToSimplified = simplified,
                    )
                }
                putCachedFormattedChapter(
                    key = cacheKey,
                    value = CachedFormattedChapter(
                        chapterIndex = targetIndex,
                        rawTitle = targetChapter.title,
                        rawContent = content,
                        formatted = formatted,
                    ),
                )
                val latest = _uiState.value
                if (!latest.isChapterLoading &&
                    latest.effectiveSimplified == simplified &&
                    latest.scrollChapters.lastOrNull()?.chapterIndex == lastLoaded.chapterIndex
                ) {
                    val loadedNext = toLoadedScrollChapter(targetChapter, formatted)
                    appendScrollChapterAndTrimIfNeeded(loadedNext, simplified)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Silent fallback; user can continue reading or trigger again
            } finally {
                isAppendingScrollChapter = false
            }
        }
    }

    private fun appendScrollChapterAndTrimIfNeeded(
        loadedNext: LoadedScrollChapter,
        simplified: Boolean,
    ) {
        var didAppend = false
        _uiState.update { state ->
            if (state.isChapterLoading ||
                state.effectiveSimplified != simplified ||
                state.scrollChapters.lastOrNull()?.chapterIndex != loadedNext.chapterIndex - 1
            ) {
                return@update state
            }
            didAppend = true
            var updatedChapters = state.scrollChapters + loadedNext
            var nextPrependEvent = state.scrollPrependEvent

            if (updatedChapters.size > MAX_SCROLL_WINDOW_CHAPTERS &&
                nextPrependEvent == null &&
                state.currentChapterIndex - updatedChapters.first().chapterIndex >= 4
            ) {
                val removed = updatedChapters.first()
                val removedItemCount = 1 + removed.bodyParagraphs.size
                updatedChapters = updatedChapters.drop(1)
                nextPrependEvent = ScrollPrependAdjustment(
                    nonce = ++scrollNonceCounter,
                    addedChapterIndex = removed.chapterIndex,
                    addedItemCount = -removedItemCount,
                )
            }

            state.copy(
                scrollChapters = updatedChapters,
                scrollPrependEvent = nextPrependEvent,
            )
        }
        if (didAppend) {
            warmChapterInBackground(loadedNext.chapterIndex + 1, simplified)
        }
    }

    fun loadPreviousScrollChapterIfNeeded() {
        val state = _uiState.value
        if (state.isChapterLoading ||
            state.pendingScroll != null ||
            state.scrollPrependEvent != null ||
            isPrependingScrollChapter ||
            rawChapters.isEmpty()
        ) {
            return
        }
        val firstLoaded = state.scrollChapters.firstOrNull() ?: return
        val targetIndex = firstLoaded.chapterIndex - 1
        if (targetIndex !in rawChapters.indices) return

        val simplified = state.effectiveSimplified
        val targetChapter = rawChapters[targetIndex]
        val cacheKey = PrefetchKey(targetIndex, simplified)
        val cached = getCachedFormattedChapter(cacheKey)
        if (cached != null) {
            val loadedPrev = toLoadedScrollChapter(targetChapter, cached.formatted)
            prependScrollChapter(loadedPrev, simplified)
            return
        }

        isPrependingScrollChapter = true
        prependScrollJob = viewModelScope.launch {
            try {
                val content = bookRepository.getChapterContent(targetChapter)
                val formatted = withContext(Dispatchers.Default) {
                    formatChapterContent(
                        rawTitle = targetChapter.title,
                        rawContent = content,
                        convertToSimplified = simplified,
                    )
                }
                putCachedFormattedChapter(
                    key = cacheKey,
                    value = CachedFormattedChapter(
                        chapterIndex = targetIndex,
                        rawTitle = targetChapter.title,
                        rawContent = content,
                        formatted = formatted,
                    ),
                )
                val latest = _uiState.value
                if (!latest.isChapterLoading &&
                    latest.effectiveSimplified == simplified &&
                    latest.scrollChapters.firstOrNull()?.chapterIndex == firstLoaded.chapterIndex
                ) {
                    val loadedPrev = toLoadedScrollChapter(targetChapter, formatted)
                    prependScrollChapter(loadedPrev, simplified)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Silent fallback; user can continue reading or trigger again
            } finally {
                isPrependingScrollChapter = false
            }
        }
    }

    private fun prependScrollChapter(
        loadedPrev: LoadedScrollChapter,
        simplified: Boolean,
    ) {
        val addedItemCount = 1 + loadedPrev.bodyParagraphs.size
        var didPrepend = false
        _uiState.update { state ->
            if (state.isChapterLoading ||
                state.effectiveSimplified != simplified ||
                state.scrollPrependEvent != null ||
                state.scrollChapters.firstOrNull()?.chapterIndex != loadedPrev.chapterIndex + 1
            ) {
                return@update state
            }
            didPrepend = true
            val nonce = ++scrollNonceCounter
            state.copy(
                scrollChapters = listOf(loadedPrev) + state.scrollChapters,
                scrollPrependEvent = ScrollPrependAdjustment(
                    nonce = nonce,
                    addedChapterIndex = loadedPrev.chapterIndex,
                    addedItemCount = addedItemCount,
                ),
            )
        }
        if (didPrepend) {
            warmChapterInBackground(loadedPrev.chapterIndex - 1, simplified)
        }
    }

    fun consumeScrollPrepend(nonce: Long) {
        _uiState.update { state ->
            if (state.scrollPrependEvent?.nonce == nonce) {
                state.copy(scrollPrependEvent = null)
            } else {
                state
            }
        }
    }

    private fun reformatLoadedChapter(simplified: Boolean) {
        val activeIdx = _uiState.value.currentChapterIndex.takeIf { it in rawChapters.indices }
            ?: loadedChapterIndex.takeIf { it in rawChapters.indices }
            ?: return
        val scrollWindowSnapshot = _uiState.value.scrollChapters
        val targetIndices = if (scrollWindowSnapshot.isNotEmpty()) {
            scrollWindowSnapshot.map { it.chapterIndex }
        } else {
            listOf(activeIdx)
        }

        reformatJob?.cancel()
        reformatJob = viewModelScope.launch {
            val reformattedMap = LinkedHashMap<Int, LoadedScrollChapter>(targetIndices.size)
            for (idx in targetIndices) {
                val chapter = rawChapters.getOrNull(idx) ?: continue
                val key = PrefetchKey(idx, simplified)
                val cached = getCachedFormattedChapter(key)
                if (cached != null) {
                    if (idx == activeIdx) {
                        rawChapterContent = cached.rawContent
                    }
                    reformattedMap[idx] = toLoadedScrollChapter(chapter, cached.formatted)
                } else {
                    val rawContent = getCachedFormattedChapter(PrefetchKey(idx, !simplified))?.rawContent
                        ?: if (idx == loadedChapterIndex && rawChapterContent.isNotEmpty()) {
                            rawChapterContent
                        } else {
                            bookRepository.getChapterContent(chapter)
                        }
                    if (idx == activeIdx) {
                        rawChapterContent = rawContent
                    }
                    val formatted = withContext(Dispatchers.Default) {
                        formatChapterContent(
                            rawTitle = chapter.title,
                            rawContent = rawContent,
                            convertToSimplified = simplified,
                        )
                    }
                    putCachedFormattedChapter(
                        key = key,
                        value = CachedFormattedChapter(
                            chapterIndex = idx,
                            rawTitle = chapter.title,
                            rawContent = rawContent,
                            formatted = formatted,
                        ),
                    )
                    reformattedMap[idx] = toLoadedScrollChapter(chapter, formatted)
                }
            }

            _uiState.update { state ->
                if (state.effectiveSimplified != simplified || state.isChapterLoading) {
                    return@update state
                }
                val updatedScrollChapters = state.scrollChapters.map { existing ->
                    reformattedMap[existing.chapterIndex] ?: existing
                }
                val currentFormatted = reformattedMap[state.currentChapterIndex]
                    ?: updatedScrollChapters.firstOrNull { it.chapterIndex == state.currentChapterIndex }
                state.copy(
                    displayChapterTitle = currentFormatted?.displayTitle ?: state.displayChapterTitle,
                    bodyParagraphs = currentFormatted?.bodyParagraphs ?: state.bodyParagraphs,
                    headerEndCharOffset = currentFormatted?.headerEndCharOffset ?: state.headerEndCharOffset,
                    scrollChapters = updatedScrollChapters,
                    prefetchedPrevChapter = buildPrefetchedPreview(state.currentChapterIndex - 1, simplified),
                    prefetchedNextChapter = buildPrefetchedPreview(state.currentChapterIndex + 1, simplified),
                )
            }
            prefetchAdjacentChapters(_uiState.value.currentChapterIndex, simplified)
        }
    }

    fun consumePendingScroll(nonce: Long) {
        _uiState.update { state ->
            if (state.pendingScroll?.nonce == nonce) {
                state.copy(pendingScroll = null)
            } else {
                state
            }
        }
    }

    fun clearHighlight() {
        _uiState.update { it.copy(activeHighlightKeyword = null) }
    }

    fun onScrollPositionChanged(
        chapterIndex: Int,
        charOffset: Int,
        @Suppress("UNUSED_PARAMETER") readEndCharOffset: Int = charOffset,
    ) {
        val state = _uiState.value
        if (state.isChapterLoading ||
            state.pendingScroll != null ||
            state.scrollPrependEvent != null ||
            rawChapters.isEmpty()
        ) {
            return
        }

        val clampedChapter = chapterIndex.coerceIn(0, rawChapters.lastIndex)
        val safeOffset = charOffset.coerceAtLeast(0)
        if (clampedChapter == state.currentChapterIndex && safeOffset == state.currentCharOffset) {
            return
        }

        val chapterChanged = clampedChapter != state.currentChapterIndex
        val rawChapter = rawChapters[clampedChapter]
        val targetScrollChapter = state.scrollChapters.firstOrNull { it.chapterIndex == clampedChapter }

        val deltaChars = if (!chapterChanged) {
            abs(safeOffset - state.currentCharOffset)
        } else {
            val oldGlobalPos = state.currentChapterGlobalCharStart + state.currentCharOffset.toLong()
            val newGlobalPos = rawChapter.globalCharStart + safeOffset.toLong()
            maxOf(300, abs(newGlobalPos - oldGlobalPos).toInt())
        }

        if (chapterChanged) {
            loadedChapterIndex = clampedChapter
            getCachedFormattedChapter(PrefetchKey(clampedChapter, state.effectiveSimplified))?.let {
                rawChapterContent = it.rawContent
            }
        }

        _uiState.update { current ->
            val nextTitle = if (chapterChanged) {
                targetScrollChapter?.displayTitle
                    ?: current.chapters.getOrNull(clampedChapter)?.displayTitle
                    ?: rawChapter.title
            } else {
                current.displayChapterTitle
            }
            val nextBody = if (chapterChanged && targetScrollChapter != null) {
                targetScrollChapter.bodyParagraphs
            } else {
                current.bodyParagraphs
            }
            val nextHeaderEnd = if (chapterChanged && targetScrollChapter != null) {
                targetScrollChapter.headerEndCharOffset
            } else {
                current.headerEndCharOffset
            }
            current.copy(
                currentChapterIndex = clampedChapter,
                currentCharOffset = safeOffset,
                currentChapterGlobalCharStart = rawChapter.globalCharStart,
                currentChapterCharCount = rawChapter.charCount,
                rawChapterTitle = if (chapterChanged) rawChapter.title else current.rawChapterTitle,
                displayChapterTitle = nextTitle,
                bodyParagraphs = nextBody,
                headerEndCharOffset = nextHeaderEnd,
                returnProgress = if (current.settings.readingMode == ReadingMode.SCROLL) {
                    ReturnProgressTracker.recordScrollProgress(current.returnProgress, deltaChars)
                } else {
                    current.returnProgress
                },
            )
        }

        if (chapterChanged) {
            prefetchAdjacentChapters(clampedChapter, state.effectiveSimplified)
        }
        scheduleDebouncedProgressSave(clampedChapter, safeOffset)
    }

    fun onPageOffsetChanged(charOffset: Int) {
        val state = _uiState.value
        if (state.isChapterLoading || state.pendingScroll != null || rawChapters.isEmpty()) return
        val safeOffset = charOffset.coerceAtLeast(0)
        if (safeOffset != state.currentCharOffset) {
            _uiState.update { it.copy(currentCharOffset = safeOffset) }
            scheduleDebouncedProgressSave(state.currentChapterIndex, safeOffset)
        }
    }

    private fun scheduleDebouncedProgressSave(chapterIndex: Int, charOffset: Int) {
        saveProgressJob?.cancel()
        saveProgressJob = viewModelScope.launch {
            delay(600L)
            bookRepository.updateReadingProgress(bookId, chapterIndex, charOffset)
        }
    }

    fun saveProgressImmediately() {
        saveProgressJob?.cancel()
        val state = _uiState.value
        if (state.book == null || rawChapters.isEmpty()) return
        persistProgressAsync(state.currentChapterIndex, state.currentCharOffset)
    }

    private fun persistProgressAsync(chapterIndex: Int, charOffset: Int) {
        applicationScope.launch {
            runCatching {
                bookRepository.updateReadingProgress(bookId, chapterIndex, charOffset)
            }
        }
    }

    fun quickToggleSimplified() {
        val state = _uiState.value
        val book = state.book ?: return
        val nextOverride = !state.effectiveSimplified
        viewModelScope.launch {
            bookRepository.toggleBookSimplifiedOverride(book.id, nextOverride)
            _events.tryEmit(if (nextOverride) "本书已切换为简体显示" else "本书已切换为原文显示")
        }
    }

    fun setBookSimplifiedOverride(override: Boolean?) {
        val book = _uiState.value.book ?: return
        viewModelScope.launch {
            bookRepository.toggleBookSimplifiedOverride(book.id, override)
        }
    }

    fun addCurrentBookmark() {
        val state = _uiState.value
        if (state.book == null || rawChapters.isEmpty()) return

        val chapter = rawChapters.getOrNull(state.currentChapterIndex) ?: return
        val offset = state.currentCharOffset
        val targetParagraph = state.bodyParagraphs.firstOrNull { it.endCharOffset >= offset }
            ?: state.bodyParagraphs.firstOrNull()
        val rawExcerpt = if (targetParagraph?.imageRef != null) {
            "[插图] ${chapter.title}"
        } else {
            EpubImageMarkup.stripImageMarkers(targetParagraph?.text?.trim().orEmpty()).ifEmpty { chapter.title }
        }
        val excerpt = if (rawExcerpt.length > 72) {
            rawExcerpt.take(72) + "…"
        } else {
            rawExcerpt
        }

        viewModelScope.launch {
            bookRepository.addBookmark(
                Bookmark(
                    bookId = bookId,
                    chapterIndex = state.currentChapterIndex,
                    chapterTitle = chapter.title,
                    charOffset = offset,
                    excerpt = excerpt,
                ),
            )
            _events.tryEmit("已添加书签：${state.displayChapterTitle}")
        }
    }

    fun deleteBookmark(bookmarkId: Long) {
        viewModelScope.launch {
            bookRepository.deleteBookmark(bookmarkId)
        }
    }

    fun reloadCurrentChapterAfterEdit() {
        viewModelScope.launch {
            val freshChapters = bookRepository.getChapters(bookId)
            prefetchJob?.cancel()
            appendScrollJob?.cancel()
            prependScrollJob?.cancel()
            reformatJob?.cancel()
            isAppendingScrollChapter = false
            isPrependingScrollChapter = false
            rawChapters = freshChapters
            clearFormattedChapterCache()
            ChapterPaginator.clearCache()
            if (freshChapters.isEmpty()) return@launch
            val safeIdx = _uiState.value.currentChapterIndex.coerceIn(0, freshChapters.lastIndex)
            val safeOffset = _uiState.value.currentCharOffset.coerceIn(0, freshChapters[safeIdx].charCount)
            _uiState.update {
                it.copy(
                    scrollChapters = emptyList(),
                    scrollPrependEvent = null,
                    prefetchedPrevChapter = null,
                    prefetchedNextChapter = null,
                )
            }
            loadChapter(
                chapterIndex = safeIdx,
                targetCharOffset = safeOffset,
                highlightKeyword = null,
                landOnLastPage = false,
                forceReload = true,
            )
        }
    }

    fun reparseTxtChapters(customRegex: String?) {
        val book = _uiState.value.book ?: return
        val isTxt = book.format == BookFormat.TXT

        viewModelScope.launch {
            _uiState.update { it.copy(isReparsing = true) }
            runCatching {
                bookRepository.reparseTxtChapters(
                    bookId = bookId,
                    customRegex = if (isTxt) customRegex?.takeIf { it.isNotBlank() } else null,
                )
            }.onSuccess { newChapters ->
                prefetchJob?.cancel()
                appendScrollJob?.cancel()
                prependScrollJob?.cancel()
                reformatJob?.cancel()
                isAppendingScrollChapter = false
                isPrependingScrollChapter = false
                clearFormattedChapterCache()
                ChapterPaginator.clearCache()
                val updatedBook = bookRepository.getBook(bookId)
                val targetIndex = (updatedBook?.currentChapterIndex ?: 0)
                    .coerceIn(0, maxOf(0, newChapters.lastIndex))
                val targetOffset = updatedBook?.currentCharOffset ?: 0
                rawChapters = newChapters
                _uiState.update {
                    it.copy(
                        scrollChapters = emptyList(),
                        scrollPrependEvent = null,
                        prefetchedPrevChapter = null,
                        prefetchedNextChapter = null,
                        returnProgress = null,
                    )
                }
                loadChapter(
                    chapterIndex = targetIndex,
                    targetCharOffset = targetOffset,
                    highlightKeyword = null,
                    forceReload = true,
                )
                _events.tryEmit("已重新解析目录，共 ${newChapters.size} 章")
            }.onFailure { error ->
                _events.tryEmit("重新解析失败：${error.message ?: "请检查源文件"}")
            }
            _uiState.update { it.copy(isReparsing = false) }
        }
    }

    fun setReaderTheme(theme: ReaderTheme) = preferencesStore.setTheme(theme)
    fun setReadingMode(mode: ReadingMode) = preferencesStore.setReadingMode(mode)
    fun setFontSize(sizeSp: Float) = preferencesStore.setFontSize(sizeSp)
    fun setLineHeight(multiplier: Float) = preferencesStore.setLineHeightMultiplier(multiplier)
    fun setParagraphSpacing(spacingDp: Float) = preferencesStore.setParagraphSpacing(spacingDp)
    fun setHorizontalPadding(paddingDp: Float) = preferencesStore.setHorizontalPadding(paddingDp)
    fun setFirstLineIndent(enabled: Boolean) = preferencesStore.setFirstLineIndent(enabled)
    fun setGlobalSimplified(enabled: Boolean) = preferencesStore.setConvertToSimplified(enabled)
    fun setCrossScriptSearch(enabled: Boolean) = preferencesStore.setCrossScriptSearch(enabled)
    fun setKeepScreenOn(enabled: Boolean) = preferencesStore.setKeepScreenOn(enabled)

    private fun formatChapterContent(
        rawTitle: String,
        rawContent: String,
        convertToSimplified: Boolean,
    ): FormattedChapter {
        val displayTitle = if (convertToSimplified) {
            chineseConverter.toSimplified(rawTitle)
        } else {
            rawTitle
        }

        val rawParagraphs = splitParagraphsWithOffsets(rawContent)
        val trimmedTitle = rawTitle.trim()
        val hasDuplicateTitleParagraph = rawParagraphs.isNotEmpty() &&
            rawParagraphs[0].text.trim() == trimmedTitle

        val headerEndOffset = if (hasDuplicateTitleParagraph) {
            rawParagraphs[0].endCharOffset
        } else {
            0
        }

        val bodySlice = if (hasDuplicateTitleParagraph) {
            rawParagraphs.drop(1)
        } else {
            rawParagraphs
        }

        val formattedParagraphs = bodySlice.mapIndexed { idx, para ->
            if (para.imageRef != null) {
                para.copy(index = idx)
            } else {
                val converted = if (convertToSimplified) {
                    chineseConverter.toSimplified(para.text)
                } else {
                    para.text
                }
                para.copy(index = idx, text = converted)
            }
        }

        return FormattedChapter(
            displayTitle = displayTitle,
            bodyParagraphs = formattedParagraphs,
            headerEndCharOffset = headerEndOffset,
        )
    }

    private fun splitParagraphsWithOffsets(content: String): List<ParagraphItem> {
        if (content.isEmpty()) return emptyList()
        val items = mutableListOf<ParagraphItem>()
        var lineStart = 0
        var idx = 0
        val length = content.length
        while (lineStart <= length) {
            val newlineIdx = content.indexOf('\n', lineStart)
            val lineEnd = if (newlineIdx >= 0) newlineIdx else length
            val rawLine = content.substring(lineStart, lineEnd).trimEnd('\r')
            if (rawLine.isNotBlank()) {
                val imgRef = EpubImageMarkup.parseLine(rawLine.trim())
                items.add(
                    ParagraphItem(
                        index = idx++,
                        startCharOffset = lineStart,
                        endCharOffset = lineEnd,
                        text = if (imgRef != null) "" else rawLine,
                        imageRef = imgRef,
                    ),
                )
            }
            if (newlineIdx < 0) break
            lineStart = newlineIdx + 1
        }
        return items
    }

    private data class PrefetchKey(
        val chapterIndex: Int,
        val simplified: Boolean,
    )

    private data class CachedFormattedChapter(
        val chapterIndex: Int,
        val rawTitle: String,
        val rawContent: String,
        val formatted: FormattedChapter,
    )

    private data class DeferredJump(
        val chapterIndex: Int,
        val charOffset: Int,
        val highlightKeyword: String?,
        val sourceLabel: String,
    )

    private data class FormattedChapter(
        val displayTitle: String,
        val bodyParagraphs: List<ParagraphItem>,
        val headerEndCharOffset: Int,
    )

    private data class Tuple4<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
    )

    override fun onCleared() {
        prefetchJob?.cancel()
        appendScrollJob?.cancel()
        prependScrollJob?.cancel()
        reformatJob?.cancel()
        saveProgressImmediately()
        super.onCleared()
    }

    companion object {
        private const val FORMATTED_CHAPTER_CACHE_CAPACITY = 16
        private const val MAX_SCROLL_WINDOW_CHAPTERS = 10

        fun factory(
            bookId: String,
            initialChapter: Int,
            initialOffset: Int,
            initialHighlight: String?,
            bookRepository: BookRepository,
            preferencesStore: ReaderPreferencesStore,
            chineseConverter: ChineseConverter,
            applicationScope: CoroutineScope,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ReaderViewModel(
                    bookId = bookId,
                    initialChapterArg = initialChapter,
                    initialOffsetArg = initialOffset,
                    initialHighlightArg = initialHighlight,
                    bookRepository = bookRepository,
                    preferencesStore = preferencesStore,
                    chineseConverter = chineseConverter,
                    applicationScope = applicationScope,
                ) as T
            }
        }
    }
}
