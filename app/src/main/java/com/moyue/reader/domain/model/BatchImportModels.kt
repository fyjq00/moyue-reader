package com.moyue.reader.domain.model

data class BatchImportProgress(
    val completedCount: Int,
    val totalCount: Int,
    val currentLabel: String,
)

data class BatchImportResult(
    val importedBooks: List<Book>,
    val createdCollections: List<BookCollection>,
    val failedItems: List<Pair<String, String>> = emptyList(),
) {
    val importedCount: Int get() = importedBooks.size
    val createdCollectionCount: Int get() = createdCollections.size
    val failedCount: Int get() = failedItems.size
}
