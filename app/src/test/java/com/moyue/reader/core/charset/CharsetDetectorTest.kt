package com.moyue.reader.core.charset

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.charset.Charset

class CharsetDetectorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun detect_utf8WithoutBom_returnsUtf8() {
        val sample = "第一章 初入江湖\n　　风起云涌，侠客行千里。这是一个 UTF-8 中文测试。"
        val bytes = sample.toByteArray(Charsets.UTF_8)
        assertEquals(Charsets.UTF_8, CharsetDetector.detect(bytes))
    }

    @Test
    fun detect_utf8WithBom_returnsUtf8() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val content = "繁體中文與簡體中文 UTF-8 BOM 測試".toByteArray(Charsets.UTF_8)
        assertEquals(Charsets.UTF_8, CharsetDetector.detect(bom + content))
    }

    @Test
    fun detect_utf16LeWithBomAndWithoutBom_returnsUtf16Le() {
        val text = "Chapter 1\nThe quick brown fox.\n第一章 江湖夜雨十年灯。\n"
        val withBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)
        assertEquals(Charsets.UTF_16LE, CharsetDetector.detect(withBom))

        val withoutBom = text.toByteArray(Charsets.UTF_16LE)
        assertEquals(Charsets.UTF_16LE, CharsetDetector.detect(withoutBom))
    }

    @Test
    fun detect_utf16BeWithBomAndWithoutBom_returnsUtf16Be() {
        val text = "Chapter 1\nHello World!\n第一章 墨阅。\n"
        val withBom = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + text.toByteArray(Charsets.UTF_16BE)
        assertEquals(Charsets.UTF_16BE, CharsetDetector.detect(withBom))

        val withoutBom = text.toByteArray(Charsets.UTF_16BE)
        assertEquals(Charsets.UTF_16BE, CharsetDetector.detect(withoutBom))
    }

    @Test
    fun detect_gbkSimplifiedChinese_returnsGb18030() {
        val novel = buildString {
            appendLine("第一章 风起青萍之末")
            appendLine("　　夜色深沉，山雨欲来。少年站在院子门口，看着天边的乌云，心中暗想：这天下之大，终究是要出去走一走的。")
            appendLine("　　他转身回到屋里，收拾好几件简单的衣裳，又把桌上的长剑背在身后。")
        }
        val gb18030 = Charset.forName("GB18030")
        val gbkBytes = novel.toByteArray(Charset.forName("GBK"))

        assertEquals(gb18030, CharsetDetector.detect(gbkBytes))

        val file = tempFolder.newFile("gbk_novel.txt")
        file.writeBytes(gbkBytes)
        assertEquals(gb18030, CharsetDetector.detect(file))
    }

    @Test
    fun detect_big5TraditionalChinese_returnsBig5() {
        val novel = buildString {
            appendLine("第一章 繁華落盡")
            appendLine("　　這是一個關於劍與江湖的故事。他們從小一起長大，經過無數考驗與艱難，終於明白了什麼才是真正的選擇。")
            appendLine("　　風吹過古老的城門，時間彷彿在這一刻靜止下來。")
        }
        val big5 = Charset.forName("Big5")
        val big5Bytes = novel.toByteArray(big5)

        assertEquals(big5, CharsetDetector.detect(big5Bytes))

        val file = tempFolder.newFile("big5_novel.txt")
        file.writeBytes(big5Bytes)
        assertEquals(big5, CharsetDetector.detect(file))
    }

    @Test
    fun detect_pureAscii_returnsUtf8() {
        val bytes = "Chapter 1\nHello world, this is pure ASCII text.\n".toByteArray(Charsets.US_ASCII)
        assertEquals(Charsets.UTF_8, CharsetDetector.detect(bytes))
    }
}
