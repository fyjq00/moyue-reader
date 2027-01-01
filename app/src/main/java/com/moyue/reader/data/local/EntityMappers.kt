package com.moyue.reader.data.local

import com.moyue.reader.core.parser.ParsedChapterMeta
import com.moyue.reader.data.local.entity.BookCollectionEntity
import com.moyue.reader.data.local.entity.BookEntity
import com.moyue.reader.data.local.entity.BookmarkEntity
import com.moyue.reader.data.local.entity.ChapterEntity
import com.moyue.reader.data.local.entity.SearchHistoryEntity
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.BookCollection
import com.moyue.reader.domain.model.BookFormat
import com.moyue.reader.domain.model.Bookmark
import com.moyue.reader.domain.model.Chapter
import com.moyue.reader.domain.model.SearchHistory

fun BookEntity.toDomain(): Book = Book(
    id = id,
    title = title,
    author = author,
    format = BookFormat.entries.firstOrNull { it.name == format } ?: BookFormat.TXT,
    sourceFilePath = sourceFilePath,
    contentFilePath = contentFilePath,
    coverPath = coverPath,
    detectedCharset = detectedCharset,
    totalChapters = totalChapters,
    totalCharCount = totalCharCount,
    currentChapterIndex = currentChapterIndex,
    currentCharOffset = currentCharOffset,
    lastReadTime = lastReadTime,
    addedTime = addedTime,
    convertToSimplifiedOverride = convertToSimplifiedOverride,
    customChapterRegex = customChapterRegex,
    collectionId = collectionId,
    sourceUri = sourceUri,
    comicReadingMode = comicReadingMode,
)

fun Book.toEntity(): BookEntity = BookEntity(
    id = id,
    title = title,
    author = author,
    format = format.name,
    sourceFilePath = sourceFilePath,
    contentFilePath = contentFilePath,
    coverPath = coverPath,
    detectedCharset = detectedCharset,
    totalChapters = totalChapters,
    totalCharCount = totalCharCount,
    currentChapterIndex = currentChapterIndex,
    currentCharOffset = currentCharOffset,
    lastReadTime = lastReadTime,
    addedTime = addedTime,
    convertToSimplifiedOverride = convertToSimplifiedOverride,
    customChapterRegex = customChapterRegex,
    collectionId = collectionId,
    sourceUri = sourceUri,
    comicReadingMode = comicReadingMode,
)

fun ChapterEntity.toDomain(): Chapter = Chapter(
    id = id,
    bookId = bookId,
    index = index,
    title = title,
    byteStart = byteStart,
    byteLength = byteLength,
    globalCharStart = globalCharStart,
    charCount = charCount,
    depth = depth,
    href = href,
    volumeTitle = volumeTitle,
)

fun Chapter.toEntity(): ChapterEntity = ChapterEntity(
    id = id,
    bookId = bookId,
    index = index,
    title = title,
    byteStart = byteStart,
    byteLength = byteLength,
    globalCharStart = globalCharStart,
    charCount = charCount,
    depth = depth,
    href = href,
    volumeTitle = volumeTitle,
)

fun ParsedChapterMeta.toEntity(bookId: String): ChapterEntity = ChapterEntity(
    bookId = bookId,
    index = index,
    title = title,
    byteStart = byteStart,
    byteLength = byteLength,
    globalCharStart = globalCharStart,
    charCount = charCount,
    depth = depth,
    href = href,
    volumeTitle = volumeTitle,
)

fun ParsedChapterMeta.toDomain(bookId: String): Chapter = Chapter(
    bookId = bookId,
    index = index,
    title = title,
    byteStart = byteStart,
    byteLength = byteLength,
    globalCharStart = globalCharStart,
    charCount = charCount,
    depth = depth,
    href = href,
    volumeTitle = volumeTitle,
)

fun BookmarkEntity.toDomain(): Bookmark = Bookmark(
    id = id,
    bookId = bookId,
    chapterIndex = chapterIndex,
    chapterTitle = chapterTitle,
    charOffset = charOffset,
    excerpt = excerpt,
    createdAt = createdAt,
)

fun Bookmark.toEntity(): BookmarkEntity = BookmarkEntity(
    id = id,
    bookId = bookId,
    chapterIndex = chapterIndex,
    chapterTitle = chapterTitle,
    charOffset = charOffset,
    excerpt = excerpt,
    createdAt = createdAt,
)

fun SearchHistoryEntity.toDomain(): SearchHistory = SearchHistory(
    id = id,
    bookId = bookId,
    keyword = keyword,
    searchedAt = searchedAt,
)

fun SearchHistory.toEntity(): SearchHistoryEntity = SearchHistoryEntity(
    id = id,
    bookId = bookId,
    keyword = keyword,
    searchedAt = searchedAt,
)

fun BookCollectionEntity.toDomain(): BookCollection = BookCollection(
    id = id,
    name = name,
    createdAt = createdAt,
    updatedAt = updatedAt,
    shelfType = shelfType,
    parentId = parentId,
)

fun BookCollection.toEntity(): BookCollectionEntity = BookCollectionEntity(
    id = id,
    name = name,
    createdAt = createdAt,
    updatedAt = updatedAt,
    shelfType = shelfType,
    parentId = parentId,
)
