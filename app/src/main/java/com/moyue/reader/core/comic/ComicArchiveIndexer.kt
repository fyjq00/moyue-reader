package com.moyue.reader.core.comic

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.documentfile.provider.DocumentFile
import com.github.junrar.Archive
import com.moyue.reader.domain.model.BookFormat
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.zip.ZipFile
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.file.StandardOpenOption

data class IndexedComicResult(
    val manifest: ComicManifest,
    val coverPath: String?,
    val fileSizeBytes: Long,
)

object ComicArchiveIndexer {

    private const val COVER_MAX_WIDTH = 480
    private const val COVER_FILE_NAME = "cover.jpg"

    fun indexFile(
        file: File,
        outputDir: File,
        format: BookFormat,
        fallbackTitle: String = file.nameWithoutExtension.ifBlank { "未命名漫画" },
    ): IndexedComicResult {
        outputDir.mkdirs()
        return when (format) {
            BookFormat.CBZ -> FileChannel.open(file.toPath(), StandardOpenOption.READ).use { ch ->
                indexZipChannel(ch, outputDir, fallbackTitle, file.length())
            }
            BookFormat.COMIC_EPUB -> FileChannel.open(file.toPath(), StandardOpenOption.READ).use { ch ->
                indexComicEpubChannel(ch, outputDir, fallbackTitle, file.length())
            }
            BookFormat.CB7 -> FileChannel.open(file.toPath(), StandardOpenOption.READ).use { ch ->
                indexSevenZChannel(ch, outputDir, fallbackTitle, file.length())
            }
            BookFormat.CBR -> file.inputStream().use { stream ->
                indexRarStream(stream, outputDir, fallbackTitle, file.length())
            }
            BookFormat.PDF -> {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                pfd.use { indexPdfDescriptor(it, outputDir, fallbackTitle, file.length()) }
            }
            else -> throw IllegalArgumentException("不支持的漫画格式: ${format.name}")
        }
    }

    fun indexUri(
        context: Context,
        uri: Uri,
        outputDir: File,
        format: BookFormat,
        fallbackTitle: String,
        knownSizeBytes: Long = 0L,
    ): IndexedComicResult {
        outputDir.mkdirs()
        if (format == BookFormat.COMIC_FOLDER) {
            return indexFolder(context, uri, outputDir)
        }
        if (format == BookFormat.CBR) {
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("无法读取 RAR/CBR 文件流")
            return stream.use { indexRarStream(it, outputDir, fallbackTitle, knownSizeBytes) }
        }

        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalArgumentException("无法打开漫画文件描述符")
        return pfd.use { descriptor ->
            val size = if (knownSizeBytes > 0L) knownSizeBytes else descriptor.statSize.coerceAtLeast(0L)
            when (format) {
                BookFormat.PDF -> indexPdfDescriptor(descriptor, outputDir, fallbackTitle, size)
                BookFormat.CBZ -> FileInputStream(descriptor.fileDescriptor).channel.use { ch ->
                    indexZipChannel(ch, outputDir, fallbackTitle, size)
                }
                BookFormat.COMIC_EPUB -> FileInputStream(descriptor.fileDescriptor).channel.use { ch ->
                    indexComicEpubChannel(ch, outputDir, fallbackTitle, size)
                }
                BookFormat.CB7 -> FileInputStream(descriptor.fileDescriptor).channel.use { ch ->
                    indexSevenZChannel(ch, outputDir, fallbackTitle, size)
                }
                else -> throw IllegalArgumentException("不支持的漫画格式: ${format.name}")
            }
        }
    }

