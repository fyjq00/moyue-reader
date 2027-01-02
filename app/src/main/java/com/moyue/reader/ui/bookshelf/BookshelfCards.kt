package com.moyue.reader.ui.bookshelf

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FolderDelete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.BookFormat
import java.io.File
import java.util.Locale

private data class CoverPalette(
    val topColor: Color,
    val bottomColor: Color,
    val accentColor: Color,
    val titleColor: Color,
    val borderColor: Color,
)

private val LiteraryCoverPalettes = listOf(
    // 宣纸朱砂 (Warm Rice & Cinnabar)
    CoverPalette(
        topColor = Color(0xFFF3E8D6),
        bottomColor = Color(0xFFE5D4B8),
        accentColor = Color(0xFF9E342A),
        titleColor = Color(0xFF231D18),
        borderColor = Color(0xFFD2C1A5),
    ),
    // 竹青玉砚 (Jade Green)
    CoverPalette(
        topColor = Color(0xFFE6EFE8),
        bottomColor = Color(0xFFD1E2D7),
        accentColor = Color(0xFF2F5D50),
        titleColor = Color(0xFF1A2823),
        borderColor = Color(0xFFBBCFC2),
    ),
    // 靛蓝墨韵 (Indigo Slate)
    CoverPalette(
        topColor = Color(0xFFE4E9F0),
        bottomColor = Color(0xFFCFD8E5),
        accentColor = Color(0xFF34495E),
        titleColor = Color(0xFF1B232D),
        borderColor = Color(0xFFBAC5D4),
    ),
    // 琥珀檀香 (Amber Sandalwood)
    CoverPalette(
        topColor = Color(0xFFF1E5D6),
        bottomColor = Color(0xFFE3CDB3),
        accentColor = Color(0xFF8C5A2B),
        titleColor = Color(0xFF281E15),
        borderColor = Color(0xFFD1BA9E),
    ),
    // 松烟古墨 (Warm Ink Charcoal)
    CoverPalette(
        topColor = Color(0xFF3B3632),
        bottomColor = Color(0xFF26221F),
        accentColor = Color(0xFFD97267),
        titleColor = Color(0xFFF4EDE1),
        borderColor = Color(0xFF4F4841),
    ),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookGridTile(
    item: BookshelfBookItem,
    modifier: Modifier = Modifier,
    collectionTag: String? = null,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    dragEnabled: Boolean = false,
    isBeingDragged: Boolean = false,
    isPendingLongPress: Boolean = false,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
) {
    val book = item.book
    val progressFraction = computeBookProgress(book)
    val isFinished = progressFraction >= 0.995f
    val statusText = when {
        book.totalChapters <= 0 -> if (book.isComic) "暂无页面" else "暂无章节"
        progressFraction <= 0f -> if (book.isComic) "未读 · ${book.totalChapters}页" else "未读"
        isFinished -> "读完"
        book.isComic -> "第${book.currentChapterIndex + 1}/${book.totalChapters}页"
        else -> "已读 ${(progressFraction * 100f).toInt().coerceIn(1, 99)}%"
    }
    val shape = RoundedCornerShape(8.dp)
    val borderColor = if (isSelectionMode && isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val borderWidth = if (isSelectionMode && isSelected) 2.2.dp else 0.8.dp
    val scale by animateFloatAsState(
        targetValue = if (isPendingLongPress) 1.04f else 1f,
        label = "book_tile_scale",
    )
    val tileModifier = modifier
        .fillMaxWidth()
        .graphicsLayer {
            alpha = if (isBeingDragged) 0.32f else 1f
            scaleX = scale
            scaleY = scale
        }
        .clip(RoundedCornerShape(10.dp))
        .let { base ->
            if (dragEnabled) {
                base.clickable(onClick = onOpen)
            } else {
                base.combinedClickable(
                    onClick = onOpen,
                    onLongClick = onLongPress,
                )
            }
        }

    Column(
        modifier = tileModifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .shadow(elevation = 2.dp, shape = shape, clip = false)
                .clip(shape)
                .border(borderWidth, borderColor, shape),
        ) {
            BookCoverArtwork(
                title = item.displayTitle,
                author = item.displayAuthor,
                coverPath = book.coverPath,
                modifier = Modifier.fillMaxSize(),
                compact = false,
            )

            if (isSelectionMode) {
                SelectionCircleBadge(
                    isSelected = isSelected,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                )
            }

            // Top-right "读完" ribbon badge
            if (isFinished && !isSelectionMode) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(bottomStart = 7.dp),
                    modifier = Modifier.align(Alignment.TopEnd),
                ) {
                    Text(
                        text = "读完",
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }

            // Bottom-left format + simplified pills
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.56f),
                    shape = RoundedCornerShape(4.dp),
                ) {
                    Text(
                        text = book.format.badgeLabel,
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
                if (!book.isComic && item.effectiveSimplified) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.88f),
                        shape = RoundedCornerShape(4.dp),
                    ) {
                        Text(
                            text = "简",
                            color = MaterialTheme.colorScheme.onSecondary,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(7.dp))

        Text(
            text = item.displayTitle,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 17.sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = if (collectionTag != null) "$statusText · $collectionTag" else statusText,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = if (isFinished) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CollectionGridTile(
    folder: BookshelfEntry.CollectionFolder,
    modifier: Modifier = Modifier,
    isSelectionMode: Boolean = false,
    selectedBookCount: Int = 0,
    dragEnabled: Boolean = false,
    isBeingDragged: Boolean = false,
    isPendingLongPress: Boolean = false,
    isDropCandidate: Boolean = false,
    isDropHovered: Boolean = false,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
) {
    val folderShape = RoundedCornerShape(10.dp)
    val isAllSelected = folder.totalBookCount > 0 && selectedBookCount >= folder.totalBookCount
    val isPartialSelected = selectedBookCount > 0 && !isAllSelected
    val borderColor = when {
        isDropHovered -> MaterialTheme.colorScheme.primary
        isDropCandidate -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        isSelectionMode && (isAllSelected || isPartialSelected) -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val borderWidth = when {
        isDropHovered -> 2.6.dp
        isDropCandidate -> 1.5.dp
        isSelectionMode && (isAllSelected || isPartialSelected) -> 2.dp
        else -> 1.dp
    }
    val scale by animateFloatAsState(
        targetValue = when {
            isDropHovered -> 1.05f
            isPendingLongPress -> 1.04f
            else -> 1f
        },
        label = "collection_tile_scale",
    )
    val tileModifier = modifier
        .fillMaxWidth()
        .graphicsLayer {
            alpha = if (isBeingDragged) 0.32f else 1f
            scaleX = scale
            scaleY = scale
        }
        .clip(RoundedCornerShape(10.dp))
        .let { base ->
            if (dragEnabled) {
                base.clickable(onClick = onOpen)
            } else {
                base.combinedClickable(
                    onClick = onOpen,
                    onLongClick = onLongPress,
                )
            }
        }

    Column(
        modifier = tileModifier,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f),
            shape = folderShape,
            color = if (isDropHovered) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            border = BorderStroke(borderWidth, borderColor),
            tonalElevation = if (isDropHovered) 4.dp else 1.dp,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp),
            ) {
                MiniCoverCollage(
                    books = folder.previewBooks,
                    modifier = Modifier.fillMaxSize(),
                )
                if (isSelectionMode) {
                    SelectionCircleBadge(
                        isSelected = isAllSelected,
                        partialCount = if (isPartialSelected) selectedBookCount else null,
                        modifier = Modifier.align(Alignment.TopStart),
                    )
                }
                if (isDropHovered) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.align(Alignment.Center),
                    ) {
                        Text(
                            text = "松手移入",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                } else if (folder.subCollectionCount > 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(5.dp),
                        modifier = Modifier.align(Alignment.TopEnd),
                    ) {
                        Text(
                            text = "${folder.subCollectionCount}子集",
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(7.dp))

        Text(
            text = folder.displayName,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 17.sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(modifier = Modifier.height(2.dp))

        val countLabel = when {
            folder.subCollectionCount > 0 && folder.totalBookCount > 0 ->
                "${folder.subCollectionCount}子集 · 共 ${folder.totalBookCount} 本"
            folder.subCollectionCount > 0 ->
                "${folder.subCollectionCount} 个子书集"
            else ->
                "共 ${folder.totalBookCount} 本"
        }
        Text(
            text = countLabel,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun BookshelfBookCard(
    item: BookshelfBookItem,
    modifier: Modifier = Modifier,
    collectionTag: String? = null,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    isBeingDragged: Boolean = false,
    isPendingLongPress: Boolean = false,
    onOpen: () -> Unit,
    onEditMetadata: () -> Unit,
    onEditTxt: (() -> Unit)? = null,
    onPackToCbz: (() -> Unit)? = null,
    onExport: () -> Unit = {},
    onShare: () -> Unit = {},
    onEnterMultiSelect: () -> Unit = {},
    onMoveToCollection: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val book = item.book
    var menuExpanded by remember { mutableStateOf(false) }

    val progressFraction = computeBookProgress(book)
    val progressPercent = (progressFraction * 100f).toInt().coerceIn(0, 100)
    val unitLabel = if (book.isComic) "页" else "章"
    val progressLabel = when {
        book.totalChapters <= 0 -> if (book.isComic) "暂无页面" else "暂无章节"
        progressFraction <= 0f -> "未读 · 共 ${book.totalChapters} $unitLabel"
        progressFraction >= 0.995f -> "已读完 · 共 ${book.totalChapters} $unitLabel"
        else -> "第 ${book.currentChapterIndex + 1}/${book.totalChapters} $unitLabel · $progressPercent%"
    }

    val formatBadge = when (book.format) {
        BookFormat.TXT -> "TXT · ${book.detectedCharset}"
        else -> book.format.badgeLabel
    }
    val scale by animateFloatAsState(
        targetValue = if (isPendingLongPress) 1.02f else 1f,
        label = "book_card_scale",
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = if (isBeingDragged) 0.32f else 1f
                scaleX = scale
                scaleY = scale
            }
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelectionMode && isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        border = BorderStroke(
            width = if (isSelectionMode && isSelected) 1.8.dp else 1.dp,
            color = if (isSelectionMode && isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onOpen() },
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
            BookCoverThumbnail(
                title = item.displayTitle,
                author = item.displayAuthor,
                coverPath = book.coverPath,
                format = book.format,
            )

            Spacer(modifier = Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = item.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!isSelectionMode) {
                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "书籍操作",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            BookCardOverflowMenu(
                                expanded = menuExpanded,
                                inCollection = book.collectionId != null,
                                isTxtBook = book.format == BookFormat.TXT,
                                onDismiss = { menuExpanded = false },
                                onOpen = {
                                    menuExpanded = false
                                    onOpen()
                                },
                                onEditMetadata = {
                                    menuExpanded = false
                                    onEditMetadata()
                                },
                                onEditTxt = if (book.format == BookFormat.TXT && onEditTxt != null) {
                                    {
                                        menuExpanded = false
                                        onEditTxt()
                                    }
                                } else {
                                    null
                                },
                                onPackToCbz = if (book.format == BookFormat.COMIC_FOLDER && onPackToCbz != null) {
                                    {
                                        menuExpanded = false
                                        onPackToCbz()
                                    }
                                } else {
                                    null
                                },
                                onShare = {
                                    menuExpanded = false
                                    onShare()
                                },
                                onExport = {
                                    menuExpanded = false
                                    onExport()
                                },
                                onEnterMultiSelect = {
                                    menuExpanded = false
                                    onEnterMultiSelect()
                                },
                                onMoveToCollection = {
                                    menuExpanded = false
                                    onMoveToCollection()
                                },
                                onDelete = {
                                    menuExpanded = false
                                    onRequestDelete()
                                },
                            )
                        }
                    }
                }

                Text(
                    text = item.displayAuthor,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MetadataBadge(
                        text = formatBadge,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    MetadataBadge(
                        text = if (book.isComic) {
                            formatFileSize(book.totalCharCount)
                        } else {
                            formatWordCount(book.totalCharCount)
                        },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (collectionTag != null) {
                        MetadataBadge(
                            text = collectionTag,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    AnimatedVisibility(visible = item.effectiveSimplified) {
                        MetadataBadge(
                            text = "简",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )

                Text(
                    text = progressLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookshelfCollectionListCard(
    folder: BookshelfEntry.CollectionFolder,
    modifier: Modifier = Modifier,
    isSelectionMode: Boolean = false,
    selectedBookCount: Int = 0,
    dragEnabled: Boolean = false,
    isBeingDragged: Boolean = false,
    isPendingLongPress: Boolean = false,
    isDropCandidate: Boolean = false,
    isDropHovered: Boolean = false,
    onOpen: () -> Unit,
    onAddBooks: () -> Unit,
    onCreateSubCollection: () -> Unit,
    onMoveCollection: () -> Unit,
    onPackCbz: (() -> Unit)? = null,
    onRename: () -> Unit,
    onDissolve: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isAllSelected = folder.totalBookCount > 0 && selectedBookCount >= folder.totalBookCount
    val isHighlighted = isSelectionMode && selectedBookCount > 0
    val scale by animateFloatAsState(
        targetValue = when {
            isDropHovered -> 1.02f
            isPendingLongPress -> 1.02f
            else -> 1f
        },
        label = "collection_card_scale",
    )

    val previewTitles = remember(folder.previewBooks, folder.totalBookCount, folder.subCollectionCount) {
        if (folder.previewBooks.isEmpty()) {
            if (folder.subCollectionCount > 0) {
                "包含 ${folder.subCollectionCount} 个子书集，点击展开查看"
            } else {
                "暂无书籍，点击可查看或添加"
            }
        } else {
            val preview = folder.previewBooks.take(3).joinToString("、") { "《${it.displayTitle}》" }
            if (folder.totalBookCount > 3) "$preview 等" else preview
        }
    }

    val cardModifier = modifier
        .fillMaxWidth()
        .graphicsLayer {
            alpha = if (isBeingDragged) 0.32f else 1f
            scaleX = scale
            scaleY = scale
        }
        .let { base ->
            if (dragEnabled) {
                base.clickable(onClick = onOpen)
            } else {
                base.combinedClickable(
                    onClick = onOpen,
                    onLongClick = { if (!isSelectionMode) menuExpanded = true },
                )
            }
        }

    Card(
        modifier = cardModifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = when {
                isDropHovered -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                isHighlighted -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        border = BorderStroke(
            width = when {
                isDropHovered -> 2.4.dp
                isDropCandidate -> 1.5.dp
                isHighlighted -> 1.8.dp
                else -> 1.dp
            },
            color = when {
                isDropHovered -> MaterialTheme.colorScheme.primary
                isDropCandidate -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                isHighlighted -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isSelectionMode) {
                Checkbox(
                    checked = isAllSelected,
                    onCheckedChange = { onOpen() },
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
            Surface(
                modifier = Modifier
                    .width(74.dp)
                    .height(104.dp),
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(5.dp),
                ) {
                    MiniCoverCollage(
                        books = folder.previewBooks,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = folder.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!isSelectionMode) {
                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "书集操作",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            CollectionOverflowMenu(
                                expanded = menuExpanded,
                                onDismiss = { menuExpanded = false },
                                onOpen = {
                                    menuExpanded = false
                                    onOpen()
                                },
                                onAddBooks = {
                                    menuExpanded = false
                                    onAddBooks()
                                },
                                onCreateSubCollection = {
                                    menuExpanded = false
                                    onCreateSubCollection()
                                },
                                onMoveCollection = {
                                    menuExpanded = false
                                    onMoveCollection()
                                },
                                onPackCbz = if (folder.comicFolderBookCount > 0 && onPackCbz != null) {
                                    {
                                        menuExpanded = false
                                        onPackCbz()
                                    }
                                } else {
                                    null
                                },
                                onRename = {
                                    menuExpanded = false
                                    onRename()
                                },
                                onDissolve = {
                                    menuExpanded = false
                                    onDissolve()
                                },
                                onDelete = {
                                    menuExpanded = false
                                    onDelete()
                                },
                            )
                        }
                    }
                }

                val badgeText = when {
                    isDropHovered -> "松手移入此书集"
                    folder.subCollectionCount > 0 ->
                        "书集 · ${folder.subCollectionCount} 个子书集 · 共 ${folder.totalBookCount} 本"
                    else ->
                        "书集 · 共 ${folder.totalBookCount} 本书籍"
                }
                MetadataBadge(
                    text = badgeText,
                    containerColor = if (isDropHovered) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    contentColor = if (isDropHovered) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                )

                Text(
                    text = previewTitles,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MiniCoverCollage(
    books: List<BookshelfBookItem>,
    modifier: Modifier = Modifier,
) {
    if (books.isEmpty()) {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(30.dp),
            )
        }
        return
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MiniCollageSlot(
                item = books.getOrNull(0),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            MiniCollageSlot(
                item = books.getOrNull(1),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MiniCollageSlot(
                item = books.getOrNull(2),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            MiniCollageSlot(
                item = books.getOrNull(3),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun MiniCollageSlot(
    item: BookshelfBookItem?,
    modifier: Modifier = Modifier,
) {
    val slotShape = RoundedCornerShape(4.dp)
    if (item == null) {
        Box(
            modifier = modifier
                .clip(slotShape)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.7f))
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f), slotShape),
        )
    } else {
        Box(
            modifier = modifier
                .clip(slotShape)
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, slotShape),
        ) {
            BookCoverArtwork(
                title = item.displayTitle,
                author = item.displayAuthor,
                coverPath = item.book.coverPath,
                modifier = Modifier.fillMaxSize(),
                compact = true,
            )
        }
    }
}

@Composable
private fun BookCoverThumbnail(
    title: String,
    author: String,
    coverPath: String?,
    format: BookFormat,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .width(74.dp)
            .height(104.dp)
            .clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    ) {
        BookCoverArtwork(
            title = title,
            author = author,
            coverPath = coverPath,
            modifier = Modifier.fillMaxSize(),
            compact = false,
            formatBadgeInside = when {
                format == BookFormat.EPUB -> "E"
                format.isComic -> "漫"
                else -> "文"
            },
        )
    }
}

@Composable
private fun BookCoverArtwork(
    title: String,
    author: String,
    coverPath: String?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    formatBadgeInside: String? = null,
) {
    val coverFile = remember(coverPath) { coverPath?.let(::File)?.takeIf { it.exists() } }

    if (coverFile != null) {
        AsyncImage(
            model = coverFile,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        val palette = remember(title) {
            LiteraryCoverPalettes[Math.floorMod(title.hashCode(), LiteraryCoverPalettes.size)]
        }
        Box(
            modifier = modifier
                .background(
                    Brush.verticalGradient(
                        colors = listOf(palette.topColor, palette.bottomColor),
                    ),
                )
                .padding(if (compact) 3.dp else 7.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(if (compact) 1.5.dp else 2.dp)
                    .fillMaxHeight()
                    .align(Alignment.CenterStart)
                    .background(palette.accentColor.copy(alpha = 0.5f)),
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = if (compact) 3.dp else 6.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    color = palette.titleColor,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = if (compact) 7.5.sp else 12.sp,
                    lineHeight = if (compact) 9.sp else 15.sp,
                    maxLines = if (compact) 2 else 3,
                    overflow = TextOverflow.Ellipsis,
                )

                if (!compact) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = if (formatBadgeInside == null) 18.dp else 0.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text(
                            text = author,
                            color = palette.titleColor.copy(alpha = 0.68f),
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (formatBadgeInside != null) {
                            Surface(
                                color = palette.accentColor,
                                shape = RoundedCornerShape(2.dp),
                            ) {
                                Text(
                                    text = formatBadgeInside,
                                    color = Color.White,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionCircleBadge(
    isSelected: Boolean,
    partialCount: Int? = null,
    modifier: Modifier = Modifier,
) {
    val bgColor = when {
        isSelected || partialCount != null -> MaterialTheme.colorScheme.primary
        else -> Color.Black.copy(alpha = 0.45f)
    }
    Box(
        modifier = modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(bgColor)
            .border(1.5.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        when {
            isSelected -> Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选中",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(14.dp),
            )
            partialCount != null -> Text(
                text = partialCount.coerceAtMost(99).toString(),
                color = MaterialTheme.colorScheme.onPrimary,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun BookCardOverflowMenu(
    expanded: Boolean,
    inCollection: Boolean,
    isTxtBook: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onEditMetadata: () -> Unit,
    onEditTxt: (() -> Unit)?,
    onPackToCbz: (() -> Unit)?,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onEnterMultiSelect: () -> Unit,
    onMoveToCollection: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        DropdownMenuItem(
            text = { Text("打开阅读") },
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null) },
            onClick = onOpen,
        )
        DropdownMenuItem(
            text = { Text("修改书名 / 作者") },
            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
            onClick = onEditMetadata,
        )
        if (isTxtBook && onEditTxt != null) {
            DropdownMenuItem(
                text = { Text("编辑 TXT 内容") },
                leadingIcon = { Icon(Icons.Rounded.EditNote, contentDescription = null) },
                onClick = onEditTxt,
            )
        }
        if (onPackToCbz != null) {
            DropdownMenuItem(
                text = { Text("打包为 CBZ 格式") },
                leadingIcon = { Icon(Icons.Rounded.FolderZip, contentDescription = null) },
                onClick = onPackToCbz,
            )
        }
        DropdownMenuItem(
            text = { Text("分享书籍") },
            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
            onClick = onShare,
        )
        DropdownMenuItem(
            text = { Text("导出到文件夹") },
            leadingIcon = { Icon(Icons.Rounded.FileDownload, contentDescription = null) },
            onClick = onExport,
        )
        DropdownMenuItem(
            text = { Text(if (inCollection) "更换或移出书集" else "移入书集") },
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = null) },
            onClick = onMoveToCollection,
        )
        DropdownMenuItem(
            text = { Text("批量多选") },
            leadingIcon = { Icon(Icons.Rounded.Checklist, contentDescription = null) },
            onClick = onEnterMultiSelect,
        )
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("删除书籍", color = MaterialTheme.colorScheme.error) },
            leadingIcon = {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            onClick = onDelete,
        )
    }
}

@Composable
private fun CollectionOverflowMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onAddBooks: () -> Unit,
    onCreateSubCollection: () -> Unit,
    onMoveCollection: () -> Unit,
    onPackCbz: (() -> Unit)?,
    onRename: () -> Unit,
    onDissolve: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        DropdownMenuItem(
            text = { Text("打开书集") },
            leadingIcon = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
            onClick = onOpen,
        )
        DropdownMenuItem(
            text = { Text("添加书籍") },
            leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null) },
            onClick = onAddBooks,
        )
        DropdownMenuItem(
            text = { Text("新建子书集") },
            leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null) },
            onClick = onCreateSubCollection,
        )
        if (onPackCbz != null) {
            DropdownMenuItem(
                text = { Text("打包散图漫画为 CBZ") },
                leadingIcon = { Icon(Icons.Rounded.FolderZip, contentDescription = null) },
                onClick = onPackCbz,
            )
        }
        DropdownMenuItem(
            text = { Text("移动到其他书集") },
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = null) },
            onClick = onMoveCollection,
        )
        DropdownMenuItem(
            text = { Text("重命名书集") },
            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
            onClick = onRename,
        )
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("解散书集") },
            leadingIcon = {
                Icon(
                    Icons.Rounded.FolderDelete,
                    contentDescription = null,
                )
            },
            onClick = onDissolve,
        )
        DropdownMenuItem(
            text = { Text("删除书集", color = MaterialTheme.colorScheme.error) },
            leadingIcon = {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            onClick = onDelete,
        )
    }
}

@Composable
private fun MetadataBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

internal fun computeBookProgress(book: Book): Float {
    if (book.totalChapters <= 0) return 0f
    if (book.lastReadTime == 0L && book.currentChapterIndex == 0 && book.currentCharOffset == 0) {
        return 0f
    }
    if (book.totalChapters == 1 && book.totalCharCount > 0L) {
        val ratio = book.currentCharOffset.toFloat() / book.totalCharCount.toFloat()
        return ratio.coerceIn(0.01f, 1f)
    }
    val chapterProgress = (book.currentChapterIndex + 1).toFloat() / book.totalChapters.toFloat()
    return chapterProgress.coerceIn(0.01f, 1f)
}

internal fun formatWordCount(charCount: Long): String {
    return when {
        charCount <= 0L -> "0字"
        charCount >= 10_000L -> String.format(Locale.CHINA, "%.1f万字", charCount / 10_000.0)
        else -> "${charCount}字"
    }
}

internal fun formatFileSize(bytes: Long): String {
    return when {
        bytes <= 0L -> "本地图集"
        bytes >= 1024L * 1024L * 1024L -> String.format(Locale.CHINA, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L -> String.format(Locale.CHINA, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.CHINA, "%.0f KB", bytes / 1024.0)
        else -> "${bytes} B"
    }
}
