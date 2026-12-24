package com.moyue.reader.domain.model

enum class SearchSortMode {
    /** 从关键词第一次出现开始浏览（书籍正序：第1章 -> 末章，列表从顶部开始） */
    FIRST_OCCURRENCE,
    /** 按书籍正序排列（前文在前、后文在后），以当前阅读位置为锚点将最近出现的结果居中展示 */
    MOST_RECENT,
}

data class SearchQuery(
    val bookId: String,
    val keyword: String,
    val sortMode: SearchSortMode,
    val currentChapterIndex: Int,
    val currentCharOffset: Int,
    val convertOutputToSimplified: Boolean = false,
    val crossScriptMatch: Boolean = true,
    val includeAfterCurrent: Boolean = true,
    val maxResults: Int = 2000,
)

data class SearchMatch(
    val bookId: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffsetInChapter: Int,
    val globalCharOffset: Long,
    val snippet: String,
    val matchStartInSnippet: Int,
    val matchEndInSnippet: Int,
    val chapterDeltaFromCurrent: Int, // negative = before current chapter, 0 = same chapter, positive = after
    val isBeforeOrAtCurrent: Boolean,
)

data class SearchState(
    val matches: List<SearchMatch> = emptyList(),
    val scannedChapters: Int = 0,
    val totalChapters: Int = 0,
    val isSearching: Boolean = false,
    val beforeCurrentCount: Int = 0,
    val afterCurrentCount: Int = 0,
    val truncated: Boolean = false,
)

data class SearchHistory(
    val id: Long = 0L,
    val bookId: String,
    val keyword: String,
    val searchedAt: Long = System.currentTimeMillis(),
)
