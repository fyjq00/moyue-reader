package com.moyue.reader.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moyue.reader.core.chinese.ChineseConverter
import com.moyue.reader.core.parser.EpubImageMarkup
import com.moyue.reader.core.parser.EpubInlineImageLoader
import com.moyue.reader.domain.model.BookFormat
import com.moyue.reader.domain.model.Bookmark
import com.moyue.reader.domain.model.ReaderTheme
import com.moyue.reader.domain.model.ReadingMode
import com.moyue.reader.ui.theme.ReaderThemePalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.regex.PatternSyntaxException
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class ReaderSheetType {
    TOC,
    BOOKMARKS,
    SETTINGS,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    chineseConverter: ChineseConverter,
    onBack: () -> Unit,
    onOpenSearch: (bookId: String, chapterIndex: Int, charOffset: Int) -> Unit,
    onEditTxt: (bookId: String, chapterIndex: Int) -> Unit = { _, _ -> },
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val palette = ReaderThemePalette.forTheme(uiState.settings.theme)
    val snackbarHostState = remember { SnackbarHostState() }
    val view = LocalView.current

    var showControls by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf<ReaderSheetType?>(null) }
    var showReparseDialog by remember { mutableStateOf(false) }
    var fullscreenImageRef by remember { mutableStateOf<EpubImageMarkup.InlineImageRef?>(null) }

    val epubSourcePath = uiState.book?.takeIf { it.format == BookFormat.EPUB }?.sourceFilePath.orEmpty()
    val imageLoader = remember(epubSourcePath) {
        if (epubSourcePath.isNotBlank()) EpubInlineImageLoader(epubSourcePath) else null
    }
    DisposableEffect(imageLoader) {
        onDispose {
            imageLoader?.close()
        }
    }

    var displayPageIndex by remember { mutableIntStateOf(0) }
    var totalPages by remember { mutableIntStateOf(1) }
    var currentPageEndCharOffset by remember { mutableIntStateOf(0) }
    var scrollProgressEndCharOffset by remember { mutableIntStateOf(0) }

    // Reset live page/scroll read end offsets on chapter switch before content settles
    LaunchedEffect(uiState.currentChapterIndex, uiState.isChapterLoading, uiState.settings.readingMode) {
        if (uiState.settings.readingMode == ReadingMode.PAGE) {
            currentPageEndCharOffset = uiState.currentCharOffset
        } else if (uiState.isChapterLoading) {
            scrollProgressEndCharOffset = uiState.currentCharOffset
        }
    }

    // Keep screen on synced with user setting
    DisposableEffect(view, uiState.settings.keepScreenOn) {
        val prevKeepScreenOn = view.keepScreenOn
        view.keepScreenOn = uiState.settings.keepScreenOn
        onDispose {
            view.keepScreenOn = prevKeepScreenOn
        }
    }

    // Ensure progress is persisted when leaving ReaderScreen
    DisposableEffect(viewModel) {
        onDispose {
            viewModel.saveProgressImmediately()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val totalChapters = uiState.chapters.size
    val activeReadChars = if (uiState.settings.readingMode == ReadingMode.PAGE) {
        currentPageEndCharOffset
    } else {
        scrollProgressEndCharOffset
    }
    val bookProgressPercent = BookProgressCalculator.computeBookProgressPercent(
        totalBookCharCount = uiState.totalBookCharCount,
        chapterGlobalCharStart = uiState.currentChapterGlobalCharStart,
        chapterCharCount = uiState.currentChapterCharCount,
        readCharsInChapter = activeReadChars,
        chapterIndex = uiState.currentChapterIndex,
        totalChapters = totalChapters,
    )
    val formattedPercent = BookProgressCalculator.formatPercent(bookProgressPercent)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        when {
            uiState.isInitialLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = palette.accent)
                }
            }
            uiState.errorMessage != null -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = uiState.errorMessage ?: "无法打开书籍",
                        color = palette.text,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = onBack) {
                        Text("返回书架")
                    }
                }
            }
            else -> {
                val highlightKeyword = uiState.activeHighlightKeyword

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.background),
                ) {
                    Spacer(modifier = Modifier.statusBarsPadding())

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        if (uiState.settings.readingMode == ReadingMode.PAGE) {
                            PagedReaderContent(
                                uiState = uiState,
                                palette = palette,
                                chineseConverter = chineseConverter,
                                imageLoader = imageLoader,
                                onOpenFullscreenImage = { fullscreenImageRef = it },
                                showControls = showControls,
                                onToggleControls = { showControls = it },
                                onPreviousChapter = { landOnLastPage ->
                                    viewModel.goToPreviousChapter(landOnLastPage = landOnLastPage)
                                },
                                onNextChapter = viewModel::goToNextChapter,
                                onConsumePendingScroll = viewModel::consumePendingScroll,
                                onPageOffsetChanged = viewModel::onPageOffsetChanged,
                                onUserTurnedPage = viewModel::onUserTurnedPage,
                                onPageMetricsChanged = { pageIdx, pageCount, endOffset ->
                                    displayPageIndex = pageIdx
                                    totalPages = pageCount
                                    currentPageEndCharOffset = endOffset
                                },
                            )
                        } else {
                            ScrollReaderContent(
                                uiState = uiState,
                                palette = palette,
                                chineseConverter = chineseConverter,
                                imageLoader = imageLoader,
                                onOpenFullscreenImage = { fullscreenImageRef = it },
                                onToggleControls = { showControls = !showControls },
                                onConsumePendingScroll = viewModel::consumePendingScroll,
                                onConsumeScrollPrepend = viewModel::consumeScrollPrepend,
                                onScrollPositionChanged = viewModel::onScrollPositionChanged,
                                onScrollProgressOffsetChanged = { endOffset ->
                                    scrollProgressEndCharOffset = endOffset
                                },
                                onLoadNextScrollChapter = viewModel::loadNextScrollChapterIfNeeded,
                                onLoadPreviousScrollChapter = viewModel::loadPreviousScrollChapterIfNeeded,
                            )
                        }
                    }

                    // Dedicated non-overlapping bottom status bar
                    Surface(
                        color = palette.background,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 20.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = uiState.displayChapterTitle,
                                color = palette.mutedText,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (totalChapters > 0) {
                                Spacer(modifier = Modifier.width(12.dp))
                                val rightStatus = if (uiState.settings.readingMode == ReadingMode.PAGE) {
                                    "${displayPageIndex + 1}/$totalPages 页 · $formattedPercent"
                                } else {
                                    "第 ${uiState.currentChapterIndex + 1}/$totalChapters 章 · $formattedPercent"
                                }
                                Text(
                                    text = rightStatus,
                                    color = palette.mutedText,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }
                }

                // Dismissible search highlight banner
                AnimatedVisibility(
                    visible = !highlightKeyword.isNullOrBlank() && !showControls,
                    enter = fadeIn() + slideInVertically { -it },
                    exit = fadeOut() + slideOutVertically { -it },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 8.dp, start = 16.dp, end = 16.dp),
                ) {
                    Surface(
                        color = palette.surface.copy(alpha = 0.96f),
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, palette.divider),
                        shadowElevation = 4.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "已定位搜索结果：「$highlightKeyword」",
                                color = palette.text,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "清除高亮",
                                color = palette.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { viewModel.clearHighlight() }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                val returnSnapshot = uiState.returnProgress
                val returnChapterTitle = returnSnapshot?.let { rp ->
                    uiState.chapters.getOrNull(rp.chapterIndex)?.displayTitle ?: rp.chapterTitle
                }

                // Floating "回到原进度" pill when controls are hidden
                AnimatedVisibility(
                    visible = returnSnapshot != null && !showControls,
                    enter = fadeIn() + slideInVertically { it / 2 },
                    exit = fadeOut() + slideOutVertically { it / 2 },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 14.dp, bottom = 38.dp),
                ) {
                    if (returnSnapshot != null) {
                        val badgeText = if (uiState.settings.readingMode == ReadingMode.PAGE) {
                            "余${returnSnapshot.remainingPageTurns}页"
                        } else {
                            val pct = ((returnSnapshot.remainingScrollChars.toFloat() /
                                ReturnProgressSnapshot.SCROLL_MODE_EXPIRE_CHARS) * 100)
                                .toInt()
                                .coerceIn(1, 100)
                            "$pct%"
                        }
                        Surface(
                            color = palette.surface.copy(alpha = 0.96f),
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.35f)),
                            shadowElevation = 6.dp,
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable { viewModel.returnToSavedProgress() }
                                    .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Undo,
                                    contentDescription = "回到原进度",
                                    tint = palette.accent,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "回到原进度",
                                    color = palette.text,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    color = palette.accent.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text(
                                        text = badgeText,
                                        color = palette.accent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(2.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "关闭回到原进度",
                                    tint = palette.mutedText,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .clickable { viewModel.dismissReturnProgress() }
                                        .padding(2.dp),
                                )
                            }
                        }
                    }
                }

                // Top Overlay Bar
                AnimatedVisibility(
                    visible = showControls,
                    enter = fadeIn() + slideInVertically { -it },
                    exit = fadeOut() + slideOutVertically { -it },
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    ReaderTopOverlayBar(
                        title = uiState.displayChapterTitle,
                        effectiveSimplified = uiState.effectiveSimplified,
                        isTxtBook = uiState.book?.format == BookFormat.TXT,
                        highlightKeyword = highlightKeyword,
                        palette = palette,
                        onBack = {
                            viewModel.saveProgressImmediately()
                            onBack()
                        },
                        onToggleSimplified = viewModel::quickToggleSimplified,
                        onEditTxt = {
                            val bookId = uiState.book?.id ?: return@ReaderTopOverlayBar
                            viewModel.saveProgressImmediately()
                            onEditTxt(bookId, uiState.currentChapterIndex)
                        },
                        onAddBookmark = viewModel::addCurrentBookmark,
                        onOpenSearch = {
                            val bookId = uiState.book?.id ?: return@ReaderTopOverlayBar
                            viewModel.saveProgressImmediately()
                            onOpenSearch(
                                bookId,
                                uiState.currentChapterIndex,
                                uiState.currentCharOffset,
                            )
                        },
                        onClearHighlight = viewModel::clearHighlight,
                    )
                }

                // Bottom Overlay Bar
                AnimatedVisibility(
                    visible = showControls,
                    enter = fadeIn() + slideInVertically { it },
                    exit = fadeOut() + slideOutVertically { it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    ReaderBottomOverlayBar(
                        currentChapterIndex = uiState.currentChapterIndex,
                        chapters = uiState.chapters,
                        readingMode = uiState.settings.readingMode,
                        currentPage = displayPageIndex,
                        totalPages = totalPages,
                        formattedPercent = formattedPercent,
                        palette = palette,
                        returnProgress = returnSnapshot,
                        returnProgressChapterTitle = returnChapterTitle,
                        onReturnToSavedProgress = viewModel::returnToSavedProgress,
                        onDismissReturnProgress = viewModel::dismissReturnProgress,
                        onPreviousChapter = { viewModel.goToPreviousChapter(landOnLastPage = false) },
                        onNextChapter = viewModel::goToNextChapter,
                        onSeekChapter = { index ->
                            viewModel.selectChapter(index, sourceLabel = "进度条跳转前")
                        },
                        onOpenToc = { activeSheet = ReaderSheetType.TOC },
                        onOpenSearch = {
                            val bookId = uiState.book?.id ?: return@ReaderBottomOverlayBar
                            viewModel.saveProgressImmediately()
                            onOpenSearch(
                                bookId,
                                uiState.currentChapterIndex,
                                uiState.currentCharOffset,
                            )
                        },
                        onOpenBookmarks = { activeSheet = ReaderSheetType.BOOKMARKS },
                        onOpenSettings = { activeSheet = ReaderSheetType.SETTINGS },
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = activeSheet == ReaderSheetType.TOC,
            enter = fadeIn(tween(150)) + slideInVertically(tween(180)) { it / 6 },
            exit = fadeOut(tween(120)) + slideOutVertically(tween(150)) { it / 6 },
            modifier = Modifier.fillMaxSize(),
        ) {
            TocBottomSheet(
                chapters = uiState.chapters,
                currentChapterIndex = uiState.currentChapterIndex,
                isTxtBook = uiState.book?.format == BookFormat.TXT,
                chineseConverter = chineseConverter,
                onDismiss = { activeSheet = null },
                onSelectChapter = { index ->
                    activeSheet = null
                    showControls = false
                    viewModel.selectChapter(index)
                },
                onJumpToVolume = { firstChapterIndex ->
                    activeSheet = null
                    showControls = false
                    viewModel.jumpToVolumeFirstChapter(firstChapterIndex)
                },
                onOpenReparseDialog = {
                    activeSheet = null
                    if (uiState.book?.format == BookFormat.TXT) {
                        showReparseDialog = true
                    } else {
                        viewModel.reparseTxtChapters(null)
                    }
                },
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    bottom = when {
                        showControls -> 148.dp
                        uiState.returnProgress != null -> 80.dp
                        else -> 32.dp
                    },
                ),
        )
    }

    // Modal Bottom Sheets (Bookmarks & Settings)
    when (activeSheet) {
        ReaderSheetType.TOC -> Unit
        ReaderSheetType.BOOKMARKS -> {
            BookmarksBottomSheet(
                bookmarks = uiState.bookmarks,
                onDismiss = { activeSheet = null },
                onAddCurrentBookmark = viewModel::addCurrentBookmark,
                onSelectBookmark = { bookmark ->
                    activeSheet = null
                    showControls = false
                    viewModel.jumpToLocation(bookmark.chapterIndex, bookmark.charOffset, null)
                },
                onDeleteBookmark = viewModel::deleteBookmark,
            )
        }
        ReaderSheetType.SETTINGS -> {
            ReaderSettingsBottomSheet(
                settings = uiState.settings,
                bookOverride = uiState.book?.convertToSimplifiedOverride,
                onDismiss = { activeSheet = null },
                onSelectTheme = viewModel::setReaderTheme,
                onReadingModeChange = viewModel::setReadingMode,
                onFontSizeChange = viewModel::setFontSize,
                onLineHeightChange = viewModel::setLineHeight,
                onParagraphSpacingChange = viewModel::setParagraphSpacing,
                onHorizontalPaddingChange = viewModel::setHorizontalPadding,
                onFirstLineIndentChange = viewModel::setFirstLineIndent,
                onGlobalSimplifiedChange = viewModel::setGlobalSimplified,
                onCrossScriptSearchChange = viewModel::setCrossScriptSearch,
                onKeepScreenOnChange = viewModel::setKeepScreenOn,
                onBookOverrideChange = viewModel::setBookSimplifiedOverride,
            )
        }
        null -> Unit
    }

    if (showReparseDialog) {
        ReparseTxtChaptersDialog(
            initialRegex = uiState.book?.customChapterRegex.orEmpty(),
            isReparsing = uiState.isReparsing,
            onDismiss = { showReparseDialog = false },
            onConfirm = { regex ->
                showReparseDialog = false
                viewModel.reparseTxtChapters(regex)
            },
        )
    }

    fullscreenImageRef?.let { targetImg ->
        if (imageLoader != null) {
            FullScreenEpubImageLightbox(
                imageRef = targetImg,
                imageLoader = imageLoader,
                onDismiss = { fullscreenImageRef = null },
            )
        }
    }
}

