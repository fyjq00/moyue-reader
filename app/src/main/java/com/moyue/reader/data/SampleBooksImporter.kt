package com.moyue.reader.data

import android.content.Context
import com.moyue.reader.core.chinese.ChineseConverter
import com.moyue.reader.core.chinese.OpenCcChineseConverter
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.repository.BookRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class SampleImportResult(
    val importedBooks: List<Book>,
    val skippedCount: Int,
)

class SampleBooksImporter(
    private val context: Context,
    private val bookRepository: BookRepository,
    private val chineseConverter: ChineseConverter = OpenCcChineseConverter.instance,
) {
    private val importMutex = Mutex()

    suspend fun importBundledSamples(): SampleImportResult = importMutex.withLock {
        withContext(Dispatchers.IO) {
            val existingBooks = bookRepository.observeBooks().first()
            val existingNormalizedTitles = existingBooks.mapTo(HashSet()) { book ->
                normalizeTitle(book.title)
            }
            val existingSourceNames = existingBooks.mapTo(HashSet()) { book ->
                book.sourceFilePath.substringAfterLast('/')
            }

            val assetFiles = context.assets.list(SAMPLES_ASSET_DIR)
                ?.filter { name ->
                    name.endsWith(".txt", ignoreCase = true) ||
                        name.endsWith(".epub", ignoreCase = true)
                }
                ?.sorted()
                .orEmpty()

            val imported = mutableListOf<Book>()
            var skipped = 0

            for (fileName in assetFiles) {
                val expectedTitles = EXPECTED_SAMPLE_TITLES[fileName].orEmpty()
                val alreadyOnShelf = fileName in existingSourceNames ||
                    expectedTitles.any { normalizeTitle(it) in existingNormalizedTitles }
                if (alreadyOnShelf) {
                    skipped++
                    continue
                }

                val assetPath = "$SAMPLES_ASSET_DIR/$fileName"
                val book = context.assets.open(assetPath).use { inputStream ->
                    bookRepository.importBook(
                        inputStream = inputStream,
                        fileName = fileName,
                    )
                }
                existingNormalizedTitles.add(normalizeTitle(book.title))
                existingSourceNames.add(fileName)
                imported.add(book)
            }

            SampleImportResult(
                importedBooks = imported,
                skippedCount = skipped,
            )
        }
    }

    private fun normalizeTitle(title: String): String {
        return chineseConverter.toSimplified(title.trim()).lowercase()
    }

    companion object {
        private const val SAMPLES_ASSET_DIR = "samples"

        private val EXPECTED_SAMPLE_TITLES = mapOf(
            "剑影江湖_繁体示例.txt" to listOf("劍影江湖", "剑影江湖", "剑影江湖_繁体示例"),
            "墨阅使用指南.epub" to listOf("墨阅使用指南", "墨閱使用指南"),
        )
    }
}
