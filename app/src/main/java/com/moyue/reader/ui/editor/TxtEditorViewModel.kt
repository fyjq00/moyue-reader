package com.moyue.reader.ui.editor

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.Chapter
import com.moyue.reader.domain.repository.BookRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TxtEditorUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val book: Book? = null,
    val chapters: List<Chapter> = emptyList(),
    val currentChapterIndex: Int = 0,
    val chapterTitle: String = "",
    val bodyText: String = "",
    val originalTitle: String = "",
    val originalBody: String = "",
) {
    val hasUnsavedChanges: Boolean
        get() = chapterTitle != originalTitle || bodyText != originalBody

    val bodyCharCount: Int
        get() = bodyText.count { !it.isWhitespace() }
}

class TxtEditorViewModel(
    private val bookId: String,
    private val initialChapterIndex: Int,
    private val bookRepository: BookRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TxtEditorUiState())
    val uiState: StateFlow<TxtEditorUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    init {
        loadBookAndChapter(initialChapterIndex)
    }

    private fun loadBookAndChapter(targetChapterIndex: Int) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching {
                val book = bookRepository.getBook(bookId)
                    ?: throw IllegalStateException("未找到该 TXT 书籍")
                val chapters = bookRepository.getChapters(bookId)
                val safeIdx = if (chapters.isEmpty()) {
                    0
                } else {
                    targetChapterIndex.coerceIn(0, chapters.lastIndex)
                }
                val currentCh = chapters.getOrNull(safeIdx)
                val rawContent = if (currentCh != null) {
                    bookRepository.getChapterContent(bookId, safeIdx)
                } else {
                    ""
                }
                val (parsedTitle, parsedBody) = splitHeaderAndBody(
                    chapterTitle = currentCh?.title ?: "第一章",
                    rawContent = rawContent,
                )
                Triple(book, chapters, Triple(safeIdx, parsedTitle, parsedBody))
            }.onSuccess { (book, chapters, chapterData) ->
                val (safeIdx, title, body) = chapterData
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = null,
                        book = book,
                        chapters = chapters,
                        currentChapterIndex = safeIdx,
                        chapterTitle = title,
                        bodyText = body,
                        originalTitle = title,
                        originalBody = body,
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = error.message ?: "加载 TXT 章节失败",
                    )
                }
            }
        }
    }

    fun updateChapterTitle(title: String) {
        _uiState.update { it.copy(chapterTitle = title) }
    }

    fun updateBodyText(body: String) {
        _uiState.update { it.copy(bodyText = body) }
    }

    fun selectChapter(chapterIndex: Int) {
        if (chapterIndex == _uiState.value.currentChapterIndex && !_uiState.value.isLoading) return
        loadBookAndChapter(chapterIndex)
    }

    fun saveCurrentChapter(onSaved: (() -> Unit)? = null) {
        val state = _uiState.value
        if (state.isSaving || state.book == null) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            runCatching {
                bookRepository.saveTxtChapterEdit(
                    bookId = bookId,
                    chapterIndex = state.currentChapterIndex,
                    newTitle = state.chapterTitle,
                    newBody = state.bodyText,
                )
            }.onSuccess { updatedChapters ->
                val updatedCh = updatedChapters.getOrNull(state.currentChapterIndex)
                val cleanTitle = updatedCh?.title ?: state.chapterTitle.trim().ifEmpty { "第 ${state.currentChapterIndex + 1} 章" }
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        chapters = updatedChapters,
                        chapterTitle = cleanTitle,
                        originalTitle = cleanTitle,
                        originalBody = state.bodyText,
                    )
                }
                _events.tryEmit("已保存章节并同步 TXT 文件")
                onSaved?.invoke()
            }.onFailure { error ->
                _uiState.update { it.copy(isSaving = false) }
                _events.tryEmit("保存失败：${error.message ?: "未知错误"}")
            }
        }
    }

    fun addNewChapter(title: String, initialBody: String = "") {
        val state = _uiState.value
        if (state.isSaving || state.book == null) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            runCatching {
                if (state.hasUnsavedChanges) {
                    bookRepository.saveTxtChapterEdit(
                        bookId = bookId,
                        chapterIndex = state.currentChapterIndex,
                        newTitle = state.chapterTitle,
                        newBody = state.bodyText,
                    )
                }
                bookRepository.appendTxtChapter(
                    bookId = bookId,
                    chapterTitle = title,
                    body = initialBody,
                )
            }.onSuccess { updatedChapters ->
                val newIndex = updatedChapters.lastIndex.coerceAtLeast(0)
                val newTitle = updatedChapters.getOrNull(newIndex)?.title ?: title
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        chapters = updatedChapters,
                        currentChapterIndex = newIndex,
                        chapterTitle = newTitle,
                        bodyText = initialBody,
                        originalTitle = newTitle,
                        originalBody = initialBody,
                    )
                }
                _events.tryEmit("已新增章节「$newTitle」")
            }.onFailure { error ->
                _uiState.update { it.copy(isSaving = false) }
                _events.tryEmit("新增章节失败：${error.message ?: "未知错误"}")
            }
        }
    }

    fun deleteChapter(chapterIndex: Int) {
        val state = _uiState.value
        if (state.isSaving || state.book == null) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            runCatching {
                bookRepository.deleteTxtChapter(bookId = bookId, chapterIndex = chapterIndex)
            }.onSuccess { updatedChapters ->
                _uiState.update { it.copy(isSaving = false) }
                val nextIdx = chapterIndex.coerceIn(0, updatedChapters.lastIndex.coerceAtLeast(0))
                _events.tryEmit("已删除章节")
                loadBookAndChapter(nextIdx)
            }.onFailure { error ->
                _uiState.update { it.copy(isSaving = false) }
                _events.tryEmit("删除失败：${error.message ?: "未知错误"}")
            }
        }
    }

    fun exportToUri(uri: Uri) {
        val state = _uiState.value
        if (state.isSaving || state.book == null) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            runCatching {
                if (state.hasUnsavedChanges) {
                    bookRepository.saveTxtChapterEdit(
                        bookId = bookId,
                        chapterIndex = state.currentChapterIndex,
                        newTitle = state.chapterTitle,
                        newBody = state.bodyText,
                    )
                }
                bookRepository.exportTxtToUri(bookId, uri)
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        originalTitle = it.chapterTitle,
                        originalBody = it.bodyText,
                    )
                }
                _events.tryEmit("已成功导出 TXT 文件")
            }.onFailure { error ->
                _uiState.update { it.copy(isSaving = false) }
                _events.tryEmit("导出失败：${error.message ?: "未知错误"}")
            }
        }
    }

    companion object {
        internal fun splitHeaderAndBody(
            chapterTitle: String,
            rawContent: String,
        ): Pair<String, String> {
            val normalized = rawContent.replace("\r\n", "\n").replace('\r', '\n').trimEnd('\n')
            if (normalized.isEmpty()) return chapterTitle to ""
            val firstNl = normalized.indexOf('\n')
            val firstLine = if (firstNl >= 0) normalized.substring(0, firstNl) else normalized
            return if (firstLine.trim() == chapterTitle.trim()) {
                val rest = if (firstNl >= 0) normalized.substring(firstNl + 1).trimStart('\n') else ""
                chapterTitle to rest
            } else {
                chapterTitle to normalized
            }
        }

        fun factory(
            bookId: String,
            initialChapterIndex: Int,
            bookRepository: BookRepository,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return TxtEditorViewModel(
                    bookId = bookId,
                    initialChapterIndex = initialChapterIndex,
                    bookRepository = bookRepository,
                ) as T
            }
        }
    }
}
