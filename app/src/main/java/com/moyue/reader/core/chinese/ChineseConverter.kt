package com.moyue.reader.core.chinese

interface ChineseConverter {
    fun toSimplified(text: String): String
    fun toTraditional(text: String): String
}
