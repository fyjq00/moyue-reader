package com.moyue.reader.domain.model

import android.net.Uri

data class BatchImportProgress(
    val completedCount: Int,
    val totalCount: Int,
    val currentLabel: String,
)

data class BatchImportResult(
    val importedBooks: List<Book>,
    val createdCollections: List<BookCollection>,
    val failedItems: List<Pair<String, String>> = emptyList(),
    val packedCbzCount: Int = 0,
) {
    val importedCount: Int get() = importedBooks.size
    val createdCollectionCount: Int get() = createdCollections.size
    val failedCount: Int get() = failedItems.size
}

data class BatchPackCbzResult(
    val packedCount: Int,
    val replacedOriginalCount: Int,
    val localFallbackCount: Int = 0,
    val failedItems: List<Pair<String, String>> = emptyList(),
) {
    val failedCount: Int get() = failedItems.size
}

data class BatchExportResult(
    val exportedCount: Int,
    val failedItems: List<Pair<String, String>> = emptyList(),
) {
    val failedCount: Int get() = failedItems.size
}

data class PreparedSharePayload(
    val uris: List<Uri>,
    val mimeType: String,
    val bookTitles: List<String>,
    val failedCount: Int = 0,
)
