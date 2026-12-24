package com.moyue.reader.core.parser

import com.moyue.reader.core.storage.BookContentStore
import com.moyue.reader.domain.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubBookParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val epubParser = EpubBookParser()
    private val compositeParser = CompositeBookParser()

    @Test
    fun parse_epub2WithNcxNestedTocAndCover_extractsMetadataCoverAndChapters() {
        val epubFile = tempFolder.newFile("sample_epub2.epub")
        val fakeJpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)

        writeZip(
            epubFile,
            mapOf(
                "mimetype" to "application/epub+zip".toByteArray(),
                "META-INF/container.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                      <rootfiles>
                        <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                      </rootfiles>
                    </container>
                """.trimIndent().toByteArray(),
                "OEBPS/content.opf" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>山海剑诀</dc:title>
                        <dc:creator>云中客</dc:creator>
                        <meta name="cover" content="cover-img"/>
                      </metadata>
                      <manifest>
                        <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                        <item id="cover-img" href="images/cover.jpg" media-type="image/jpeg"/>
                        <item id="ch1" href="Text/ch1.xhtml" media-type="application/xhtml+xml"/>
                        <item id="ch2" href="Text/ch2.xhtml" media-type="application/xhtml+xml"/>
                        <item id="extra" href="Text/afterword.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine toc="ncx">
                        <itemref idref="ch1"/>
                        <itemref idref="ch2"/>
                        <itemref idref="extra"/>
                      </spine>
                    </package>
                """.trimIndent().toByteArray(),
                "OEBPS/toc.ncx" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                      <navMap>
                        <navPoint id="np1" playOrder="1">
                          <navLabel><text>第一卷 初入仙途</text></navLabel>
                          <content src="Text/ch1.xhtml"/>
                          <navPoint id="np2" playOrder="2">
                            <navLabel><text>第一章 灵根觉醒</text></navLabel>
                            <content src="Text/ch2.xhtml"/>
                          </navPoint>
                        </navPoint>
                      </navMap>
                    </ncx>
                """.trimIndent().toByteArray(),
                "OEBPS/images/cover.jpg" to fakeJpg,
                "OEBPS/Text/ch1.xhtml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <html xmlns="http://www.w3.org/1999/xhtml">
                      <head><title>第一卷</title><style>p { color: black; }</style></head>
                      <body>
                        <h1>第一卷 初入仙途</h1>
                        <p>天地灵气复苏，少年踏入修仙门派。</p>
                      </body>
                    </html>
                """.trimIndent().toByteArray(),
                "OEBPS/Text/ch2.xhtml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <html xmlns="http://www.w3.org/1999/xhtml">
                      <head><title>第一章</title></head>
                      <body>
                        <h2>第一章 灵根觉醒</h2>
                        <p>第一段内容。<br/>换行继续。</p>
                        <script>console.log("should be stripped");</script>
                      </body>
                    </html>
                """.trimIndent().toByteArray(),
                "OEBPS/Text/afterword.xhtml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <html xmlns="http://www.w3.org/1999/xhtml">
                      <head><title>后记</title></head>
                      <body>
                        <h1>后记</h1>
                        <p>未列入目录的脊柱内容也不能被静默丢弃。</p>
                      </body>
                    </html>
                """.trimIndent().toByteArray(),
            ),
        )

        val outputDir = tempFolder.newFolder("out_epub2")
        val result = epubParser.parse(epubFile, outputDir)

        assertEquals("山海剑诀", result.title)
        assertEquals("云中客", result.author)
        assertEquals(BookFormat.EPUB, result.format)
        assertNotNull(result.coverPath)
        val coverFile = File(result.coverPath!!)
        assertTrue(coverFile.exists())
        assertEquals(fakeJpg.toList(), coverFile.readBytes().toList())

        assertEquals(2, result.chapters.size)
        assertEquals("第一卷 初入仙途", result.chapters[0].title)
        assertEquals(0, result.chapters[0].depth)
        assertEquals("第一卷 初入仙途", result.chapters[0].volumeTitle)
        assertEquals("第一章 灵根觉醒", result.chapters[1].title)
        assertEquals(1, result.chapters[1].depth)
        assertEquals("第一卷 初入仙途", result.chapters[1].volumeTitle)

        val store = BookContentStore(File(result.contentFilePath))
        val ch1Content = store.readChapter(result.chapters[1])
        assertTrue(ch1Content.contains("第一段内容。\n换行继续。"))
        assertTrue(!ch1Content.contains("should be stripped"))
        // Unreferenced spine content is appended into the preceding TOC chapter so nothing is dropped
        assertTrue(ch1Content.contains("未列入目录的脊柱内容也不能被静默丢弃"))
    }

    @Test
    fun parse_epub3WithNavCoverImageAndFragmentAnchors_slicesFragmentsAndDispatchesViaComposite() {
        val epubFile = tempFolder.newFile("sample_epub3.epub")
        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 10, 20, 30)

        writeZip(
            epubFile,
            mapOf(
                "META-INF/container.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                      <rootfiles>
                        <rootfile full-path="EPUB/package.opf" media-type="application/oebps-package+xml"/>
                      </rootfiles>
                    </container>
                """.trimIndent().toByteArray(),
                "EPUB/package.opf" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>墨閱三代</dc:title>
                        <dc:creator>墨客</dc:creator>
                      </metadata>
                      <manifest>
                        <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                        <item id="cimg" href="cover%20art.png" media-type="image/png" properties="cover-image"/>
                        <item id="bundle" href="chapters/part1.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine>
                        <itemref idref="nav"/>
                        <itemref idref="bundle"/>
                      </spine>
                    </package>
                """.trimIndent().toByteArray(),
                "EPUB/cover art.png" to fakePng,
                "EPUB/nav.xhtml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
                      <head><title>目錄</title></head>
                      <body>
                        <nav epub:type="toc">
                          <ol>
                            <li>
                              <a href="chapters/part1.xhtml#sec1">第一章 啟航</a>
                              <ol>
                                <li><a href="chapters/part1.xhtml#sec2">第一節 遇風</a></li>
                              </ol>
                            </li>
                          </ol>
                        </nav>
                      </body>
                    </html>
                """.trimIndent().toByteArray(),
                "EPUB/chapters/part1.xhtml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <html xmlns="http://www.w3.org/1999/xhtml">
                      <head><title>合集</title></head>
                      <body>
                        <section id="sec1">
                          <h1>第一章 啟航</h1>
                          <p>船隻駛出港口。</p>
                        </section>
                        <section id="sec2">
                          <h2>第一節 遇風</h2>
                          <p>海面驟起大風。</p>
                        </section>
                      </body>
                    </html>
                """.trimIndent().toByteArray(),
            ),
        )

        val outputDir = tempFolder.newFolder("out_epub3")
        // Also verify CompositeBookParser detects ZIP magic bytes even with .bin extension!
        val disguisedFile = tempFolder.newFile("disguised.bin")
        epubFile.copyTo(disguisedFile, overwrite = true)

        val result = compositeParser.parse(disguisedFile, outputDir)

        assertEquals("墨閱三代", result.title)
        assertEquals("墨客", result.author)
        assertEquals(BookFormat.EPUB, result.format)
        assertNotNull(result.coverPath)
        assertTrue(result.coverPath!!.endsWith("cover.png"))
        assertEquals(fakePng.toList(), File(result.coverPath!!).readBytes().toList())

        assertEquals(2, result.chapters.size)
        assertEquals("第一章 啟航", result.chapters[0].title)
        assertEquals(0, result.chapters[0].depth)
        assertEquals("EPUB/chapters/part1.xhtml#sec1", result.chapters[0].href)

        assertEquals("第一節 遇風", result.chapters[1].title)
        assertEquals(1, result.chapters[1].depth)
        assertEquals("EPUB/chapters/part1.xhtml#sec2", result.chapters[1].href)

        val store = BookContentStore(File(result.contentFilePath))
        val ch0Text = store.readChapter(result.chapters[0])
        val ch1Text = store.readChapter(result.chapters[1])

        assertTrue(ch0Text.contains("船隻駛出港口"))
        assertTrue(!ch0Text.contains("海面驟起大風"))
        assertTrue(ch1Text.contains("海面驟起大風"))
        assertTrue(!ch1Text.contains("船隻駛出港口"))
    }

    @Test
    fun mergesContinuationSpineFilesIntoPrecedingTocChapterWithoutFakeChapters() {
        val epubFile = tempFolder.newFile("three_body_style.epub")
        writeZip(
            epubFile,
            mapOf(
                "META-INF/container.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                      <rootfiles>
                        <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                      </rootfiles>
                    </container>
                """.trimIndent().toByteArray(),
                "OEBPS/content.opf" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>三体3死神永生</dc:title>
                        <dc:creator>刘慈欣</dc:creator>
                      </metadata>
                      <manifest>
                        <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                        <item id="coverpage" href="text/cover.xhtml" media-type="application/xhtml+xml"/>
                        <item id="p1" href="text/part0001.xhtml" media-type="application/xhtml+xml"/>
                        <item id="p2a" href="text/part0002_split_000.xhtml" media-type="application/xhtml+xml"/>
                        <item id="p2b" href="text/part0002_split_001.xhtml" media-type="application/xhtml+xml"/>
                        <item id="p3a" href="text/part0003_split_000.xhtml" media-type="application/xhtml+xml"/>
                        <item id="p3b" href="text/part0003_split_001.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine toc="ncx">
                        <itemref idref="coverpage"/>
                        <itemref idref="p1"/>
                        <itemref idref="p2a"/>
                        <itemref idref="p2b"/>
                        <itemref idref="p3a"/>
                        <itemref idref="p3b"/>
                      </spine>
                    </package>
                """.trimIndent().toByteArray(),
                "OEBPS/toc.ncx" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                      <navMap>
                        <navPoint id="np1" playOrder="1">
                          <navLabel><text>版权信息</text></navLabel>
                          <content src="text/part0001.xhtml"/>
                        </navPoint>
                        <navPoint id="np2" playOrder="2">
                          <navLabel><text>刘慈欣2018克拉克奖获奖感言</text></navLabel>
                          <content src="text/part0002_split_000.xhtml"/>
                        </navPoint>
                        <navPoint id="np3" playOrder="3">
                          <navLabel><text>第一部 公元1453年5月，魔法师之死</text></navLabel>
                          <content src="text/part0003_split_000.xhtml"/>
                        </navPoint>
                      </navMap>
                    </ncx>
                """.trimIndent().toByteArray(),
                "OEBPS/text/cover.xhtml" to "<html><body><h1>三体3</h1></body></html>".toByteArray(),
                "OEBPS/text/part0001.xhtml" to "<html><body><h1>版权信息</h1><p>重庆出版社。</p></body></html>".toByteArray(),
                "OEBPS/text/part0002_split_000.xhtml" to "<html><body><h1>刘慈欣2018克拉克奖获奖感言</h1><p>感言前半段内容。</p></body></html>".toByteArray(),
                "OEBPS/text/part0002_split_001.xhtml" to "<html><body><p>阻止人们去那里的唯一障碍就是昂贵的价格。</p></body></html>".toByteArray(),
                "OEBPS/text/part0003_split_000.xhtml" to "<html><body><h1>第一部 公元1453年5月，魔法师之死</h1><p>君士坦丁堡的夜晚。</p></body></html>".toByteArray(),
                "OEBPS/text/part0003_split_001.xhtml" to "<html><body><h2>【危机纪元元年，生命选项】</h2><p>云天明躺在病床上。</p></body></html>".toByteArray(),
            ),
        )

        val outputDir = tempFolder.newFolder("out_split_epub")
        val result = epubParser.parse(epubFile, outputDir)

        // Exact 3 official TOC chapters — NO fake "第 3 章" or "【危机纪元元年，生命选项】" chapters!
        assertEquals(3, result.chapters.size)
        assertEquals("版权信息", result.chapters[0].title)
        assertEquals("刘慈欣2018克拉克奖获奖感言", result.chapters[1].title)
        assertEquals("第一部 公元1453年5月，魔法师之死", result.chapters[2].title)

        // Continuation split files must be merged seamlessly into their parent TOC chapters!
        val store = BookContentStore(File(result.contentFilePath))
        val speechText = store.readChapter(result.chapters[1])
        assertTrue(speechText.contains("感言前半段内容"))
        assertTrue(speechText.contains("阻止人们去那里的唯一障碍就是昂贵的价格"))

        val part1Text = store.readChapter(result.chapters[2])
        assertTrue(part1Text.contains("君士坦丁堡的夜晚"))
        assertTrue(part1Text.contains("【危机纪元元年，生命选项】"))
        assertTrue(part1Text.contains("云天明躺在病床上"))
    }

    private fun writeZip(target: File, entries: Map<String, ByteArray>) {
        ZipOutputStream(FileOutputStream(target)).use { zos ->
            for ((path, data) in entries) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(data)
                zos.closeEntry()
            }
        }
    }
}