@Composable
private fun PagedReaderContent(
    uiState: ReaderUiState,
    palette: ReaderThemePalette,
    chineseConverter: ChineseConverter,
    imageLoader: EpubInlineImageLoader?,
    onOpenFullscreenImage: (EpubImageMarkup.InlineImageRef) -> Unit,
    showControls: Boolean,
    onToggleControls: (Boolean) -> Unit,
    onPreviousChapter: (landOnLastPage: Boolean) -> Unit,
    onNextChapter: () -> Unit,
    onConsumePendingScroll: (Long) -> Unit,
    onPageOffsetChanged: (Int) -> Unit,
    onUserTurnedPage: (Int) -> Unit,
    onPageMetricsChanged: (pageIndex: Int, totalPages: Int, endCharOffset: Int) -> Unit,
) {
    val textMeasurer = rememberTextMeasurer()
    val baseStyle = LocalTextStyle.current

    val headerMetaStyle = remember(baseStyle, palette.mutedText) {
        baseStyle.copy(
            color = palette.mutedText,
            fontSize = 12.sp,
            lineHeight = 16.sp,
        )
    }
    val headerTitleStyle = remember(baseStyle, uiState.settings.fontSizeSp, palette.text) {
        val titleSize = uiState.settings.fontSizeSp + 4f
        baseStyle.copy(
            color = palette.text,
            fontSize = titleSize.sp,
            lineHeight = (titleSize * 1.4f).sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Serif,
        )
    }
    val bodyStyle = remember(
        baseStyle,
        uiState.settings.fontSizeSp,
        uiState.settings.lineHeightMultiplier,
        palette.text,
    ) {
        baseStyle.copy(
            color = palette.text,
            fontSize = uiState.settings.fontSizeSp.sp,
            lineHeight = (uiState.settings.fontSizeSp * uiState.settings.lineHeightMultiplier).sp,
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val horizontalPaddingPx = with(density) { uiState.settings.horizontalPaddingDp.dp.roundToPx() }
        val verticalPaddingPx = with(density) { 8.dp.roundToPx() }
        val paragraphSpacingPx = with(density) { uiState.settings.paragraphSpacingDp.dp.roundToPx() }
        // Header extra: top 8.dp + spacer 8.dp + spacer 12.dp + divider 1.dp + bottom 16.dp = 45.dp
        val headerExtraHeightPx = with(density) { 45.dp.roundToPx() }

        val contentWidthPx = (constraints.maxWidth - horizontalPaddingPx * 2).coerceAtLeast(1)
        val contentHeightPx = (constraints.maxHeight - verticalPaddingPx * 2).coerceAtLeast(1)

        if (uiState.isChapterLoading) {
            val tapInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = tapInteraction,
                        indication = null,
                        onClick = { onToggleControls(!showControls) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    color = palette.accent,
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.5.dp,
                )
            }
            return@BoxWithConstraints
        }

        val totalChapters = uiState.chapters.size
        val chapterProgressHeader = if (totalChapters > 0) {
            "第 ${uiState.currentChapterIndex + 1} / $totalChapters 章"
        } else {
            uiState.book?.title.orEmpty()
        }

        val pages = remember(
            uiState.currentChapterIndex,
            uiState.displayChapterTitle,
            chapterProgressHeader,
            uiState.bodyParagraphs,
            uiState.currentChapterCharCount,
            contentWidthPx,
            contentHeightPx,
            headerTitleStyle,
            headerMetaStyle,
            bodyStyle,
            uiState.settings.firstLineIndent,
            paragraphSpacingPx,
            headerExtraHeightPx,
        ) {
            ChapterPaginator.getOrPaginate(
                chapterIndex = uiState.currentChapterIndex,
                textMeasurer = textMeasurer,
                chapterTitle = uiState.displayChapterTitle,
                chapterProgressHeader = chapterProgressHeader,
                bodyParagraphs = uiState.bodyParagraphs,
                contentWidthPx = contentWidthPx,
                contentHeightPx = contentHeightPx,
                headerTitleStyle = headerTitleStyle,
                headerMetaStyle = headerMetaStyle,
                bodyStyle = bodyStyle,
                firstLineIndent = uiState.settings.firstLineIndent,
                paragraphSpacingPx = paragraphSpacingPx,
                headerExtraHeightPx = headerExtraHeightPx,
                chapterCharCount = uiState.currentChapterCharCount,
            )
        }

        val nextPreview = uiState.prefetchedNextChapter
        val prevPreview = uiState.prefetchedPrevChapter

        val nextHeader = remember(nextPreview?.chapterIndex, totalChapters, uiState.book?.title) {
            if (nextPreview == null) {
                ""
            } else if (totalChapters > 0) {
                "第 ${nextPreview.chapterIndex + 1} / $totalChapters 章"
            } else {
                uiState.book?.title.orEmpty()
            }
        }
        val prevHeader = remember(prevPreview?.chapterIndex, totalChapters, uiState.book?.title) {
            if (prevPreview == null) {
                ""
            } else if (totalChapters > 0) {
                "第 ${prevPreview.chapterIndex + 1} / $totalChapters 章"
            } else {
                uiState.book?.title.orEmpty()
            }
        }

        // Synchronously read already-cached boundary pages (0ms hit!), and lazily warm misses
        var nextBoundaryPage by remember(
            nextPreview,
            contentWidthPx,
            contentHeightPx,
            bodyStyle,
            uiState.settings.firstLineIndent,
            paragraphSpacingPx,
            headerExtraHeightPx,
        ) {
            mutableStateOf(
                nextPreview?.let { preview ->
                    ChapterPaginator.getCached(
                        chapterIndex = preview.chapterIndex,
                        chapterTitle = preview.chapterTitle,
                        chapterProgressHeader = nextHeader,
                        bodyParagraphs = preview.bodyParagraphs,
                        contentWidthPx = contentWidthPx,
                        contentHeightPx = contentHeightPx,
                        bodyStyle = bodyStyle,
                        firstLineIndent = uiState.settings.firstLineIndent,
                        paragraphSpacingPx = paragraphSpacingPx,
                        headerExtraHeightPx = headerExtraHeightPx,
                        chapterCharCount = preview.chapterCharCount,
                    )?.firstOrNull()
                },
            )
        }

        var prevBoundaryPage by remember(
            prevPreview,
            contentWidthPx,
            contentHeightPx,
            bodyStyle,
            uiState.settings.firstLineIndent,
            paragraphSpacingPx,
            headerExtraHeightPx,
        ) {
            mutableStateOf(
                prevPreview?.let { preview ->
                    ChapterPaginator.getCached(
                        chapterIndex = preview.chapterIndex,
                        chapterTitle = preview.chapterTitle,
                        chapterProgressHeader = prevHeader,
                        bodyParagraphs = preview.bodyParagraphs,
                        contentWidthPx = contentWidthPx,
                        contentHeightPx = contentHeightPx,
                        bodyStyle = bodyStyle,
                        firstLineIndent = uiState.settings.firstLineIndent,
                        paragraphSpacingPx = paragraphSpacingPx,
                        headerExtraHeightPx = headerExtraHeightPx,
                        chapterCharCount = preview.chapterCharCount,
                    )?.lastOrNull()
                },
            )
        }

        // Low-priority pre-pagination for Chapter N + 1 (first page)
        LaunchedEffect(
            nextPreview,
            contentWidthPx,
            contentHeightPx,
            bodyStyle,
            uiState.settings.firstLineIndent,
            paragraphSpacingPx,
            headerExtraHeightPx,
        ) {
            val preview = nextPreview ?: return@LaunchedEffect
            if (nextBoundaryPage != null || contentWidthPx <= 0 || contentHeightPx <= 0) {
                return@LaunchedEffect
            }
            delay(100L)
            nextBoundaryPage = ChapterPaginator.getOrPaginate(
                chapterIndex = preview.chapterIndex,
                textMeasurer = textMeasurer,
                chapterTitle = preview.chapterTitle,
                chapterProgressHeader = nextHeader,
                bodyParagraphs = preview.bodyParagraphs,
                contentWidthPx = contentWidthPx,
                contentHeightPx = contentHeightPx,
                headerTitleStyle = headerTitleStyle,
                headerMetaStyle = headerMetaStyle,
                bodyStyle = bodyStyle,
                firstLineIndent = uiState.settings.firstLineIndent,
                paragraphSpacingPx = paragraphSpacingPx,
                headerExtraHeightPx = headerExtraHeightPx,
                chapterCharCount = preview.chapterCharCount,
            ).firstOrNull()
        }

        // Low-priority pre-pagination for Chapter N - 1 (last page)
        LaunchedEffect(
            prevPreview,
            contentWidthPx,
            contentHeightPx,
            bodyStyle,
            uiState.settings.firstLineIndent,
            paragraphSpacingPx,
            headerExtraHeightPx,
        ) {
            val preview = prevPreview ?: return@LaunchedEffect
            if (prevBoundaryPage != null || contentWidthPx <= 0 || contentHeightPx <= 0) {
                return@LaunchedEffect
            }
            delay(180L)
            prevBoundaryPage = ChapterPaginator.getOrPaginate(
                chapterIndex = preview.chapterIndex,
                textMeasurer = textMeasurer,
                chapterTitle = preview.chapterTitle,
                chapterProgressHeader = prevHeader,
                bodyParagraphs = preview.bodyParagraphs,
                contentWidthPx = contentWidthPx,
                contentHeightPx = contentHeightPx,
                headerTitleStyle = headerTitleStyle,
                headerMetaStyle = headerMetaStyle,
                bodyStyle = bodyStyle,
                firstLineIndent = uiState.settings.firstLineIndent,
                paragraphSpacingPx = paragraphSpacingPx,
                headerExtraHeightPx = headerExtraHeightPx,
                chapterCharCount = preview.chapterCharCount,
            ).lastOrNull()
        }

        key(uiState.currentChapterIndex) {
            val hasPrev = uiState.currentChapterIndex > 0
            val hasNext = uiState.currentChapterIndex < totalChapters - 1
            val prevOffset = if (hasPrev) 1 else 0
            val pagerPageCount = pages.size + prevOffset + (if (hasNext) 1 else 0)

            val initialPending = uiState.pendingScroll?.takeIf {
                it.chapterIndex == uiState.currentChapterIndex
            }
            val initialRealPage = if (initialPending != null) {
                if (initialPending.landOnLastPage) {
                    pages.lastIndex
                } else {
                    ChapterPaginator.findPageIndexForOffset(pages, initialPending.charOffset)
                }
            } else {
                ChapterPaginator.findPageIndexForOffset(pages, uiState.currentCharOffset)
            }
            val initialPagerPage = (initialRealPage + prevOffset).coerceIn(0, maxOf(0, pagerPageCount - 1))

            val pagerState = rememberPagerState(
                initialPage = initialPagerPage,
                pageCount = { pagerPageCount },
            )
            val coroutineScope = rememberCoroutineScope()
            var chapterTransitionTriggered by remember(uiState.currentChapterIndex) { mutableStateOf(false) }
            var repaginationAnchorOffset by remember(uiState.currentChapterIndex) {
                mutableIntStateOf(
                    pages.getOrNull(initialRealPage)?.let { page ->
                        if (initialRealPage == 0) 0 else (page.startCharOffset + 1).coerceAtMost(page.endCharOffset)
                    } ?: uiState.currentCharOffset,
                )
            }
            var lastMeasuredPages by remember(uiState.currentChapterIndex) { mutableStateOf(pages) }
            var lastTrackedRealPage by remember(uiState.currentChapterIndex) { mutableIntStateOf(initialRealPage) }

            // Handle pending jump (search result, bookmark, chapter load, or landOnLastPage)
            LaunchedEffect(uiState.pendingScroll?.nonce, pages) {
                val pending = uiState.pendingScroll ?: return@LaunchedEffect
                if (pending.chapterIndex != uiState.currentChapterIndex) return@LaunchedEffect

                val targetRealPage = if (pending.landOnLastPage) {
                    pages.lastIndex
                } else {
                    ChapterPaginator.findPageIndexForOffset(pages, pending.charOffset)
                }
                val targetPagerPage = (targetRealPage + prevOffset).coerceIn(0, maxOf(0, pagerPageCount - 1))
                lastTrackedRealPage = targetRealPage
                if (pagerState.currentPage != targetPagerPage) {
                    pagerState.scrollToPage(targetPagerPage)
                }
                onConsumePendingScroll(pending.nonce)
                pages.getOrNull(targetRealPage)?.let { page ->
                    repaginationAnchorOffset = if (targetRealPage == 0) {
                        0
                    } else {
                        (page.startCharOffset + 1).coerceAtMost(page.endCharOffset)
                    }
                    onPageMetricsChanged(targetRealPage, pages.size, page.endCharOffset)
                    if (pending.landOnLastPage) {
                        onPageOffsetChanged(page.startCharOffset)
                    }
                }
            }

            val latestPages by rememberUpdatedState(pages)
            val latestPendingScroll by rememberUpdatedState(uiState.pendingScroll)
            val latestPrevBoundaryPage by rememberUpdatedState(prevBoundaryPage)
            val latestNextBoundaryPage by rememberUpdatedState(nextBoundaryPage)

            // Preserve reading page when font size / line height / padding / 繁转简 changes
            LaunchedEffect(pages) {
                if (lastMeasuredPages !== pages) {
                    if (uiState.pendingScroll == null) {
                        val targetRealPage = ChapterPaginator.findPageIndexForOffset(
                            pages = pages,
                            charOffset = repaginationAnchorOffset,
                        )
                        val targetPagerPage = (targetRealPage + prevOffset).coerceIn(0, maxOf(0, pagerPageCount - 1))
                        lastTrackedRealPage = targetRealPage
                        if (pagerState.currentPage != targetPagerPage) {
                            pagerState.scrollToPage(targetPagerPage)
                        }
                        pages.getOrNull(targetRealPage)?.let { page ->
                            onPageMetricsChanged(targetRealPage, pages.size, page.endCharOffset)
                        }
                    }
                    lastMeasuredPages = pages
                }
            }

            // Report live page changes to status footer and ViewModel
            LaunchedEffect(pagerState, prevOffset) {
                snapshotFlow { pagerState.currentPage }
                    .distinctUntilChanged()
                    .collect { pagerIdx ->
                        val activePages = latestPages
                        if (lastMeasuredPages !== activePages) return@collect
                        val realIdx = pagerIdx - prevOffset
                        val page = activePages.getOrNull(realIdx)
                        if (page != null) {
                            if (latestPendingScroll == null && realIdx != lastTrackedRealPage) {
                                val delta = abs(realIdx - lastTrackedRealPage)
                                onUserTurnedPage(delta)
                                lastTrackedRealPage = realIdx
                            }
                            repaginationAnchorOffset = if (realIdx == 0) {
                                0
                            } else {
                                (page.startCharOffset + 1).coerceAtMost(page.endCharOffset)
                            }
                            onPageMetricsChanged(realIdx, activePages.size, page.endCharOffset)
                            onPageOffsetChanged(page.startCharOffset)
                        }
                    }
            }

            // Trigger silent seamless cross-chapter swap as soon as swipe stops on a boundary page
            LaunchedEffect(pagerState, hasPrev, hasNext, pagerPageCount) {
                snapshotFlow { pagerState.currentPage to pagerState.isScrollInProgress }
                    .distinctUntilChanged()
                    .collect { (current, isScrolling) ->
                        if (isScrolling || chapterTransitionTriggered) return@collect
                        if (hasPrev && current == 0) {
                            chapterTransitionTriggered = true
                            onUserTurnedPage(1)
                            onPreviousChapter(true)
                        } else if (hasNext && current == pagerPageCount - 1) {
                            chapterTransitionTriggered = true
                            onUserTurnedPage(1)
                            onNextChapter()
                        }
                    }
            }

            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(pages, prevOffset, pagerPageCount, showControls, hasPrev, hasNext) {
                        val tapTurnSpec = tween<Float>(
                            durationMillis = 160,
                            easing = FastOutSlowInEasing,
                        )
                        detectTapGestures { offset ->
                            if (showControls) {
                                onToggleControls(false)
                                return@detectTapGestures
                            }
                            val width = size.width.toFloat()
                            when {
                                offset.x < width * 0.30f -> {
                                    val basePage = if (pagerState.isScrollInProgress) {
                                        pagerState.targetPage
                                    } else {
                                        pagerState.currentPage
                                    }
                                    val target = basePage - 1
                                    if (target >= 0) {
                                        if (hasPrev && target == 0) {
                                            if (chapterTransitionTriggered) return@detectTapGestures
                                            if (latestPrevBoundaryPage != null) {
                                                coroutineScope.launch {
                                                    pagerState.animateScrollToPage(
                                                        page = 0,
                                                        animationSpec = tapTurnSpec,
                                                    )
                                                    if (!chapterTransitionTriggered) {
                                                        chapterTransitionTriggered = true
                                                        onUserTurnedPage(1)
                                                        onPreviousChapter(true)
                                                    }
                                                }
                                            } else {
                                                chapterTransitionTriggered = true
                                                onUserTurnedPage(1)
                                                onPreviousChapter(true)
                                            }
                                        } else {
                                            coroutineScope.launch {
                                                pagerState.animateScrollToPage(
                                                    page = target,
                                                    animationSpec = tapTurnSpec,
                                                )
                                            }
                                        }
                                    }
                                }
                                offset.x > width * 0.70f -> {
                                    val basePage = if (pagerState.isScrollInProgress) {
                                        pagerState.targetPage
                                    } else {
                                        pagerState.currentPage
                                    }
                                    val target = basePage + 1
                                    if (target < pagerPageCount) {
                                        if (hasNext && target == pagerPageCount - 1) {
                                            if (chapterTransitionTriggered) return@detectTapGestures
                                            if (latestNextBoundaryPage != null) {
                                                coroutineScope.launch {
                                                    pagerState.animateScrollToPage(
                                                        page = target,
                                                        animationSpec = tapTurnSpec,
                                                    )
                                                    if (!chapterTransitionTriggered) {
                                                        chapterTransitionTriggered = true
                                                        onUserTurnedPage(1)
                                                        onNextChapter()
                                                    }
                                                }
                                            } else {
                                                chapterTransitionTriggered = true
                                                onUserTurnedPage(1)
                                                onNextChapter()
                                            }
                                        } else {
                                            coroutineScope.launch {
                                                pagerState.animateScrollToPage(
                                                    page = target,
                                                    animationSpec = tapTurnSpec,
                                                )
                                            }
                                        }
                                    }
                                }
                                else -> onToggleControls(true)
                            }
                        }
                    },
            ) { pagerIndex ->
                when {
                    hasPrev && pagerIndex == 0 -> {
                        val previewPage = prevBoundaryPage
                        val previewMeta = prevPreview
                        if (previewPage != null && previewMeta != null) {
                            ReaderPageContent(
                                page = previewPage,
                                chapterProgressHeader = prevHeader,
                                displayChapterTitle = previewMeta.chapterTitle,
                                highlightKeyword = null,
                                crossScriptSearch = uiState.settings.crossScriptSearch,
                                effectiveSimplified = uiState.effectiveSimplified,
                                horizontalPaddingDp = uiState.settings.horizontalPaddingDp,
                                paragraphSpacingDp = uiState.settings.paragraphSpacingDp,
                                headerMetaStyle = headerMetaStyle,
                                headerTitleStyle = headerTitleStyle,
                                bodyStyle = bodyStyle,
                                palette = palette,
                                chineseConverter = chineseConverter,
                                imageLoader = imageLoader,
                                onOpenFullscreenImage = onOpenFullscreenImage,
                            )
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "正在加载上一章…",
                                    color = palette.mutedText,
                                    fontSize = 14.sp,
                                )
                            }
                        }
                    }
                    hasNext && pagerIndex == pagerPageCount - 1 -> {
                        val previewPage = nextBoundaryPage
                        val previewMeta = nextPreview
                        if (previewPage != null && previewMeta != null) {
                            ReaderPageContent(
                                page = previewPage,
                                chapterProgressHeader = nextHeader,
                                displayChapterTitle = previewMeta.chapterTitle,
                                highlightKeyword = null,
                                crossScriptSearch = uiState.settings.crossScriptSearch,
                                effectiveSimplified = uiState.effectiveSimplified,
                                horizontalPaddingDp = uiState.settings.horizontalPaddingDp,
                                paragraphSpacingDp = uiState.settings.paragraphSpacingDp,
                                headerMetaStyle = headerMetaStyle,
                                headerTitleStyle = headerTitleStyle,
                                bodyStyle = bodyStyle,
                                palette = palette,
                                chineseConverter = chineseConverter,
                                imageLoader = imageLoader,
                                onOpenFullscreenImage = onOpenFullscreenImage,
                            )
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "正在加载下一章…",
                                    color = palette.mutedText,
                                    fontSize = 14.sp,
                                )
                            }
                        }
                    }
                    else -> {
                        val realIndex = (pagerIndex - prevOffset).coerceIn(0, pages.lastIndex)
                        ReaderPageContent(
                            page = pages[realIndex],
                            chapterProgressHeader = chapterProgressHeader,
                            displayChapterTitle = uiState.displayChapterTitle,
                            highlightKeyword = uiState.activeHighlightKeyword,
                            crossScriptSearch = uiState.settings.crossScriptSearch,
                            effectiveSimplified = uiState.effectiveSimplified,
                            horizontalPaddingDp = uiState.settings.horizontalPaddingDp,
                            paragraphSpacingDp = uiState.settings.paragraphSpacingDp,
                            headerMetaStyle = headerMetaStyle,
                            headerTitleStyle = headerTitleStyle,
                            bodyStyle = bodyStyle,
                            palette = palette,
                            chineseConverter = chineseConverter,
                            imageLoader = imageLoader,
                            onOpenFullscreenImage = onOpenFullscreenImage,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderPageContent(
    page: ReaderPage,
    chapterProgressHeader: String,
    displayChapterTitle: String,
    highlightKeyword: String?,
    crossScriptSearch: Boolean,
    effectiveSimplified: Boolean,
    horizontalPaddingDp: Float,
    paragraphSpacingDp: Float,
    headerMetaStyle: TextStyle,
    headerTitleStyle: TextStyle,
    bodyStyle: TextStyle,
    palette: ReaderThemePalette,
    chineseConverter: ChineseConverter,
    imageLoader: EpubInlineImageLoader?,
    onOpenFullscreenImage: (EpubImageMarkup.InlineImageRef) -> Unit,
) {
    val density = LocalDensity.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                horizontal = horizontalPaddingDp.dp,
                vertical = 8.dp,
            ),
    ) {
        if (page.showChapterHeader) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 16.dp),
            ) {
                Text(
                    text = chapterProgressHeader,
                    style = headerMetaStyle,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = buildHighlightedParagraph(
                        text = displayChapterTitle,
                        firstLineIndent = false,
                        highlightKeyword = highlightKeyword,
                        crossScript = crossScriptSearch,
                        chineseConverter = chineseConverter,
                        highlightBg = palette.highlightBackground,
                        highlightText = palette.highlightText,
                        isTextAlreadySimplified = effectiveSimplified,
                    ),
                    style = headerTitleStyle,
                )
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(thickness = 1.dp, color = palette.divider)
            }
        }

        page.slices.forEachIndexed { sliceIndex, slice ->
            val addBottomSpacing = slice.isLastLineOfParagraph && sliceIndex < page.slices.lastIndex
            val sliceImg = slice.imageRef
            if (sliceImg != null) {
                val heightDp = with(density) { slice.imageHeightPx.coerceAtLeast(120).toDp() }
                EpubInlineImageBlock(
                    imageRef = sliceImg,
                    imageLoader = imageLoader,
                    palette = palette,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(heightDp)
                        .padding(bottom = if (addBottomSpacing) paragraphSpacingDp.dp else 0.dp),
                    onZoomClick = { onOpenFullscreenImage(sliceImg) },
                )
            } else {
                val annotated = remember(
                    slice.text,
                    highlightKeyword,
                    crossScriptSearch,
                    effectiveSimplified,
                    palette,
                ) {
                    buildHighlightedParagraph(
                        text = slice.text,
                        firstLineIndent = false,
                        highlightKeyword = highlightKeyword,
                        crossScript = crossScriptSearch,
                        chineseConverter = chineseConverter,
                        highlightBg = palette.highlightBackground,
                        highlightText = palette.highlightText,
                        isTextAlreadySimplified = effectiveSimplified,
                    )
                }
                Text(
                    text = annotated,
                    style = bodyStyle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (addBottomSpacing) paragraphSpacingDp.dp else 0.dp),
                )
            }
        }
    }
}

