package com.moyue.reader.core.comic

data class ScannedFile(
    val name: String,
    val uri: String,
    val sizeBytes: Long = 0L,
)

data class ScannedDirectory(
    val name: String,
    val files: List<ScannedFile> = emptyList(),
    val subdirectories: List<ScannedDirectory> = emptyList(),
    val docId: String? = null,
    val parentDocId: String? = null,
)

sealed interface ImportPlanNode {
    data class CollectionNode(
        val name: String,
        val children: List<ImportPlanNode>,
    ) : ImportPlanNode

    data class ImageComicNode(
        val title: String,
        val images: List<ScannedFile>,
        val folderDocId: String? = null,
        val parentFolderDocId: String? = null,
    ) : ImportPlanNode

    data class FileBookNode(
        val file: ScannedFile,
    ) : ImportPlanNode
}

/**
 * Pure-Kotlin planner that converts a scanned directory tree into a multi-level
 * collection + book import plan.
 *
 * Comic folder rules:
 * - Hidden / junk folders (`.*`, `__MACOSX`) and empty branches are pruned.
 * - A leaf (smallest) folder containing only images becomes a single [ImportPlanNode.ImageComicNode].
 * - A parent folder containing valid subfolders (or multiple comic items) becomes an
 *   [ImportPlanNode.CollectionNode], recursively supporting arbitrarily nested collections.
 * - If a parent folder contains BOTH direct images AND valid subfolders/archives, the parent
 *   becomes a collection and its direct images are preserved as an [ImportPlanNode.ImageComicNode]
 *   inside that collection so no images are lost.
 * - Comic archive files (CBZ/ZIP/CBR/RAR/CB7/7Z/PDF/EPUB) found in the tree are also included.
 */
object FolderImportPlanner {

    private val COMIC_ARCHIVE_EXTENSIONS = setOf(
        "cbz", "zip", "cbr", "rar", "cb7", "7z", "pdf",
    )

    private val NOVEL_EXTENSIONS = setOf(
        "txt", "text", "epub",
    )

    fun isIgnoredDirectoryName(name: String): Boolean {
        val trimmed = name.trim()
        return trimmed.isEmpty() ||
            trimmed.startsWith(".") ||
            trimmed == "__MACOSX"
    }

    fun isComicArchiveFileName(fileName: String): Boolean {
        if (fileName.startsWith(".") || fileName.equals("Thumbs.db", ignoreCase = true)) {
            return false
        }
        val dot = fileName.lastIndexOf('.')
        if (dot <= 0 || dot == fileName.lastIndex) return false
        val ext = fileName.substring(dot + 1).lowercase()
        return ext in COMIC_ARCHIVE_EXTENSIONS
    }

    fun isNovelFileName(fileName: String): Boolean {
        if (fileName.startsWith(".")) return false
        val dot = fileName.lastIndexOf('.')
        if (dot <= 0 || dot == fileName.lastIndex) return false
        val ext = fileName.substring(dot + 1).lowercase()
        return ext in NOVEL_EXTENSIONS
    }

    fun planComicFolder(
        root: ScannedDirectory,
        isExtraComicArchive: (ScannedFile) -> Boolean = { false },
    ): ImportPlanNode? {
        return planComicDirectory(
            dir = root,
            isRoot = true,
            isExtraComicArchive = isExtraComicArchive,
        )
    }

