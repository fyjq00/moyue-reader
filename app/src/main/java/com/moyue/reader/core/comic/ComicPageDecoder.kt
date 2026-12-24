package com.moyue.reader.core.comic

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.github.junrar.Archive
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.BookFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

data class DecodedComicPage(
    val tiles: List<Bitmap>,
    val originalWidth: Int,
    val originalHeight: Int,
    val isTiled: Boolean,
)

/**
 * Memory-safe, multi-format comic page loader supporting:
 * - Zero-copy random access for CBZ/ZIP, Comic EPUB, and PDF over SAF URI or local File
 * - Direct streaming for SAF local image folders
 * - On-demand local disk entry cache for sequential archives (7Z/CB7, RAR/CBR)
 * - Viewport-aware subsampling, automatic vertical strip tiling for super-tall webtoons
 *   via [BitmapRegionDecoder], double-page spread half-cropping, and optional white-margin trimming.
 */
class ComicPageDecoder(
    private val context: Context,
    private val book: Book,
    private val manifest: ComicManifest,
) : Closeable {

    private val sourceMutex = Mutex()
    private var zipPfd: ParcelFileDescriptor? = null
    private var zipChannel: FileChannel? = null
    private var zipFile: ZipFile? = null

    private var pdfPfd: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null

    private val sequentialCacheDir: File = File(context.cacheDir, "comic_pages/${book.id}")
    @Volatile
    private var sequentialExtracted = false

    private val bitmapCache: LruCache<String, DecodedComicPage>

    init {
        val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        val cacheSizeKb = (maxMemoryKb / 8).coerceIn(16 * 1024, 64 * 1024)
        bitmapCache = object : LruCache<String, DecodedComicPage>(cacheSizeKb) {
            override fun sizeOf(key: String, value: DecodedComicPage): Int {
                val bytes = value.tiles.sumOf { it.allocationByteCount.toLong() }
                return (bytes / 1024L).toInt().coerceAtLeast(1)
            }
        }
    }

    suspend fun probeDimensions(page: ComicPageEntry): Pair<Int, Int> = withContext(Dispatchers.IO) {
        if (page.width > 0 && page.height > 0) return@withContext page.width to page.height
        when (manifest.format) {
            BookFormat.PDF -> sourceMutex.withLock {
                val renderer = ensurePdfRenderer()
                val idx = page.locator.toIntOrNull() ?: page.index
                renderer.openPage(idx).use { it.width to it.height }
            }
            else -> {
                val bytes = readRawPageBytes(page) ?: return@withContext 0 to 0
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                opts.outWidth.coerceAtLeast(0) to opts.outHeight.coerceAtLeast(0)
            }
        }
    }

    suspend fun decodePage(
        page: ComicPageEntry,
        slice: PageSlice,
        targetWidthPx: Int,
        autoTrimMargins: Boolean,
        enableVerticalTiling: Boolean,
    ): DecodedComicPage = withContext(Dispatchers.IO) {
        val safeTargetW = targetWidthPx.coerceIn(720, 2160)
        val cacheKey = "${page.index}_${slice.name}_${safeTargetW}_${autoTrimMargins}_$enableVerticalTiling"
        bitmapCache.get(cacheKey)?.let { cached ->
            if (cached.tiles.all { !it.isRecycled }) {
                return@withContext cached
            }
        }

        val decoded = when (manifest.format) {
            BookFormat.PDF -> decodePdfPage(page, slice, safeTargetW, autoTrimMargins)
            else -> decodeImagePage(page, slice, safeTargetW, autoTrimMargins, enableVerticalTiling)
        }

        bitmapCache.put(cacheKey, decoded)
        decoded
    }

    private suspend fun decodePdfPage(
        page: ComicPageEntry,
        slice: PageSlice,
        targetWidthPx: Int,
        autoTrimMargins: Boolean,
    ): DecodedComicPage = sourceMutex.withLock {
        val renderer = ensurePdfRenderer()
        val pageIdx = (page.locator.toIntOrNull() ?: page.index).coerceIn(0, renderer.pageCount - 1)
        renderer.openPage(pageIdx).use { pdfPage ->
            val origW = pdfPage.width.coerceAtLeast(1)
            val origH = pdfPage.height.coerceAtLeast(1)
            val renderScale = (targetWidthPx.toFloat() / origW.toFloat()).coerceIn(1.0f, 3.0f)
            val fullW = (origW * renderScale).toInt().coerceAtMost(2400)
            val fullH = (origH * renderScale).toInt().coerceAtMost(3600)

            val fullBmp = Bitmap.createBitmap(fullW, fullH, Bitmap.Config.ARGB_8888)
            Canvas(fullBmp).drawColor(Color.WHITE)
            pdfPage.render(fullBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

            val sliced = applySlice(fullBmp, slice)
            val finalBmp = if (autoTrimMargins) {
                val trimmed = MarginTrimmer.trimBitmapIfNeeded(sliced)
                if (trimmed !== sliced) sliced.recycle()
                trimmed
            } else {
                sliced
            }
            DecodedComicPage(
                tiles = listOf(finalBmp),
                originalWidth = origW,
                originalHeight = origH,
                isTiled = false,
            )
        }
    }

    private suspend fun decodeImagePage(
        page: ComicPageEntry,
        slice: PageSlice,
        targetWidthPx: Int,
        autoTrimMargins: Boolean,
        enableVerticalTiling: Boolean,
    ): DecodedComicPage {
        val bytes = readRawPageBytes(page)
            ?: throw IllegalStateException("无法读取第 ${page.index + 1} 页图片数据")

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val origW = bounds.outWidth.coerceAtLeast(1)
        val origH = bounds.outHeight.coerceAtLeast(1)

        // Super-tall webtoon tiling via BitmapRegionDecoder so long strips stay crisp without hitting GPU texture limits
        val isTallStrip = enableVerticalTiling &&
            slice == PageSlice.FULL &&
            (origH > MAX_SINGLE_TEXTURE_HEIGHT || (origH.toFloat() / origW.toFloat()) > 2.8f)

        if (isTallStrip) {
            val tiled = decodeVerticalTiles(bytes, origW, origH, targetWidthPx)
            if (tiled != null) return tiled
        }

        // Fast region decode for split spreads (avoids allocating full-spread Bitmap)
        if (slice != PageSlice.FULL) {
            val halfRect = when (slice) {
                PageSlice.LEFT_HALF -> Rect(0, 0, origW / 2, origH)
                PageSlice.RIGHT_HALF -> Rect(origW / 2, 0, origW, origH)
                PageSlice.FULL -> Rect(0, 0, origW, origH)
            }
            val regionBmp = runCatching {
                val decoder = newRegionDecoder(bytes)
                try {
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = computeSampleSize(halfRect.width(), halfRect.height(), targetWidthPx, MAX_SINGLE_TEXTURE_HEIGHT)
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    decoder.decodeRegion(halfRect, opts)
                } finally {
                    decoder.recycle()
                }
            }.getOrNull()

            if (regionBmp != null) {
                val finalBmp = if (autoTrimMargins) {
                    val trimmed = MarginTrimmer.trimBitmapIfNeeded(regionBmp)
                    if (trimmed !== regionBmp) regionBmp.recycle()
                    trimmed
                } else {
                    regionBmp
                }
                return DecodedComicPage(
                    tiles = listOf(finalBmp),
                    originalWidth = origW,
                    originalHeight = origH,
                    isTiled = false,
                )
            }
        }

        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(origW, origH, targetWidthPx, MAX_SINGLE_TEXTURE_HEIGHT)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            ?: throw IllegalStateException("图片解码失败（第 ${page.index + 1} 页）")

        val sliced = applySlice(rawBmp, slice)
        val finalBmp = if (autoTrimMargins) {
            val trimmed = MarginTrimmer.trimBitmapIfNeeded(sliced)
            if (trimmed !== sliced) sliced.recycle()
            trimmed
        } else {
            sliced
        }

        return DecodedComicPage(
            tiles = listOf(finalBmp),
            originalWidth = origW,
            originalHeight = origH,
            isTiled = false,
        )
    }

    private fun decodeVerticalTiles(
        bytes: ByteArray,
        origW: Int,
        origH: Int,
        targetWidthPx: Int,
    ): DecodedComicPage? {
        return runCatching {
            val decoder = newRegionDecoder(bytes)
            try {
                val sampleSize = computeSampleSize(origW, TILE_STRIP_HEIGHT, targetWidthPx, TILE_STRIP_HEIGHT)
                val stepY = TILE_STRIP_HEIGHT * sampleSize
                val tiles = ArrayList<Bitmap>()
                var y = 0
                while (y < origH) {
                    val bottom = (y + stepY).coerceAtMost(origH)
                    val rect = Rect(0, y, origW, bottom)
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val tile = decoder.decodeRegion(rect, opts)
                    if (tile != null) {
                        tiles.add(tile)
                    }
                    y = bottom
                }
                if (tiles.isEmpty()) {
                    null
                } else {
                    DecodedComicPage(
                        tiles = tiles,
                        originalWidth = origW,
                        originalHeight = origH,
                        isTiled = tiles.size > 1,
                    )
                }
            } finally {
                decoder.recycle()
            }
        }.getOrNull()
    }

    private fun newRegionDecoder(bytes: ByteArray): BitmapRegionDecoder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            BitmapRegionDecoder.newInstance(bytes, 0, bytes.size)
        } else {
            @Suppress("DEPRECATION")
            BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
        }
    }

    private fun applySlice(source: Bitmap, slice: PageSlice): Bitmap {
        if (slice == PageSlice.FULL || source.width < 4) return source
        val halfW = source.width / 2
        val sliced = when (slice) {
            PageSlice.LEFT_HALF -> Bitmap.createBitmap(source, 0, 0, halfW, source.height)
            PageSlice.RIGHT_HALF -> Bitmap.createBitmap(source, halfW, 0, source.width - halfW, source.height)
            PageSlice.FULL -> source
        }
        if (sliced !== source) source.recycle()
        return sliced
    }

    private fun computeSampleSize(srcW: Int, srcH: Int, reqW: Int, reqH: Int): Int {
        var sample = 1
        while ((srcW / (sample * 2)) >= reqW || (srcH / (sample * 2)) >= reqH) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    private suspend fun readRawPageBytes(page: ComicPageEntry): ByteArray? {
        return when (manifest.format) {
            BookFormat.COMIC_FOLDER -> {
                val uri = Uri.parse(page.locator)
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }
            BookFormat.CBZ, BookFormat.COMIC_EPUB -> sourceMutex.withLock {
                val zip = ensureZipFile()
                val entry = zip.getEntry(page.locator) ?: return@withLock null
                zip.getInputStream(entry).use { it.readBytes() }
            }
            BookFormat.CB7 -> sourceMutex.withLock {
                ensureSevenZExtracted()
                val cached = File(sequentialCacheDir, "p_${page.index}.bin")
                if (cached.exists()) cached.readBytes() else null
            }
            BookFormat.CBR -> sourceMutex.withLock {
                ensureRarExtracted()
                val cached = File(sequentialCacheDir, "p_${page.index}.bin")
                if (cached.exists()) cached.readBytes() else null
            }
            else -> null
        }
    }

    private fun ensureZipFile(): ZipFile {
        zipFile?.let { return it }
        val channel: FileChannel = if (!book.sourceUri.isNullOrBlank()) {
            val pfd = context.contentResolver.openFileDescriptor(Uri.parse(book.sourceUri), "r")
                ?: throw IllegalStateException("无法打开漫画源文件，可能原文件已被移动或删除")
            zipPfd = pfd
            FileInputStream(pfd.fileDescriptor).channel
        } else {
            val file = File(book.sourceFilePath)
            if (!file.exists()) throw IllegalStateException("漫画源文件不存在")
            FileChannel.open(file.toPath(), StandardOpenOption.READ)
        }
        zipChannel = channel
        val opened = if (manifest.format == BookFormat.CBZ) {
            ComicArchiveIndexer.openZipWithCharsetFallback(channel)
        } else {
            ZipFile.builder().setSeekableByteChannel(channel).get()
        }
        zipFile = opened
        return opened
    }

    private fun ensurePdfRenderer(): PdfRenderer {
        pdfRenderer?.let { return it }
        val pfd: ParcelFileDescriptor = if (!book.sourceUri.isNullOrBlank()) {
            context.contentResolver.openFileDescriptor(Uri.parse(book.sourceUri), "r")
                ?: throw IllegalStateException("无法打开 PDF 源文件，可能原文件已被移动或删除")
        } else {
            val file = File(book.sourceFilePath)
            if (!file.exists()) throw IllegalStateException("PDF 源文件不存在")
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        pdfPfd = pfd
        val renderer = PdfRenderer(pfd)
        pdfRenderer = renderer
        return renderer
    }

    private fun ensureSevenZExtracted() {
        if (sequentialExtracted) return
        val marker = File(sequentialCacheDir, ".done")
        if (marker.exists()) {
            sequentialExtracted = true
            return
        }
        sequentialCacheDir.mkdirs()
        val locatorToIndex = manifest.pages.associate { it.locator to it.index }
        val pfd = if (!book.sourceUri.isNullOrBlank()) {
            context.contentResolver.openFileDescriptor(Uri.parse(book.sourceUri), "r")
                ?: throw IllegalStateException("无法打开 7Z 源文件")
        } else {
            null
        }
        try {
            val channel = if (pfd != null) {
                FileInputStream(pfd.fileDescriptor).channel
            } else {
                FileChannel.open(File(book.sourceFilePath).toPath(), StandardOpenOption.READ)
            }
            channel.use { ch ->
                SevenZFile.builder().setSeekableByteChannel(ch).get().use { sevenZ ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val entry = sevenZ.nextEntry ?: break
                        if (entry.isDirectory) continue
                        val pageIdx = locatorToIndex[entry.name] ?: continue
                        val outFile = File(sequentialCacheDir, "p_$pageIdx.bin")
                        outFile.outputStream().use { out ->
                            while (true) {
                                val n = sevenZ.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                            }
                        }
                    }
                }
            }
            marker.writeText("ok")
            sequentialExtracted = true
        } finally {
            pfd?.close()
        }
    }

    private fun ensureRarExtracted() {
        if (sequentialExtracted) return
        val marker = File(sequentialCacheDir, ".done")
        if (marker.exists()) {
            sequentialExtracted = true
            return
        }
        sequentialCacheDir.mkdirs()
        val locatorToIndex = manifest.pages.associate { it.locator to it.index }
        val stream = if (!book.sourceUri.isNullOrBlank()) {
            context.contentResolver.openInputStream(Uri.parse(book.sourceUri))
                ?: throw IllegalStateException("无法打开 RAR 源文件")
        } else {
            File(book.sourceFilePath).inputStream()
        }
        stream.use { input ->
            Archive(input).use { rar ->
                for (header in rar.fileHeaders) {
                    if (header.isDirectory) continue
                    val pageIdx = locatorToIndex[header.fileName] ?: continue
                    val outFile = File(sequentialCacheDir, "p_$pageIdx.bin")
                    outFile.outputStream().use { out ->
                        rar.extractFile(header, out)
                    }
                }
            }
        }
        marker.writeText("ok")
        sequentialExtracted = true
    }

    override fun close() {
        bitmapCache.evictAll()
        runCatching { zipFile?.close() }
        runCatching { zipChannel?.close() }
        runCatching { zipPfd?.close() }
        runCatching { pdfRenderer?.close() }
        runCatching { pdfPfd?.close() }
        zipFile = null
        zipChannel = null
        zipPfd = null
        pdfRenderer = null
        pdfPfd = null
    }

    companion object {
        private const val MAX_SINGLE_TEXTURE_HEIGHT = 3400
        private const val TILE_STRIP_HEIGHT = 1800
    }
}
