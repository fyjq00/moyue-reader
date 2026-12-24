package com.moyue.reader.core.chinese

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCcChineseConverterTest {

    private val converter = OpenCcChineseConverter()

    @Test
    fun toSimplified_convertsTraditionalPhrasesAccurately() {
        assertEquals("软件工程师", converter.toSimplified("軟體工程師"))
        assertEquals("繁体中文阅读器", converter.toSimplified("繁體中文閱讀器"))
        assertEquals("皇后与头发", converter.toSimplified("皇后與頭髮"))
    }

    @Test
    fun toTraditional_convertsSimplifiedTextAccurately() {
        val trad = converter.toTraditional("繁体中文阅读器")
        assertTrue(trad.contains("繁體") && trad.contains("閱讀器"))
    }

    @Test
    fun fastPath_returnsExactSameInstanceForAsciiAndEmpty() {
        val ascii = "Chapter 1: Hello World! 1234567890"
        assertSame(ascii, converter.toSimplified(ascii))
        assertSame(ascii, converter.toTraditional(ascii))
        assertEquals("", converter.toSimplified(""))
        assertEquals("", converter.toTraditional(""))
        assertFalse(OpenCcChineseConverter.containsCjk(ascii))
        assertTrue(OpenCcChineseConverter.containsCjk("墨阅"))
    }

    @Test
    fun warmUp_doesNotThrow() {
        converter.warmUp()
    }
}
