package com.moyue.reader.domain.model

enum class BookFormat(
    val isComic: Boolean,
    val badgeLabel: String,
) {
    TXT(isComic = false, badgeLabel = "TXT"),
    EPUB(isComic = false, badgeLabel = "EPUB"),
    CBZ(isComic = true, badgeLabel = "CBZ"),
    CBR(isComic = true, badgeLabel = "CBR"),
    CB7(isComic = true, badgeLabel = "7Z"),
    PDF(isComic = true, badgeLabel = "PDF"),
    COMIC_EPUB(isComic = true, badgeLabel = "漫EPUB"),
    COMIC_FOLDER(isComic = true, badgeLabel = "图集"),
}

enum class BookshelfTab(val label: String) {
    NOVEL("小说"),
    COMIC("漫画"),
}
