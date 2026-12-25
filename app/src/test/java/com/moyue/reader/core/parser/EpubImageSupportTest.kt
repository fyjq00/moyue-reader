package com.moyue.reader.core.parser

import com.moyue.reader.core.chinese.OpenCcChineseConverter
import com.moyue.reader.core.search.DefaultBookSearchEngine
import com.moyue.reader.core.storage.BookContentStore
import com.moyue.reader.data.local.toDomain
import com.moyue.reader.domain.model.SearchQuery
import com.moyue.reader.domain.model.SearchSortMode
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubImageSupportTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun fakePngBytes(width: Int, height: Int): ByteArray {
        val out = ByteArray(32)
        // PNG signature
        out[0] = 0x89.toByte()
        out[1] = 0x50
        out[2] = 0x4E
        out[3] = 0x47
        out[4] = 0x0D
        out[5] = 0x0A
        out[6] = 0x1A
        out[7] = 0x0A
        // IHDR width@16, height@20 (big-endian)
        out[16] = ((width ushr 24) and 0xFF).toByte()
        out[17] = ((width ushr 16) and 0xFF).toByte()
        out[18] = ((width ushr 8) and 0xFF).toByte()
        out[19] = (width and 0xFF).toByte()
        out[20] = ((height ushr 24) and 0xFF).toByte()
        out[21] = ((height ushr 16) and 0xFF).toByte()
        out[22] = ((height ushr 8) and 0xFF).toByte()
        out[23] = (height and 0xFF).toByte()
        return out
    }

    @Test
    fun `EpubImageMarkup roundtrips markers and reads PNG dimensions`() {
        val dims = EpubImageMarkup.readImageDimensions(fakePngBytes(1200, 1750))
        assertEquals(1200 to 1750, dims)

        val encoded = EpubImageMarkup.encode("1/OEBPS/Images/02.jpg", 1200, 1750)
        assertTrue(EpubImageMarkup.isImageLine(encoded))
        val parsed = EpubImageMarkup.parseLine(encoded)
        assertNotNull(parsed)
        assertEquals("1/OEBPS/Images/02.jpg", parsed!!.zipEntryPath)
        assertEquals(1200, parsed.width)
        assertEquals(1750, parsed.height)

        assertNull(EpubImageMarkup.parseLine("普通正文段落"))
        assertEquals("第一段\n第二段", EpubImageMarkup.stripImageMarkers("第一段\n$encoded\n第二段"))
    }

    @Test
    fun `EpubBookParser preserves color pages and inline illustrations while skipping footnote icons`() = runTest {
        val epubFile = tempFolder.newFile("light_novel.epub")
        ZipOutputStream(epubFile.outputStream()).use { zos ->
            fun addText(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            fun addBytes(name: String, bytes: ByteArray) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }

            addText(
                "META-INF/container.xml",
                """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""",
            )
            addText(
                "OEBPS/content.opf",
                """
                <package>
                  <metadata>
                    <dc:title>测试轻小说</dc:title>
                    <dc:creator>测试作者</dc:creator>
                  </metadata>
                  <manifest>
                    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                    <item id="c1" href="Text/color1.xhtml" media-type="application/xhtml+xml"/>
                    <item id="c2" href="Text/color2.xhtml" media-type="application/xhtml+xml"/>
                    <item id="ch1" href="Text/ch1.xhtml" media-type="application/xhtml+xml"/>
                    <item id="img1" href="Images/color1.png" media-type="image/png"/>
                    <item id="img2" href="Images/color2.png" media-type="image/png"/>
                    <item id="img3" href="Images/inline1.png" media-type="image/png"/>
                    <item id="note" href="Images/note.png" media-type="image/png"/>
                  </manifest>
                  <spine toc="ncx">
                    <itemref idref="c1"/>
                    <itemref idref="c2"/>
                    <itemref idref="ch1"/>
                  </spine>
                </package>
                """.trimIndent(),
            )
            addText(
                "OEBPS/toc.ncx",
                """
                <ncx><navMap>
                  <navPoint id="np1"><navLabel><text>彩页</text></navLabel><content src="Text/color1.xhtml"/></navPoint>
                  <navPoint id="np2"><navLabel><text>第一章</text></navLabel><content src="Text/ch1.xhtml"/></navPoint>
                </navMap></ncx>
                """.trimIndent(),
            )
            addText("OEBPS/Text/color1.xhtml", """<html><body><div><img src="../Images/color1.png"/></div></body></html>""")
            addText("OEBPS/Text/color2.xhtml", """<html><body><div><img src="../Images/color2.png"/></div></body></html>""")
            addText(
                "OEBPS/Text/ch1.xhtml",
                """
                <html><body>
                  <p>八幡走进侍奉部教室<img class="footnote" src="../Images/note.png"/>。</p>
                  <div><img src="../Images/inline1.png"/></div>
                  <p>雪乃抬起头看了他一眼。</p>
                </body></html>
                """.trimIndent(),
            )
            addBytes("OEBPS/Images/color1.png", fakePngBytes(1000, 1450))
            addBytes("OEBPS/Images/color2.png", fakePngBytes(1000, 1450))
            addBytes("OEBPS/Images/inline1.png", fakePngBytes(900, 1280))
            addBytes("OEBPS/Images/note.png", fakePngBytes(24, 24))
        }

        val outDir = tempFolder.newFolder("ln_out")
        val parsed = EpubBookParser().parse(epubFile, outDir)
        assertTrue(File(outDir, EpubImageMarkup.EPUB_IMAGE_VERSION_MARKER).exists())
        assertEquals(2, parsed.chapters.size)

        val store = BookContentStore(File(parsed.contentFilePath))
        val domainChapters = parsed.chapters.map { it.toDomain("ln-1") }

        // Chapter 0 ("彩页") should contain BOTH color1.png and continuation color2.png!
        val colorContent = store.readChapter(domainChapters[0])
        val colorLines = colorContent.lines().mapNotNull { EpubImageMarkup.parseLine(it) }
        assertEquals(2, colorLines.size)
        assertEquals("OEBPS/Images/color1.png", colorLines[0].zipEntryPath)
        assertEquals("OEBPS/Images/color2.png", colorLines[1].zipEntryPath)

        // Chapter 1 ("第一章") should preserve inline1.png while filtering out tiny 24x24 footnote icon!
        val ch1Content = store.readChapter(domainChapters[1])
        val ch1Images = ch1Content.lines().mapNotNull { EpubImageMarkup.parseLine(it) }
        assertEquals(1, ch1Images.size)
        assertEquals("OEBPS/Images/inline1.png", ch1Images[0].zipEntryPath)
        assertTrue(ch1Content.contains("八幡走进侍奉部教室"))
        assertTrue(ch1Content.contains("雪乃抬起头看了他一眼"))

        // Full-text search must NOT match image path strings and must strip markers from snippets
        val searchEngine = DefaultBookSearchEngine(OpenCcChineseConverter.instance)
        val imgPathSearch = searchEngine.search(
            File(parsed.contentFilePath),
            domainChapters,
            SearchQuery(
                bookId = "ln-1",
                keyword = "inline1.png",
                sortMode = SearchSortMode.FIRST_OCCURRENCE,
                currentChapterIndex = 0,
                currentCharOffset = 0,
            ),
        ).toList().last()
        assertEquals(0, imgPathSearch.matches.size)

        val proseSearch = searchEngine.search(
            File(parsed.contentFilePath),
            domainChapters,
            SearchQuery(
                bookId = "ln-1",
                keyword = "侍奉部",
                sortMode = SearchSortMode.FIRST_OCCURRENCE,
                currentChapterIndex = 0,
                currentCharOffset = 0,
            ),
        ).toList().last()
        assertEquals(1, proseSearch.matches.size)
        assertFalse(proseSearch.matches[0].snippet.contains(EpubImageMarkup.PREFIX))
    }
}
