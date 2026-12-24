package com.moyue.reader.ui.comic

import android.app.Activity
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moyue.reader.MainActivity
import com.moyue.reader.core.comic.DecodedComicPage
import com.moyue.reader.core.comic.LogicalComicPage
import com.moyue.reader.domain.model.ComicReadingMode
import com.moyue.reader.domain.model.ComicScaleType
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComicReaderScreen(
    viewModel: ComicReaderViewModel,
    onBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity
    val mainActivity = context as? MainActivity
    val density = LocalDensity.current
    val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    val coroutineScope = rememberCoroutineScope()

    var showOverlay by remember { mutableStateOf(false) }
    var showTocSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    val canvasColor = if (uiState.settings.comicDarkBackground) {
        Color(0xFF0E0E10)
    } else {
        MaterialTheme.colorScheme.background
    }
    val statusTextColor = if (uiState.settings.comicDarkBackground) {
        Color.White.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f)
    }

    // Keep screen on if user enabled it
    DisposableEffect(activity, uiState.settings.keepScreenOn) {
        if (uiState.settings.keepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Pager / Webtoon state
    val logicalCount = uiState.logicalPages.size
    val pagerState = rememberPagerState(
        initialPage = uiState.currentLogicalIndex.coerceIn(0, (logicalCount - 1).coerceAtLeast(0)),
        pageCount = { logicalCount },
    )
    val webtoonListState = rememberLazyListState(
        initialFirstVisibleItemIndex = uiState.currentLogicalIndex.coerceIn(0, (logicalCount - 1).coerceAtLeast(0)),
    )

    // Sync programmatic jumps (initial load, slider, TOC, mode switch)
    LaunchedEffect(uiState.jumpGeneration, uiState.readingMode, logicalCount) {
        if (logicalCount <= 0) return@LaunchedEffect
        val target = uiState.currentLogicalIndex.coerceIn(0, logicalCount - 1)
        if (uiState.readingMode == ComicReadingMode.WEBTOON) {
            webtoonListState.scrollToItem(target)
        } else if (pagerState.currentPage != target) {
            pagerState.scrollToPage(target)
        }
    }

    // Observe user paging in RTL / LTR
    LaunchedEffect(pagerState, uiState.readingMode, logicalCount) {
        if (uiState.readingMode == ComicReadingMode.WEBTOON || logicalCount <= 0) return@LaunchedEffect
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { settled ->
                viewModel.onLogicalPageChanged(settled, screenWidthPx)
            }
    }

    // Observe user scrolling in Webtoon
    LaunchedEffect(webtoonListState, uiState.readingMode, logicalCount) {
        if (uiState.readingMode != ComicReadingMode.WEBTOON || logicalCount <= 0) return@LaunchedEffect
        snapshotFlow { webtoonListState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { idx ->
                viewModel.onLogicalPageChanged(idx, screenWidthPx)
            }
    }

    fun stepPage(delta: Int) {
        if (logicalCount <= 0) return
        val next = (uiState.currentLogicalIndex + delta).coerceIn(0, logicalCount - 1)
        if (next == uiState.currentLogicalIndex) return
        coroutineScope.launch {
            if (uiState.readingMode == ComicReadingMode.WEBTOON) {
                webtoonListState.animateScrollToItem(next)
                viewModel.onLogicalPageChanged(next, screenWidthPx)
            } else {
                pagerState.animateScrollToPage(next)
            }
        }
    }

    // Hardware volume key paging
    DisposableEffect(mainActivity, uiState.settings.comicVolumeKeyPaging, logicalCount, uiState.currentLogicalIndex) {
        if (mainActivity != null && uiState.settings.comicVolumeKeyPaging) {
            mainActivity.volumeKeyHandler = { keyCode ->
                when (keyCode) {
                    KeyEvent.KEYCODE_VOLUME_DOWN -> {
                        stepPage(+1)
                        true
                    }
                    KeyEvent.KEYCODE_VOLUME_UP -> {
                        stepPage(-1)
                        true
                    }
                    else -> false
                }
            }
        } else {
            mainActivity?.volumeKeyHandler = null
        }
        onDispose {
            mainActivity?.volumeKeyHandler = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasColor),
    ) {
        when {
            uiState.isLoading -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "正在加载漫画…",
                        color = statusTextColor,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            uiState.errorMessage != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = uiState.errorMessage ?: "无法打开漫画",
                        color = statusTextColor,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = onBack) {
                        Text("返回书架")
                    }
                }
            }

            logicalCount > 0 -> {
                if (uiState.readingMode == ComicReadingMode.WEBTOON) {
                    WebtoonComicViewer(
                        logicalPages = uiState.logicalPages,
                        listState = webtoonListState,
                        screenWidthPx = screenWidthPx,
                        autoTrimMargins = uiState.settings.comicAutoTrimMargins,
                        decodePage = { lp ->
                            viewModel.decodeLogicalPage(
                                logicalPage = lp,
                                targetWidthPx = screenWidthPx,
                                enableVerticalTiling = true,
                            )
                        },
                        onToggleOverlay = { showOverlay = !showOverlay },
                    )
                } else {
                    val isRtl = uiState.readingMode == ComicReadingMode.RTL
                    HorizontalPager(
                        state = pagerState,
                        reverseLayout = isRtl,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxSize(),
                    ) { pageIdx ->
                        val logicalPage = uiState.logicalPages[pageIdx]
                        ZoomableComicPageItem(
                            logicalPage = logicalPage,
                            screenWidthPx = screenWidthPx,
                            scaleType = uiState.settings.comicScaleType,
                            autoTrimMargins = uiState.settings.comicAutoTrimMargins,
                            isRtl = isRtl,
                            decodePage = { lp ->
                                viewModel.decodeLogicalPage(
                                    logicalPage = lp,
                                    targetWidthPx = screenWidthPx,
                                    enableVerticalTiling = false,
                                )
                            },
                            onTapPrev = { stepPage(-1) },
                            onTapNext = { stepPage(+1) },
                            onTapCenter = { showOverlay = !showOverlay },
                        )
                    }
                }

                // Subtle always-visible mini footer when HUD is hidden
                if (!showOverlay) {
                    val currentPhys = uiState.currentPhysicalPageIndex + 1
                    val totalPhys = uiState.totalPhysicalPages.coerceAtLeast(1)
                    val percent = (currentPhys * 100 / totalPhys).coerceIn(0, 100)
                    val secTitle = uiState.currentSection?.title.orEmpty()
                    Surface(
                        color = Color.Black.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(topStart = 8.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding(),
                    ) {
                        Text(
                            text = if (uiState.sections.size > 1 && secTitle.isNotEmpty()) {
                                "$secTitle · $currentPhys/$totalPhys ($percent%)"
                            } else {
                                "$currentPhys / $totalPhys · $percent%"
                            },
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        // Top HUD Overlay
        AnimatedVisibility(
            visible = showOverlay,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Surface(
                color = Color(0xE6141417),
                contentColor = Color.White,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回书架",
                            tint = Color.White,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = uiState.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val secTitle = uiState.currentSection?.title
                        if (!secTitle.isNullOrBlank() && uiState.sections.size > 1) {
                            Text(
                                text = secTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Surface(
                        color = Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.clickable { viewModel.cycleReadingMode() },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SwapHoriz,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = uiState.readingMode.shortLabel,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(onClick = { showTocSheet = true }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.List,
                            contentDescription = "目录",
                            tint = Color.White,
                        )
                    }
                    IconButton(onClick = { showSettingsSheet = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "漫画设置",
                            tint = Color.White,
                        )
                    }
                }
            }
        }

        // Bottom HUD Overlay
        AnimatedVisibility(
            visible = showOverlay && logicalCount > 0,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val isRtl = uiState.readingMode == ComicReadingMode.RTL
            val currentPhys = uiState.currentPhysicalPageIndex + 1
            val totalPhys = uiState.totalPhysicalPages.coerceAtLeast(1)
            val percent = (currentPhys * 100 / totalPhys).coerceIn(0, 100)

            Surface(
                color = Color(0xE6141417),
                contentColor = Color.White,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "第 $currentPhys / $totalPhys 页 · $percent%",
                            color = Color.White.copy(alpha = 0.9f),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            QuickTogglePill(
                                label = "切白边",
                                active = uiState.settings.comicAutoTrimMargins,
                                icon = Icons.Rounded.Crop,
                                onClick = {
                                    viewModel.setAutoTrimMargins(!uiState.settings.comicAutoTrimMargins)
                                },
                            )
                            if (uiState.readingMode != ComicReadingMode.WEBTOON) {
                                QuickTogglePill(
                                    label = "双页拆分",
                                    active = uiState.settings.comicSplitSpreads,
                                    icon = Icons.Rounded.AutoAwesomeMosaic,
                                    onClick = {
                                        viewModel.setSplitSpreads(!uiState.settings.comicSplitSpreads)
                                    },
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    val sliderLayoutDir = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                    CompositionLocalProvider(LocalLayoutDirection provides sliderLayoutDir) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (uiState.sections.size > 1) {
                                TextButton(onClick = { viewModel.jumpToAdjacentSection(-1) }) {
                                    Text("上一话", color = Color.White)
                                }
                            }
                            Slider(
                                value = uiState.currentLogicalIndex.toFloat(),
                                onValueChange = { value ->
                                    viewModel.jumpToLogicalIndex(value.toInt())
                                },
                                valueRange = 0f..(logicalCount - 1).coerceAtLeast(1).toFloat(),
                                modifier = Modifier.weight(1f),
                            )
                            if (uiState.sections.size > 1) {
                                TextButton(onClick = { viewModel.jumpToAdjacentSection(+1) }) {
                                    Text("下一话", color = Color.White)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // TOC / Chapters Bottom Sheet
    if (showTocSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTocSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
            ) {
                Text(
                    text = "漫画目录（共 ${uiState.sections.size} 段 · ${uiState.totalPhysicalPages} 页）",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
                HorizontalDivider()
                val activeSecIdx = uiState.currentSection?.index ?: 0
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp),
                    contentPadding = PaddingValues(vertical = 6.dp),
                ) {
                    itemsIndexed(uiState.sections) { _, section ->
                        val isCurrent = section.index == activeSecIdx
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = section.title,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            supportingContent = {
                                Text("第 ${section.startPageIndex + 1} – ${section.startPageIndex + section.pageCount} 页（共 ${section.pageCount} 页）")
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable {
                                showTocSheet = false
                                viewModel.jumpToSection(section)
                            },
                        )
                    }
                }
            }
        }
    }

    // Comic Settings Bottom Sheet
    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "漫画阅读设置",
                    style = MaterialTheme.typography.titleMedium,
                )
                HorizontalDivider()

                Text(
                    text = "阅读方向",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ComicReadingMode.entries.forEach { mode ->
                        FilterChip(
                            selected = uiState.readingMode == mode,
                            onClick = { viewModel.setReadingMode(mode) },
                            label = { Text(mode.displayName) },
                        )
                    }
                }

                if (uiState.readingMode != ComicReadingMode.WEBTOON) {
                    Text(
                        text = "画面适应方式",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ComicScaleType.entries.forEach { st ->
                            FilterChip(
                                selected = uiState.settings.comicScaleType == st,
                                onClick = { viewModel.setScaleType(st) },
                                label = { Text(st.displayName) },
                            )
                        }
                    }
                }

                HorizontalDivider()

                SettingsSwitchRow(
                    title = "自动切白边",
                    subtitle = "智能裁掉扫描漫画四周多余留白，提升手机屏占比",
                    checked = uiState.settings.comicAutoTrimMargins,
                    onCheckedChange = viewModel::setAutoTrimMargins,
                )
                SettingsSwitchRow(
                    title = "智能双页拆分",
                    subtitle = "检测到横版跨页图时按中线拆成两页（跟随右翻/左翻顺序）",
                    checked = uiState.settings.comicSplitSpreads,
                    onCheckedChange = viewModel::setSplitSpreads,
                )
                SettingsSwitchRow(
                    title = "音量键翻页",
                    subtitle = "按音量下键下一页，音量上键上一页",
                    checked = uiState.settings.comicVolumeKeyPaging,
                    onCheckedChange = viewModel::setVolumeKeyPaging,
                )
                SettingsSwitchRow(
                    title = "纯黑漫画背景",
                    subtitle = "关闭时跟随阅读器浅色背景",
                    checked = uiState.settings.comicDarkBackground,
                    onCheckedChange = viewModel::setDarkBackground,
                )
                SettingsSwitchRow(
                    title = "阅读时保持屏幕常亮",
                    subtitle = "防止阅读长页漫画时自动息屏",
                    checked = uiState.settings.keepScreenOn,
                    onCheckedChange = viewModel::setKeepScreenOn,
                )
            }
        }
    }
}

@Composable
private fun ZoomableComicPageItem(
    logicalPage: LogicalComicPage,
    screenWidthPx: Int,
    scaleType: ComicScaleType,
    autoTrimMargins: Boolean,
    isRtl: Boolean,
    decodePage: suspend (LogicalComicPage) -> DecodedComicPage,
    onTapPrev: () -> Unit,
    onTapNext: () -> Unit,
    onTapCenter: () -> Unit,
) {
    val pageState by produceState<Result<DecodedComicPage>?>(
        initialValue = null,
        key1 = logicalPage.logicalIndex,
        key2 = logicalPage.slice,
        key3 = autoTrimMargins,
    ) {
        value = runCatching { decodePage(logicalPage) }
    }

    var scale by remember(logicalPage.logicalIndex, logicalPage.slice) { mutableFloatStateOf(1f) }
    var offset by remember(logicalPage.logicalIndex, logicalPage.slice) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    fun clampOffset(raw: Offset, currentScale: Float): Offset {
        if (currentScale <= 1f || containerSize.width <= 0 || containerSize.height <= 0) {
            return Offset.Zero
        }
        val maxX = (containerSize.width * (currentScale - 1f)) / 2f
        val maxY = (containerSize.height * (currentScale - 1f)) / 2f
        return Offset(
            x = raw.x.coerceIn(-maxX, maxX),
            y = raw.y.coerceIn(-maxY, maxY),
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(logicalPage.logicalIndex, isRtl) {
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            val newScale = 2.5f
                            val centerX = containerSize.width / 2f
                            val centerY = containerSize.height / 2f
                            val targetOffset = Offset(
                                x = (centerX - tapOffset.x) * (newScale - 1f),
                                y = (centerY - tapOffset.y) * (newScale - 1f),
                            )
                            scale = newScale
                            offset = clampOffset(targetOffset, newScale)
                        }
                    },
                    onTap = { tapOffset ->
                        if (scale > 1.05f) {
                            onTapCenter()
                        } else {
                            val w = containerSize.width.coerceAtLeast(1).toFloat()
                            val ratio = tapOffset.x / w
                            when {
                                ratio < 0.28f -> if (isRtl) onTapNext() else onTapPrev()
                                ratio > 0.72f -> if (isRtl) onTapPrev() else onTapNext()
                                else -> onTapCenter()
                            }
                        }
                    },
                )
            }
            .pointerInput(logicalPage.logicalIndex) {
                // Conflict-free zoom + pan gesture:
                // - Multi-touch always zooms & pans
                // - Single-finger drag only consumes when zoomed in AND not hitting the horizontal boundary,
                //   so HorizontalPager seamlessly takes over page turns!
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        if (pressedCount >= 2 || abs(zoomChange - 1f) > 0.005f) {
                            val newScale = (scale * zoomChange).coerceIn(1f, 4f)
                            val newOffset = if (newScale > 1f) {
                                clampOffset(offset + panChange, newScale)
                            } else {
                                Offset.Zero
                            }
                            scale = newScale
                            offset = newOffset
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (scale > 1.02f && panChange != Offset.Zero) {
                            val maxX = (containerSize.width * (scale - 1f)) / 2f
                            val atLeftEdge = offset.x >= maxX - 2f && panChange.x > 0f
                            val atRightEdge = offset.x <= -maxX + 2f && panChange.x < 0f
                            val mostlyHorizontal = abs(panChange.x) > abs(panChange.y) * 1.2f

                            if (!(mostlyHorizontal && (atLeftEdge || atRightEdge))) {
                                offset = clampOffset(offset + panChange, scale)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        when (val result = pageState) {
            null -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.5.dp,
                )
            }
            else -> {
                val decoded = result.getOrNull()
                if (decoded == null || decoded.tiles.isEmpty()) {
                    Text(
                        text = result.exceptionOrNull()?.message ?: "页面加载失败",
                        color = Color.White.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    val bmp = decoded.tiles.first()
                    if (!bmp.isRecycled) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = logicalPage.pageEntry.displayName,
                            contentScale = when (scaleType) {
                                ComicScaleType.FIT_SCREEN -> ContentScale.Fit
                                ComicScaleType.FIT_WIDTH -> ContentScale.FillWidth
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offset.x
                                    translationY = offset.y
                                },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WebtoonComicViewer(
    logicalPages: List<LogicalComicPage>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    screenWidthPx: Int,
    autoTrimMargins: Boolean,
    decodePage: suspend (LogicalComicPage) -> DecodedComicPage,
    onToggleOverlay: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var containerWidth by remember { mutableFloatStateOf(1f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerWidth = it.width.coerceAtLeast(1).toFloat() }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offsetX = 0f
                        } else {
                            scale = 2.0f
                        }
                    },
                    onTap = { onToggleOverlay() },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        if (pressedCount >= 2 || abs(zoomChange - 1f) > 0.005f) {
                            val newScale = (scale * zoomChange).coerceIn(1f, 3f)
                            scale = newScale
                            val maxX = (containerWidth * (newScale - 1f)) / 2f
                            offsetX = if (newScale > 1f) (offsetX + panChange.x).coerceIn(-maxX, maxX) else 0f
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (scale > 1.02f && abs(panChange.x) > abs(panChange.y)) {
                            val maxX = (containerWidth * (scale - 1f)) / 2f
                            offsetX = (offsetX + panChange.x).coerceIn(-maxX, maxX)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offsetX
                },
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            itemsIndexed(
                items = logicalPages,
                key = { _, item -> "${item.physicalPageIndex}_${item.slice.name}" },
            ) { _, logicalPage ->
                WebtoonPageStrip(
                    logicalPage = logicalPage,
                    autoTrimMargins = autoTrimMargins,
                    decodePage = decodePage,
                )
            }
        }
    }
}

@Composable
private fun WebtoonPageStrip(
    logicalPage: LogicalComicPage,
    autoTrimMargins: Boolean,
    decodePage: suspend (LogicalComicPage) -> DecodedComicPage,
) {
    val pageState by produceState<Result<DecodedComicPage>?>(
        initialValue = null,
        key1 = logicalPage.logicalIndex,
        key2 = autoTrimMargins,
    ) {
        value = runCatching { decodePage(logicalPage) }
    }

    when (val result = pageState) {
        null -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp,
                )
            }
        }
        else -> {
            val decoded = result.getOrNull()
            if (decoded == null || decoded.tiles.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = result.exceptionOrNull()?.message ?: "页面加载失败",
                        color = Color.White.copy(alpha = 0.65f),
                    )
                }
            } else {
                Column(modifier = Modifier.fillMaxWidth()) {
                    decoded.tiles.forEach { tileBmp ->
                        if (!tileBmp.isRecycled && tileBmp.width > 0 && tileBmp.height > 0) {
                            val ratio = tileBmp.width.toFloat() / tileBmp.height.toFloat()
                            Image(
                                bitmap = tileBmp.asImageBitmap(),
                                contentDescription = logicalPage.pageEntry.displayName,
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(ratio.coerceAtLeast(0.05f)),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickTogglePill(
    label: String,
    active: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Surface(
        color = if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.14f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}
