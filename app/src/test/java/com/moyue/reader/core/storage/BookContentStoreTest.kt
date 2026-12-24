package com.moyue.reader.core.storage

import com.moyue.reader.data.local.toDomain
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BookContentStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writeSequentialAndReadRandomAccess_preservesUtf8AndOffsets() {
        val contentFile = tempFolder.newFile("content.utf8")
        val store = BookContentStore(contentFile)

        val ch0Text = "第一章 初入江湖\n　　風起雲湧，俠客行千里。"
        val ch1Text = "第二章 墨阅书香\n　　繁簡轉換與离线搜索测试。"
        val ch2Text = ""

        val metas = store.openWriter().use { writer ->
            listOf(
                writer.writeChapter(index = 0, title = "第一章 初入江湖", content = ch0Text),
                writer.writeChapter(index = 1, title = "第二章 墨阅书香", content = ch1Text),
                writer.writeChapter(index = 2, title = "第三章 空章", content = ch2Text),
            )
        }

        assertEquals(0L, metas[0].byteStart)
        assertEquals(ch0Text.toByteArray(Charsets.UTF_8).size, metas[0].byteLength)
        assertEquals(0L, metas[0].globalCharStart)
        assertEquals(ch0Text.length, metas[0].charCount)

        assertEquals(metas[0].byteLength.toLong(), metas[1].byteStart)
        assertEquals(ch0Text.length.toLong(), metas[1].globalCharStart)

        // O(1) out-of-order read
        assertEquals(ch1Text, store.readChapter(metas[1]))
        assertEquals(ch0Text, store.readChapter(metas[0]))
        assertEquals("", store.readChapter(metas[2]))

        // Bulk streaming read
        val chapters = metas.map { it.toDomain("book-1") }
        val streamed = mutableListOf<Pair<Int, String>>()
        store.forEachChapter(chapters) { chapter, content ->
            streamed += chapter.index to content
            true
        }
        assertEquals(listOf(0 to ch0Text, 1 to ch1Text, 2 to ch2Text), streamed)
    }
}