    private fun planComicDirectory(
        dir: ScannedDirectory,
        isRoot: Boolean,
        isExtraComicArchive: (ScannedFile) -> Boolean,
    ): ImportPlanNode? {
        if (!isRoot && isIgnoredDirectoryName(dir.name)) {
            return null
        }

        val cleanName = dir.name.trim().ifEmpty { "本地漫画文件夹" }

        val directImages = dir.files
            .filter { NaturalOrderComparator.isSupportedImageName(it.name) }
            .sortedWith(compareBy(NaturalOrderComparator) { it.name })

        val directArchives = dir.files
            .filter { !NaturalOrderComparator.isSupportedImageName(it.name) }
            .filter { isComicArchiveFileName(it.name) || isExtraComicArchive(it) }
            .sortedWith(compareBy(NaturalOrderComparator) { it.name })

        val childNodes = dir.subdirectories
            .sortedWith(compareBy(NaturalOrderComparator) { it.name })
            .mapNotNull { sub ->
                planComicDirectory(
                    dir = sub,
                    isRoot = false,
                    isExtraComicArchive = isExtraComicArchive,
                )
            }

        if (directImages.isEmpty() && directArchives.isEmpty() && childNodes.isEmpty()) {
            return null
        }

        // Smallest (leaf) image folder -> single comic book
        if (childNodes.isEmpty() && directArchives.isEmpty() && directImages.isNotEmpty()) {
            return ImportPlanNode.ImageComicNode(
                title = cleanName,
                images = directImages,
                folderDocId = dir.docId,
                parentFolderDocId = if (isRoot) null else dir.parentDocId,
            )
        }

        // Root folder containing only a single archive file -> import directly without wrapper collection
        if (isRoot && childNodes.isEmpty() && directImages.isEmpty() && directArchives.size == 1) {
            return ImportPlanNode.FileBookNode(directArchives.first())
        }

        val children = buildList {
            if (directImages.isNotEmpty()) {
                // Direct images inside a mixed parent folder: keep inside this folder (parentFolderDocId = null
                // so packing creates <name>.cbz inside this folder without deleting sibling subfolders)
                add(
                    ImportPlanNode.ImageComicNode(
                        title = cleanName,
                        images = directImages,
                        folderDocId = dir.docId,
                        parentFolderDocId = null,
                    ),
                )
            }
            directArchives.forEach { archive ->
                add(ImportPlanNode.FileBookNode(archive))
            }
            addAll(childNodes)
        }

        return ImportPlanNode.CollectionNode(
            name = cleanName,
            children = children,
        )
    }

    fun planNovelFolder(
        root: ScannedDirectory,
        isSupportedNovelFile: (ScannedFile) -> Boolean = { isNovelFileName(it.name) },
    ): ImportPlanNode? {
        return planNovelDirectory(
            dir = root,
            isRoot = true,
            isSupportedNovelFile = isSupportedNovelFile,
        )
    }

    private fun planNovelDirectory(
        dir: ScannedDirectory,
        isRoot: Boolean,
        isSupportedNovelFile: (ScannedFile) -> Boolean,
    ): ImportPlanNode? {
        if (!isRoot && isIgnoredDirectoryName(dir.name)) {
            return null
        }

        val cleanName = dir.name.trim().ifEmpty { "本地小说文件夹" }

        val directBooks = dir.files
            .filter { isSupportedNovelFile(it) }
            .sortedWith(compareBy(NaturalOrderComparator) { it.name })

        val childNodes = dir.subdirectories
            .sortedWith(compareBy(NaturalOrderComparator) { it.name })
            .mapNotNull { sub ->
                planNovelDirectory(
                    dir = sub,
                    isRoot = false,
                    isSupportedNovelFile = isSupportedNovelFile,
                )
            }

        if (directBooks.isEmpty() && childNodes.isEmpty()) {
            return null
        }

        // Root folder with just 1 novel file and no subfolders -> single book without wrapper collection
        if (isRoot && childNodes.isEmpty() && directBooks.size == 1) {
            return ImportPlanNode.FileBookNode(directBooks.first())
        }

        val children = buildList {
            directBooks.forEach { bookFile ->
                add(ImportPlanNode.FileBookNode(bookFile))
            }
            addAll(childNodes)
        }

        return ImportPlanNode.CollectionNode(
            name = cleanName,
            children = children,
        )
    }

    fun countBooks(node: ImportPlanNode?): Int = when (node) {
        null -> 0
        is ImportPlanNode.ImageComicNode -> 1
        is ImportPlanNode.FileBookNode -> 1
        is ImportPlanNode.CollectionNode -> node.children.sumOf { countBooks(it) }
    }

    fun countCollections(node: ImportPlanNode?): Int = when (node) {
        null -> 0
        is ImportPlanNode.ImageComicNode -> 0
        is ImportPlanNode.FileBookNode -> 0
        is ImportPlanNode.CollectionNode -> 1 + node.children.sumOf { countCollections(it) }
    }
}
