package com.moyue.reader.ui.comic

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.moyue.reader.core.comic.ComicLogicalPageBuilder
import com.moyue.reader.core.comic.ComicManifest
import com.moyue.reader.core.comic.ComicManifestStore
import com.moyue.reader.core.comic.ComicPageDecoder
import com.moyue.reader.core.comic.ComicSection
import com.moyue.reader.core.comic.DecodedComicPage
import com.moyue.reader.core.comic.LogicalComicPage
import com.moyue.reader.data.local.ReaderPreferencesStore
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.ComicReadingMode
import com.moyue.reader.domain.model.ComicScaleType
import com.moyue.reader.domain.model.ReaderSettings
import com.moyue.reader.domain.repository.BookRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class ComicReaderUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val book: Book? = null,
    val title: String = "",
    val readingMode: ComicReadingMode = ComicReadingMode.RTL,
    val settings: ReaderSettings = ReaderSettings(),
    val sections: List<ComicSection> = emptyList(),
    val logicalPages: List<LogicalComicPage> = emptyList(),
    val currentLogicalIndex: Int = 0,
    val totalPhysicalPages: Int = 0,
    val jumpGeneration: Long = 0L,
) {
    val currentLogicalPage: LogicalComicPage?
        get() = logicalPages.getOrNull(currentLogicalIndex)

    val currentPhysicalPageIndex: Int
        get() = currentLogicalPage?.physicalPageIndex ?: 0

    val currentSection: ComicSection?
        get() {
            val secIdx = currentLogicalPage?.pageEntry?.sectionIndex ?: 0
            return sections.getOrNull(secIdx) ?: sections.firstOrNull()
        }
}