    fun indexFolder(
        context: Context,
        treeUri: Uri,
        outputDir: File,
    ): IndexedComicResult {
        outputDir.mkdirs()
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalArgumentException("无法访问所选文件夹，请重新授权")
        val folderTitle = rootDoc.name?.trim()?.takeIf { it.isNotEmpty() } ?: "本地漫画文件夹"

        data class FoundDoc(
            val relativePath: String,
            val uri: Uri,
            val size: Long,
        )

        val collected = ArrayList<FoundDoc>()
        fun walk(dir: DocumentFile, prefix: String, depth: Int) {
            if (depth > 3) return
            val children = dir.listFiles()
            for (child in children) {
                val name = child.name ?: continue
                if (name.startsWith(".") || name == "__MACOSX") continue
                val relPath = if (prefix.isEmpty()) name else "$prefix/$name"
                if (child.isDirectory) {
                    walk(child, relPath, depth + 1)
                } else if (child.isFile && NaturalOrderComparator.isSupportedImageName(relPath)) {
                    collected.add(FoundDoc(relPath, child.uri, child.length().coerceAtLeast(0L)))
                }
            }
        }
        walk(rootDoc, "", 0)

        if (collected.isEmpty()) {
            throw IllegalArgumentException("所选文件夹内未找到可识别的漫画图片（JPG/PNG/WebP）")
        }

        collected.sortWith(compareBy(NaturalOrderComparator) { it.relativePath })
        val totalSize = collected.sumOf { it.size }
        val (basePages, sections) = ComicLogicalPageBuilder.buildSectionsFromPaths(
            sortedPaths = collected.map { it.relativePath },
            fallbackSectionTitle = folderTitle,
        )
        // Store each child DocumentFile URI as the locator for direct zero-copy streaming
        val pages = basePages.mapIndexed { idx, page ->
            page.copy(locator = collected[idx].uri.toString())
        }

        val coverPath = runCatching {
            val firstUri = collected.first().uri
            val bytes = context.contentResolver.openInputStream(firstUri)?.use { it.readBytes() }
            if (bytes != null) saveCoverThumbnail(bytes, File(outputDir, COVER_FILE_NAME)) else null
        }.getOrNull()

        val manifest = ComicManifest(
            format = BookFormat.COMIC_FOLDER,
            title = folderTitle,
            author = "本地图集",
            pages = pages,
            sections = sections,
        )
        return IndexedComicResult(manifest = manifest, coverPath = coverPath, fileSizeBytes = totalSize)
    }

    fun indexImageFiles(
        context: Context,
        title: String,
        images: List<ScannedFile>,
        outputDir: File,
        folderDocId: String? = null,
        parentFolderDocId: String? = null,
    ): IndexedComicResult {
        outputDir.mkdirs()
        if (images.isEmpty()) {
            throw IllegalArgumentException("文件夹「$title」内未找到可识别的漫画图片")
        }
        val sorted = images.sortedWith(compareBy(NaturalOrderComparator) { it.name })
        val totalSize = sorted.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val pages = sorted.mapIndexed { idx, file ->
            ComicPageEntry(
                index = idx,
                locator = file.uri,
                displayName = file.name,
                sectionIndex = 0,
            )
        }
        val sections = listOf(
            ComicSection(
                index = 0,
                title = title,
                startPageIndex = 0,
                pageCount = pages.size,
            ),
        )
        val coverPath = runCatching {
            val firstUri = Uri.parse(sorted.first().uri)
            val bytes = context.contentResolver.openInputStream(firstUri)?.use { it.readBytes() }
            if (bytes != null) saveCoverThumbnail(bytes, File(outputDir, COVER_FILE_NAME)) else null
        }.getOrNull()

        val manifest = ComicManifest(
            format = BookFormat.COMIC_FOLDER,
            title = title,
            author = "本地图集",
            pages = pages,
            sections = sections,
            folderDocId = folderDocId,
            parentFolderDocId = parentFolderDocId,
        )
        return IndexedComicResult(manifest = manifest, coverPath = coverPath, fileSizeBytes = totalSize)
    }

    internal fun openZipWithCharsetFallback(channel: SeekableByteChannel): ZipFile {
        channel.position(0L)
        val utf8Zip = ZipFile.builder()
            .setSeekableByteChannel(channel)
            .setCharset(Charsets.UTF_8)
            .setUseUnicodeExtraFields(true)
            .get()

        var hasNonUtf8NonAscii = false
        val entries = utf8Zip.entries
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (!entry.generalPurposeBit.usesUTF8ForNames()) {
                val raw = entry.rawName
                if (raw != null && raw.any { (it.toInt() and 0x80) != 0 }) {
                    hasNonUtf8NonAscii = true
                    break
                }
            }
        }
        if (!hasNonUtf8NonAscii) return utf8Zip

