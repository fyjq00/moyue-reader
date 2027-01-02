package com.moyue.reader.core.comic

import com.moyue.reader.domain.model.BookFormat

data class ComicPageEntry(
    val index: Int,
    val locator: String,
    val displayName: String,
    val sectionIndex: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
)

data class ComicSection(
    val index: Int,
    val title: String,
    val startPageIndex: Int,
    val pageCount: Int,
)

data class ComicManifest(
    val version: Int = MANIFEST_VERSION,
    val format: BookFormat,
    val title: String,
    val author: String,
    val pages: List<ComicPageEntry>,
    val sections: List<ComicSection>,
    val folderDocId: String? = null,
    val parentFolderDocId: String? = null,
) {
    companion object {
        const val MANIFEST_VERSION = 1
        const val MANIFEST_FILE_NAME = "comic_manifest.json"
    }
}

enum class PageSlice {
    FULL,
    LEFT_HALF,
    RIGHT_HALF,
}

data class LogicalComicPage(
    val logicalIndex: Int,
    val physicalPageIndex: Int,
    val pageEntry: ComicPageEntry,
    val slice: PageSlice = PageSlice.FULL,
)

object ComicLogicalPageBuilder {

    const val SPREAD_ASPECT_RATIO_THRESHOLD = 1.15f

    /**
     * Builds logical pages for the reader, optionally splitting wide landscape spreads
     * (`width / height > 1.15f`) into two half-pages ordered by reading direction.
     */
    fun build(
        pages: List<ComicPageEntry>,
        pageDimensions: Map<Int, Pair<Int, Int>> = emptyMap(),
        splitSpreads: Boolean,
        isRtl: Boolean,
    ): List<LogicalComicPage> {
        if (pages.isEmpty()) return emptyList()
        val result = ArrayList<LogicalComicPage>(pages.size)
        var logicalIdx = 0

        for (page in pages) {
            val dims = pageDimensions[page.index] ?: (page.width to page.height)
            val w = dims.first
            val h = dims.second
            val isSpread = splitSpreads && w > 0 && h > 0 && (w.toFloat() / h.toFloat()) > SPREAD_ASPECT_RATIO_THRESHOLD

            if (isSpread) {
                val firstSlice = if (isRtl) PageSlice.RIGHT_HALF else PageSlice.LEFT_HALF
                val secondSlice = if (isRtl) PageSlice.LEFT_HALF else PageSlice.RIGHT_HALF
                result.add(
                    LogicalComicPage(
                        logicalIndex = logicalIdx++,
                        physicalPageIndex = page.index,
                        pageEntry = page,
                        slice = firstSlice,
                    ),
                )
                result.add(
                    LogicalComicPage(
                        logicalIndex = logicalIdx++,
                        physicalPageIndex = page.index,
                        pageEntry = page,
                        slice = secondSlice,
                    ),
                )
            } else {
                result.add(
                    LogicalComicPage(
                        logicalIndex = logicalIdx++,
                        physicalPageIndex = page.index,
                        pageEntry = page,
                        slice = PageSlice.FULL,
                    ),
                )
            }
        }
        return result
    }

    /**
     * Groups a naturally sorted list of archive/folder image paths into comic sections
     * based on their parent directories (ignoring a single top-level wrapper folder).
     */
    fun buildSectionsFromPaths(
        sortedPaths: List<String>,
        fallbackSectionTitle: String = "全本",
    ): Pair<List<ComicPageEntry>, List<ComicSection>> {
        if (sortedPaths.isEmpty()) return emptyList<ComicPageEntry>() to emptyList()

        val normalized = sortedPaths.map { it.replace('\\', '/').trim('/') }
        // Strip a single common root folder if every entry shares it (e.g. "MyManga/ch01/01.jpg")
        val splitPaths = normalized.map { it.split('/') }
        val stripped = if (splitPaths.all { it.size >= 2 } && splitPaths.map { it[0] }.distinct().size == 1) {
            splitPaths.map { it.drop(1) }
        } else {
            splitPaths
        }

        val folderNames = stripped.map { parts ->
            if (parts.size >= 2) {
                parts.dropLast(1).joinToString(" / ")
            } else {
                ""
            }
        }
        val distinctNonEmptyFolders = folderNames.filter { it.isNotEmpty() }.distinct()
        val hasMultipleSections = distinctNonEmptyFolders.size >= 2 ||
            (distinctNonEmptyFolders.size == 1 && folderNames.any { it.isEmpty() })

        if (!hasMultipleSections) {
            val sectionTitle = distinctNonEmptyFolders.firstOrNull() ?: fallbackSectionTitle
            val pages = sortedPaths.mapIndexed { idx, path ->
                ComicPageEntry(
                    index = idx,
                    locator = path,
                    displayName = path.substringAfterLast('/').substringAfterLast('\\'),
                    sectionIndex = 0,
                )
            }
            val sections = listOf(
                ComicSection(
                    index = 0,
                    title = sectionTitle,
                    startPageIndex = 0,
                    pageCount = pages.size,
                ),
            )
            return pages to sections
        }

        val sections = mutableListOf<ComicSection>()
        val pages = ArrayList<ComicPageEntry>(sortedPaths.size)
        var currentFolder: String? = null
        var currentSectionIndex = -1
        var currentStart = 0

        for (i in sortedPaths.indices) {
            val folderLabel = folderNames[i].ifEmpty { "扉页 / 其他" }
            if (folderLabel != currentFolder) {
                if (currentSectionIndex >= 0) {
                    sections.add(
                        ComicSection(
                            index = currentSectionIndex,
                            title = currentFolder ?: fallbackSectionTitle,
                            startPageIndex = currentStart,
                            pageCount = i - currentStart,
                        ),
                    )
                }
                currentFolder = folderLabel
                currentSectionIndex++
                currentStart = i
            }
            pages.add(
                ComicPageEntry(
                    index = i,
                    locator = sortedPaths[i],
                    displayName = sortedPaths[i].substringAfterLast('/').substringAfterLast('\\'),
                    sectionIndex = currentSectionIndex,
                ),
            )
        }
        if (currentSectionIndex >= 0) {
            sections.add(
                ComicSection(
                    index = currentSectionIndex,
                    title = currentFolder ?: fallbackSectionTitle,
                    startPageIndex = currentStart,
                    pageCount = sortedPaths.size - currentStart,
                ),
            )
        }
        return pages to sections
    }
}
