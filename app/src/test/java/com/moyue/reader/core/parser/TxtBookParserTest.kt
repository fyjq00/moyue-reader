package com.moyue.reader.core.parser

import com.moyue.reader.core.storage.BookContentStore
import com.moyue.reader.domain.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.Charset

class TxtBookParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val parser = TxtBookParser()

    @Test
    fun parse_gbkNovel_detectsCharsetMetadataAndRoundTripsChapters() {
        val novel = """
            书名：《墨阅风云》
            作者：清风

            第一章 风起青萍
            　　夜色深沉，山雨欲来。少年站在院子门口，看着天边的乌云。

            第二章 剑出鞘
            　　长剑出鞘，寒光映照着漫天飞雪，这一战在所难免。
        """.trimIndent()

        val sourceFile = tempFolder.newFile("raw_name.txt")
        sourceFile.writeBytes(novel.toByteArray(Charset.forName("GBK")))

        val outputDir = tempFolder.newFolder("out_gbk")
        val result = parser.parse(sourceFile, outputDir)

        assertEquals("墨阅风云", result.title)
        assertEquals("清风", result.author)
        assertEquals(BookFormat.TXT, result.format)
        assertEquals("GB18030", result.detectedCharset)
        assertEquals(2, result.chapters.size)
        assertEquals("第一章 风起青萍", result.chapters[0].title)
        assertEquals("第二章 剑出鞘", result.chapters[1].title)

        val store = BookContentStore(File(result.contentFilePath))
        val ch0 = store.readChapter(result.chapters[0])
        val ch1 = store.readChapter(result.chapters[1])
        assertTrue(ch0.contains("夜色深沉，山雨欲来"))
        assertTrue(ch1.contains("长剑出鞘，寒光映照着漫天飞雪"))
    }

    @Test
    fun parse_big5NovelAndReparseFromContentFile_roundTripsCleanly() {
        val novel = """
            書名：繁星傳說
            作者：星辰

            第1章 啟程
            　　這是一個關於劍與江湖的故事，他們從小一起長大，經過無數考驗與艱難。

            第2章 歸來
            　　風吹過古老的城門，時間彷彿在這一刻靜止下來。
            ***自定義章節 番外***
            　　多年以後的平靜生活。
        """.trimIndent()

        val sourceFile = tempFolder.newFile("big5_book.txt")
        sourceFile.writeBytes(novel.toByteArray(Charset.forName("Big5")))

        val outputDir = tempFolder.newFolder("out_big5")
        val result = parser.parse(sourceFile, outputDir)

        assertEquals("繁星傳說", result.title)
        assertEquals("星辰", result.author)
        assertEquals("Big5", result.detectedCharset)
        assertEquals(2, result.chapters.size)

        // Now reparse from content.utf8 using a custom regex matching ***...***
        val contentFile = File(result.contentFilePath)
        val reparsed = parser.reparseFromContentFile(
            contentFile = contentFile,
            outputDir = outputDir,
            customChapterRegex = """^\*{3}.+\*{3}$""",
        )

        assertEquals(2, reparsed.size)
        assertEquals("前言", reparsed[0].title)
        assertEquals("***自定義章節 番外***", reparsed[1].title)

        val store = BookContentStore(contentFile)
        assertTrue(store.readChapter(reparsed[1]).contains("多年以後的平靜生活"))
    }

    @Test
    fun parse_compositeBookParser_dispatchesTxtCorrectly() {
        val composite = CompositeBookParser()
        val txtFile = tempFolder.newFile("plain.txt")
        txtFile.writeText(
            "第一章 启航\n　　正文内容。\n第二章 远方\n　　继续航行。",
            Charsets.UTF_8,
        )
        val outputDir = tempFolder.newFolder("out_composite_txt")
        val result = composite.parse(txtFile, outputDir)
        assertEquals(BookFormat.TXT, result.format)
        assertEquals("plain", result.title)
        assertEquals("未知作者", result.author)
        assertEquals(2, result.chapters.size)
    }

    @Test
    fun parse_streamingNormalization_stripsBomNormalizesLineEndingsAndCollapsesBlanks() {
        val rawContent = buildString {
            append('\uFEFF')
            append("\r\n   \r\n")
            append("第一章 开篇   \r\n")
            append("\r\r\n")
            append("　　第一段话。   \r")
            append("\n\n\n")
            append("　　第二段话。\t \r\n")
            append("\r\n   \n")
        }
        val sourceFile = tempFolder.newFile("streaming_norm.txt")
        sourceFile.writeBytes(rawContent.toByteArray(Charsets.UTF_8))

        val outputDir = tempFolder.newFolder("out_streaming_norm")
        val result = parser.parse(sourceFile, outputDir)

        assertEquals(1, result.chapters.size)
        assertEquals("第一章 开篇", result.chapters[0].title)

        val store = BookContentStore(File(result.contentFilePath))
        val ch0 = store.readChapter(result.chapters[0])
        assertEquals("第一章 开篇\n　　第一段话。\n\n　　第二段话。", ch0)
    }

    @Test
    fun parse_emptyOrBomOnlyFile_producesZeroChaptersWithoutError() {
        val sourceFile = tempFolder.newFile("bom_only.txt")
        sourceFile.writeBytes("\uFEFF  \r\n\t\r\n".toByteArray(Charsets.UTF_8))

        val outputDir = tempFolder.newFolder("out_bom_only")
        val result = parser.parse(sourceFile, outputDir)

        assertEquals(0, result.chapters.size)
        assertEquals(0L, result.totalCharCount)
    }

    @Test
    fun parse_wenku8BracketTitle_sniffsTitleAndGroupsVolumes() {
        val novel = """
            ★☆★☆★☆轻小说文库(Www.WenKu8.CN)☆★☆★☆★

            <神曲奏界 红>
            著：榊一郎

            第一卷 任性绯红 PROLOGUE
            　　故事由此展开。

            第一卷 任性绯红 ACT1 FIRST JOB
            　　委托开始了。

            第一卷 任性绯红 插图

            第二卷 浪漫绯红 PROLOGUE
            　　新的篇章。
        """.trimIndent()

        val sourceFile = tempFolder.newFile("271.txt")
        sourceFile.writeText(novel, Charsets.UTF_8)

        val outputDir = tempFolder.newFolder("out_wenku8")
        val result = parser.parse(sourceFile, outputDir)

        assertEquals("神曲奏界 红", result.title)
        assertEquals("榊一郎", result.author)
        assertEquals(3, result.chapters.size)
        assertEquals("第一卷 任性绯红", result.chapters[0].volumeTitle)
        assertEquals("PROLOGUE", result.chapters[0].title)
        assertEquals("第一卷 任性绯红", result.chapters[1].volumeTitle)
        assertEquals("ACT1 FIRST JOB", result.chapters[1].title)
        assertEquals("第二卷 浪漫绯红", result.chapters[2].volumeTitle)
        assertEquals("PROLOGUE", result.chapters[2].title)
    }

    @Test
    fun parse_bracketWatermarkLine_isNotMistakenAsBookTitle() {
        val novel = """
            <轻小说文库>
            《真正书名》

            第一章 开端
            　　正文。
        """.trimIndent()

        val sourceFile = tempFolder.newFile("999.txt")
        sourceFile.writeText(novel, Charsets.UTF_8)

        val outputDir = tempFolder.newFolder("out_watermark")
        val result = parser.parse(sourceFile, outputDir)

        assertEquals("真正书名", result.title)
    }
}