internal sealed interface ScrollStreamItem {
    val key: String
    val chapterIndex: Int
    val startCharOffset: Int
    val endCharOffset: Int

    data class ChapterHeader(
        override val chapterIndex: Int,
        val displayTitle: String,
        val totalChapters: Int,
        val bookTitle: String,
        val isFirstInStream: Boolean,
        override val endCharOffset: Int,
    ) : ScrollStreamItem {
        override val key: String = "ch_hdr_$chapterIndex"
        override val startCharOffset: Int = 0
    }

    data class Paragraph(
        override val chapterIndex: Int,
        val paragraph: ParagraphItem,
    ) : ScrollStreamItem {
        override val key: String = "ch_${chapterIndex}_p_${paragraph.index}"
        override val startCharOffset: Int = paragraph.startCharOffset
        override val endCharOffset: Int = paragraph.endCharOffset
    }
}

private data class ScrollViewportSnapshot(
    val firstIndex: Int,
    val firstOffset: Int,
    val firstKey: String?,
    val lastIndex: Int,
    val lastKey: String?,
    val canScrollForward: Boolean,
    val itemCount: Int,
)

internal fun buildScrollStreamItems(
    scrollChapters: List<LoadedScrollChapter>,
    totalChapters: Int,
    bookTitle: String,
): List<ScrollStreamItem> {
    if (scrollChapters.isEmpty()) return emptyList()
    val result = ArrayList<ScrollStreamItem>(
        scrollChapters.sumOf { 1 + it.bodyParagraphs.size },
    )
    scrollChapters.forEachIndexed { streamIdx, chapter ->
        result.add(
            ScrollStreamItem.ChapterHeader(
                chapterIndex = chapter.chapterIndex,
                displayTitle = chapter.displayTitle,
                totalChapters = totalChapters,
                bookTitle = bookTitle,
                isFirstInStream = streamIdx == 0,
                endCharOffset = chapter.headerEndCharOffset,
            ),
        )
        chapter.bodyParagraphs.forEach { para ->
            result.add(
                ScrollStreamItem.Paragraph(
                    chapterIndex = chapter.chapterIndex,
                    paragraph = para,
                ),
            )
        }
    }
    return result
}

