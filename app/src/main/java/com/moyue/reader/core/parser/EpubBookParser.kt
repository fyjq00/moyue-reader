package com.moyue.reader.core.parser

import com.moyue.reader.core.storage.BookContentStore
import com.moyue.reader.domain.model.BookFormat
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Pure-JVM EPUB 2 & EPUB 3 parser backed by [ZipFile] and Jsoup.
 *
 * Extracts metadata, cover image, nested TOC (EPUB 3 Nav with EPUB 2 NCX fallback),
 * fragment-sliced or spine-ordered XHTML chapters, and writes clean UTF-8 text into [BookContentStore].
 */
class EpubBookParser : BookParser {

    private data class ManifestItem(
        val id: String,
        val href: String,
        val zipPath: String,
        val mediaType: String,
        val properties: Set<String>,
    )

    private data class SpineItem(
        val item: ManifestItem,
        val linear: Boolean,
    )

    private data class TocEntry(
        val title: String,
        val zipPath: String,
        val fragment: String?,
        val depth: Int,
        val volumeTitle: String? = null,
    )

    private data class ExtractedChapter(
        val title: String,
        val content: String,
        val depth: Int,
        val href: String,
        val volumeTitle: String? = null,
    )

    override fun parse(
        sourceFile: File,
        outputDir: File,
        customChapterRegex: String?,
    ): ParsedBookResult {
        require(sourceFile.exists() && sourceFile.isFile) {
            "EPUB source file does not exist: ${sourceFile.absolutePath}"
        }
        if (!outputDir.exists()) {
            outputDir.mkdirs()
        }

        ZipFile(sourceFile).use { zip ->
            val entriesByLowerPath = buildLowerPathIndex(zip)

            val opfPath = findOpfPath(zip, entriesByLowerPath)
                ?: throw IllegalArgumentException("Invalid EPUB: missing OPF package document")
            val opfBytes = readZipBytes(zip, opfPath, entriesByLowerPath)
                ?: throw IllegalArgumentException("Invalid EPUB: OPF not found at $opfPath")
            val opfDir = parentDirOf(opfPath)
            val opfDoc = Jsoup.parse(String(opfBytes, Charsets.UTF_8), "", Parser.xmlParser())

            // 1. Metadata
            val rawTitle = findMetadataText(opfDoc, "dc:title", "title")
            val title = rawTitle?.takeIf { it.isNotBlank() }
                ?: sourceFile.nameWithoutExtension.trim().ifEmpty { "未命名书籍" }

            val authors = findAllMetadataText(opfDoc, "dc:creator", "creator")
            val author = if (authors.isNotEmpty()) authors.joinToString("、") else DEFAULT_AUTHOR

            val coverMetaContent = findCoverMetaContent(opfDoc)

            // 2. Manifest
            val manifestById = LinkedHashMap<String, ManifestItem>()
            val manifestByPath = LinkedHashMap<String, ManifestItem>()
            for (itemEl in opfDoc.select("manifest > item")) {
                val id = itemEl.attr("id").trim()
                val href = itemEl.attr("href").trim()
                if (id.isEmpty() || href.isEmpty()) continue
                val (resolvedPath, _) = resolveRelativePath(opfDir, href)
                val mediaType = itemEl.attr("media-type").trim()
                val props = itemEl.attr("properties")
                    .trim()
                    .split(WHITESPACE_REGEX)
                    .filter { it.isNotEmpty() }
                    .toSet()
                val item = ManifestItem(
                    id = id,
                    href = href,
                    zipPath = resolvedPath,
                    mediaType = mediaType,
                    properties = props,
                )
                manifestById[id] = item
                manifestByPath[resolvedPath] = item
            }

            // 3. Cover extraction
            val coverItem = resolveCoverItem(coverMetaContent, manifestById, manifestByPath)
            val coverPath = coverItem?.let { extractCover(zip, entriesByLowerPath, it, outputDir) }

            // 4. Spine
            val spineEl = opfDoc.selectFirst("spine")
            val spineTocId = spineEl?.attr("toc")?.trim()?.takeIf { it.isNotEmpty() }
            val spineItems = mutableListOf<SpineItem>()
            for (itemRef in opfDoc.select("spine > itemref")) {
                val idref = itemRef.attr("idref").trim()
                val item = manifestById[idref] ?: continue
                val linear = !itemRef.attr("linear").equals("no", ignoreCase = true)
                spineItems.add(SpineItem(item = item, linear = linear))
            }

            // 5. TOC (EPUB 3 Nav first, fallback to EPUB 2 NCX)
            val tocEntries = assignVolumeTitles(
                parseToc(
                    zip = zip,
                    entriesByLowerPath = entriesByLowerPath,
                    manifestById = manifestById,
                    spineTocId = spineTocId,
                )
            )

            // 6. Extract chapters mapped onto spine + any unreferenced spine content
            val extractedChapters = extractAllChapters(
                zip = zip,
                entriesByLowerPath = entriesByLowerPath,
                spineItems = spineItems,
                tocEntries = tocEntries,
            )

            // 7. Write to BookContentStore
            val contentFile = File(outputDir, CONTENT_FILE_NAME)
            val writtenChapters = ArrayList<ParsedChapterMeta>(extractedChapters.size)
            val totalChars: Long
            BookContentStore(contentFile).openWriter().use { writer ->
                for (i in extractedChapters.indices) {
                    val ch = extractedChapters[i]
                    writtenChapters.add(
                        writer.writeChapter(
                            index = i,
                            title = ch.title,
                            content = ch.content,
                            depth = ch.depth,
                            href = ch.href,
                            volumeTitle = ch.volumeTitle,
                        )
                    )
                }
                totalChars = writer.totalCharsWritten
            }
            runCatching {
                File(outputDir, EpubImageMarkup.EPUB_IMAGE_VERSION_MARKER).writeText("1")
            }

            return ParsedBookResult(
                title = title,
                author = author,
                format = BookFormat.EPUB,
                detectedCharset = Charsets.UTF_8.name(),
                coverPath = coverPath,
                contentFilePath = contentFile.absolutePath,
                chapters = writtenChapters,
                totalCharCount = totalChars,
            )
        }
    }

