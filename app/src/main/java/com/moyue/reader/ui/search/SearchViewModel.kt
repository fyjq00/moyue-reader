package com.moyue.reader.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.moyue.reader.core.chinese.ChineseConverter
import com.moyue.reader.data.local.ReaderPreferencesStore
import com.moyue.reader.domain.model.SearchHistory
import com.moyue.reader.domain.model.SearchQuery
import com.moyue.reader.domain.model.SearchSortMode
import com.moyue.reader.domain.model.SearchState
import com.moyue.reader.domain.repository.BookRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val bookTitle: String = "",
    val keyword: String = "",
    val sortMode: SearchSortMode = SearchSortMode.FIRST_OCCURRENCE,
    val crossScriptMatch: Boolean = true,
    val includeAfterCurrent: Boolean = true,
    val hasReadingProgress: Boolean = false,
    val searchState: SearchState = SearchState(),
    val searchHistory: List<SearchHistory> = emptyList(),
    val hasSearched: Boolean = false,
    val convertOutputToSimplified: Boolean = false,
    val searchGeneration: Long = 0L,
)

class SearchViewModel(
    private val bookId: String,
    private val currentChapterIndex: Int,
    private val currentCharOffset: Int,
    private val bookRepository: BookRepository,
    private val preferencesStore: ReaderPreferencesStore,
    private val chineseConverter: ChineseConverter,
) : ViewModel() {

    private val hasReadingProgress = currentChapterIndex > 0 || currentCharOffset > 0

    private val _uiState = MutableStateFlow(
        SearchUiState(
            sortMode = SearchSortMode.FIRST_OCCURRENCE,
            crossScriptMatch = preferencesStore.settings.value.crossScriptSearch,
            includeAfterCurrent = true,
            hasReadingProgress = hasReadingProgress,
            convertOutputToSimplified = preferencesStore.settings.value.convertToSimplified,
        ),
    )
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    init {
        observeBookAndPreferences()
        observeSearchHistory()
    }

    private fun observeBookAndPreferences() {
        viewModelScope.launch {
            combine(
                bookRepository.observeBook(bookId),
                preferencesStore.settings,
            ) { book, settings ->
                val convertToSimplified = book?.convertToSimplifiedOverride ?: settings.convertToSimplified
                val displayTitle = if (book == null) {
                    ""
                } else if (convertToSimplified) {
                    chineseConverter.toSimplified(book.title)
                } else {
                    book.title
                }
                displayTitle to convertToSimplified
            }.collect { (displayTitle, convertToSimplified) ->
                val prevSimplified = _uiState.value.convertOutputToSimplified
                _uiState.update { state ->
                    state.copy(
                        bookTitle = displayTitle,
                        convertOutputToSimplified = convertToSimplified,
                    )
                }
                if (convertToSimplified != prevSimplified &&
                    _uiState.value.hasSearched &&
                    _uiState.value.keyword.isNotBlank()
                ) {
                    executeSearch()
                }
            }
        }
    }

    private fun observeSearchHistory() {
        viewModelScope.launch {
            bookRepository.observeSearchHistory(bookId).collect { history ->
                _uiState.update { it.copy(searchHistory = history) }
            }
        }
    }

    fun updateKeyword(keyword: String) {
        if (keyword.isEmpty()) {
            searchJob?.cancel()
            _uiState.update {
                it.copy(
                    keyword = "",
                    hasSearched = false,
                    searchState = SearchState(),
                )
            }
        } else {
            _uiState.update { it.copy(keyword = keyword) }
        }
    }

    fun selectSortMode(mode: SearchSortMode) {
        val current = _uiState.value
        if (current.sortMode == mode && current.hasSearched) return
        _uiState.update { it.copy(sortMode = mode) }
        if (current.keyword.isNotBlank()) {
            executeSearch()
        }
    }

    fun toggleCrossScript() {
        val nextValue = !_uiState.value.crossScriptMatch
        _uiState.update { it.copy(crossScriptMatch = nextValue) }
        if (_uiState.value.hasSearched && _uiState.value.keyword.isNotBlank()) {
            executeSearch()
        }
    }

    fun toggleIncludeAfterCurrent() {
        val nextValue = !_uiState.value.includeAfterCurrent
        _uiState.update { it.copy(includeAfterCurrent = nextValue) }
        if (_uiState.value.hasSearched && _uiState.value.keyword.isNotBlank()) {
            executeSearch()
        }
    }

    fun executeSearch(keywordOverride: String? = null) {
        val rawKeyword = keywordOverride ?: _uiState.value.keyword
        val trimmed = rawKeyword.trim()

        if (keywordOverride != null) {
            _uiState.update { it.copy(keyword = keywordOverride) }
        }

        if (trimmed.isEmpty()) {
            searchJob?.cancel()
            _uiState.update {
                it.copy(
                    hasSearched = false,
                    searchState = SearchState(),
                )
            }
            return
        }

        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    hasSearched = true,
                    searchState = SearchState(isSearching = true),
                    searchGeneration = it.searchGeneration + 1L,
                )
            }

            launch {
                runCatching {
                    bookRepository.saveSearchHistory(bookId, trimmed)
                }
            }

            val snapshot = _uiState.value
            val query = SearchQuery(
                bookId = bookId,
                keyword = trimmed,
                sortMode = snapshot.sortMode,
                currentChapterIndex = currentChapterIndex,
                currentCharOffset = currentCharOffset,
                convertOutputToSimplified = snapshot.convertOutputToSimplified,
                crossScriptMatch = snapshot.crossScriptMatch,
                includeAfterCurrent = snapshot.includeAfterCurrent,
            )

            bookRepository.searchInBook(query).collect { state ->
                _uiState.update { it.copy(searchState = state) }
            }
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch {
            bookRepository.deleteSearchHistoryItem(id)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            bookRepository.clearSearchHistory(bookId)
        }
    }

    companion object {
        fun factory(
            bookId: String,
            currentChapterIndex: Int,
            currentCharOffset: Int,
            bookRepository: BookRepository,
            preferencesStore: ReaderPreferencesStore,
            chineseConverter: ChineseConverter,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SearchViewModel(
                    bookId = bookId,
                    currentChapterIndex = currentChapterIndex,
                    currentCharOffset = currentCharOffset,
                    bookRepository = bookRepository,
                    preferencesStore = preferencesStore,
                    chineseConverter = chineseConverter,
                ) as T
            }
        }
    }
}
