package com.moyue.reader.core.comic

import com.moyue.reader.domain.model.BookFormat
import org.apache.commons.compress.archivers.zip.ZipFile
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.InputStream
import java.nio.channels.SeekableByteChannel

object ComicFormatDetector {

    enum class RarVersion {
        NONE,
        RAR4,
        RAR5,
    }

    fun detectRarVersion(header: ByteArray, length: Int): RarVersion {
        if (length >= 8 &&
            header[0] == 0x52.toByte() &&
            header[1] == 0x61.toByte() &&
            header[2] == 0x72.toByte() &&
            header[3] == 0x21.toByte() &&
            header[4] == 0x1A.toByte() &&
            header[5] == 0x07.toByte()
        ) {
            if (header[6] == 0x01.toByte() && header[7] == 0x00.toByte()) {
                return RarVersion.RAR5
            }
            if (header[6] == 0x00.toByte()) {
                return RarVersion.RAR4
            }
        }
        return RarVersion.NONE
    }

    fun isZipMagic(header: ByteArray, length: Int): Boolean {
        return length >= 4 &&
            header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            (header[2] == 0x03.toByte() || header[2] == 0x05.toByte()) &&
            (header[3] == 0x04.toByte() || header[3] == 0x06.toByte())
    }

    fun isPdfMagic(header: ByteArray, length: Int): Boolean {
        return length >= 4 &&
            header[0] == 0x25.toByte() &&
            header[1] == 0x50.toByte() &&
            header[2] == 0x44.toByte() &&
            header[3] == 0x46.toByte()
    }

    fun isSevenZMagic(header: ByteArray, length: Int): Boolean {
        return length >= 6 &&
            header[0] == 0x37.toByte() &&
            header[1] == 0x7A.toByte() &&
            header[2] == 0xBC.toByte() &&
            header[3] == 0xAF.toByte() &&
            header[4] == 0x27.toByte() &&
            header[5] == 0x1C.toByte()
    }