@Composable
private fun ScrollReaderContent(
    uiState: ReaderUiState,
    palette: ReaderThemePalette,
    chineseConverter: ChineseConverter,
    imageLoader: EpubInlineImageLoader?,
    onOpenFullscreenImage: (EpubImageMarkup.InlineImageRef) -> Unit,
    onToggleControls: () -> Unit,
    onConsumePendingScroll: (Long) -> Unit,
    onConsumeScrollPrepend: (Long) -> Unit,
    onScrollPositionChanged: (chapterIndex: Int, charOffset: Int, readEndCharOffset: Int) -> Unit,
    onScrollProgressOffsetChanged: (Int) -> Unit,
    onLoadNextScrollChapter: () -> Unit,
    onLoadPreviousScrollChapter: () -> Unit,
) {
    val totalChapters = uiState.chapters.size
    val bookTitle = uiState.book?.title.orEmpty()
    val streamItems = remember(uiState.scrollChapters, totalChapters, bookTitle) {
        buildScrollStreamItems(
            scrollChapters = uiState.scrollChapters,
            totalChapters = totalChapters,
            bookTitle = bookTitle,
        )
    }

    val initialIndex = remember {
        resolveStreamItemIndex(
            streamItems = streamItems,
            chapterIndex = uiState.currentChapterIndex,
            charOffset = uiState.currentCharOffset,
            headerEndCharOffset = uiState.headerEndCharOffset,
        )
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val tapInteraction = remember { MutableInteractionSource() }
    val highlightKeyword = uiState.activeHighlightKeyword

    val density = LocalDensity.current
    // Exact height of Spacer(28.dp) + HorizontalDivider(1.dp) + Spacer(20.dp) in non-first ChapterHeader
    val chapterDividerTopBlockPx = with(density) { 49.dp.roundToPx() }
    var lastKnownFirstVisibleKey by remember {
        mutableStateOf(streamItems.getOrNull(initialIndex)?.key)
    }
    var lastKnownFirstVisibleOffset by remember { mutableIntStateOf(0) }

    val latestStreamItemsState = rememberUpdatedState(streamItems)
    val latestScrollChapters by rememberUpdatedState(uiState.scrollChapters)

    // Execute pending scroll jump once target chapter is present in streamItems
    LaunchedEffect(
        uiState.pendingScroll?.nonce,
        uiState.isChapterLoading,
        streamItems.size,
    ) {
        val pending = uiState.pendingScroll ?: return@LaunchedEffect
        if (uiState.isChapterLoading) return@LaunchedEffect
        val targetChapter = uiState.scrollChapters.firstOrNull { it.chapterIndex == pending.chapterIndex }
            ?: return@LaunchedEffect

        val targetItemIndex = resolveStreamItemIndex(
            streamItems = streamItems,
            chapterIndex = pending.chapterIndex,
            charOffset = pending.charOffset,
            headerEndCharOffset = targetChapter.headerEndCharOffset,
        )
        listState.scrollToItem(targetItemIndex)
        lastKnownFirstVisibleKey = streamItems.getOrNull(targetItemIndex)?.key
        lastKnownFirstVisibleOffset = 0
        onConsumePendingScroll(pending.nonce)
    }

    // Keep viewport locked at exact same reading position when prepending/trimming top chapters
    LaunchedEffect(uiState.scrollPrependEvent?.nonce, streamItems.size) {
        val event = uiState.scrollPrependEvent ?: return@LaunchedEffect
        if (streamItems.isEmpty()) {
            onConsumeScrollPrepend(event.nonce)
            return@LaunchedEffect
        }

        val anchorKey = lastKnownFirstVisibleKey
        val keyIdx = anchorKey?.let { key ->
            streamItems.indexOfFirst { it.key == key }
        } ?: -1
        val wasHeaderOfNextChapterExpanded = event.addedItemCount > 0 &&
            anchorKey == "ch_hdr_${event.addedChapterIndex + 1}"
        val extraTopPx = if (wasHeaderOfNextChapterExpanded) chapterDividerTopBlockPx else 0

        if (keyIdx >= 0) {
            if (listState.firstVisibleItemIndex != keyIdx) {
                listState.scrollToItem(
                    index = keyIdx,
                    scrollOffset = (lastKnownFirstVisibleOffset + extraTopPx).coerceAtLeast(0),
                )
            } else if (extraTopPx != 0) {
                listState.scrollToItem(
                    index = keyIdx,
                    scrollOffset = (listState.firstVisibleItemScrollOffset + extraTopPx).coerceAtLeast(0),
                )
            }
        } else if (event.addedItemCount > 0 &&
            streamItems.getOrNull(listState.firstVisibleItemIndex)?.chapterIndex == event.addedChapterIndex
        ) {
            val target = (listState.firstVisibleItemIndex + event.addedItemCount)
                .coerceIn(0, streamItems.lastIndex)
            listState.scrollToItem(
                index = target,
                scrollOffset = (listState.firstVisibleItemScrollOffset + extraTopPx).coerceAtLeast(0),
            )
        }

        val settledIdx = listState.firstVisibleItemIndex.coerceIn(0, streamItems.lastIndex)
        lastKnownFirstVisibleKey = streamItems[settledIdx].key
        lastKnownFirstVisibleOffset = listState.firstVisibleItemScrollOffset
        onConsumeScrollPrepend(event.nonce)
    }

    val isScrollSettled = !uiState.isChapterLoading &&
        uiState.pendingScroll == null &&
        uiState.scrollPrependEvent == null

    // Track active chapter, char offset, and live word-count progress across continuous chapters
    LaunchedEffect(listState, isScrollSettled, totalChapters) {
        if (!isScrollSettled) return@LaunchedEffect
        snapshotFlow {
            val items = latestStreamItemsState.value
            val layoutInfo = listState.layoutInfo
            val visible = layoutInfo.visibleItemsInfo
            val firstInfo = visible.firstOrNull()
            val lastInfo = visible.lastOrNull()
            ScrollViewportSnapshot(
                firstIndex = listState.firstVisibleItemIndex,
                firstOffset = listState.firstVisibleItemScrollOffset,
                firstKey = firstInfo?.key as? String,
                lastIndex = lastInfo?.index ?: 0,
                lastKey = lastInfo?.key as? String,
                canScrollForward = listState.canScrollForward,
                itemCount = items.size,
            )
        }
            .distinctUntilChanged()
            .collect { snap ->
                val items = latestStreamItemsState.value
                val chapters = latestScrollChapters
                if (items.isEmpty() || chapters.isEmpty()) return@collect

                val safeFirstIdx = snap.firstIndex.coerceIn(0, items.lastIndex)
                val firstItem = items[safeFirstIdx]
                lastKnownFirstVisibleKey = firstItem.key
                lastKnownFirstVisibleOffset = snap.firstOffset

                val activeChapterIndex = firstItem.chapterIndex
                val activeChapter = chapters.firstOrNull { it.chapterIndex == activeChapterIndex }
                val startOffset = firstItem.startCharOffset

                val safeLastIdx = snap.lastIndex.coerceIn(safeFirstIdx, items.lastIndex)
                val lastItem = items[safeLastIdx]

                val isLastBookChapter = totalChapters > 0 && activeChapterIndex >= totalChapters - 1
                val reachedChapterEnd =
                    lastItem.chapterIndex > activeChapterIndex ||
                        snap.lastKey == "book_end_footer" ||
                        (!snap.canScrollForward && isLastBookChapter)

                val endOffset = if (reachedChapterEnd && activeChapter != null) {
                    maxOf(
                        activeChapter.charCount,
                        activeChapter.bodyParagraphs.lastOrNull()?.endCharOffset ?: 0,
                    )
                } else {
                    var lastActiveItem = firstItem
                    for (idx in safeLastIdx downTo safeFirstIdx) {
                        val candidate = items[idx]
                        if (candidate.chapterIndex == activeChapterIndex) {
                            lastActiveItem = candidate
                            break
                        }
                    }
                    lastActiveItem.endCharOffset
                }

                onScrollProgressOffsetChanged(endOffset)
                onScrollPositionChanged(activeChapterIndex, startOffset, endOffset)
            }
    }

    // Auto-append next chapter seamlessly when scrolling near the bottom of the stream
    LaunchedEffect(
        listState,
        isScrollSettled,
        uiState.scrollChapters.lastOrNull()?.chapterIndex,
        uiState.scrollChapters.size,
        totalChapters,
    ) {
        if (!isScrollSettled) return@LaunchedEffect
        val lastLoadedIdx = uiState.scrollChapters.lastOrNull()?.chapterIndex ?: return@LaunchedEffect
        if (lastLoadedIdx >= totalChapters - 1) return@LaunchedEffect

        if (uiState.scrollChapters.size <= 1) {
            onLoadNextScrollChapter()
            return@LaunchedEffect
        }

        snapshotFlow {
            val itemCount = latestStreamItemsState.value.size
            val lastVisibleIdx = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            itemCount > 0 && lastVisibleIdx >= (itemCount - 1) - 8
        }
            .distinctUntilChanged()
            .collect { nearEnd ->
                if (nearEnd) {
                    onLoadNextScrollChapter()
                }
            }
    }

    // Auto-prepend previous chapter seamlessly when scrolling near the top of the stream
    LaunchedEffect(
        listState,
        isScrollSettled,
        uiState.scrollChapters.firstOrNull()?.chapterIndex,
    ) {
        if (!isScrollSettled) return@LaunchedEffect
        val firstLoadedIdx = uiState.scrollChapters.firstOrNull()?.chapterIndex ?: return@LaunchedEffect
        if (firstLoadedIdx <= 0) return@LaunchedEffect

        snapshotFlow {
            listState.firstVisibleItemIndex <= 1
        }
            .distinctUntilChanged()
            .collect { nearTop ->
                if (nearTop) {
                    onLoadPreviousScrollChapter()
                }
            }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = tapInteraction,
                indication = null,
                onClick = onToggleControls,
            ),
        contentPadding = PaddingValues(
            start = uiState.settings.horizontalPaddingDp.dp,
            end = uiState.settings.horizontalPaddingDp.dp,
            top = if (!highlightKeyword.isNullOrBlank()) 44.dp else 12.dp,
            bottom = 24.dp,
        ),
    ) {
        if (uiState.isChapterLoading) {
            item(key = "chapter_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 72.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = palette.accent,
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.5.dp,
                    )
                }
            }
        } else if (streamItems.isEmpty()) {
            item(key = "empty_chapter_header") {
                ScrollChapterHeaderItem(
                    item = ScrollStreamItem.ChapterHeader(
                        chapterIndex = uiState.currentChapterIndex,
                        displayTitle = uiState.displayChapterTitle,
                        totalChapters = totalChapters,
                        bookTitle = bookTitle,
                        isFirstInStream = true,
                        endCharOffset = 0,
                    ),
                    highlightKeyword = highlightKeyword,
                    crossScriptSearch = uiState.settings.crossScriptSearch,
                    effectiveSimplified = uiState.effectiveSimplified,
                    fontSizeSp = uiState.settings.fontSizeSp,
                    palette = palette,
                    chineseConverter = chineseConverter,
                )
            }
        } else {
            items(
                items = streamItems,
                key = { it.key },
                contentType = { item ->
                    when (item) {
                        is ScrollStreamItem.ChapterHeader -> "chapter_header"
                        is ScrollStreamItem.Paragraph -> "paragraph"
                    }
                },
            ) { item ->
                when (item) {
                    is ScrollStreamItem.ChapterHeader -> {
                        ScrollChapterHeaderItem(
                            item = item,
                            highlightKeyword = highlightKeyword,
                            crossScriptSearch = uiState.settings.crossScriptSearch,
                            effectiveSimplified = uiState.effectiveSimplified,
                            fontSizeSp = uiState.settings.fontSizeSp,
                            palette = palette,
                            chineseConverter = chineseConverter,
                        )
                    }
                    is ScrollStreamItem.Paragraph -> {
                        ScrollParagraphItem(
                            paragraph = item.paragraph,
                            firstLineIndent = uiState.settings.firstLineIndent,
                            highlightKeyword = highlightKeyword,
                            crossScriptSearch = uiState.settings.crossScriptSearch,
                            effectiveSimplified = uiState.effectiveSimplified,
                            fontSizeSp = uiState.settings.fontSizeSp,
                            lineHeightMultiplier = uiState.settings.lineHeightMultiplier,
                            paragraphSpacingDp = uiState.settings.paragraphSpacingDp,
                            palette = palette,
                            chineseConverter = chineseConverter,
                            imageLoader = imageLoader,
                            onOpenFullscreenImage = onOpenFullscreenImage,
                        )
                    }
                }
            }

            if (totalChapters > 0 &&
                uiState.scrollChapters.lastOrNull()?.chapterIndex == totalChapters - 1
            ) {
                item(key = "book_end_footer", contentType = "book_end_footer") {
                    BookEndFooterMark(palette = palette)
                }
            }
        }
    }
}

