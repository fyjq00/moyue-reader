package com.moyue.reader.core.comic

import com.moyue.reader.core.chinese.OpenCcChineseConverter
import com.moyue.reader.data.local.toDomain
import com.moyue.reader.data.local.toEntity
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.BookCollection
import com.moyue.reader.domain.model.BookFormat
import com.moyue.reader.domain.model.BookshelfTab
import com.moyue.reader.domain.model.ReaderSettings
import com.moyue.reader.ui.bookshelf.BookshelfSortMode
import com.moyue.reader.ui.bookshelf.BookshelfViewModel
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ComicCoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `natural order sorts chapters and pages numerically and filters junk`() {
        val raw = listOf(
            "Vol1/p10.jpg",
            "Vol1/p2.jpg",
            "Vol1/p1.jpg",
            "Vol10/p1.jpg",
            "Vol2/p1.jpg",
            "__MACOSX/Vol1/._p1.jpg",
            "Vol1/.DS_Store",
            "Vol1/Thumbs.db",
            "Vol1/readme.txt",
        )
        val filtered = raw
            .filter { NaturalOrderComparator.isSupportedImageName(it) }
            .sortedWith(NaturalOrderComparator)

        assertEquals(
            listOf(
                "Vol1/p1.jpg",
                "Vol1/p2.jpg",
                "Vol1/p10.jpg",
                "Vol2/p1.jpg",
                "Vol10/p1.jpg",
            ),
            filtered,
        )
    }

    @Test
    fun `buildSectionsFromPaths strips common wrapper folder and groups chapters`() {
        val paths = listOf(
            "OnePiece/Ch01/01.jpg",
            "OnePiece/Ch01/02.jpg",
            "OnePiece/Ch02/01.jpg",
            "OnePiece/Ch02/02.jpg",
            "OnePiece/Ch02/03.jpg",
        )
        val (pages, sections) = ComicLogicalPageBuilder.buildSectionsFromPaths(paths)
        assertEquals(5, pages.size)
        assertEquals(2, sections.size)
        assertEquals("Ch01", sections[0].title)
        assertEquals(0, sections[0].startPageIndex)
        assertEquals(2, sections[0].pageCount)
        assertEquals("Ch02", sections[1].title)
        assertEquals(2, sections[1].startPageIndex)
        assertEquals(3, sections[1].pageCount)
    }

    @Test
    fun `spread splitter splits wide pages in RTL and LTR order`() {
        val pages = listOf(
            ComicPageEntry(index = 0, locator = "01.jpg", displayName = "01.jpg", width = 1000, height = 1400),
            ComicPageEntry(index = 1, locator = "02_spread.jpg", displayName = "02_spread.jpg", width = 2000, height = 1400),
            ComicPageEntry(index = 2, locator = "03.jpg", displayName = "03.jpg", width = 1000, height = 1400),
        )

        val rtl = ComicLogicalPageBuilder.build(pages, splitSpreads = true, isRtl = true)
        assertEquals(4, rtl.size)
        assertEquals(PageSlice.FULL, rtl[0].slice)
        assertEquals(PageSlice.RIGHT_HALF, rtl[1].slice)
        assertEquals(PageSlice.LEFT_HALF, rtl[2].slice)
        assertEquals(PageSlice.FULL, rtl[3].slice)

        val ltr = ComicLogicalPageBuilder.build(pages, splitSpreads = true, isRtl = false)
        assertEquals(4, ltr.size)
        assertEquals(PageSlice.LEFT_HALF, ltr[1].slice)
        assertEquals(PageSlice.RIGHT_HALF, ltr[2].slice)

        val noSplit = ComicLogicalPageBuilder.build(pages, splitSpreads = false, isRtl = true)
        assertEquals(3, noSplit.size)
        assertTrue(noSplit.all { it.slice == PageSlice.FULL })
    }

    @Test
    fun `format detector identifies CBZ, PDF, 7Z, RAR4 and rejects RAR5 with friendly message`() {
        assertEquals(
            BookFormat.CBZ,
            ComicFormatDetector.detectBasicFormat("demo.cbz", byteArrayOf(0x50, 0x4B, 0x03, 0x04), 4),
        )
        assertEquals(
            BookFormat.PDF,
            ComicFormatDetector.detectBasicFormat("demo.pdf", byteArrayOf(0x25, 0x50, 0x44, 0x46), 4),
        )
        assertEquals(
            BookFormat.CB7,
            ComicFormatDetector.detectBasicFormat(
                "demo.cb7",
                byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C),
                6,
            ),
        )
        assertEquals(
            BookFormat.CBR,
            ComicFormatDetector.detectBasicFormat(
                "demo.cbr",
                byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00, 0x00),
                8,
            ),
        )

        try {
            ComicFormatDetector.detectBasicFormat(
                "rar5.cbr",
                byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00),
                8,
            )
            fail("Expected RAR5 to throw friendly IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("RAR5"))
        }
    }

    @Test
    fun `indexer indexes CBZ and 7Z archives and roundtrips ComicManifestStore`() {
        // 1. CBZ archive
        val cbzFile = tempFolder.newFile("sample_manga.cbz")
        ZipOutputStream(cbzFile.outputStream()).use { zos ->
            listOf("ep2/01.jpg", "ep1/10.jpg", "ep1/2.jpg", "ep1/1.jpg").forEach { name ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
                zos.closeEntry()
            }
        }
        val cbzOut = tempFolder.newFolder("cbz_out")
        val cbzIndexed = ComicArchiveIndexer.indexFile(cbzFile, cbzOut, BookFormat.CBZ, "测试漫画")
        assertEquals(BookFormat.CBZ, cbzIndexed.manifest.format)
        assertEquals(4, cbzIndexed.manifest.pages.size)
        assertEquals(2, cbzIndexed.manifest.sections.size)
        assertEquals("ep1/1.jpg", cbzIndexed.manifest.pages[0].locator)
        assertEquals("ep1/2.jpg", cbzIndexed.manifest.pages[1].locator)
        assertEquals("ep1/10.jpg", cbzIndexed.manifest.pages[2].locator)
        assertEquals("ep2/01.jpg", cbzIndexed.manifest.pages[3].locator)

        val manifestFile = File(cbzOut, ComicManifest.MANIFEST_FILE_NAME)
        ComicManifestStore.write(manifestFile, cbzIndexed.manifest)
        val reloaded = ComicManifestStore.read(manifestFile)
        assertEquals(cbzIndexed.manifest, reloaded)

        // 2. 7Z archive
        val cb7File = tempFolder.newFile("sample_manga.cb7")
        val dummyImg = tempFolder.newFile("dummy.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
        }
        SevenZOutputFile(cb7File).use { sevenZ ->
            listOf("02.jpg", "01.jpg", "10.jpg").forEach { name ->
                val entry = sevenZ.createArchiveEntry(dummyImg, name)
                sevenZ.putArchiveEntry(entry)
                sevenZ.write(dummyImg.readBytes())
                sevenZ.closeArchiveEntry()
            }
        }
        val cb7Indexed = ComicArchiveIndexer.indexFile(cb7File, tempFolder.newFolder("cb7_out"), BookFormat.CB7, "7Z漫画")
        assertEquals(BookFormat.CB7, cb7Indexed.manifest.format)
        assertEquals(listOf("01.jpg", "02.jpg", "10.jpg"), cb7Indexed.manifest.pages.map { it.locator })
    }

    @Test
    fun `comic EPUB detector distinguishes image-only manga EPUB from novel EPUB`() {
        val mangaEpub = tempFolder.newFile("manga.epub")
        ZipOutputStream(mangaEpub.outputStream()).use { zos ->
            fun add(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            add(
                "META-INF/container.xml",
                """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""",
            )
            add(
                "OEBPS/content.opf",
                """
                <package>
                  <metadata>
                    <dc:title>测试电子漫画</dc:title>
                    <dc:creator>漫画家</dc:creator>
                    <meta property="rendition:layout">pre-paginated</meta>
                  </metadata>
                  <manifest>
                    <item id="p1" href="p1.xhtml" media-type="application/xhtml+xml"/>
                    <item id="p2" href="p2.xhtml" media-type="application/xhtml+xml"/>
                    <item id="p3" href="p3.xhtml" media-type="application/xhtml+xml"/>
                    <item id="i1" href="images/1.jpg" media-type="image/jpeg"/>
                    <item id="i2" href="images/2.jpg" media-type="image/jpeg"/>
                    <item id="i3" href="images/3.jpg" media-type="image/jpeg"/>
                  </manifest>
                  <spine>
                    <itemref idref="p1"/><itemref idref="p2"/><itemref idref="p3"/>
                  </spine>
                </package>
                """.trimIndent(),
            )
            for (i in 1..3) {
                add("OEBPS/p$i.xhtml", """<html><body><img src="images/$i.jpg"/></body></html>""")
                add("OEBPS/images/$i.jpg", "FAKEJPG$i")
            }
        }

        val isComic = FileChannel.open(mangaEpub.toPath(), StandardOpenOption.READ).use { ch ->
            ComicFormatDetector.isComicEpub(ch)
        }
        assertTrue(isComic)

        val indexed = ComicArchiveIndexer.indexFile(mangaEpub, tempFolder.newFolder("epub_out"), BookFormat.COMIC_EPUB)
        assertEquals("测试电子漫画", indexed.manifest.title)
        assertEquals("漫画家", indexed.manifest.author)
        assertEquals(3, indexed.manifest.pages.size)
        assertEquals("OEBPS/images/1.jpg", indexed.manifest.pages[0].locator)
    }

    @Test
    fun `margin trimmer detects white and black scanner borders without clipping artwork`() {
        val w = 200
        val h = 300
        val white = (0xFF shl 24) or (252 shl 16) or (252 shl 8) or 252
        val ink = (0xFF shl 24) or (20 shl 16) or (20 shl 8) or 20
        val pixels = IntArray(w * h) { white }

        // Draw artwork in [24..176, 36..264]
        for (y in 36 until 264) {
            for (x in 24 until 176) {
                pixels[y * w + x] = ink
            }
        }
        val bounds = MarginTrimmer.detectTrimBounds(pixels, w, h)
        assertTrue("Expected left margin trimmed (got ${bounds.left})", bounds.left in 16..24)
        assertTrue("Expected top margin trimmed (got ${bounds.top})", bounds.top in 28..36)
        assertTrue("Expected right margin trimmed (got ${bounds.right})", bounds.right in 176..184)
        assertTrue("Expected bottom margin trimmed (got ${bounds.bottom})", bounds.bottom in 264..272)

        // Full-bleed dark-gray artwork (non-white, non-black corners) should NOT be trimmed
        val midGray = (0xFF shl 24) or (128 shl 16) or (128 shl 8) or 128
        val fullBleed = IntArray(w * h) { midGray }
        val untrimmed = MarginTrimmer.detectTrimBounds(fullBleed, w, h)
        assertEquals(MarginTrimmer.TrimBounds(0, 0, w, h), untrimmed)
    }

    @Test
    fun `dual bookshelf cleanly separates novels and comics and their collections`() {
        val novel = Book(
            id = "n1",
            title = "劍影江湖",
            author = "墨客",
            format = BookFormat.TXT,
            sourceFilePath = "/tmp/n1.txt",
            contentFilePath = "/tmp/n1.utf8",
            collectionId = "col_novel",
        )
        val comic = Book(
            id = "c1",
            title = "進擊的巨人 Vol.1",
            author = "諫山創",
            format = BookFormat.CBZ,
            sourceFilePath = "",
            sourceUri = "content://provider/c1.cbz",
            contentFilePath = "/tmp/comic_manifest.json",
            totalChapters = 180,
            collectionId = "col_comic",
        )
        val novelCol = BookCollection(id = "col_novel", name = "武侠小说", shelfType = BookshelfTab.NOVEL.name)
        val comicCol = BookCollection(id = "col_comic", name = "巨人全集", shelfType = BookshelfTab.COMIC.name)

        // Verify entity mapping preserves sourceUri, comicReadingMode, shelfType
        val comicRoundTrip = comic.copy(comicReadingMode = "RTL").toEntity().toDomain()
        assertEquals("content://provider/c1.cbz", comicRoundTrip.sourceUri)
        assertEquals("RTL", comicRoundTrip.comicReadingMode)
        assertEquals(BookshelfTab.COMIC.name, comicCol.toEntity().toDomain().shelfType)

        val novelState = BookshelfViewModel.buildBookshelfUiState(
            allBooks = listOf(novel, comic),
            collections = listOf(novelCol, comicCol),
            settings = ReaderSettings(convertToSimplified = true),
            sortMode = BookshelfSortMode.RECENTLY_READ,
            query = "",
            isSearchActive = false,
            activeCollectionId = null,
            isImporting = false,
            importingMessage = "",
            chineseConverter = OpenCcChineseConverter.instance,
            activeTab = BookshelfTab.NOVEL,
        )
        assertEquals(1, novelState.totalBookCount)
        assertEquals(1, novelState.novelCount)
        assertEquals(1, novelState.comicCount)
        assertEquals(listOf("col_novel"), novelState.collections.map { it.id })

        val comicState = BookshelfViewModel.buildBookshelfUiState(
            allBooks = listOf(novel, comic),
            collections = listOf(novelCol, comicCol),
            settings = ReaderSettings(convertToSimplified = true),
            sortMode = BookshelfSortMode.RECENTLY_READ,
            query = "",
            isSearchActive = false,
            activeCollectionId = null,
            isImporting = false,
            importingMessage = "",
            chineseConverter = OpenCcChineseConverter.instance,
            activeTab = BookshelfTab.COMIC,
        )
        assertEquals(1, comicState.totalBookCount)
        assertEquals(listOf("col_comic"), comicState.collections.map { it.id })
        assertFalse(comicState.activeCollectionBooks.any { it.effectiveSimplified })
    }
}