class ComicReaderViewModel(
    private val appContext: Context,
    private val bookId: String,
    private val bookRepository: BookRepository,
    private val preferencesStore: ReaderPreferencesStore,
    private val applicationScope: CoroutineScope,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ComicReaderUiState(
            settings = preferencesStore.currentSettings,
            readingMode = preferencesStore.currentSettings.comicReadingMode,
        ),
    )
    val uiState: StateFlow<ComicReaderUiState> = _uiState.asStateFlow()

    private var manifest: ComicManifest? = null
    private var decoder: ComicPageDecoder? = null
    private val probedDimensions = ConcurrentHashMap<Int, Pair<Int, Int>>()
    private var saveProgressJob: Job? = null
    private var prefetchJob: Job? = null
    private var probeSpreadJob: Job? = null

    init {
        observePreferences()
        loadComic()
    }

    private fun observePreferences() {
        viewModelScope.launch {
            preferencesStore.settings.collect { newSettings ->
                val prevSettings = _uiState.value.settings
                val book = _uiState.value.book
                val effectiveMode = resolveReadingMode(book, newSettings)
                val splitChanged = prevSettings.comicSplitSpreads != newSettings.comicSplitSpreads
                val modeChanged = _uiState.value.readingMode != effectiveMode

                _uiState.update { state ->
                    state.copy(
                        settings = newSettings,
                        readingMode = effectiveMode,
                    )
                }

                if (splitChanged || modeChanged) {
                    rebuildLogicalPages(preservePhysicalIndex = _uiState.value.currentPhysicalPageIndex)
                    if (newSettings.comicSplitSpreads) {
                        scheduleSpreadProbingAround(_uiState.value.currentPhysicalPageIndex)
                    }
                }
            }
        }
    }

    private fun loadComic() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val book = bookRepository.getBook(bookId)
                    ?: throw IllegalStateException("未找到该漫画记录")
                val manifestFile = File(book.contentFilePath)
                if (!manifestFile.exists()) {
                    throw IllegalStateException("漫画索引文件缺失，请重新导入")
                }
                val loadedManifest = withContext(Dispatchers.IO) {
                    ComicManifestStore.read(manifestFile)
                }
                if (loadedManifest.pages.isEmpty()) {
                    throw IllegalStateException("该漫画没有可显示的页面")
                }

                loadedManifest.pages.forEach { p ->
                    if (p.width > 0 && p.height > 0) {
                        probedDimensions[p.index] = p.width to p.height
                    }
                }

                manifest = loadedManifest
                decoder?.close()
                decoder = ComicPageDecoder(appContext, book, loadedManifest)

                val currentSettings = preferencesStore.currentSettings
                val effectiveMode = resolveReadingMode(book, currentSettings)
                val logicalPages = ComicLogicalPageBuilder.build(
                    pages = loadedManifest.pages,
                    pageDimensions = probedDimensions,
                    splitSpreads = currentSettings.comicSplitSpreads && effectiveMode != ComicReadingMode.WEBTOON,
                    isRtl = effectiveMode == ComicReadingMode.RTL,
                )

                val savedPhysical = book.currentChapterIndex.coerceIn(0, loadedManifest.pages.lastIndex)
                val initialLogical = logicalPages.indexOfFirst { it.physicalPageIndex == savedPhysical }
                    .takeIf { it >= 0 } ?: 0

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = null,
                        book = book,
                        title = book.title,
                        readingMode = effectiveMode,
                        settings = currentSettings,
                        sections = loadedManifest.sections,
                        logicalPages = logicalPages,
                        currentLogicalIndex = initialLogical,
                        totalPhysicalPages = loadedManifest.pages.size,
                        jumpGeneration = it.jumpGeneration + 1L,
                    )
                }

                if (currentSettings.comicSplitSpreads && effectiveMode != ComicReadingMode.WEBTOON) {
                    scheduleSpreadProbingAround(savedPhysical)
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = t.message ?: "无法加载漫画",
                    )
                }
            }
        }
    }

    fun onLogicalPageChanged(logicalIndex: Int, targetWidthPx: Int) {
        val state = _uiState.value
        if (state.logicalPages.isEmpty()) return
        val clamped = logicalIndex.coerceIn(0, state.logicalPages.lastIndex)
        if (clamped == state.currentLogicalIndex) return

        _uiState.update { it.copy(currentLogicalIndex = clamped) }
        val physicalIndex = state.logicalPages[clamped].physicalPageIndex
        scheduleSaveProgress(physicalIndex)
        schedulePrefetch(clamped, targetWidthPx)

        if (state.settings.comicSplitSpreads && state.readingMode != ComicReadingMode.WEBTOON) {
            scheduleSpreadProbingAround(physicalIndex)
        }
    }

    fun jumpToLogicalIndex(logicalIndex: Int) {
        val state = _uiState.value
        if (state.logicalPages.isEmpty()) return
        val clamped = logicalIndex.coerceIn(0, state.logicalPages.lastIndex)
        _uiState.update {
            it.copy(
                currentLogicalIndex = clamped,
                jumpGeneration = it.jumpGeneration + 1L,
            )
        }
        val physicalIndex = state.logicalPages[clamped].physicalPageIndex
        scheduleSaveProgress(physicalIndex)
    }

    fun jumpToSection(section: ComicSection) {
        val state = _uiState.value
        val targetLogical = state.logicalPages.indexOfFirst {
            it.physicalPageIndex >= section.startPageIndex
        }.takeIf { it >= 0 } ?: 0
        jumpToLogicalIndex(targetLogical)
    }

    fun jumpToAdjacentSection(delta: Int) {
        val state = _uiState.value
        if (state.sections.size <= 1) return
        val currentIdx = state.currentSection?.index ?: 0
        val nextIdx = (currentIdx + delta).coerceIn(0, state.sections.lastIndex)
        if (nextIdx != currentIdx) {
            jumpToSection(state.sections[nextIdx])
        }
    }

    suspend fun decodeLogicalPage(
        logicalPage: LogicalComicPage,
        targetWidthPx: Int,
        enableVerticalTiling: Boolean,
    ): DecodedComicPage {
        val activeDecoder = decoder ?: throw IllegalStateException("解码器尚未初始化")
        val settings = _uiState.value.settings
        val decoded = activeDecoder.decodePage(
            page = logicalPage.pageEntry,
            slice = logicalPage.slice,
            targetWidthPx = targetWidthPx,
            autoTrimMargins = settings.comicAutoTrimMargins,
            enableVerticalTiling = enableVerticalTiling,
        )
        if (decoded.originalWidth > 0 && decoded.originalHeight > 0) {
            val prev = probedDimensions.put(
                logicalPage.physicalPageIndex,
                decoded.originalWidth to decoded.originalHeight,
            )
            if (prev == null &&
                settings.comicSplitSpreads &&
                _uiState.value.readingMode != ComicReadingMode.WEBTOON &&
                (decoded.originalWidth.toFloat() / decoded.originalHeight.toFloat()) > ComicLogicalPageBuilder.SPREAD_ASPECT_RATIO_THRESHOLD
            ) {
                rebuildLogicalPages(preservePhysicalIndex = _uiState.value.currentPhysicalPageIndex)
            }
        }
        return decoded
    }

    fun setReadingMode(mode: ComicReadingMode) {
        preferencesStore.setComicReadingMode(mode)
        viewModelScope.launch {
            bookRepository.updateComicReadingMode(bookId, mode.name)
            _uiState.update { state ->
                state.copy(
                    book = state.book?.copy(comicReadingMode = mode.name),
                    readingMode = mode,
                )
            }
            rebuildLogicalPages(preservePhysicalIndex = _uiState.value.currentPhysicalPageIndex)
        }
    }

    fun cycleReadingMode() {
        val next = when (_uiState.value.readingMode) {
            ComicReadingMode.RTL -> ComicReadingMode.LTR
            ComicReadingMode.LTR -> ComicReadingMode.WEBTOON
            ComicReadingMode.WEBTOON -> ComicReadingMode.RTL
        }
        setReadingMode(next)
    }

    fun setAutoTrimMargins(enabled: Boolean) {
        preferencesStore.setComicAutoTrimMargins(enabled)
    }

    fun setSplitSpreads(enabled: Boolean) {
        preferencesStore.setComicSplitSpreads(enabled)
    }

    fun setVolumeKeyPaging(enabled: Boolean) {
        preferencesStore.setComicVolumeKeyPaging(enabled)
    }

    fun setDarkBackground(enabled: Boolean) {
        preferencesStore.setComicDarkBackground(enabled)
    }

    fun setScaleType(scaleType: ComicScaleType) {
        preferencesStore.setComicScaleType(scaleType)
    }

    fun setKeepScreenOn(enabled: Boolean) {
        preferencesStore.setKeepScreenOn(enabled)
    }

    private fun rebuildLogicalPages(preservePhysicalIndex: Int) {
        val loadedManifest = manifest ?: return
        val state = _uiState.value
        val splitEnabled = state.settings.comicSplitSpreads && state.readingMode != ComicReadingMode.WEBTOON
        val newLogical = ComicLogicalPageBuilder.build(
            pages = loadedManifest.pages,
            pageDimensions = probedDimensions,
            splitSpreads = splitEnabled,
            isRtl = state.readingMode == ComicReadingMode.RTL,
        )
        val mappedIdx = newLogical.indexOfFirst { it.physicalPageIndex == preservePhysicalIndex }
            .takeIf { it >= 0 } ?: 0
        _uiState.update {
            it.copy(
                logicalPages = newLogical,
                currentLogicalIndex = mappedIdx,
                jumpGeneration = it.jumpGeneration + 1L,
            )
        }
    }

    private fun schedulePrefetch(centerLogicalIndex: Int, targetWidthPx: Int) {
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch(Dispatchers.IO) {
            val state = _uiState.value
            val pages = state.logicalPages
            val activeDecoder = decoder ?: return@launch
            val enableTiling = state.readingMode == ComicReadingMode.WEBTOON
            val offsets = listOf(1, 2, -1)
            for (delta in offsets) {
                val idx = centerLogicalIndex + delta
                if (idx in pages.indices) {
                    val item = pages[idx]
                    runCatching {
                        activeDecoder.decodePage(
                            page = item.pageEntry,
                            slice = item.slice,
                            targetWidthPx = targetWidthPx,
                            autoTrimMargins = state.settings.comicAutoTrimMargins,
                            enableVerticalTiling = enableTiling,
                        )
                    }
                }
            }
        }
    }

    private fun scheduleSpreadProbingAround(centerPhysicalIndex: Int) {
        val loadedManifest = manifest ?: return
        val activeDecoder = decoder ?: return
        probeSpreadJob?.cancel()
        probeSpreadJob = viewModelScope.launch(Dispatchers.IO) {
            var discoveredSpread = false
            val start = (centerPhysicalIndex - 2).coerceAtLeast(0)
            val end = (centerPhysicalIndex + 6).coerceAtMost(loadedManifest.pages.lastIndex)
            for (i in start..end) {
                if (probedDimensions.containsKey(i)) continue
                val dims = runCatching { activeDecoder.probeDimensions(loadedManifest.pages[i]) }
                    .getOrNull() ?: continue
                if (dims.first > 0 && dims.second > 0) {
                    probedDimensions[i] = dims
                    if (dims.first.toFloat() / dims.second.toFloat() > ComicLogicalPageBuilder.SPREAD_ASPECT_RATIO_THRESHOLD) {
                        discoveredSpread = true
                    }
                }
            }
            if (discoveredSpread) {
                rebuildLogicalPages(preservePhysicalIndex = _uiState.value.currentPhysicalPageIndex)
            }
        }
    }

    private fun scheduleSaveProgress(physicalPageIndex: Int) {
        saveProgressJob?.cancel()
        saveProgressJob = viewModelScope.launch {
            delay(350L)
            bookRepository.updateReadingProgress(bookId, physicalPageIndex, 0)
        }
    }

    private fun resolveReadingMode(book: Book?, settings: ReaderSettings): ComicReadingMode {
        val override = book?.comicReadingMode
        if (!override.isNullOrBlank()) {
            ComicReadingMode.entries.firstOrNull { it.name == override }?.let { return it }
        }
        return settings.comicReadingMode
    }

    override fun onCleared() {
        super.onCleared()
        saveProgressJob?.cancel()
        prefetchJob?.cancel()
        probeSpreadJob?.cancel()
        val finalPhysical = _uiState.value.currentPhysicalPageIndex
        if (_uiState.value.book != null) {
            applicationScope.launch {
                runCatching {
                    bookRepository.updateReadingProgress(bookId, finalPhysical, 0)
                }
            }
        }
        decoder?.close()
        decoder = null
    }

    companion object {
        fun factory(
            context: Context,
            bookId: String,
            bookRepository: BookRepository,
            preferencesStore: ReaderPreferencesStore,
            applicationScope: CoroutineScope,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ComicReaderViewModel(
                    appContext = context.applicationContext,
                    bookId = bookId,
                    bookRepository = bookRepository,
                    preferencesStore = preferencesStore,
                    applicationScope = applicationScope,
                ) as T
            }
        }
    }
}
