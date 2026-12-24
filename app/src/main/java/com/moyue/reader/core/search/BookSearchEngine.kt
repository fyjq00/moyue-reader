package com.moyue.reader.core.search

import com.moyue.reader.domain.model.Chapter
import com.moyue.reader.domain.model.SearchQuery
import com.moyue.reader.domain.model.SearchState
import kotlinx.coroutines.flow.Flow
import java.io.File

interface BookSearchEngine {
    fun search(
        contentFile: File,
        chapters: List<Chapter>,
        query: SearchQuery,
    ): Flow<SearchState>
}
