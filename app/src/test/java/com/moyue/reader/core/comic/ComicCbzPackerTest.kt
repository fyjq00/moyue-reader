package com.moyue.reader.core.comic

import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.BookFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipFile

class ComicCbzPackerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `packStreamsToCbz writes naturally sorted valid CBZ readable by ComicArchiveIndexer`() {
        val img1Bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0xFF.toByte(), 0xD9.toByte())
        val img2Bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x02, 0xFF.toByte(), 0xD9.toByte())
        val img10Bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x0A, 0xFF.toByte(), 0xD9.toByte())
        val dupBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x0B, 0xFF.toByte(), 0xD9.toByte())

        val cbzFile = tempFolder.newFile("packed.cbz")
        val summary = cbzFile.outputStream().use { out ->
            ComicCbzPacker.packStreamsToCbz(
                entries = listOf(
                    CbzSourceEntry("10.jpg") { ByteArrayInputStream(img10Bytes) },
                    CbzSourceEntry("2.jpg") { ByteArrayInputStream(img2Bytes) },
                    CbzSourceEntry("1.jpg") { ByteArrayInputStream(img1Bytes) },
                    CbzSourceEntry("1.jpg") { ByteArrayInputStream(dupBytes) },
                ),
                outputStream = out,
            )
        }

        assertEquals(4, summary.packedEntryCount)
        assertEquals(listOf("1.jpg", "1_2.jpg", "2.jpg", "10.jpg"), summary.entryNames)

        // Verify raw ZIP byte integrity
        ZipFile(cbzFile).use { zip ->
            assertArrayEquals(img1Bytes, zip.getInputStream(zip.getEntry("1.jpg")).readBytes())
            assertArrayEquals(dupBytes, zip.getInputStream(zip.getEntry("1_2.jpg")).readBytes())
            assertArrayEquals(img2Bytes, zip.getInputStream(zip.getEntry("2.jpg")).readBytes())
            assertArrayEquals(img10Bytes, zip.getInputStream(zip.getEntry("10.jpg")).readBytes())
        }

        // Verify ComicArchiveIndexer reads the packed CBZ seamlessly
        val indexed = ComicArchiveIndexer.indexFile(
            file = cbzFile,
            outputDir = tempFolder.newFolder("out"),
            format = BookFormat.CBZ,
            fallbackTitle = "第1话",
        )
        assertEquals(BookFormat.CBZ, indexed.manifest.format)
        assertEquals(4, indexed.manifest.pages.size)
        assertEquals(listOf("1.jpg", "1_2.jpg", "2.jpg", "10.jpg"), indexed.manifest.pages.map { it.locator })
    }

    @Test
    fun `ComicManifestStore round-trips optional folderDocId and parentFolderDocId`() {
        val manifest = ComicManifest(
            format = BookFormat.COMIC_FOLDER,
            title = "第01话",
            author = "本地图集",
            pages = listOf(ComicPageEntry(0, "content://doc/1", "01.jpg")),
            sections = listOf(ComicSection(0, "第01话", 0, 1)),
            folderDocId = "primary:Manga/Vol1/Ch01",
            parentFolderDocId = "primary:Manga/Vol1",
        )
        val file = File(tempFolder.newFolder("m1"), ComicManifest.MANIFEST_FILE_NAME)
        ComicManifestStore.write(file, manifest)
        val reloaded = ComicManifestStore.read(file)
        assertEquals("primary:Manga/Vol1/Ch01", reloaded.folderDocId)
        assertEquals("primary:Manga/Vol1", reloaded.parentFolderDocId)
    }

    @Test
    fun `filename sanitization, export names, and share MIME types handle all formats`() {
        assertEquals("进击的巨人_第1话.cbz", ComicCbzPacker.sanitizeCbzFileName("进击的巨人/第1话"))
        assertEquals("海贼王.cbz", ComicCbzPacker.sanitizeCbzFileName("海贼王.CBZ"))
        assertEquals("火影.cbz", ComicCbzPacker.sanitizeCbzFileName("火影.zip"))

        fun stubBook(title: String, format: BookFormat) = Book(
            id = "id-$format",
            title = title,
            author = "作者",
            format = format,
            sourceFilePath = "",
            contentFilePath = "",
        )

        assertEquals("三体.txt", ComicCbzPacker.exportFileNameForBook(stubBook("三体", BookFormat.TXT)))
        assertEquals("墨阅指南.epub", ComicCbzPacker.exportFileNameForBook(stubBook("墨阅指南", BookFormat.EPUB)))
        assertEquals("漫图集.cbz", ComicCbzPacker.exportFileNameForBook(stubBook("漫图集", BookFormat.COMIC_FOLDER)))
        assertEquals("画册.pdf", ComicCbzPacker.exportFileNameForBook(stubBook("画册", BookFormat.PDF)))

        assertEquals("text/plain", ComicCbzPacker.shareMimeTypeForBooks(listOf(stubBook("a", BookFormat.TXT))))
        assertEquals("application/pdf", ComicCbzPacker.shareMimeTypeForBooks(listOf(stubBook("a", BookFormat.PDF))))
        assertEquals(
            "*/*",
            ComicCbzPacker.shareMimeTypeForBooks(listOf(stubBook("a", BookFormat.TXT), stubBook("b", BookFormat.CBZ))),
        )
    }

    @Test
    fun `deriveFolderDocIds distinguishes nested subfolders from tree root`() {
        assertEquals(
            "primary:Manga/Vol1" to "primary:Manga",
            ComicCbzPacker.deriveFolderDocIds("primary:Manga", "primary:Manga/Vol1/01.jpg"),
        )
        assertEquals(
            "primary:Manga/Vol1/Ch01" to "primary:Manga/Vol1",
            ComicCbzPacker.deriveFolderDocIds("primary:Manga", "primary:Manga/Vol1/Ch01/01.jpg"),
        )
        assertEquals(
            "primary:SingleComic" to null,
            ComicCbzPacker.deriveFolderDocIds("primary:SingleComic", "primary:SingleComic/01.jpg"),
        )
    }

    @Test
    fun `FolderImportPlanner tracks folderDocId and sets null parentDocId for root and mixed direct images`() {
        val mixed = ScannedDirectory(
            name = "画集",
            docId = "doc_root",
            parentDocId = null,
            files = listOf(ScannedFile("cover.jpg", "uri://cover")),
            subdirectories = listOf(
                ScannedDirectory(
                    name = "正篇",
                    docId = "doc_sub",
                    parentDocId = "doc_root",
                    files = listOf(ScannedFile("01.jpg", "uri://01")),
                ),
            ),
        )

        val plan = FolderImportPlanner.planComicFolder(mixed) as ImportPlanNode.CollectionNode
        val directImagesNode = plan.children[0] as ImportPlanNode.ImageComicNode
        val subFolderNode = plan.children[1] as ImportPlanNode.ImageComicNode

        // Direct images in mixed folder keep parentFolderDocId = null so sibling subfolders are never deleted
        assertEquals("doc_root", directImagesNode.folderDocId)
        assertNull(directImagesNode.parentFolderDocId)

        // Leaf subfolder carries both its own docId and parent docId so CBZ replaces the subfolder cleanly
        assertEquals("doc_sub", subFolderNode.folderDocId)
        assertEquals("doc_root", subFolderNode.parentFolderDocId)
    }
}