@Composable
private fun ScrollChapterHeaderItem(
    item: ScrollStreamItem.ChapterHeader,
    highlightKeyword: String?,
    crossScriptSearch: Boolean,
    effectiveSimplified: Boolean,
    fontSizeSp: Float,
    palette: ReaderThemePalette,
    chineseConverter: ChineseConverter,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 20.dp),
    ) {
        if (!item.isFirstInStream) {
            Spacer(modifier = Modifier.height(28.dp))
            HorizontalDivider(color = palette.divider.copy(alpha = 0.65f))
            Spacer(modifier = Modifier.height(20.dp))
        }
        Text(
            text = if (item.totalChapters > 0) {
                "第 ${item.chapterIndex + 1} / ${item.totalChapters} 章"
            } else {
                item.bookTitle
            },
            color = palette.mutedText,
            fontSize = 12.sp,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = buildHighlightedParagraph(
                text = item.displayTitle,
                firstLineIndent = false,
                highlightKeyword = highlightKeyword,
                crossScript = crossScriptSearch,
                chineseConverter = chineseConverter,
                highlightBg = palette.highlightBackground,
                highlightText = palette.highlightText,
                isTextAlreadySimplified = effectiveSimplified,
            ),
            color = palette.text,
            fontSize = (fontSizeSp + 4f).sp,
            lineHeight = ((fontSizeSp + 4f) * 1.4f).sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Serif,
        )
        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = palette.divider)
    }
}

