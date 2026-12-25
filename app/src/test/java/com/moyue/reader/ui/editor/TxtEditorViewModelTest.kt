package com.moyue.reader.ui.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class TxtEditorViewModelTest {

    @Test
    fun splitHeaderAndBody_stripsMatchingFirstLineTitle() {
        val (title, body) = TxtEditorViewModel.splitHeaderAndBody(
            chapterTitle = "第一章 初见",
            rawContent = "第一章 初见\n\n　　第一段正文。\n　　第二段正文。",
        )
        assertEquals("第一章 初见", title)
        assertEquals("　　第一段正文。\n　　第二段正文。", body)
    }

    @Test
    fun splitHeaderAndBody_keepsFullBodyWhenFirstLineDiffers() {
        val (title, body) = TxtEditorViewModel.splitHeaderAndBody(
            chapterTitle = "PROLOGUE",
            rawContent = "第一卷 任性绯红 PROLOGUE\n　　正文内容。",
        )
        assertEquals("PROLOGUE", title)
        assertEquals("第一卷 任性绯红 PROLOGUE\n　　正文内容。", body)
    }

    @Test
    fun splitHeaderAndBody_handlesTitleOnlyOrEmptyContent() {
        val (title1, body1) = TxtEditorViewModel.splitHeaderAndBody("第一章", "第一章")
        assertEquals("第一章", title1)
        assertEquals("", body1)

        val (title2, body2) = TxtEditorViewModel.splitHeaderAndBody("第一章", "")
        assertEquals("第一章", title2)
        assertEquals("", body2)
    }
}