    /**
     * Classifies a file by its filename extension and leading magic bytes.
     * Note: `.epub` returns [BookFormat.EPUB] here; call [isComicEpub] to distinguish
     * image-based manga EPUBs ([BookFormat.COMIC_EPUB]) from text novel EPUBs.
     */
    fun detectBasicFormat(fileName: String, header: ByteArray, headerLen: Int): BookFormat? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val rarVer = detectRarVersion(header, headerLen)
        if (rarVer == RarVersion.RAR5) {
            throw IllegalArgumentException(
                "检测到 RAR5 格式压缩包，纯离线轻量引擎暂不支持 RAR5，请转存为 CBZ/ZIP 或 7Z 后导入",
            )
        }
        if (rarVer == RarVersion.RAR4) return BookFormat.CBR
        if (isPdfMagic(header, headerLen)) return BookFormat.PDF
        if (isSevenZMagic(header, headerLen)) return BookFormat.CB7
        if (isZipMagic(header, headerLen)) {
            return when (ext) {
                "epub" -> BookFormat.EPUB
                "cbz", "zip" -> BookFormat.CBZ
                else -> BookFormat.CBZ
            }
        }
        return when (ext) {
            "txt", "text", "log" -> BookFormat.TXT
            "epub" -> BookFormat.EPUB
            "cbz", "zip" -> BookFormat.CBZ
            "cbr", "rar" -> BookFormat.CBR
            "cb7", "7z" -> BookFormat.CB7
            "pdf" -> BookFormat.PDF
            else -> null
        }
    }

    /**
     * Inspects an EPUB archive to determine whether it is a fixed-layout or image-only manga EPUB.
     * Criteria:
     * 1. OPF metadata declares `rendition:layout` = `pre-paginated` and has >= 3 spine images, OR
     * 2. >= 65% of sampled spine XHTML pages embed an image (`<img>` / `<image>`) with < 90 text chars
     *    and total extracted comic pages >= 3.
     */
    fun isComicEpub(channel: SeekableByteChannel): Boolean {
        val zipFile = ZipFile.builder().setSeekableByteChannel(channel).get()
        return zipFile.use { zip ->
            inspectEpubZipIsComic(zip)
        }
    }

    internal fun inspectEpubZipIsComic(zip: ZipFile): Boolean {
        val opfPath = findOpfPath(zip) ?: return false
        val opfEntry = zip.getEntry(opfPath) ?: return false
        val opfXml = zip.getInputStream(opfEntry).use { it.readBytes().toString(Charsets.UTF_8) }
        val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())

        val isPrePaginated = opfDoc.select("meta").any { meta ->
            val prop = meta.attr("property").lowercase()
            val name = meta.attr("name").lowercase()
            val text = meta.text().trim().lowercase()
            val content = meta.attr("content").trim().lowercase()
            (prop == "rendition:layout" && text == "pre-paginated") ||
                (name == "fixed-layout" && content == "true")
        }

        val opfDir = opfPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        val idToHref = HashMap<String, String>()
        opfDoc.select("manifest > item").forEach { item ->
            val id = item.attr("id")
            val href = item.attr("href")
            if (id.isNotEmpty() && href.isNotEmpty()) {
                idToHref[id] = resolveRelativePath(opfDir, href)
            }
        }

        val spinePaths = opfDoc.select("spine > itemref").mapNotNull { ref ->
            idToHref[ref.attr("idref")]
        }
        if (spinePaths.size < 3) return false

        // Sample up to 24 evenly spaced spine pages for fast classification
        val sampleStep = maxOf(1, spinePaths.size / 24)
        var sampledCount = 0
        var imagePageCount = 0
        var totalTextChars = 0

        var idx = 0
        while (idx < spinePaths.size) {
            val path = spinePaths[idx]
            idx += sampleStep
            val entry = zip.getEntry(path) ?: continue
            val html = zip.getInputStream(entry).use { readBoundedText(it, 64 * 1024) }
            val doc = Jsoup.parse(html)
            val hasImage = doc.select("img[src], image[href], image[xlink\\:href]").isNotEmpty()
            val plainTextLen = doc.body()?.text()?.replace(Regex("\\s+"), "")?.length ?: 0
            sampledCount++
            totalTextChars += plainTextLen
            if (hasImage && plainTextLen < 90) {
                imagePageCount++
            }
        }

        if (sampledCount < 3) return false
        val imageRatio = imagePageCount.toFloat() / sampledCount.toFloat()
        val avgTextLen = totalTextChars.toFloat() / sampledCount.toFloat()

        return (isPrePaginated && imageRatio >= 0.5f) || (imageRatio >= 0.65f && avgTextLen < 90f)
    }

    internal fun findOpfPath(zip: ZipFile): String? {
        val containerEntry = zip.getEntry("META-INF/container.xml")
        if (containerEntry != null) {
            val xml = zip.getInputStream(containerEntry).use { it.readBytes().toString(Charsets.UTF_8) }
            val doc = Jsoup.parse(xml, "", Parser.xmlParser())
            val fullPath = doc.selectFirst("rootfile")?.attr("full-path")
            if (!fullPath.isNullOrBlank()) return fullPath
        }
        val entries = zip.entries
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (!entry.isDirectory && entry.name.endsWith(".opf", ignoreCase = true)) {
                return entry.name
            }
        }
        return null
    }

    internal fun resolveRelativePath(baseDir: String, relativeHref: String): String {
        val cleanHref = relativeHref.substringBefore('#').substringBefore('?')
        val combined = if (cleanHref.startsWith("/")) {
            cleanHref.trimStart('/')
        } else {
            baseDir + cleanHref
        }
        val parts = ArrayDeque<String>()
        for (segment in combined.split('/')) {
            when {
                segment.isEmpty() || segment == "." -> continue
                segment == ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(segment)
            }
        }
        return parts.joinToString("/")
    }

    private fun readBoundedText(stream: InputStream, maxBytes: Int): String {
        val buf = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val n = stream.read(buf, total, maxBytes - total)
            if (n <= 0) break
            total += n
        }
        return String(buf, 0, total, Charsets.UTF_8)
    }
}