@Composable
private fun ScrollParagraphItem(
    paragraph: ParagraphItem,
    firstLineIndent: Boolean,
    highlightKeyword: String?,
    crossScriptSearch: Boolean,
    effectiveSimplified: Boolean,
    fontSizeSp: Float,
    lineHeightMultiplier: Float,
    paragraphSpacingDp: Float,
    palette: ReaderThemePalette,
    chineseConverter: ChineseConverter,
    imageLoader: EpubInlineImageLoader?,
    onOpenFullscreenImage: (EpubImageMarkup.InlineImageRef) -> Unit,
) {
    val imgRef = paragraph.imageRef
    if (imgRef != null) {
        EpubInlineImageBlock(
            imageRef = imgRef,
            imageLoader = imageLoader,
            palette = palette,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(imgRef.aspectRatio)
                .padding(bottom = (paragraphSpacingDp + 6f).dp),
            onZoomClick = { onOpenFullscreenImage(imgRef) },
            tapWholeImageToZoom = true,
        )
        return
    }

    val annotated = remember(
        paragraph.text,
        firstLineIndent,
        highlightKeyword,
        crossScriptSearch,
        effectiveSimplified,
        palette,
    ) {
        buildHighlightedParagraph(
            text = paragraph.text,
            firstLineIndent = firstLineIndent,
            highlightKeyword = highlightKeyword,
            crossScript = crossScriptSearch,
            chineseConverter = chineseConverter,
            highlightBg = palette.highlightBackground,
            highlightText = palette.highlightText,
            isTextAlreadySimplified = effectiveSimplified,
        )
    }

    Text(
        text = annotated,
        color = palette.text,
        fontSize = fontSizeSp.sp,
        lineHeight = (fontSizeSp * lineHeightMultiplier).sp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = paragraphSpacingDp.dp),
    )
}

@Composable
private fun EpubInlineImageBlock(
    imageRef: EpubImageMarkup.InlineImageRef,
    imageLoader: EpubInlineImageLoader?,
    palette: ReaderThemePalette,
    modifier: Modifier = Modifier,
    onZoomClick: () -> Unit,
    tapWholeImageToZoom: Boolean = false,
) {
    val bitmapState by produceState<android.graphics.Bitmap?>(
        initialValue = null,
        key1 = imageRef.zipEntryPath,
        key2 = imageLoader,
    ) {
        value = imageLoader?.loadBitmap(
            zipEntryPath = imageRef.zipEntryPath,
            maxWidthPx = 1440,
            maxHeightPx = 2200,
        )
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .let { base ->
                if (tapWholeImageToZoom) base.clickable(onClick = onZoomClick) else base
            },
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmapState
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "插图",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            // Subtle bottom-right zoom trigger so page-turn tap zones stay unobstructed in Paged mode
            Surface(
                color = Color.Black.copy(alpha = 0.42f),
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(30.dp)
                    .clickable(onClick = onZoomClick),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.ZoomIn,
                        contentDescription = "放大查看插图",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.surface.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    color = palette.accent,
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                )
            }
        }
    }
}

@Composable
private fun FullScreenEpubImageLightbox(
    imageRef: EpubImageMarkup.InlineImageRef,
    imageLoader: EpubInlineImageLoader,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)

    val bitmapState by produceState<android.graphics.Bitmap?>(
        initialValue = null,
        key1 = imageRef.zipEntryPath,
    ) {
        value = imageLoader.loadBitmap(
            zipEntryPath = imageRef.zipEntryPath,
            maxWidthPx = 2160,
            maxHeightPx = 3000,
        )
    }

    var scale by remember(imageRef.zipEntryPath) { mutableFloatStateOf(1f) }
    var offset by remember(imageRef.zipEntryPath) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.96f))
            .pointerInput(imageRef.zipEntryPath) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = androidx.compose.ui.geometry.Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                    onTap = {
                        if (scale <= 1.05f) onDismiss()
                    },
                )
            }
            .pointerInput(imageRef.zipEntryPath) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 4f)
                    scale = nextScale
                    offset = if (nextScale > 1f) {
                        offset + pan
                    } else {
                        androidx.compose.ui.geometry.Offset.Zero
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmapState
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "插图预览",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            )
        } else {
            CircularProgressIndicator(color = Color.White)
        }

        IconButton(
            onClick = onDismiss,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(12.dp)
                .background(Color.Black.copy(alpha = 0.5f), CircleShape),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "关闭大图",
                tint = Color.White,
            )
        }
    }
}

@Composable
private fun BookEndFooterMark(palette: ReaderThemePalette) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 28.dp, bottom = 36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        HorizontalDivider(
            modifier = Modifier.width(36.dp),
            color = palette.divider,
        )
        Text(
            text = "全书完",
            color = palette.mutedText.copy(alpha = 0.75f),
            fontSize = 12.sp,
            fontFamily = FontFamily.Serif,
            modifier = Modifier.padding(horizontal = 14.dp),
        )
        HorizontalDivider(
            modifier = Modifier.width(36.dp),
            color = palette.divider,
        )
    }
}

