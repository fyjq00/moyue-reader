package com.moyue.reader.core.comic

import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.BookFormat
import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class CbzSourceEntry(
    val entryName: String,
    val openInputStream: () -> InputStream?,
)

data class CbzPackSummary(
    val packedEntryCount: Int,
    val entryNames: List<String>,
)

/**
 * Pure-Kotlin CBZ archive packer and filename / document-ID helper.
 * Uses level-0 (no re-compression) ZIP streaming because comic images (JPG/PNG/WebP)
 * are already compressed, making packing fast with zero quality loss and universal compatibility.
 */
object ComicCbzPacker {

    private const val STREAM_BUFFER_SIZE = 32 * 1024

    fun packStreamsToCbz(
        entries: List<CbzSourceEntry>,
        outputStream: OutputStream,
    ): CbzPackSummary {
        if (entries.isEmpty()) {
            throw IllegalArgumentException("没有可打包的图片文件")
        }

        val sorted = entries.sortedWith(compareBy(NaturalOrderComparator) { it.entryName })
        val usedNames = HashSet<String>(sorted.size)
        val writtenNames = ArrayList<String>(sorted.size)
        val buffer = ByteArray(STREAM_BUFFER_SIZE)

        ZipOutputStream(BufferedOutputStream(outputStream, STREAM_BUFFER_SIZE), Charsets.UTF_8).use { zos ->
            zos.setLevel(Deflater.NO_COMPRESSION)
            for (source in sorted) {
                val input = source.openInputStream() ?: continue
                val uniqueName = makeUniqueEntryName(sanitizeZipEntryName(source.entryName), usedNames)
                usedNames.add(uniqueName)
                input.use { stream ->
                    zos.putNextEntry(ZipEntry(uniqueName))
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        zos.write(buffer, 0, read)
                    }
                    zos.closeEntry()
                }
                writtenNames.add(uniqueName)
            }
            zos.finish()
        }

        if (writtenNames.isEmpty()) {
            throw IllegalArgumentException("未能读取到任何有效图片文件，打包失败")
        }
        return CbzPackSummary(
            packedEntryCount = writtenNames.size,
            entryNames = writtenNames,
        )
    }

    fun sanitizeCbzFileName(title: String): String {
        val base = sanitizeFileBaseName(title)
            .removeSuffixIgnoringCase(".cbz")
            .removeSuffixIgnoringCase(".zip")
            .trim()
            .ifEmpty { "comic" }
        return "$base.cbz"
    }

    fun exportFileNameForBook(book: Book): String {
        val base = sanitizeFileBaseName(book.title)
        val ext = when (book.format) {
            BookFormat.TXT -> "txt"
            BookFormat.EPUB, BookFormat.COMIC_EPUB -> "epub"
            BookFormat.CBZ, BookFormat.COMIC_FOLDER -> "cbz"
            BookFormat.CBR -> "cbr"
            BookFormat.CB7 -> "cb7"
            BookFormat.PDF -> "pdf"
        }
        val stripped = base.removeSuffixIgnoringCase(".$ext").trim().ifEmpty { "book" }
        return "$stripped.$ext"
    }

    fun shareMimeTypeForBooks(books: List<Book>): String {
        if (books.size != 1) return "*/*"
        return when (books.first().format) {
            BookFormat.TXT -> "text/plain"
            BookFormat.EPUB, BookFormat.COMIC_EPUB -> "application/epub+zip"
            BookFormat.PDF -> "application/pdf"
            BookFormat.CBZ, BookFormat.COMIC_FOLDER -> "application/octet-stream"
            BookFormat.CBR, BookFormat.CB7 -> "application/octet-stream"
        }
    }

    /**
     * Derives `(leafFolderDocId, parentFolderDocId)` from a SAF tree document ID and the
     * document ID of a child image inside that tree.
     *
     * Returns `parentFolderDocId == null` when the leaf folder IS the tree root itself
     * (meaning SAF write permission only covers inside the leaf folder, not its parent).
     */
    fun deriveFolderDocIds(
        treeDocId: String,
        firstPageDocId: String,
    ): Pair<String, String?>? {
        if (treeDocId.isBlank() || firstPageDocId.isBlank()) return null
        if (firstPageDocId == treeDocId) return treeDocId to null

        val lastSlash = firstPageDocId.lastIndexOf('/')
        if (lastSlash <= 0) {
            return treeDocId to null
        }
        val leafDocId = firstPageDocId.substring(0, lastSlash)
        if (leafDocId == treeDocId || !leafDocId.startsWith("$treeDocId/")) {
            return treeDocId to null
        }
        val parentSlash = leafDocId.lastIndexOf('/')
        val parentDocId = if (parentSlash > 0) {
            leafDocId.substring(0, parentSlash)
        } else {
            treeDocId
        }
        return leafDocId to parentDocId
    }

    private fun sanitizeFileBaseName(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_")
            .trimStart('.', ' ')
            .trimEnd('.', ' ')
        return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") "book" else cleaned
    }

    private fun sanitizeZipEntryName(raw: String): String {
        val normalized = raw.replace('\\', '/').trim('/')
        val parts = normalized.split('/').filter { it.isNotBlank() && it != "." && it != ".." }
        return if (parts.isEmpty()) "page.jpg" else parts.joinToString("/")
    }

    private fun makeUniqueEntryName(candidate: String, usedNames: Set<String>): String {
        if (candidate !in usedNames) return candidate
        val dot = candidate.lastIndexOf('.')
        val stem = if (dot > 0) candidate.substring(0, dot) else candidate
        val ext = if (dot > 0) candidate.substring(dot) else ""
        var counter = 2
        while (true) {
            val next = "${stem}_$counter$ext"
            if (next !in usedNames) return next
            counter++
        }
    }

    private fun String.removeSuffixIgnoringCase(suffix: String): String {
        return if (endsWith(suffix, ignoreCase = true) && length > suffix.length) {
            substring(0, length - suffix.length)
        } else {
            this
        }
    }
}
