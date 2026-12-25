package com.moyue.reader.core.parser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Zero-copy on-demand image loader for EPUB color pages & in-chapter illustrations.
 * Reads image entries directly from the stored `.epub` archive (no duplicate disk extraction)
 * with viewport-aware `inSampleSize` subsampling and a bounded LRU memory cache.
 */
class EpubInlineImageLoader(
    private val epubFilePath: String,
) : Closeable {

    private val zipMutex = Mutex()
    private var zipFile: ZipFile? = null
    private var lowerPathIndex: Map<String, ZipEntry> = emptyMap()

    private val bitmapCache: LruCache<String, Bitmap>

    init {
        val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        val cacheSizeKb = (maxMemoryKb / 10).coerceIn(12 * 1024, 40 * 1024)
        bitmapCache = object : LruCache<String, Bitmap>(cacheSizeKb) {
            override fun sizeOf(key: String, value: Bitmap): Int {
                return (value.allocationByteCount / 1024).coerceAtLeast(1)
            }
        }
    }

    suspend fun loadBitmap(
        zipEntryPath: String,
        maxWidthPx: Int,
        maxHeightPx: Int,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val safeW = maxWidthPx.coerceIn(320, 2400)
        val safeH = maxHeightPx.coerceIn(320, 3200)
        val cacheKey = "$zipEntryPath|$safeW|$safeH"
        bitmapCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) return@withContext cached
        }

        val bytes = readEntryBytes(zipEntryPath) ?: return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

        var sampleSize = 1
        while ((bounds.outWidth / (sampleSize * 2)) >= safeW ||
            (bounds.outHeight / (sampleSize * 2)) >= safeH
        ) {
            sampleSize *= 2
        }

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return@withContext null
        bitmapCache.put(cacheKey, bitmap)
        bitmap
    }

    private suspend fun readEntryBytes(zipEntryPath: String): ByteArray? = zipMutex.withLock {
        val zip = ensureZip() ?: return@withLock null
        val normalized = zipEntryPath.replace('\\', '/').trimStart('/')
        val entry = zip.getEntry(normalized)
            ?: zip.getEntry(zipEntryPath)
            ?: lowerPathIndex[normalized.lowercase(Locale.ROOT)]
            ?: return@withLock null
        zip.getInputStream(entry).use { it.readBytes() }
    }

    private fun ensureZip(): ZipFile? {
        zipFile?.let { return it }
        if (epubFilePath.isBlank()) return null
        val file = File(epubFilePath)
        if (!file.exists() || !file.isFile) return null
        val opened = runCatching { ZipFile(file) }.getOrNull() ?: return null
        val index = HashMap<String, ZipEntry>()
        val entries = opened.entries()
        while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            if (!e.isDirectory) {
                index[e.name.replace('\\', '/').trimStart('/').lowercase(Locale.ROOT)] = e
            }
        }
        lowerPathIndex = index
        zipFile = opened
        return opened
    }

    override fun close() {
        bitmapCache.evictAll()
        runCatching { zipFile?.close() }
        zipFile = null
        lowerPathIndex = emptyMap()
    }
}
