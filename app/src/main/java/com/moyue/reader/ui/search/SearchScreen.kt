package com.moyue.reader.ui.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moyue.reader.domain.model.SearchHistory
import com.moyue.reader.domain.model.SearchMatch
import com.moyue.reader.domain.model.SearchSortMode
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onBack: () -> Unit,
    onMatchClick: (chapterIndex: Int, charOffset: Int, keyword: String) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        if (!uiState.hasSearched && uiState.keyword.isEmpty()) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    val submitSearch: () -> Unit = {
        keyboardController?.hide()
        viewModel.executeSearch()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            SearchTopBar(
                bookTitle = uiState.bookTitle,
                keyword = uiState.keyword,
                focusRequester = focusRequester,
                onBack = onBack,
                onKeywordChange = viewModel::updateKeyword,
                onClearKeyword = { viewModel.updateKeyword("") },
                onSubmitSearch = submitSearch,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            DualModeSortSwitcher(
                selectedMode = uiState.sortMode,
                hasReadingProgress = uiState.hasReadingProgress,
                onSelectMode = { mode ->
                    keyboardController?.hide()
                    viewModel.selectSortMode(mode)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )

            SearchOptionsRow(
                crossScriptMatch = uiState.crossScriptMatch,
                hasReadingProgress = uiState.hasReadingProgress,
                includeAfterCurrent = uiState.includeAfterCurrent,
                onToggleCrossScript = viewModel::toggleCrossScript,
                onToggleIncludeAfterCurrent = viewModel::toggleIncludeAfterCurrent,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )

            if (uiState.searchState.isSearching) {
                ScanningProgressBanner(
                    scannedChapters = uiState.searchState.scannedChapters,
                    totalChapters = uiState.searchState.totalChapters,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }

            when {
                !uiState.hasSearched || uiState.keyword.isBlank() -> {
                    SearchIdleAndHistorySection(
                        history = uiState.searchHistory,
                        hasReadingProgress = uiState.hasReadingProgress,
                        onHistoryClick = { historyKeyword ->
                            keyboardController?.hide()
                            viewModel.executeSearch(historyKeyword)
                        },
                        onDeleteHistoryItem = viewModel::deleteHistoryItem,
                        onClearHistory = viewModel::clearHistory,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                else -> {
                    val searchState = uiState.searchState
                    val listState = rememberLazyListState()
                    val coroutineScope = rememberCoroutineScope()
                    var listViewportHeightPx by remember { mutableIntStateOf(0) }
                    var lastCenteredGeneration by remember { mutableLongStateOf(-1L) }

                    val beforeMatches = remember(searchState.matches) {
                        searchState.matches.filter { it.isBeforeOrAtCurrent }
                    }
                    val afterMatches = remember(searchState.matches) {
                        searchState.matches.filter { !it.isBeforeOrAtCurrent }
                    }

                    val scrollToAnchor: suspend () -> Unit = {
                        when (uiState.sortMode) {
                            SearchSortMode.FIRST_OCCURRENCE -> {
                                listState.scrollToItem(0, 0)
                            }
                            SearchSortMode.MOST_RECENT -> {
                                if (uiState.hasReadingProgress) {
                                    // Item layout in MOST_RECENT with progress:
                                    // [0 .. beforeMatches.lastIndex] -> beforeMatches (ascending book order)
                                    // [beforeMatches.size] -> current position anchor divider
                                    // [beforeMatches.size + 1 ..] -> afterMatches (ascending book order)
                                    val targetIndex = if (beforeMatches.isNotEmpty()) {
                                        beforeMatches.lastIndex
                                    } else {
                                        0
                                    }
                                    val centerOffset = if (listViewportHeightPx > 0 && beforeMatches.isNotEmpty()) {
                                        -(listViewportHeightPx * 0.36f).roundToInt()
                                    } else {
                                        0
                                    }
                                    listState.scrollToItem(targetIndex, centerOffset)
                                } else if (searchState.matches.isNotEmpty()) {
                                    val targetIndex = searchState.matches.lastIndex
                                    val centerOffset = if (listViewportHeightPx > 0) {
                                        -(listViewportHeightPx * 0.36f).roundToInt()
                                    } else {
                                        0
                                    }
                                    listState.scrollToItem(targetIndex, centerOffset)
                                }
                            }
                        }
                    }

                    LaunchedEffect(
                        uiState.searchGeneration,
                        uiState.sortMode,
                        searchState.isSearching,
                        searchState.matches.size,
                        listViewportHeightPx,
                    ) {
                        val readyToPosition = !searchState.isSearching &&
                            searchState.matches.isNotEmpty() &&
                            (uiState.sortMode == SearchSortMode.FIRST_OCCURRENCE || listViewportHeightPx > 0)
                        if (readyToPosition && lastCenteredGeneration != uiState.searchGeneration) {
                            lastCenteredGeneration = uiState.searchGeneration
                            scrollToAnchor()
                        }
                    }

                    val showSummary = !searchState.isSearching || searchState.matches.isNotEmpty()
                    if (showSummary) {
                        SearchSummaryBar(
                            totalMatches = searchState.matches.size,
                            beforeCurrentCount = searchState.beforeCurrentCount,
                            afterCurrentCount = searchState.afterCurrentCount,
                            hasReadingProgress = uiState.hasReadingProgress,
                            includeAfterCurrent = uiState.includeAfterCurrent,
                            truncated = searchState.truncated,
                            showJumpToNearest = uiState.sortMode == SearchSortMode.MOST_RECENT &&
                                !searchState.isSearching &&
                                searchState.matches.isNotEmpty(),
                            onJumpToNearest = {
                                coroutineScope.launch { scrollToAnchor() }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }

                    if (!searchState.isSearching && searchState.matches.isEmpty()) {
                        EmptySearchResultsState(
                            keyword = uiState.keyword.trim(),
                            crossScriptMatch = uiState.crossScriptMatch,
                            hasReadingProgress = uiState.hasReadingProgress,
                            includeAfterCurrent = uiState.includeAfterCurrent,
                            onEnableCrossScript = viewModel::toggleCrossScript,
                            onEnableAfterCurrent = viewModel::toggleIncludeAfterCurrent,
                        )
                    } else {
                        SearchResultsList(
                            matches = searchState.matches,
                            beforeMatches = beforeMatches,
                            afterMatches = afterMatches,
                            sortMode = uiState.sortMode,
                            hasReadingProgress = uiState.hasReadingProgress,
                            includeAfterCurrent = uiState.includeAfterCurrent,
                            listState = listState,
                            onViewportHeightChanged = { heightPx ->
                                if (heightPx > 0 && heightPx != listViewportHeightPx) {
                                    listViewportHeightPx = heightPx
                                }
                            },
                            onMatchClick = { match ->
                                keyboardController?.hide()
                                onMatchClick(
                                    match.chapterIndex,
                                    match.charOffsetInChapter,
                                    uiState.keyword.trim(),
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchTopBar(
    bookTitle: String,
    keyword: String,
    focusRequester: FocusRequester,
    onBack: () -> Unit,
    onKeywordChange: (String) -> Unit,
    onClearKeyword: () -> Unit,
    onSubmitSearch: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 6.dp, bottom = 4.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                    )
                }

                OutlinedTextField(
                    value = keyword,
                    onValueChange = onKeywordChange,
                    placeholder = {
                        Text(
                            text = if (bookTitle.isNotBlank()) "在《$bookTitle》中搜索…" else "输入关键词全文搜索…",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    trailingIcon = {
                        if (keyword.isNotEmpty()) {
                            IconButton(onClick = onClearKeyword) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "清除关键词",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    textStyle = MaterialTheme.typography.bodyLarge,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmitSearch() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester),
                )

                Spacer(modifier = Modifier.width(6.dp))

                TextButton(
                    onClick = onSubmitSearch,
                    enabled = keyword.isNotBlank(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "搜索",
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun DualModeSortSwitcher(
    selectedMode: SearchSortMode,
    hasReadingProgress: Boolean,
    onSelectMode: (SearchSortMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SortModeCard(
            title = "首次出现排序",
            subtitle = "书籍正序 · 从头查看",
            icon = Icons.Rounded.FormatListNumbered,
            selected = selectedMode == SearchSortMode.FIRST_OCCURRENCE,
            onClick = { onSelectMode(SearchSortMode.FIRST_OCCURRENCE) },
            modifier = Modifier.weight(1f),
        )
        SortModeCard(
            title = "最近出现排序",
            subtitle = if (hasReadingProgress) "书籍正序 · 最近居中" else "书籍正序 · 定位末章",
            icon = Icons.Rounded.Schedule,
            selected = selectedMode == SearchSortMode.MOST_RECENT,
            onClick = { onSelectMode(SearchSortMode.MOST_RECENT) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SortModeCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val subColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 14.sp,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = 11.sp,
                    color = subColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "已选中",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchOptionsRow(
    crossScriptMatch: Boolean,
    hasReadingProgress: Boolean,
    includeAfterCurrent: Boolean,
    onToggleCrossScript: () -> Unit,
    onToggleIncludeAfterCurrent: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FilterChip(
            selected = crossScriptMatch,
            onClick = onToggleCrossScript,
            label = { Text("简繁通搜") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Translate,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                selectedLeadingIconColor = MaterialTheme.colorScheme.secondary,
            ),
        )

        if (hasReadingProgress) {
            FilterChip(
                selected = !includeAfterCurrent,
                onClick = onToggleIncludeAfterCurrent,
                label = {
                    Text(if (includeAfterCurrent) "包含后续未读" else "仅看已读位置前")
                },
                leadingIcon = {
                    Icon(
                        imageVector = if (includeAfterCurrent) Icons.Rounded.Visibility else Icons.Rounded.Shield,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.secondary,
                ),
            )
        }
    }
}

@Composable
private fun ScanningProgressBanner(
    scannedChapters: Int,
    totalChapters: Int,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (totalChapters > 0) {
            val progress = (scannedChapters.toFloat() / totalChapters.toFloat()).coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
            )
            Text(
                text = "正在扫描 $scannedChapters / $totalChapters 章...",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
            )
            Text(
                text = "正在扫描全书章节...",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SearchSummaryBar(
    totalMatches: Int,
    beforeCurrentCount: Int,
    afterCurrentCount: Int,
    hasReadingProgress: Boolean,
    includeAfterCurrent: Boolean,
    truncated: Boolean,
    showJumpToNearest: Boolean,
    onJumpToNearest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "共找到 $totalMatches 处",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (hasReadingProgress && totalMatches > 0) {
                    val breakdown = if (includeAfterCurrent) {
                        "已读位置前 $beforeCurrentCount 处 · 后续 $afterCurrentCount 处"
                    } else {
                        "已读位置前 $beforeCurrentCount 处 · 已开启防剧透"
                    }
                    Text(
                        text = breakdown,
                        style = MaterialTheme.typography.labelMedium,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showJumpToNearest) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(6.dp),
                        onClick = onJumpToNearest,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MyLocation,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = if (hasReadingProgress) "定位最近" else "定位末处",
                                style = MaterialTheme.typography.labelMedium,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }

                if (truncated) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = "结果已截断",
                            style = MaterialTheme.typography.labelMedium,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchIdleAndHistorySection(
    history: List<SearchHistory>,
    hasReadingProgress: Boolean,
    onHistoryClick: (String) -> Unit,
    onDeleteHistoryItem: (Long) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (history.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "搜索历史",
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 14.sp,
                    )
                }
                TextButton(
                    onClick = onClearHistory,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("清空历史", fontSize = 12.sp)
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                history.forEach { item ->
                    InputChip(
                        selected = false,
                        onClick = { onHistoryClick(item.keyword) },
                        label = {
                            Text(
                                text = item.keyword,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "删除此历史",
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { onDeleteHistoryItem(item.id) },
                            )
                        },
                    )
                }
            }
        }

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "双模式检索说明",
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 14.sp,
                )
                Text(
                    text = "• 首次出现排序：按书籍正序从第 1 章开始浏览，适合回溯人物或器物的最初登场。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (hasReadingProgress) {
                        "• 最近出现排序：同样保持书籍正序（前文在上、后文在下），自动居中定位到离当前阅读进度最近的一处。"
                    } else {
                        "• 最近出现排序：保持书籍正序，自动定位到全书最后一次出现的位置。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "• 简繁通搜：支持输入简体词直接命中繁体原书内容。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EmptySearchResultsState(
    keyword: String,
    crossScriptMatch: Boolean,
    hasReadingProgress: Boolean,
    includeAfterCurrent: Boolean,
    onEnableCrossScript: () -> Unit,
    onEnableAfterCurrent: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(44.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "未找到「$keyword」的相关内容",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "可尝试缩短关键词，或调整简繁与未读章节过滤条件",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!crossScriptMatch) {
            Spacer(modifier = Modifier.height(10.dp))
            TextButton(onClick = onEnableCrossScript) {
                Text("开启「简繁通搜」重试")
            }
        }
        if (hasReadingProgress && !includeAfterCurrent) {
            Spacer(modifier = Modifier.height(4.dp))
            TextButton(onClick = onEnableAfterCurrent) {
                Text("包含后续未读章节重试")
            }
        }
    }
}

@Composable
private fun SearchResultsList(
    matches: List<SearchMatch>,
    beforeMatches: List<SearchMatch>,
    afterMatches: List<SearchMatch>,
    sortMode: SearchSortMode,
    hasReadingProgress: Boolean,
    includeAfterCurrent: Boolean,
    listState: LazyListState,
    onViewportHeightChanged: (Int) -> Unit,
    onMatchClick: (SearchMatch) -> Unit,
) {
    val showAnchoredReadingPosition = sortMode == SearchSortMode.MOST_RECENT && hasReadingProgress

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size -> onViewportHeightChanged(size.height) },
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showAnchoredReadingPosition) {
            // 1. Earlier / read mentions in strict book forward order (earliest at top, nearest at bottom)
            if (beforeMatches.isNotEmpty()) {
                val nearestIdx = beforeMatches.lastIndex
                itemsIndexed(
                    items = beforeMatches,
                    key = { _, it -> "b_${it.chapterIndex}_${it.charOffsetInChapter}_${it.globalCharOffset}" },
                ) { idx, match ->
                    SearchMatchCard(
                        match = match,
                        hasReadingProgress = hasReadingProgress,
                        isNearestAnchor = idx == nearestIdx,
                        onClick = { onMatchClick(match) },
                    )
                }
            }

            // 2. Center anchor divider marking the user's current reading position
            if (beforeMatches.isNotEmpty() || afterMatches.isNotEmpty()) {
                item(key = "section_current_position_anchor") {
                    val anchorTitle = when {
                        includeAfterCurrent && afterMatches.isNotEmpty() ->
                            "当前阅读位置 · 以上为前文 / 以下为后文"
                        !includeAfterCurrent ->
                            "当前阅读位置（已隐藏后续未读）"
                        else ->
                            "当前阅读位置（后文暂无匹配）"
                    }
                    SearchSectionDivider(
                        title = anchorTitle,
                        isSpoilerSection = false,
                    )
                }
            }

            // 3. Upcoming mentions in strict book forward order (nearest upcoming right below divider)
            if (includeAfterCurrent && afterMatches.isNotEmpty()) {
                itemsIndexed(
                    items = afterMatches,
                    key = { _, it -> "a_${it.chapterIndex}_${it.charOffsetInChapter}_${it.globalCharOffset}" },
                ) { idx, match ->
                    SearchMatchCard(
                        match = match,
                        hasReadingProgress = hasReadingProgress,
                        isNearestAnchor = beforeMatches.isEmpty() && idx == 0,
                        onClick = { onMatchClick(match) },
                    )
                }
            }
        } else {
            val highlightLast = sortMode == SearchSortMode.MOST_RECENT && !hasReadingProgress && matches.isNotEmpty()
            itemsIndexed(
                items = matches,
                key = { _, it -> "${it.chapterIndex}_${it.charOffsetInChapter}_${it.globalCharOffset}" },
            ) { idx, match ->
                SearchMatchCard(
                    match = match,
                    hasReadingProgress = hasReadingProgress,
                    isNearestAnchor = highlightLast && idx == matches.lastIndex,
                    onClick = { onMatchClick(match) },
                )
            }
        }
    }
}

@Composable
private fun SearchSectionDivider(
    title: String,
    isSpoilerSection: Boolean,
) {
    val accentColor = if (isSpoilerSection) {
        MaterialTheme.colorScheme.tertiary
    } else {
        MaterialTheme.colorScheme.primary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(0.18f),
            color = accentColor.copy(alpha = 0.45f),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = accentColor,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = accentColor.copy(alpha = 0.45f),
        )
    }
}

@Composable
private fun SearchMatchCard(
    match: SearchMatch,
    hasReadingProgress: Boolean,
    isNearestAnchor: Boolean = false,
    onClick: () -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val highlightBg = if (isDark) {
        Color(0xFF7A5900).copy(alpha = 0.78f)
    } else {
        Color(0xFFFFD54F).copy(alpha = 0.55f)
    }
    val highlightTextColor = if (isDark) {
        Color(0xFFFFE082)
    } else {
        Color(0xFF1F1D1A)
    }

    val badgeInfo = remember(match, hasReadingProgress, isNearestAnchor) {
        val base = resolveDistanceBadge(match, hasReadingProgress)
        if (isNearestAnchor) {
            base.copy(
                label = "${base.label} · 最近",
                tone = BadgeTone.CURRENT,
            )
        } else {
            base
        }
    }

    val highlightedSnippet = remember(match.snippet, match.matchStartInSnippet, match.matchEndInSnippet, isDark) {
        buildHighlightedSnippet(
            snippet = match.snippet,
            matchStart = match.matchStartInSnippet,
            matchEnd = match.matchEndInSnippet,
            highlightBg = highlightBg,
            highlightTextColor = highlightTextColor,
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isNearestAnchor) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        border = BorderStroke(
            width = if (isNearestAnchor) 1.5.dp else 1.dp,
            color = if (isNearestAnchor) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = match.chapterTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = when (badgeInfo.tone) {
                        BadgeTone.CURRENT -> MaterialTheme.colorScheme.primaryContainer
                        BadgeTone.PRIOR -> MaterialTheme.colorScheme.secondaryContainer
                        BadgeTone.SPOILER -> MaterialTheme.colorScheme.tertiaryContainer
                        BadgeTone.NEUTRAL -> MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = badgeInfo.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontSize = 11.sp,
                        color = when (badgeInfo.tone) {
                            BadgeTone.CURRENT -> MaterialTheme.colorScheme.onPrimaryContainer
                            BadgeTone.PRIOR -> MaterialTheme.colorScheme.onSecondaryContainer
                            BadgeTone.SPOILER -> MaterialTheme.colorScheme.onTertiaryContainer
                            BadgeTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }

            Text(
                text = highlightedSnippet,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 22.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private enum class BadgeTone {
    CURRENT,
    PRIOR,
    SPOILER,
    NEUTRAL,
}

private data class DistanceBadgeInfo(
    val label: String,
    val tone: BadgeTone,
)

private fun resolveDistanceBadge(
    match: SearchMatch,
    hasReadingProgress: Boolean,
): DistanceBadgeInfo {
    if (!hasReadingProgress) {
        return DistanceBadgeInfo(
            label = "第 ${match.chapterIndex + 1} 章",
            tone = BadgeTone.NEUTRAL,
        )
    }
    val delta = match.chapterDeltaFromCurrent
    return when {
        delta == 0 && match.isBeforeOrAtCurrent -> DistanceBadgeInfo(
            label = "当前章",
            tone = BadgeTone.CURRENT,
        )
        delta == 0 -> DistanceBadgeInfo(
            label = "当前章 · 后文",
            tone = BadgeTone.SPOILER,
        )
        delta < 0 -> DistanceBadgeInfo(
            label = "前 ${-delta} 章",
            tone = BadgeTone.PRIOR,
        )
        else -> DistanceBadgeInfo(
            label = "后 $delta 章 · 未读",
            tone = BadgeTone.SPOILER,
        )
    }
}

private fun buildHighlightedSnippet(
    snippet: String,
    matchStart: Int,
    matchEnd: Int,
    highlightBg: Color,
    highlightTextColor: Color,
): AnnotatedString {
    if (snippet.isEmpty()) return AnnotatedString("")
    val safeStart = matchStart.coerceIn(0, snippet.length)
    val safeEnd = matchEnd.coerceIn(safeStart, snippet.length)
    if (safeStart >= safeEnd) return AnnotatedString(snippet)

    return buildAnnotatedString {
        append(snippet)
        addStyle(
            style = SpanStyle(
                background = highlightBg,
                color = highlightTextColor,
                fontWeight = FontWeight.Bold,
            ),
            start = safeStart,
            end = safeEnd,
        )
    }
}