        // Re-open with GB18030 for Windows-packed Chinese archives
        return runCatching {
            channel.position(0L)
            ZipFile.builder()
                .setSeekableByteChannel(channel)
                .setCharset(java.nio.charset.Charset.forName("GB18030"))
                .setUseUnicodeExtraFields(true)
                .get()
        }.getOrElse { utf8Zip }
    }

    private fun indexZipChannel(
        channel: SeekableByteChannel,
        outputDir: File,
        fallbackTitle: String,
        fileSizeBytes: Long,
    ): IndexedComicResult {
        val zip = openZipWithCharsetFallback(channel)
        return zip.use { archive ->
            val imageNames = ArrayList<String>()
            val entries = archive.entries
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (!entry.isDirectory && NaturalOrderComparator.isSupportedImageName(entry.name)) {
                    imageNames.add(entry.name)
                }
            }
            if (imageNames.isEmpty()) {
                throw IllegalArgumentException("压缩包内未找到漫画图片（支持 JPG / PNG / WebP）")
            }
            imageNames.sortWith(NaturalOrderComparator)
            val (pages, sections) = ComicLogicalPageBuilder.buildSectionsFromPaths(
                sortedPaths = imageNames,
                fallbackSectionTitle = fallbackTitle,
            )

            val coverPath = runCatching {
                val firstEntry = archive.getEntry(pages.first().locator)
                if (firstEntry != null) {
                    val bytes = archive.getInputStream(firstEntry).use { it.readBytes() }
                    saveCoverThumbnail(bytes, File(outputDir, COVER_FILE_NAME))
                } else {
                    null
                }
            }.getOrNull()

            val manifest = ComicManifest(
                format = BookFormat.CBZ,
                title = fallbackTitle,
                author = "本地漫画",
                pages = pages,
                sections = sections,
            )
            IndexedComicResult(manifest = manifest, coverPath = coverPath, fileSizeBytes = fileSizeBytes)
        }
    }

    private fun indexComicEpubChannel(
        channel: SeekableByteChannel,
        outputDir: File,
        fallbackTitle: String,
        fileSizeBytes: Long,
    ): IndexedComicResult {
        val zip = ZipFile.builder().setSeekableByteChannel(channel).get()
        return zip.use { archive ->
            val opfPath = ComicFormatDetector.findOpfPath(archive)
                ?: throw IllegalArgumentException("无法定位 EPUB 的 OPF 目录文件")
            val opfEntry = archive.getEntry(opfPath)
                ?: throw IllegalArgumentException("EPUB 缺少 OPF 文件")
            val opfXml = archive.getInputStream(opfEntry).use { it.readBytes().toString(Charsets.UTF_8) }
            val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())

            val title = opfDoc.selectFirst("metadata > title, metadata > dc\\:title, dc\\:title")
                ?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackTitle
            val author = opfDoc.selectFirst("metadata > creator, metadata > dc\\:creator, dc\\:creator")
                ?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: "未知作者"

            val opfDir = opfPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
            val idToHref = HashMap<String, String>()
            var coverEntryPath: String? = null
            val coverMetaId = opfDoc.selectFirst("meta[name=cover]")?.attr("content")?.trim()

            opfDoc.select("manifest > item").forEach { item ->
                val id = item.attr("id")
                val href = item.attr("href")
                if (id.isNotEmpty() && href.isNotEmpty()) {
                    val resolved = ComicFormatDetector.resolveRelativePath(opfDir, href)
                    idToHref[id] = resolved
                    val props = item.attr("properties")
                    if (props.contains("cover-image") || (coverMetaId != null && id == coverMetaId)) {
                        if (NaturalOrderComparator.isSupportedImageName(resolved)) {
                            coverEntryPath = resolved
                        }
                    }
                }
            }

            val orderedImages = ArrayList<String>()
            val seenImages = LinkedHashSet<String>()
            val spinePaths = opfDoc.select("spine > itemref").mapNotNull { ref ->
                idToHref[ref.attr("idref")]
            }

            for (htmlPath in spinePaths) {
                val entry = archive.getEntry(htmlPath) ?: continue
                val htmlDir = htmlPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
                val html = archive.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
                val doc = Jsoup.parse(html)
                val imgElements = doc.select("img[src], image[href], image[xlink\\:href]")
                for (el in imgElements) {
                    val rawSrc = el.attr("src").ifBlank {
                        el.attr("href").ifBlank { el.attr("xlink:href") }
                    }
                    if (rawSrc.isBlank()) continue
                    val resolved = ComicFormatDetector.resolveRelativePath(htmlDir, rawSrc)
                    if (archive.getEntry(resolved) != null &&
                        NaturalOrderComparator.isSupportedImageName(resolved) &&
                        seenImages.add(resolved)
                    ) {
                        orderedImages.add(resolved)
                    }
                }
            }

            // Fallback: if spine HTML used uncommon tags, scan all archive images naturally
            if (orderedImages.isEmpty()) {
                val allImgs = ArrayList<String>()
                val entries = archive.entries
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (!entry.isDirectory && NaturalOrderComparator.isSupportedImageName(entry.name)) {
                        allImgs.add(entry.name)
                    }
                }
                allImgs.sortWith(NaturalOrderComparator)
                orderedImages.addAll(allImgs)
            }

            if (orderedImages.isEmpty()) {
                throw IllegalArgumentException("该 EPUB 中未找到可显示的漫画图片")
            }

            val pages = orderedImages.mapIndexed { idx, imgPath ->
                ComicPageEntry(
                    index = idx,
                    locator = imgPath,
                    displayName = "第 ${idx + 1} 页",
                    sectionIndex = 0,
                )
            }
            val sections = listOf(
                ComicSection(
                    index = 0,
                    title = title,
                    startPageIndex = 0,
                    pageCount = pages.size,
                ),
            )

            val coverPath = runCatching {
                val targetPath = coverEntryPath ?: orderedImages.first()
                val entry = archive.getEntry(targetPath)
                if (entry != null) {
                    val bytes = archive.getInputStream(entry).use { it.readBytes() }
                    saveCoverThumbnail(bytes, File(outputDir, COVER_FILE_NAME))
                } else {
                    null
                }
            }.getOrNull()

            val manifest = ComicManifest(
                format = BookFormat.COMIC_EPUB,
                title = title,
                author = author,
                pages = pages,
                sections = sections,
            )
            IndexedComicResult(manifest = manifest, coverPath = coverPath, fileSizeBytes = fileSizeBytes)
        }
    }

    private fun indexSevenZChannel(
        channel: SeekableByteChannel,
        outputDir: File,
        fallbackTitle: String,
        fileSizeBytes: Long,
    ): IndexedComicResult {
        SevenZFile.builder().setSeekableByteChannel(channel).get().use { sevenZ ->
            val imageNames = ArrayList<String>()
            for (entry in sevenZ.entries) {
                if (!entry.isDirectory && NaturalOrderComparator.isSupportedImageName(entry.name)) {
                    imageNames.add(entry.name)
                }
            }
            if (imageNames.isEmpty()) {
                throw IllegalArgumentException("7Z/CB7 压缩包内未找到漫画图片")
            }
            imageNames.sortWith(NaturalOrderComparator)
            val (pages, sections) = ComicLogicalPageBuilder.buildSectionsFromPaths(
                sortedPaths = imageNames,
                fallbackSectionTitle = fallbackTitle,
            )

            // Extract first page for cover thumbnail
            val firstLocator = pages.first().locator
            val coverPath = runCatching {
                var coverBytes: ByteArray? = null
                while (true) {
                    val entry = sevenZ.nextEntry ?: break
                    if (!entry.isDirectory && entry.name == firstLocator) {
                        val size = entry.size.coerceIn(0L, 32L * 1024L * 1024L).toInt()
                        if (size > 0) {
                            val out = ByteArrayOutputStream(size)
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val n = sevenZ.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                            }
                            coverBytes = out.toByteArray()
                        }
                        break
                    }
                }
                if (coverBytes != null) saveCoverThumbnail(coverBytes, File(outputDir, COVER_FILE_NAME)) else null
            }.getOrNull()

            val manifest = ComicManifest(
                format = BookFormat.CB7,
                title = fallbackTitle,
                author = "本地漫画",
                pages = pages,
                sections = sections,
            )
            return IndexedComicResult(manifest = manifest, coverPath = coverPath, fileSizeBytes = fileSizeBytes)
        }
    }

    private fun indexRarStream(
        inputStream: InputStream,
        outputDir: File,
        fallbackTitle: String,
        fileSizeBytes: Long,
    ): IndexedComicResult {
        val archive = try {
            Archive(inputStream)
        } catch (t: Throwable) {
            val msg = t.message.orEmpty()
            if (msg.contains("RAR5", ignoreCase = true) || msg.contains("unsupported", ignoreCase = true)) {
                throw IllegalArgumentException(
                    "检测到 RAR5 格式压缩包，纯离线轻量引擎暂不支持 RAR5，请转存为 CBZ/ZIP 或 7Z 后导入",
                )
            }
            throw IllegalArgumentException("无法解析 RAR/CBR 压缩包：${msg.ifBlank { "文件可能损坏或已加密" }}")
        }
        return archive.use { rar ->
            if (rar.isEncrypted) {
                throw IllegalArgumentException("暂不支持加密的 RAR/CBR 漫画压缩包")
            }
            val headers = rar.fileHeaders.filter { header ->
                !header.isDirectory && NaturalOrderComparator.isSupportedImageName(header.fileName)
            }
            if (headers.isEmpty()) {
                throw IllegalArgumentException("RAR/CBR 压缩包内未找到漫画图片")
            }
            val sortedNames = headers.map { it.fileName }.sortedWith(NaturalOrderComparator)
            val (pages, sections) = ComicLogicalPageBuilder.buildSectionsFromPaths(
                sortedPaths = sortedNames,
                fallbackSectionTitle = fallbackTitle,
            )

            val firstHeader = headers.firstOrNull { it.fileName == pages.first().locator }
            val coverPath = runCatching {
                if (firstHeader != null) {
                    val out = ByteArrayOutputStream()
                    rar.extractFile(firstHeader, out)
                    saveCoverThumbnail(out.toByteArray(), File(outputDir, COVER_FILE_NAME))
                } else {
                    null
                }
            }.getOrNull()

            val manifest = ComicManifest(
                format = BookFormat.CBR,
                title = fallbackTitle,
                author = "本地漫画",
                pages = pages,
                sections = sections,
            )
            IndexedComicResult(manifest = manifest, coverPath = coverPath, fileSizeBytes = fileSizeBytes)
        }
    }

    private fun indexPdfDescriptor(
        pfd: ParcelFileDescriptor,
        outputDir: File,
        fallbackTitle: String,
        fileSizeBytes: Long,
    ): IndexedComicResult {
        PdfRenderer(pfd).use { renderer ->
            val pageCount = renderer.pageCount
            if (pageCount <= 0) {
                throw IllegalArgumentException("PDF 文件不包含任何页面")
            }
            val pages = ArrayList<ComicPageEntry>(pageCount)
            var coverPath: String? = null
            for (i in 0 until pageCount) {
                var w = 0
                var h = 0
                if (i == 0) {
                    renderer.openPage(0).use { page ->
                        w = page.width
                        h = page.height
                        coverPath = runCatching {
                            val scale = (COVER_MAX_WIDTH.toFloat() / w.coerceAtLeast(1)).coerceAtMost(2f)
                            val bmpW = (w * scale).toInt().coerceIn(120, COVER_MAX_WIDTH)
                            val bmpH = (h * scale).toInt().coerceIn(120, 960)
                            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            Canvas(bmp).drawColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val outFile = File(outputDir, COVER_FILE_NAME)
                            outFile.outputStream().use { out ->
                                bmp.compress(Bitmap.CompressFormat.JPEG, 84, out)
                            }
                            bmp.recycle()
                            outFile.absolutePath
                        }.getOrNull()
                    }
                }
                pages.add(
                    ComicPageEntry(
                        index = i,
                        locator = i.toString(),
                        displayName = "第 ${i + 1} 页",
                        sectionIndex = 0,
                        width = w,
                        height = h,
                    ),
                )
            }
            val sections = listOf(
                ComicSection(
                    index = 0,
                    title = fallbackTitle,
                    startPageIndex = 0,
                    pageCount = pageCount,
                ),
            )
            val manifest = ComicManifest(
                format = BookFormat.PDF,
                title = fallbackTitle,
                author = "PDF 漫画",
                pages = pages,
                sections = sections,
            )
            return IndexedComicResult(manifest = manifest, coverPath = coverPath, fileSizeBytes = fileSizeBytes)
        }
    }

    internal fun saveCoverThumbnail(imageBytes: ByteArray, destFile: File): String? {
        if (imageBytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= COVER_MAX_WIDTH) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, opts) ?: return null
        return try {
            destFile.parentFile?.mkdirs()
            destFile.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 84, out)
            }
            destFile.absolutePath
        } finally {
            bitmap.recycle()
        }
    }
}
