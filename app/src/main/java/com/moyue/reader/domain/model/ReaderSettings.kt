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

enum class ComicReadingMode(val displayName: String, val shortLabel: String) {
    RTL("日漫右翻", "右翻"),
    LTR("普漫左翻", "左翻"),
    WEBTOON("条漫滚屏", "条漫"),
}

enum class ComicScaleType(val displayName: String) {
    FIT_SCREEN("适应屏幕"),
    FIT_WIDTH("适应宽度"),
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
    val comicReadingMode: ComicReadingMode = ComicReadingMode.RTL,
    val comicAutoTrimMargins: Boolean = false,
    val comicSplitSpreads: Boolean = false,
    val comicVolumeKeyPaging: Boolean = true,
    val comicDarkBackground: Boolean = true,
    val comicScaleType: ComicScaleType = ComicScaleType.FIT_SCREEN,
    val packComicFolderToCbz: Boolean = false,
)
