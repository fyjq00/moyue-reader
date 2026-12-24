package com.moyue.reader.domain.model

enum class ReaderTheme(val displayName: String) {
    PAPER("羊皮纸"),
    LIGHT("素白"),
    EYE_GREEN("护眼绿"),
    NIGHT("墨夜"),
}

enum class ReadingMode(val displayName: String) {
    PAGE("左右翻页"),
    SCROLL("上下滚动"),
}

enum class BookshelfLayoutMode(val displayName: String) {
    GRID("封面视图"),
    LIST("列表视图"),
}

data class ReaderSettings(
    val fontSizeSp: Float = 19f,
    val lineHeightMultiplier: Float = 1.65f,
    val paragraphSpacingDp: Float = 12f,
    val horizontalPaddingDp: Float = 20f,
    val firstLineIndent: Boolean = true,
    val theme: ReaderTheme = ReaderTheme.PAPER,
    val readingMode: ReadingMode = ReadingMode.PAGE,
    val convertToSimplified: Boolean = false,
    val crossScriptSearch: Boolean = true,
    val keepScreenOn: Boolean = false,
    val bookshelfLayoutMode: BookshelfLayoutMode = BookshelfLayoutMode.GRID,
)