    private fun buildLowerPathIndex(zip: ZipFile): Map<String, ZipEntry> {
        val map = HashMap<String, ZipEntry>()
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (!entry.isDirectory) {
                map[normalizePathSegments(entry.name).lowercase(Locale.ROOT)] = entry
            }
        }
        return map
    }

    private fun findZipEntry(
        zip: ZipFile,
        entriesByLowerPath: Map<String, ZipEntry>,
        path: String,
    ): ZipEntry? {
        val normalized = normalizePathSegments(path)
        zip.getEntry(normalized)?.let { return it }
        zip.getEntry(path)?.let { return it }
        return entriesByLowerPath[normalized.lowercase(Locale.ROOT)]
    }

    private fun readZipBytes(
        zip: ZipFile,
        path: String,
        entriesByLowerPath: Map<String, ZipEntry>,
    ): ByteArray? {
        val entry = findZipEntry(zip, entriesByLowerPath, path) ?: return null
        zip.getInputStream(entry).use { input ->
            val buffer = ByteArrayOutputStream()
            input.copyTo(buffer)
            return buffer.toByteArray()
        }
    }

    private fun findOpfPath(
        zip: ZipFile,
        entriesByLowerPath: Map<String, ZipEntry>,
    ): String? {
        val containerBytes = readZipBytes(zip, "META-INF/container.xml", entriesByLowerPath)
        if (containerBytes != null) {
            val containerDoc = Jsoup.parse(String(containerBytes, Charsets.UTF_8), "", Parser.xmlParser())
            val rootfile = containerDoc.selectFirst("rootfile[full-path]")
            val rawPath = rootfile?.attr("full-path")?.trim()
            if (!rawPath.isNullOrEmpty()) {
                val decoded = decodePercentUtf8(rawPath)
                if (findZipEntry(zip, entriesByLowerPath, decoded) != null) {
                    return normalizePathSegments(decoded)
                }
                if (findZipEntry(zip, entriesByLowerPath, rawPath) != null) {
                    return normalizePathSegments(rawPath)
                }
            }
        }
        // Fallback scan for .opf entry
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (!entry.isDirectory && entry.name.endsWith(".opf", ignoreCase = true)) {
                return normalizePathSegments(entry.name)
            }
        }
        return null
    }

    private fun findMetadataText(doc: Document, vararg tagNames: String): String? {
        val metadataEl = doc.selectFirst("metadata") ?: return null
        for (child in metadataEl.children()) {
            if (tagNames.any { child.tagName().equals(it, ignoreCase = true) }) {
                val text = child.text().trim()
                if (text.isNotEmpty()) return text
            }
        }
        return null
    }

    private fun findAllMetadataText(doc: Document, vararg tagNames: String): List<String> {
        val metadataEl = doc.selectFirst("metadata") ?: return emptyList()
        val result = mutableListOf<String>()
        for (child in metadataEl.children()) {
            if (tagNames.any { child.tagName().equals(it, ignoreCase = true) }) {
                val text = child.text().trim()
                if (text.isNotEmpty()) result.add(text)
            }
        }
        return result
    }

    private fun findCoverMetaContent(doc: Document): String? {
        val metadataEl = doc.selectFirst("metadata") ?: return null
        for (child in metadataEl.children()) {
            if (child.tagName().equals("meta", ignoreCase = true) &&
                child.attr("name").equals("cover", ignoreCase = true)
            ) {
                val content = child.attr("content").trim()
                if (content.isNotEmpty()) return content
            }
        }
        return null
    }

    private fun resolveCoverItem(
        coverMetaContent: String?,
        manifestById: Map<String, ManifestItem>,
        manifestByPath: Map<String, ManifestItem>,
    ): ManifestItem? {
        if (coverMetaContent != null) {
            manifestById[coverMetaContent]?.let { item ->
                if (item.mediaType.startsWith("image/", ignoreCase = true)) {
                    return item
                }
            }
            manifestByPath[normalizePathSegments(coverMetaContent)]?.let { item ->
                if (item.mediaType.startsWith("image/", ignoreCase = true)) {
                    return item
                }
            }
        }
        manifestById.values.firstOrNull { item ->
            "cover-image" in item.properties && item.mediaType.startsWith("image/", ignoreCase = true)
        }?.let { return it }

        manifestById.values.firstOrNull { item ->
            "cover-image" in item.properties
        }?.let { return it }

        return manifestById.values.firstOrNull { item ->
            item.mediaType.startsWith("image/", ignoreCase = true) &&
                (item.id.contains("cover", ignoreCase = true) ||
                    item.href.contains("cover", ignoreCase = true))
        }
    }

    private fun extractCover(
        zip: ZipFile,
        entriesByLowerPath: Map<String, ZipEntry>,
        coverItem: ManifestItem,
        outputDir: File,
    ): String? {
        val entry = findZipEntry(zip, entriesByLowerPath, coverItem.zipPath) ?: return null
        val ext = determineImageExtension(coverItem.zipPath, coverItem.mediaType)
        val coverFile = File(outputDir, "cover.$ext")
        zip.getInputStream(entry).use { input ->
            FileOutputStream(coverFile).use { output ->
                input.copyTo(output)
            }
        }
        return coverFile.absolutePath
    }

    private fun determineImageExtension(zipPath: String, mediaType: String): String {
        val pathExt = zipPath.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (pathExt in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")) {
            return pathExt
        }
        return when (mediaType.lowercase(Locale.ROOT)) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            else -> "jpg"
        }
    }

    private fun parseToc(
        zip: ZipFile,
        entriesByLowerPath: Map<String, ZipEntry>,
        manifestById: Map<String, ManifestItem>,
        spineTocId: String?,
    ): List<TocEntry> {
        // Try EPUB 3 Nav first
        val navItem = manifestById.values.firstOrNull { "nav" in it.properties }
        if (navItem != null) {
            val navBytes = readZipBytes(zip, navItem.zipPath, entriesByLowerPath)
            if (navBytes != null) {
                val navEntries = parseEpub3Nav(navBytes, parentDirOf(navItem.zipPath))
                if (navEntries.isNotEmpty()) {
                    return navEntries
                }
            }
        }

        // Fallback to EPUB 2 NCX
        val ncxItem = spineTocId?.let { manifestById[it] }
            ?: manifestById.values.firstOrNull {
                it.mediaType.equals("application/x-dtbncx+xml", ignoreCase = true)
            }
        if (ncxItem != null) {
            val ncxBytes = readZipBytes(zip, ncxItem.zipPath, entriesByLowerPath)
            if (ncxBytes != null) {
                return parseEpub2Ncx(ncxBytes, parentDirOf(ncxItem.zipPath))
            }
        }

        return emptyList()
    }

    private fun parseEpub3Nav(navBytes: ByteArray, navDir: String): List<TocEntry> {
        val doc = Jsoup.parse(decodeHtmlBytes(navBytes))
        val navEl = doc.select("nav").firstOrNull { el ->
            el.attr("epub:type").contains("toc", ignoreCase = true) ||
                el.attr("type").contains("toc", ignoreCase = true) ||
                el.attr("role").contains("doc-toc", ignoreCase = true)
        } ?: doc.select("nav").firstOrNull { it.selectFirst("ol") != null }
            ?: return emptyList()

        val result = mutableListOf<TocEntry>()
        for (child in navEl.children()) {
            if (child.tagName().equals("ol", ignoreCase = true) ||
                child.tagName().equals("ul", ignoreCase = true)
            ) {
                parseNavList(child, navDir, depth = 0, out = result)
            }
        }
        return result
    }

    private fun assignVolumeTitles(entries: List<TocEntry>): List<TocEntry> {
        if (entries.isEmpty()) return entries
        val result = entries.toMutableList()
        var i = 0
        while (i < result.size) {
            if (result[i].depth == 0) {
                val ancestorTitle = result[i].title
                var j = i + 1
                var hasChildren = false
                while (j < result.size && result[j].depth > 0) {
                    hasChildren = true
                    result[j] = result[j].copy(volumeTitle = result[j].volumeTitle ?: ancestorTitle)
                    j++
                }
                if (hasChildren) {
                    result[i] = result[i].copy(volumeTitle = ancestorTitle)
                }
                i = j
            } else {
                i++
            }
        }
        return result
    }

    private fun parseNavList(
        listEl: Element,
        navDir: String,
        depth: Int,
        out: MutableList<TocEntry>,
        inheritedVolumeTitle: String? = null,
    ) {
        for (li in listEl.children()) {
            if (!li.tagName().equals("li", ignoreCase = true)) continue
            val link = li.children().firstOrNull { it.tagName().equals("a", ignoreCase = true) }
            var childVolumeTitle = inheritedVolumeTitle
            if (link != null && link.hasAttr("href")) {
                val title = link.text().trim()
                val href = link.attr("href").trim()
                if (title.isNotEmpty() && href.isNotEmpty()) {
                    val (path, fragment) = resolveRelativePath(navDir, href)
                    out.add(
                        TocEntry(
                            title = title,
                            zipPath = path,
                            fragment = fragment,
                            depth = depth,
                            volumeTitle = inheritedVolumeTitle,
                        )
                    )
                }
            } else if (depth == 0) {
                val labelText = li.children()
                    .firstOrNull {
                        it.tagName().equals("span", ignoreCase = true) ||
                            it.tagName().equals("h1", ignoreCase = true) ||
                            it.tagName().equals("h2", ignoreCase = true) ||
                            it.tagName().equals("h3", ignoreCase = true)
                    }
                    ?.text()
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                if (labelText != null) {
                    childVolumeTitle = labelText
                }
            }
            for (nested in li.children()) {
                if (nested.tagName().equals("ol", ignoreCase = true) ||
                    nested.tagName().equals("ul", ignoreCase = true)
                ) {
                    parseNavList(nested, navDir, depth + 1, out, childVolumeTitle)
                }
            }
        }
    }

    private fun parseEpub2Ncx(ncxBytes: ByteArray, ncxDir: String): List<TocEntry> {
        val doc = Jsoup.parse(String(ncxBytes, Charsets.UTF_8), "", Parser.xmlParser())
        val navMap = doc.selectFirst("navMap") ?: return emptyList()
        val result = mutableListOf<TocEntry>()
        parseNcxNavPoints(navMap, ncxDir, depth = 0, out = result)
        return result
    }

    private fun parseNcxNavPoints(
        parent: Element,
        ncxDir: String,
        depth: Int,
        out: MutableList<TocEntry>,
    ) {
        for (child in parent.children()) {
            if (!child.tagName().equals("navPoint", ignoreCase = true)) continue
            val title = child.children()
                .firstOrNull { it.tagName().equals("navLabel", ignoreCase = true) }
                ?.children()
                ?.firstOrNull { it.tagName().equals("text", ignoreCase = true) }
                ?.text()
                ?.trim()
                .orEmpty()
            val src = child.children()
                .firstOrNull { it.tagName().equals("content", ignoreCase = true) }
                ?.attr("src")
                ?.trim()
                .orEmpty()

            if (src.isNotEmpty()) {
                val (path, fragment) = resolveRelativePath(ncxDir, src)
                out.add(
                    TocEntry(
                        title = title.ifEmpty { "未命名章节" },
                        zipPath = path,
                        fragment = fragment,
                        depth = depth,
                    )
                )
            }
            parseNcxNavPoints(child, ncxDir, depth + 1, out)
        }
    }

    private fun extractAllChapters(
        zip: ZipFile,
        entriesByLowerPath: Map<String, ZipEntry>,
        spineItems: List<SpineItem>,
        tocEntries: List<TocEntry>,
    ): List<ExtractedChapter> {
        val docCache = HashMap<String, Document>()
        val imageDimCache = HashMap<String, Pair<Int, Int>>()
        fun loadDoc(zipPath: String): Document? {
            docCache[zipPath]?.let { return it }
            val bytes = readZipBytes(zip, zipPath, entriesByLowerPath) ?: return null
            val doc = Jsoup.parse(decodeHtmlBytes(bytes))
            docCache[zipPath] = doc
            return doc
        }

        if (tocEntries.isEmpty()) {
            return extractFromSpineOnly(zip, entriesByLowerPath, imageDimCache, spineItems, ::loadDoc)
        }

        val tocByLowerPath = LinkedHashMap<String, MutableList<TocEntry>>()
        for (entry in tocEntries) {
            if (findZipEntry(zip, entriesByLowerPath, entry.zipPath) != null) {
                val lowerKey = normalizePathSegments(entry.zipPath).lowercase(Locale.ROOT)
                tocByLowerPath.getOrPut(lowerKey) { mutableListOf() }.add(entry)
            }
        }

        if (tocByLowerPath.isEmpty()) {
            return extractFromSpineOnly(zip, entriesByLowerPath, imageDimCache, spineItems, ::loadDoc)
        }

        val chapters = mutableListOf<ExtractedChapter>()
        val emittedLowerPaths = HashSet<String>()

        fun appendToLastChapter(extraText: String) {
            if (extraText.isBlank() || chapters.isEmpty()) return
            val lastIdx = chapters.lastIndex
            val prev = chapters[lastIdx]
            val merged = if (prev.content.isBlank()) {
                extraText
            } else {
                "${prev.content}\n$extraText"
            }
            chapters[lastIdx] = prev.copy(content = merged)
        }

        // Walk spine items in reading order:
        // - Spine items present in TOC start their official TOC chapter(s).
        // - Unreferenced spine items AFTER an emitted TOC chapter are continuation split files
        //   (e.g. Calibre/Kindle `part0002_split_001.html` or consecutive color illustration pages)
        //   and are appended to the preceding chapter instead of spawning fake extra chapters.
        for (spineItem in spineItems) {
            val path = spineItem.item.zipPath
            val lowerKey = normalizePathSegments(path).lowercase(Locale.ROOT)
            val entriesForFile = tocByLowerPath[lowerKey]
            if (entriesForFile != null) {
                emittedLowerPaths.add(lowerKey)
                val doc = loadDoc(path) ?: continue
                val (leadingPreText, sliced) = extractTocSlicesFromDocument(
                    zip = zip,
                    entriesByLowerPath = entriesByLowerPath,
                    imageDimCache = imageDimCache,
                    docZipPath = path,
                    originalDoc = doc,
                    entries = entriesForFile,
                    hasPrecedingChapter = chapters.isNotEmpty(),
                )
                if (leadingPreText.isNotEmpty()) {
                    appendToLastChapter(leadingPreText)
                }
                chapters.addAll(sliced)
            } else {
                if ("nav" in spineItem.item.properties || !spineItem.linear) continue
                val doc = loadDoc(path) ?: continue
                val text = extractReadableText(
                    zip = zip,
                    entriesByLowerPath = entriesByLowerPath,
                    imageDimCache = imageDimCache,
                    docZipPath = path,
                    originalDoc = doc,
                )
                if (text.isBlank()) continue

                if (chapters.isNotEmpty()) {
                    // Continuation XHTML file of the previous TOC chapter
                    appendToLastChapter(text)
                } else {
                    // Before the very first TOC entry: skip cover/title/toc boilerplate
                    if (isFrontMatterBoilerplate(spineItem.item, text)) continue
                    val inferredTitle = inferDocumentTitle(doc) ?: "前言"
                    chapters.add(
                        ExtractedChapter(
                            title = inferredTitle,
                            content = text,
                            depth = 0,
                            href = path,
                        )
                    )
                }
            }
        }

        // Also include any TOC entries whose paths were not listed in spine
        for ((lowerKey, entriesForFile) in tocByLowerPath) {
            if (lowerKey !in emittedLowerPaths) {
                val path = entriesForFile.first().zipPath
                val doc = loadDoc(path) ?: continue
                val (leadingPreText, sliced) = extractTocSlicesFromDocument(
                    zip = zip,
                    entriesByLowerPath = entriesByLowerPath,
                    imageDimCache = imageDimCache,
                    docZipPath = path,
                    originalDoc = doc,
                    entries = entriesForFile,
                    hasPrecedingChapter = chapters.isNotEmpty(),
                )
                if (leadingPreText.isNotEmpty()) {
                    appendToLastChapter(leadingPreText)
                }
                chapters.addAll(sliced)
            }
        }

        return chapters
    }

    private fun isFrontMatterBoilerplate(item: ManifestItem, extractedText: String): Boolean {
        val lowerId = item.id.lowercase(Locale.ROOT)
        val lowerHref = item.href.lowercase(Locale.ROOT)
        val boilerplateTokens = listOf("cover", "titlepage", "halftitle", "nav", "toc", "contents")
        if (boilerplateTokens.any { lowerId.contains(it) || lowerHref.contains(it) }) {
            return true
        }
        if (extractedText.contains(EpubImageMarkup.PREFIX)) {
            return false
        }
        val nonWsCount = extractedText.count { !it.isWhitespace() }
        return nonWsCount < 80
    }

    private fun extractFromSpineOnly(
        zip: ZipFile,
        entriesByLowerPath: Map<String, ZipEntry>,
        imageDimCache: MutableMap<String, Pair<Int, Int>>,
        spineItems: List<SpineItem>,
        loadDoc: (String) -> Document?,
    ): List<ExtractedChapter> {
        val chapters = mutableListOf<ExtractedChapter>()
        for (spineItem in spineItems) {
            if ("nav" in spineItem.item.properties || !spineItem.linear) continue
            val doc = loadDoc(spineItem.item.zipPath) ?: continue
            val text = extractReadableText(
                zip = zip,
                entriesByLowerPath = entriesByLowerPath,
                imageDimCache = imageDimCache,
                docZipPath = spineItem.item.zipPath,
                originalDoc = doc,
            )
            if (text.isBlank()) continue
            val inferredTitle = inferDocumentTitle(doc) ?: "第 ${chapters.size + 1} 章"
            chapters.add(
                ExtractedChapter(
                    title = inferredTitle,
                    content = text,
                    depth = 0,
                    href = spineItem.item.zipPath,
                )
            )
        }
        return chapters
    }

    private fun extractTocSlicesFromDocument(
        zip: ZipFile,
        entriesByLowerPath: Map<String, ZipEntry>,
        imageDimCache: MutableMap<String, Pair<Int, Int>>,
        docZipPath: String,
        originalDoc: Document,
        entries: List<TocEntry>,
        hasPrecedingChapter: Boolean = false,
    ): Pair<String, List<ExtractedChapter>> {
        if (entries.size == 1 && entries[0].fragment == null) {
            val text = extractReadableText(
                zip = zip,
                entriesByLowerPath = entriesByLowerPath,
                imageDimCache = imageDimCache,
                docZipPath = docZipPath,
                originalDoc = originalDoc,
            )
            val entry = entries[0]
            return "" to listOf(
                ExtractedChapter(
                    title = entry.title,
                    content = text,
                    depth = entry.depth,
                    href = entry.zipPath,
                    volumeTitle = entry.volumeTitle,
                )
            )
        }

        val doc = originalDoc.clone()
        doc.select("script, style, head, noscript").remove()
        val body = doc.body()
        val docDir = parentDirOf(docZipPath)

        val idToEntryIdx = HashMap<String, Int>()
        for (i in entries.indices) {
            val frag = entries[i].fragment
            if (!frag.isNullOrEmpty() && frag !in idToEntryIdx) {
                idToEntryIdx[frag] = i
            }
        }

        val buckets = Array(entries.size) { StringBuilder() }
        val preBuffer = StringBuilder()
        var currentIdx = if (entries[0].fragment == null) 0 else -1

        fun activeBuffer(): StringBuilder =
            if (currentIdx >= 0) buckets[currentIdx] else preBuffer

        fun walk(node: Node) {
            when (node) {
                is TextNode -> {
                    appendNormalizedText(activeBuffer(), node.wholeText)
                }
                is Element -> {
                    val tag = node.tagName().lowercase(Locale.ROOT)
                    val nodeId = node.id().ifEmpty { node.attr("name").trim() }
                    if (nodeId.isNotEmpty()) {
                        val matchedIdx = idToEntryIdx[nodeId]
                        if (matchedIdx != null && matchedIdx >= currentIdx) {
                            currentIdx = matchedIdx
                        }
                    }

                    if (tag == "br") {
                        activeBuffer().append('\n')
                        return
                    }

                    if (tag == "img" || tag == "image") {
                        val marker = resolveImageMarker(
                            node = node,
                            docDir = docDir,
                            zip = zip,
                            entriesByLowerPath = entriesByLowerPath,
                            imageDimCache = imageDimCache,
                        )
                        if (marker != null) {
                            val target = activeBuffer()
                            ensureNewline(target)
                            target.append(marker)
                            ensureNewline(target)
                        }
                        return
                    }

                    val isBlock = tag in BLOCK_TAGS
                    if (isBlock) {
                        ensureNewline(activeBuffer())
                    }
                    for (child in node.childNodes()) {
                        walk(child)
                    }
                    if (isBlock) {
                        ensureNewline(activeBuffer())
                    }
                }
            }
        }

        for (child in body.childNodes()) {
            walk(child)
        }

        val preText = cleanExtractedText(preBuffer.toString())
        var leadingForPreviousChapter = ""
        if (preText.isNotEmpty() && entries[0].fragment != null) {
            if (hasPrecedingChapter) {
                leadingForPreviousChapter = preText
            } else {
                val firstText = cleanExtractedText(buckets[0].toString())
                if (firstText.isEmpty()) {
                    buckets[0].setLength(0)
                    buckets[0].append(preText)
                } else {
                    val combined = "$preText\n$firstText"
                    buckets[0].setLength(0)
                    buckets[0].append(combined)
                }
            }
        }

        val sliced = entries.mapIndexed { idx, entry ->
            val href = if (entry.fragment != null) {
                "${entry.zipPath}#${entry.fragment}"
            } else {
                entry.zipPath
            }
            ExtractedChapter(
                title = entry.title,
                content = cleanExtractedText(buckets[idx].toString()),
                depth = entry.depth,
                href = href,
                volumeTitle = entry.volumeTitle,
            )
        }
        return leadingForPreviousChapter to sliced
    }

    private fun extractReadableText(
        zip: ZipFile,
        entriesByLowerPath: Map<String, ZipEntry>,
        imageDimCache: MutableMap<String, Pair<Int, Int>>,
        docZipPath: String,
        originalDoc: Document,
    ): String {
        val doc = originalDoc.clone()
        doc.select("script, style, head, noscript").remove()
        val body = doc.body()
        val docDir = parentDirOf(docZipPath)
        val sb = StringBuilder()

        fun walk(node: Node) {
            when (node) {
                is TextNode -> appendNormalizedText(sb, node.wholeText)
                is Element -> {
                    val tag = node.tagName().lowercase(Locale.ROOT)
                    if (tag == "br") {
                        sb.append('\n')
                        return
                    }
                    if (tag == "img" || tag == "image") {
                        val marker = resolveImageMarker(
                            node = node,
                            docDir = docDir,
                            zip = zip,
                            entriesByLowerPath = entriesByLowerPath,
                            imageDimCache = imageDimCache,
                        )
                        if (marker != null) {
                            ensureNewline(sb)
                            sb.append(marker)
                            ensureNewline(sb)
                        }
                        return
                    }
                    val isBlock = tag in BLOCK_TAGS
                    if (isBlock) {
                        ensureNewline(sb)
                    }
                    for (child in node.childNodes()) {
                        walk(child)
                    }
                    if (isBlock) {
                        ensureNewline(sb)
                    }
                }
            }
        }

        for (child in body.childNodes()) {
            walk(child)
        }
        return cleanExtractedText(sb.toString())
    }

    private fun resolveImageMarker(
        node: Element,
        docDir: String,
        zip: ZipFile,
        entriesByLowerPath: Map<String, ZipEntry>,
        imageDimCache: MutableMap<String, Pair<Int, Int>>,
    ): String? {
        // Filter out tiny footnote/decoration icons (e.g. Duokan/light-novel `[注]` badges)
        val lowerClasses = node.classNames().map { it.lowercase(Locale.ROOT) }
        if (lowerClasses.any { it.contains("footnote") || it.contains("icon") || it.contains("emoji") }) {
            return null
        }

        val rawSrc = node.attr("src").trim().ifEmpty {
            node.attr("href").trim().ifEmpty {
                node.attr("xlink:href").trim()
            }
        }
        if (rawSrc.isEmpty() ||
            rawSrc.startsWith("data:", ignoreCase = true) ||
            rawSrc.startsWith("http://", ignoreCase = true) ||
            rawSrc.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }

        val (resolvedPath, _) = resolveRelativePath(docDir, rawSrc)
        val zipEntry = findZipEntry(zip, entriesByLowerPath, resolvedPath) ?: return null

        val dims = imageDimCache.getOrPut(zipEntry.name) {
            runCatching {
                zip.getInputStream(zipEntry).use { stream ->
                    EpubImageMarkup.readImageDimensions(stream)
                }
            }.getOrDefault(0 to 0)
        }

        // Skip tiny inline icons / decorative glyphs (< 96px on both sides)
        val (w, h) = dims
        if (w > 0 && h > 0 && w < MIN_ILLUSTRATION_PX && h < MIN_ILLUSTRATION_PX) {
            return null
        }

        return EpubImageMarkup.encode(zipEntry.name, w, h)
    }

    private fun appendNormalizedText(sb: StringBuilder, wholeText: String) {
        if (wholeText.isEmpty()) return
        var lastWasSpace = sb.isEmpty() || sb.last() == '\n' || sb.last() == ' '
        for (i in 0 until wholeText.length) {
            val ch = wholeText[i]
            if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n' || ch == '\u000B' || ch == '\u000C') {
                if (!lastWasSpace) {
                    sb.append(' ')
                    lastWasSpace = true
                }
            } else {
                sb.append(ch)
                lastWasSpace = false
            }
        }
    }

    private fun ensureNewline(sb: StringBuilder) {
        while (sb.isNotEmpty() && sb.last() == ' ') {
            sb.setLength(sb.length - 1)
        }
        if (sb.isNotEmpty() && sb.last() != '\n') {
            sb.append('\n')
        }
    }

    private fun cleanExtractedText(raw: String): String {
        if (raw.isBlank()) return ""
        val lines = raw.split('\n').map { line ->
            // Trim ASCII spaces/tabs and HTML &nbsp; (\u00A0) while preserving full-width Chinese indentation (\u3000)
            var start = 0
            while (start < line.length && (line[start] == ' ' || line[start] == '\t' || line[start] == '\u00A0')) {
                start++
            }
            var end = line.length
            while (end > start && (line[end - 1] == ' ' || line[end - 1] == '\t' || line[end - 1] == '\u00A0')) {
                end--
            }
            line.substring(start, end)
        }
        return SmartChapterDetector.trimAndCollapseBlankLines(lines).joinToString("\n")
    }

    private fun inferDocumentTitle(doc: Document): String? {
        for (selector in listOf("h1", "h2", "h3", "title")) {
            val text = doc.selectFirst(selector)?.text()?.trim()
            if (!text.isNullOrEmpty()) return text
        }
        return null
    }

    private fun decodeHtmlBytes(bytes: ByteArray): String {
        // Check XML encoding declaration or UTF-8 BOM, defaulting to UTF-8
        val headSample = String(bytes, 0, minOf(bytes.size, 512), Charsets.ISO_8859_1)
        val match = XML_ENCODING_REGEX.find(headSample)
        val charset = match?.groupValues?.getOrNull(1)?.let { name ->
            runCatching { Charset.forName(name) }.getOrNull()
        } ?: Charsets.UTF_8
        return String(bytes, charset)
    }

    private fun parentDirOf(path: String): String {
        val idx = path.lastIndexOf('/')
        return if (idx >= 0) path.substring(0, idx + 1) else ""
    }

    private fun resolveRelativePath(baseDir: String, rawHref: String): Pair<String, String?> {
        val hashIdx = rawHref.indexOf('#')
        val pathPart = if (hashIdx >= 0) rawHref.substring(0, hashIdx) else rawHref
        val fragment = if (hashIdx >= 0) {
            decodePercentUtf8(rawHref.substring(hashIdx + 1)).takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val decodedPath = decodePercentUtf8(pathPart)
        val combined = if (decodedPath.startsWith("/")) {
            decodedPath.removePrefix("/")
        } else {
            baseDir + decodedPath
        }
        return normalizePathSegments(combined) to fragment
    }

    private fun normalizePathSegments(path: String): String {
        val stack = ArrayList<String>()
        for (segment in path.replace('\\', '/').split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
                else -> stack.add(segment)
            }
        }
        return stack.joinToString("/")
    }

    private fun decodePercentUtf8(input: String): String {
        if ('%' !in input) return input
        val out = ByteArrayOutputStream(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '%' && i + 2 < input.length) {
                val hex = input.substring(i + 1, i + 3)
                val value = hex.toIntOrNull(16)
                if (value != null) {
                    out.write(value)
                    i += 3
                    continue
                }
            }
            val utf8Bytes = ch.toString().toByteArray(Charsets.UTF_8)
            out.write(utf8Bytes)
            i++
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    companion object {
        private const val CONTENT_FILE_NAME = "content.utf8"
        private const val DEFAULT_AUTHOR = "未知作者"
        private const val MIN_ILLUSTRATION_PX = 96

        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val XML_ENCODING_REGEX = Regex("""encoding=["']([A-Za-z0-9._-]+)["']""", RegexOption.IGNORE_CASE)

        private val BLOCK_TAGS = setOf(
            "p", "div", "h1", "h2", "h3", "h4", "h5", "h6",
            "li", "blockquote", "tr", "section", "article",
            "header", "footer", "aside", "nav", "pre", "hr", "dt", "dd",
        )
    }
}