@Composable
private fun ReaderTopOverlayBar(
    title: String,
    effectiveSimplified: Boolean,
    isTxtBook: Boolean,
    highlightKeyword: String?,
    palette: ReaderThemePalette,
    onBack: () -> Unit,
    onToggleSimplified: () -> Unit,
    onEditTxt: () -> Unit,
    onAddBookmark: () -> Unit,
    onOpenSearch: () -> Unit,
    onClearHighlight: () -> Unit,
) {
    Surface(
        color = palette.surface.copy(alpha = 0.97f),
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回书架",
                        tint = palette.text,
                    )
                }
                Text(
                    text = title,
                    color = palette.text,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = effectiveSimplified,
                    onClick = onToggleSimplified,
                    label = {
                        Text(
                            text = "繁→简",
                            fontSize = 12.sp,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = palette.accent.copy(alpha = 0.18f),
                        selectedLabelColor = palette.accent,
                        labelColor = palette.mutedText,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = effectiveSimplified,
                        borderColor = palette.divider,
                        selectedBorderColor = palette.accent,
                    ),
                    modifier = Modifier.height(32.dp),
                )
                if (isTxtBook) {
                    IconButton(onClick = onEditTxt) {
                        Icon(
                            imageVector = Icons.Rounded.EditNote,
                            contentDescription = "编辑 TXT",
                            tint = palette.text,
                        )
                    }
                }
                IconButton(onClick = onAddBookmark) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkAdd,
                        contentDescription = "添加书签",
                        tint = palette.text,
                    )
                }
                IconButton(onClick = onOpenSearch) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "全文搜索",
                        tint = palette.text,
                    )
                }
            }
            if (!highlightKeyword.isNullOrBlank()) {
                HorizontalDivider(color = palette.divider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "当前高亮关键词：「$highlightKeyword」",
                        color = palette.mutedText,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onClearHighlight,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text("清除高亮", color = palette.accent, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderBottomOverlayBar(
    currentChapterIndex: Int,
    chapters: List<DisplayChapterTocItem>,
    readingMode: ReadingMode,
    currentPage: Int,
    totalPages: Int,
    formattedPercent: String,
    palette: ReaderThemePalette,
    returnProgress: ReturnProgressSnapshot?,
    returnProgressChapterTitle: String?,
    onReturnToSavedProgress: () -> Unit,
    onDismissReturnProgress: () -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSeekChapter: (Int) -> Unit,
    onOpenToc: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val totalChapters = chapters.size
    var sliderDragIndex by remember(currentChapterIndex) {
        mutableFloatStateOf(currentChapterIndex.toFloat())
    }
    var isDragging by remember { mutableStateOf(false) }

    val previewChapter = chapters.getOrNull(sliderDragIndex.roundToInt())

    Surface(
        color = palette.surface.copy(alpha = 0.97f),
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (returnProgress != null) {
                Surface(
                    color = palette.accent.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${returnProgress.sourceLabel} · ${returnProgressChapterTitle.orEmpty()}",
                            color = palette.text,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        TextButton(
                            onClick = onReturnToSavedProgress,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp),
                        ) {
                            Text(
                                text = "回到原进度",
                                color = palette.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        IconButton(
                            onClick = onDismissReturnProgress,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "关闭回到原进度提示",
                                tint = palette.mutedText,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
            if (isDragging && previewChapter != null) {
                Surface(
                    color = palette.background,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, palette.divider),
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 4.dp),
                ) {
                    Text(
                        text = "${previewChapter.displayTitle} (${previewChapter.chapter.index + 1}/$totalChapters)",
                        color = palette.text,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            } else if (totalChapters > 0) {
                val summaryText = if (readingMode == ReadingMode.PAGE) {
                    "第 ${currentChapterIndex + 1}/$totalChapters 章 · 本章 ${currentPage + 1}/$totalPages 页 · $formattedPercent"
                } else {
                    "第 ${currentChapterIndex + 1}/$totalChapters 章 · $formattedPercent"
                }
                Text(
                    text = summaryText,
                    color = palette.mutedText,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 2.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onPreviousChapter,
                    enabled = currentChapterIndex > 0,
                ) {
                    Text(
                        text = "上一章",
                        color = if (currentChapterIndex > 0) palette.text else palette.mutedText.copy(alpha = 0.4f),
                        fontSize = 13.sp,
                    )
                }

                Slider(
                    value = if (totalChapters <= 1) 0f else sliderDragIndex.coerceIn(0f, (totalChapters - 1).toFloat()),
                    onValueChange = { value ->
                        isDragging = true
                        sliderDragIndex = value
                    },
                    onValueChangeFinished = {
                        isDragging = false
                        val target = sliderDragIndex.roundToInt().coerceIn(0, maxOf(0, totalChapters - 1))
                        if (target != currentChapterIndex) {
                            onSeekChapter(target)
                        }
                    },
                    valueRange = 0f..maxOf(1, totalChapters - 1).toFloat(),
                    enabled = totalChapters > 1,
                    colors = SliderDefaults.colors(
                        thumbColor = palette.accent,
                        activeTrackColor = palette.accent,
                        inactiveTrackColor = palette.divider,
                    ),
                    modifier = Modifier.weight(1f),
                )

                TextButton(
                    onClick = onNextChapter,
                    enabled = currentChapterIndex < totalChapters - 1,
                ) {
                    Text(
                        text = "下一章",
                        color = if (currentChapterIndex < totalChapters - 1) {
                            palette.text
                        } else {
                            palette.mutedText.copy(alpha = 0.4f)
                        },
                        fontSize = 13.sp,
                    )
                }
            }

            HorizontalDivider(color = palette.divider.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                BottomControlAction(
                    icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                    label = "目录",
                    palette = palette,
                    onClick = onOpenToc,
                )
                BottomControlAction(
                    icon = Icons.Rounded.Search,
                    label = "全文搜索",
                    palette = palette,
                    onClick = onOpenSearch,
                )
                BottomControlAction(
                    icon = Icons.Rounded.Bookmarks,
                    label = "书签",
                    palette = palette,
                    onClick = onOpenBookmarks,
                )
                BottomControlAction(
                    icon = Icons.Rounded.Settings,
                    label = "设置",
                    palette = palette,
                    onClick = onOpenSettings,
                )
            }
        }
    }
}

@Composable
private fun BottomControlAction(
    icon: ImageVector,
    label: String,
    palette: ReaderThemePalette,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = palette.text,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            color = palette.mutedText,
            fontSize = 11.sp,
        )
    }
}

private sealed interface TocEntry {
    data class VolumeSection(
        val volumeKey: String,
        val volumeTitle: String,
        val items: List<DisplayChapterTocItem>,
        val firstChapterIndex: Int,
        val containsCurrentChapter: Boolean,
    ) : TocEntry

    data class ChapterEntry(
        val item: DisplayChapterTocItem,
    ) : TocEntry
}

private sealed interface TocLazyRow {
    val key: String

    data class VolumeHeaderRow(
        val section: TocEntry.VolumeSection,
        val isCollapsed: Boolean,
    ) : TocLazyRow {
        override val key: String = section.volumeKey
    }

    data class ChapterRow(
        val item: DisplayChapterTocItem,
        val indentedUnderVolume: Boolean,
    ) : TocLazyRow {
        override val key: String = "ch_${item.chapter.index}"
    }
}

@Composable
private fun TocBottomSheet(
    chapters: List<DisplayChapterTocItem>,
    currentChapterIndex: Int,
    isTxtBook: Boolean,
    chineseConverter: ChineseConverter,
    onDismiss: () -> Unit,
    onSelectChapter: (Int) -> Unit,
    onJumpToVolume: (Int) -> Unit,
    onOpenReparseDialog: () -> Unit,
) {
    BackHandler(onBack = onDismiss)

    var filterText by remember { mutableStateOf("") }
    var reverseOrder by remember { mutableStateOf(false) }
    var collapsedVolumeKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingLocateCurrent by remember { mutableStateOf(false) }

    val hasVolumes = remember(chapters) {
        chapters.any { !it.displayVolumeTitle.isNullOrBlank() }
    }
    val isFiltering = filterText.isNotBlank()

    val filteredChapters = remember(chapters, filterText) {
        if (filterText.isBlank()) {
            chapters
        } else {
            val rawNeedle = filterText.trim().lowercase()
            val simpNeedle = chineseConverter.toSimplified(rawNeedle).lowercase()
            chapters.filter { item ->
                val titleLower = item.displayTitle.lowercase()
                val volLower = item.displayVolumeTitle?.lowercase().orEmpty()
                titleLower.contains(rawNeedle) ||
                    chineseConverter.toSimplified(titleLower).contains(simpNeedle) ||
                    volLower.contains(rawNeedle) ||
                    chineseConverter.toSimplified(volLower).contains(simpNeedle)
            }
        }
    }

    val sections = remember(filteredChapters, currentChapterIndex, reverseOrder) {
        val entries = mutableListOf<TocEntry>()
        val volumeOccurrences = mutableMapOf<String, Int>()
        var i = 0
        while (i < filteredChapters.size) {
            val volTitle = filteredChapters[i].displayVolumeTitle?.takeIf { it.isNotBlank() }
            if (volTitle == null) {
                entries.add(TocEntry.ChapterEntry(filteredChapters[i]))
                i++
            } else {
                val groupItems = mutableListOf<DisplayChapterTocItem>()
                while (i < filteredChapters.size &&
                    filteredChapters[i].displayVolumeTitle?.takeIf { it.isNotBlank() } == volTitle
                ) {
                    groupItems.add(filteredChapters[i])
                    i++
                }
                val occ = volumeOccurrences.getOrDefault(volTitle, 0)
                volumeOccurrences[volTitle] = occ + 1
                val firstChapterIdx = groupItems.first().chapter.index
                val containsCurrent = groupItems.any { it.chapter.index == currentChapterIndex }
                entries.add(
                    TocEntry.VolumeSection(
                        volumeKey = "vol_${occ}_$volTitle",
                        volumeTitle = volTitle,
                        items = if (reverseOrder) groupItems.asReversed() else groupItems,
                        firstChapterIndex = firstChapterIdx,
                        containsCurrentChapter = containsCurrent,
                    ),
                )
            }
        }
        if (reverseOrder) entries.asReversed() else entries
    }

    val allVolumeKeys = remember(sections) {
        sections.filterIsInstance<TocEntry.VolumeSection>().map { it.volumeKey }.toSet()
    }
    val allCollapsed = allVolumeKeys.isNotEmpty() && allVolumeKeys.all { it in collapsedVolumeKeys }

    val visibleRows = remember(sections, collapsedVolumeKeys, isFiltering) {
        buildList {
            for (entry in sections) {
                when (entry) {
                    is TocEntry.VolumeSection -> {
                        val isCollapsed = !isFiltering && entry.volumeKey in collapsedVolumeKeys
                        add(TocLazyRow.VolumeHeaderRow(entry, isCollapsed))
                        if (!isCollapsed) {
                            entry.items.forEach { item ->
                                add(TocLazyRow.ChapterRow(item, indentedUnderVolume = true))
                            }
                        }
                    }
                    is TocEntry.ChapterEntry -> {
                        add(TocLazyRow.ChapterRow(entry.item, indentedUnderVolume = false))
                    }
                }
            }
        }
    }

    val tocListState = rememberLazyListState()

    LaunchedEffect(Unit) {
        val pos = visibleRows.indexOfFirst {
            it is TocLazyRow.ChapterRow && it.item.chapter.index == currentChapterIndex
        }
        if (pos >= 0) {
            tocListState.scrollToItem(maxOf(0, pos - 3))
        }
    }

    LaunchedEffect(pendingLocateCurrent, visibleRows) {
        if (pendingLocateCurrent) {
            val pos = visibleRows.indexOfFirst {
                it is TocLazyRow.ChapterRow && it.item.chapter.index == currentChapterIndex
            }
            if (pos >= 0) {
                tocListState.animateScrollToItem(maxOf(0, pos - 3))
            }
            pendingLocateCurrent = false
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // Full-screen TOC Top Bar (no pull-to-dismiss gesture)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "关闭目录",
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "目录",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = "共 ${chapters.size} 章",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (hasVolumes) {
                    TextButton(
                        onClick = {
                            collapsedVolumeKeys = if (allCollapsed) {
                                emptySet()
                            } else {
                                allVolumeKeys
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(
                            imageVector = if (allCollapsed) Icons.Rounded.UnfoldMore else Icons.Rounded.UnfoldLess,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (allCollapsed) "全部展开" else "全部收起",
                            fontSize = 12.sp,
                        )
                    }
                }
                IconButton(
                    onClick = {
                        val currentVolKey = sections
                            .filterIsInstance<TocEntry.VolumeSection>()
                            .firstOrNull { it.containsCurrentChapter }
                            ?.volumeKey
                        if (currentVolKey != null && currentVolKey in collapsedVolumeKeys) {
                            collapsedVolumeKeys = collapsedVolumeKeys - currentVolKey
                        }
                        pendingLocateCurrent = true
                    },
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = "定位当前章")
                }
                IconButton(onClick = { reverseOrder = !reverseOrder }) {
                    Icon(Icons.Rounded.SwapVert, contentDescription = "倒序/正序")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = filterText,
                    onValueChange = { filterText = it },
                    placeholder = { Text("筛选章节或卷名…") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (filterText.isNotEmpty()) {
                            IconButton(onClick = { filterText = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "清除")
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onOpenReparseDialog,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Icon(
                        Icons.Rounded.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(if (isTxtBook) "重分" else "重解", fontSize = 12.sp)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            LazyColumn(
                state = tocListState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
            ) {
                items(
                    items = visibleRows,
                    key = { it.key },
                ) { row ->
                    when (row) {
                        is TocLazyRow.VolumeHeaderRow -> {
                            val section = row.section
                            Spacer(modifier = Modifier.height(6.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        collapsedVolumeKeys = if (section.volumeKey in collapsedVolumeKeys) {
                                            collapsedVolumeKeys - section.volumeKey
                                        } else {
                                            collapsedVolumeKeys + section.volumeKey
                                        }
                                    },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (section.containsCurrentChapter) {
                                        Box(
                                            modifier = Modifier
                                                .width(3.dp)
                                                .height(26.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(MaterialTheme.colorScheme.primary),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    Icon(
                                        imageVector = if (row.isCollapsed) {
                                            Icons.Rounded.ChevronRight
                                        } else {
                                            Icons.Rounded.ExpandMore
                                        },
                                        contentDescription = if (row.isCollapsed) "展开本卷" else "收起本卷",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = section.volumeTitle,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (section.containsCurrentChapter) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "共 ${section.items.size} 章",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            if (section.containsCurrentChapter) {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "· 当前卷",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                    }
                                    TextButton(
                                        onClick = { onJumpToVolume(section.firstChapterIndex) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = "跳至本卷",
                                            fontSize = 12.sp,
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                        }

                        is TocLazyRow.ChapterRow -> {
                            val item = row.item
                            val isCurrent = item.chapter.index == currentChapterIndex
                            val baseIndent = if (row.indentedUnderVolume) 12.dp else 0.dp
                            val depthIndent = (item.chapter.depth.coerceIn(0, 4) * 14).dp
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (isCurrent) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                        } else {
                                            Color.Transparent
                                        },
                                    )
                                    .clickable { onSelectChapter(item.chapter.index) }
                                    .padding(
                                        start = 12.dp + baseIndent + depthIndent,
                                        end = 12.dp,
                                        top = 11.dp,
                                        bottom = 11.dp,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = item.displayTitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (isCurrent) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "当前",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookmarksBottomSheet(
    bookmarks: List<Bookmark>,
    onDismiss: () -> Unit,
    onAddCurrentBookmark: () -> Unit,
    onSelectBookmark: (Bookmark) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dateFormat = remember { SimpleDateFormat("MM-dd HH:mm", Locale.CHINA) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "书签（${bookmarks.size}）",
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(onClick = onAddCurrentBookmark) {
                    Icon(
                        Icons.Rounded.BookmarkAdd,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("添加当前位置书签")
                }
            }
            Spacer(modifier = Modifier.height(6.dp))

            if (bookmarks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "暂无书签，点击右上角即可记录当前阅读位置",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = bookmarks,
                        key = { it.id },
                    ) { bookmark ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectBookmark(bookmark) },
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = bookmark.chapterTitle,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = dateFormat.format(Date(bookmark.createdAt)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = bookmark.excerpt,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { onDeleteBookmark(bookmark.id) }) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "删除书签",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSettingsBottomSheet(
    settings: com.moyue.reader.domain.model.ReaderSettings,
    bookOverride: Boolean?,
    onDismiss: () -> Unit,
    onSelectTheme: (ReaderTheme) -> Unit,
    onReadingModeChange: (ReadingMode) -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onLineHeightChange: (Float) -> Unit,
    onParagraphSpacingChange: (Float) -> Unit,
    onHorizontalPaddingChange: (Float) -> Unit,
    onFirstLineIndentChange: (Boolean) -> Unit,
    onGlobalSimplifiedChange: (Boolean) -> Unit,
    onCrossScriptSearchChange: (Boolean) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onBookOverrideChange: (Boolean?) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "阅读排版与偏好设置",
                style = MaterialTheme.typography.titleMedium,
            )

            // Theme Picker
            Text(
                text = "阅读主题",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                ReaderTheme.entries.forEach { theme ->
                    val p = ReaderThemePalette.forTheme(theme)
                    val selected = settings.theme == theme
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectTheme(theme) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(p.background)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else p.divider,
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = p.accent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = theme.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }

            // Reading Mode Picker
            Text(
                text = "阅读方式",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ReadingMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = ReadingMode.entries.size,
                        ),
                        selected = settings.readingMode == mode,
                        onClick = { onReadingModeChange(mode) },
                    ) {
                        Text(text = mode.displayName, fontSize = 13.sp)
                    }
                }
            }

            SettingSliderRow(
                label = "字号",
                valueLabel = "${settings.fontSizeSp.roundToInt()} sp",
                value = settings.fontSizeSp,
                range = 14f..30f,
                onValueChange = onFontSizeChange,
            )
            SettingSliderRow(
                label = "行距",
                valueLabel = String.format(Locale.US, "%.2f", settings.lineHeightMultiplier),
                value = settings.lineHeightMultiplier,
                range = 1.3f..2.2f,
                onValueChange = onLineHeightChange,
            )
            SettingSliderRow(
                label = "段距",
                valueLabel = "${settings.paragraphSpacingDp.roundToInt()} dp",
                value = settings.paragraphSpacingDp,
                range = 4f..24f,
                onValueChange = onParagraphSpacingChange,
            )
            SettingSliderRow(
                label = "页边距",
                valueLabel = "${settings.horizontalPaddingDp.roundToInt()} dp",
                value = settings.horizontalPaddingDp,
                range = 10f..36f,
                onValueChange = onHorizontalPaddingChange,
            )

            HorizontalDivider()

            // Per-book simplified selector
            Text(
                text = "本书繁转简",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val overrideOptions = listOf(
                null to "跟随全局",
                true to "本书开启",
                false to "本书关闭",
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                overrideOptions.forEachIndexed { index, (value, label) ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = overrideOptions.size,
                        ),
                        selected = bookOverride == value,
                        onClick = { onBookOverrideChange(value) },
                    ) {
                        Text(text = label, fontSize = 12.sp)
                    }
                }
            }

            SettingSwitchRow(
                title = "首行缩进（2字符）",
                checked = settings.firstLineIndent,
                onCheckedChange = onFirstLineIndentChange,
            )
            SettingSwitchRow(
                title = "繁转简（全局默认）",
                checked = settings.convertToSimplified,
                onCheckedChange = onGlobalSimplifiedChange,
            )
            SettingSwitchRow(
                title = "简繁通搜",
                checked = settings.crossScriptSearch,
                onCheckedChange = onCrossScriptSearchChange,
            )
            SettingSwitchRow(
                title = "阅读时保持屏幕常亮",
                checked = settings.keepScreenOn,
                onCheckedChange = onKeepScreenOnChange,
            )

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SettingSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.width(54.dp),
        )
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = valueLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(48.dp),
        )
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun ReparseTxtChaptersDialog(
    initialRegex: String,
    isReparsing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit,
) {
    var regexInput by remember { mutableStateOf(initialRegex) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val presets = remember {
        listOf(
            "智能默认（中英文章节 + 楔子/序/番外）" to "",
            "标准「第X章」" to """^第\s*[零一二三四五六七八九十百千万萬0-9壹貳參肆伍陸柒捌玖拾]+\s*章.*$""",
            "卷/回/节体" to """^第\s*[零一二三四五六七八九十百千万萬0-9]+\s*[回节節卷].*$""",
            "数字序号（1. 标题）" to """^\d{1,4}[\.、\s]+\S.*$""",
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("TXT 重分章节") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "选择预设规则或输入自定义正则表达式（留空使用智能默认引擎）：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                presets.forEach { (label, pattern) ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (regexInput == pattern) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            1.dp,
                            if (regexInput == pattern) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                regexInput = pattern
                                validationError = null
                            },
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }

                OutlinedTextField(
                    value = regexInput,
                    onValueChange = {
                        regexInput = it
                        validationError = null
                    },
                    label = { Text("自定义章节正则") },
                    placeholder = { Text("例如：^第.+章.*") },
                    singleLine = true,
                    isError = validationError != null,
                    supportingText = validationError?.let { msg -> { Text(msg) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                enabled = !isReparsing,
                onClick = {
                    val trimmed = regexInput.trim()
                    if (trimmed.isNotEmpty()) {
                        try {
                            Regex(trimmed)
                        } catch (e: PatternSyntaxException) {
                            validationError = "正则表达式语法有误"
                            return@Button
                        }
                    }
                    onConfirm(trimmed.ifEmpty { null })
                },
            ) {
                Text("开始重分")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

internal fun resolveTargetItemIndex(
    charOffset: Int,
    headerEndCharOffset: Int,
    bodyParagraphs: List<ParagraphItem>,
): Int {
    if (charOffset <= 0 || bodyParagraphs.isEmpty()) return 0
    if (headerEndCharOffset > 0 && charOffset <= headerEndCharOffset) return 0
    val idx = bodyParagraphs.indexOfFirst { it.endCharOffset >= charOffset }
    return if (idx >= 0) idx + 1 else bodyParagraphs.size
}

internal fun resolveStreamItemIndex(
    streamItems: List<ScrollStreamItem>,
    chapterIndex: Int,
    charOffset: Int,
    headerEndCharOffset: Int,
): Int {
    if (streamItems.isEmpty()) return 0
    val chapterStartIdx = streamItems.indexOfFirst { it.chapterIndex == chapterIndex }
    if (chapterStartIdx < 0) return 0
    if (charOffset <= 0 || (headerEndCharOffset > 0 && charOffset <= headerEndCharOffset)) {
        return chapterStartIdx
    }
    var lastChapterItemIdx = chapterStartIdx
    for (idx in (chapterStartIdx + 1) until streamItems.size) {
        val item = streamItems[idx]
        if (item.chapterIndex != chapterIndex) break
        lastChapterItemIdx = idx
        if (item.endCharOffset >= charOffset) {
            return idx
        }
    }
    return lastChapterItemIdx
}

internal fun buildHighlightedParagraph(
    text: String,
    firstLineIndent: Boolean,
    highlightKeyword: String?,
    crossScript: Boolean,
    chineseConverter: ChineseConverter,
    highlightBg: Color,
    highlightText: Color,
    isTextAlreadySimplified: Boolean = false,
): AnnotatedString {
    val prefix = if (firstLineIndent && !text.startsWith('\u3000')) "\u3000\u3000" else ""
    val fullText = prefix + text
    if (highlightKeyword.isNullOrBlank() || text.isEmpty()) {
        return AnnotatedString(fullText)
    }

    val ranges = findHighlightRanges(
        text = text,
        keyword = highlightKeyword,
        crossScript = crossScript,
        chineseConverter = chineseConverter,
        isTextAlreadySimplified = isTextAlreadySimplified,
    )
    if (ranges.isEmpty()) {
        return AnnotatedString(fullText)
    }

    return buildAnnotatedString {
        append(fullText)
        for (range in ranges) {
            val start = (prefix.length + range.first).coerceIn(0, fullText.length)
            val end = (prefix.length + range.last + 1).coerceIn(start, fullText.length)
            if (start < end) {
                addStyle(
                    style = SpanStyle(
                        background = highlightBg,
                        color = highlightText,
                        fontWeight = FontWeight.Bold,
                    ),
                    start = start,
                    end = end,
                )
            }
        }
    }
}

internal fun findHighlightRanges(
    text: String,
    keyword: String,
    crossScript: Boolean,
    chineseConverter: ChineseConverter,
    isTextAlreadySimplified: Boolean = false,
): List<IntRange> {
    val trimmed = keyword.trim()
    if (trimmed.isEmpty() || text.isEmpty()) return emptyList()

    val ranges = mutableListOf<IntRange>()

    fun collectMatches(haystack: String, needle: String, mapIndex: (Int) -> Int) {
        if (needle.isEmpty() || haystack.length < needle.length) return
        var from = 0
        while (from <= haystack.length - needle.length) {
            val found = haystack.indexOf(needle, from)
            if (found < 0) break
            val mappedStart = mapIndex(found).coerceIn(0, text.length)
            val mappedEnd = mapIndex(found + needle.length).coerceIn(mappedStart, text.length)
            if (mappedStart < mappedEnd) {
                ranges.add(mappedStart until mappedEnd)
            }
            from = found + needle.length
        }
    }

    // 1. Direct case-insensitive match
    val lowerText = text.lowercase()
    val lowerNeedle = trimmed.lowercase()
    collectMatches(lowerText, lowerNeedle) { it }

    // 2. Cross-script Simplified/Traditional match
    if (crossScript) {
        val simplifiedNeedle = chineseConverter.toSimplified(trimmed).lowercase()
        if (isTextAlreadySimplified) {
            if (simplifiedNeedle != lowerNeedle) {
                collectMatches(lowerText, simplifiedNeedle) { it }
            }
        } else {
            val simplifiedText = chineseConverter.toSimplified(text).lowercase()
            if (simplifiedText.length == text.length) {
                collectMatches(simplifiedText, simplifiedNeedle) { it }
            } else {
                // Build character-level offset mapping when OpenCC changes string length
                val simpOffsets = IntArray(text.length + 1)
                var acc = 0
                for (i in 0 until text.length) {
                    simpOffsets[i] = acc
                    acc += chineseConverter.toSimplified(text[i].toString()).length
                }
                simpOffsets[text.length] = acc

                val fullSimp = simplifiedText
                var from = 0
                while (from <= fullSimp.length - simplifiedNeedle.length) {
                    val found = fullSimp.indexOf(simplifiedNeedle, from)
                    if (found < 0) break
                    val startIdx = simpOffsets.indexOfFirst { it >= found }.let { if (it < 0) text.length else it }
                    val endIdx = simpOffsets.indexOfFirst { it >= found + simplifiedNeedle.length }
                        .let { if (it < 0) text.length else it }
                    if (startIdx < endIdx) {
                        ranges.add(startIdx until endIdx)
                    }
                    from = found + simplifiedNeedle.length
                }
            }
        }
    }

    return ranges
}
