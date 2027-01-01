package com.moyue.reader.ui.bookshelf

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FolderDelete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.BookCollection
import com.moyue.reader.domain.model.BookFormat
import com.moyue.reader.domain.model.BookshelfLayoutMode
import com.moyue.reader.domain.model.BookshelfTab

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelfScreen(
    viewModel: BookshelfViewModel,
    onOpenBook: (Book) -> Unit,
    onEditTxtBook: (Book) -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val keyboardController = LocalSoftwareKeyboardController.current

    var showOverflowMenu by remember { mutableStateOf(false) }
    var showCollectionOverflowMenu by remember { mutableStateOf(false) }
    var showComicImportSheet by remember { mutableStateOf(false) }
    var showNovelActionSheet by remember { mutableStateOf(false) }
    var showCreateTxtDialog by remember { mutableStateOf(false) }

    var bookPendingDeletion by remember { mutableStateOf<Book?>(null) }
    var bookForEditMetadata by remember { mutableStateOf<Book?>(null) }
    var bookForActionSheet by remember { mutableStateOf<BookshelfBookItem?>(null) }
    var collectionForActionSheet by remember { mutableStateOf<BookshelfEntry.CollectionFolder?>(null) }
    var bookForMoveToCollection by remember { mutableStateOf<BookshelfBookItem?>(null) }
    var collectionForMove by remember { mutableStateOf<BookCollection?>(null) }

    var showCreateCollectionDialog by remember { mutableStateOf(false) }
    var createCollectionInitialBookId by remember { mutableStateOf<String?>(null) }
    var createCollectionParentId by remember { mutableStateOf<String?>(null) }
    var collectionPendingRename by remember { mutableStateOf<BookCollection?>(null) }
    var collectionPendingDissolve by remember { mutableStateOf<BookCollection?>(null) }
    var collectionForAddBooks by remember { mutableStateOf<BookCollection?>(null) }

    BackHandler(enabled = uiState.isSearchActive) {
        viewModel.toggleSearchActive(false)
    }
    BackHandler(enabled = !uiState.isSearchActive && uiState.activeCollection != null) {
        viewModel.navigateUpCollection()
    }

    val activeCollection = uiState.activeCollection
    val isGridMode = uiState.layoutMode == BookshelfLayoutMode.GRID
    val isComicTab = uiState.activeTab == BookshelfTab.COMIC

    val openMultipleDocumentsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importBookUris(uris, activeCollection?.id)
        }
    }

    val openComicFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.importComicFolderUri(treeUri, activeCollection?.id)
        }
    }

    val openNovelFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.importNovelFolderUri(treeUri, activeCollection?.id)
        }
    }

    val launchNovelFilePicker = {
        openMultipleDocumentsLauncher.launch(
            arrayOf(
                "text/plain",
                "application/epub+zip",
                "application/octet-stream",
                "*/*",
            ),
        )
    }

    val launchComicFilePicker = {
        openMultipleDocumentsLauncher.launch(
            arrayOf(
                "application/zip",
                "application/x-cbz",
                "application/vnd.comicbook+zip",
                "application/pdf",
                "application/epub+zip",
                "application/x-7z-compressed",
                "application/x-rar-compressed",
                "application/x-cbr",
                "application/octet-stream",
                "*/*",
            ),
        )
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (activeCollection == null && !uiState.isSearchActive) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 2.dp,
                ) {
                    NavigationBarItem(
                        selected = uiState.activeTab == BookshelfTab.NOVEL,
                        onClick = { viewModel.selectTab(BookshelfTab.NOVEL) },
                        icon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                                contentDescription = "小说书架",
                            )
                        },
                        label = {
                            Text(
                                text = if (uiState.novelCount > 0) "小说 (${uiState.novelCount})" else "小说",
                            )
                        },
                    )
                    NavigationBarItem(
                        selected = uiState.activeTab == BookshelfTab.COMIC,
                        onClick = { viewModel.selectTab(BookshelfTab.COMIC) },
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.CollectionsBookmark,
                                contentDescription = "漫画书架",
                            )
                        },
                        label = {
                            Text(
                                text = if (uiState.comicCount > 0) "漫画 (${uiState.comicCount})" else "漫画",
                            )
                        },
                    )
                }
            }
        },
        topBar = {
            when {
                uiState.isSearchActive -> {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                        ),
                        title = {
                            OutlinedTextField(
                                value = uiState.searchQuery,
                                onValueChange = viewModel::updateSearchQuery,
                                placeholder = { Text("搜索书名或作者…") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = { keyboardController?.hide() },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                trailingIcon = {
                                    if (uiState.searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                            Icon(Icons.Rounded.Close, contentDescription = "清除")
                                        }
                                    }
                                },
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = { viewModel.toggleSearchActive(false) }) {
                                Icon(Icons.Rounded.Close, contentDescription = "退出搜索")
                            }
                        },
                    )
                }

                activeCollection != null -> {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                        ),
                        navigationIcon = {
                            IconButton(onClick = viewModel::navigateUpCollection) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "返回上一级",
                                )
                            }
                        },
                        title = {
                            Column {
                                Text(
                                    text = uiState.activeCollectionDisplayName,
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val subtitle = if (uiState.activeCollectionSubCollectionCount > 0) {
                                    "${uiState.activeCollectionSubCollectionCount} 个子书集 · 共 ${uiState.activeCollectionTotalBookCount} 本"
                                } else {
                                    "共 ${uiState.activeCollectionTotalBookCount} 本"
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        actions = {
                            IconButton(onClick = {
                                createCollectionInitialBookId = null
                                createCollectionParentId = activeCollection.id
                                showCreateCollectionDialog = true
                            }) {
                                Icon(
                                    imageVector = Icons.Rounded.CreateNewFolder,
                                    contentDescription = "新建子书集",
                                )
                            }
                            IconButton(onClick = viewModel::toggleLayoutMode) {
                                Icon(
                                    imageVector = if (isGridMode) {
                                        Icons.AutoMirrored.Rounded.ViewList
                                    } else {
                                        Icons.Rounded.GridView
                                    },
                                    contentDescription = if (isGridMode) "切换列表视图" else "切换封面视图",
                                )
                            }
                            Box {
                                IconButton(onClick = { showCollectionOverflowMenu = true }) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "书集选项",
                                    )
                                }
                                DropdownMenu(
                                    expanded = showCollectionOverflowMenu,
                                    onDismissRequest = { showCollectionOverflowMenu = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("添加已有书籍") },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.Add, contentDescription = null)
                                        },
                                        onClick = {
                                            showCollectionOverflowMenu = false
                                            collectionForAddBooks = activeCollection
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("新建子书集") },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.CreateNewFolder, contentDescription = null)
                                        },
                                        onClick = {
                                            showCollectionOverflowMenu = false
                                            createCollectionInitialBookId = null
                                            createCollectionParentId = activeCollection.id
                                            showCreateCollectionDialog = true
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("批量导入到此书集") },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.LibraryAdd, contentDescription = null)
                                        },
                                        onClick = {
                                            showCollectionOverflowMenu = false
                                            if (isComicTab) {
                                                showComicImportSheet = true
                                            } else {
                                                showNovelActionSheet = true
                                            }
                                        },
                                    )
                                    HorizontalDivider()
                                    SortMenuItems(
                                        currentMode = uiState.sortMode,
                                        onSelect = { mode ->
                                            showCollectionOverflowMenu = false
                                            viewModel.setSortMode(mode)
                                        },
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("移动到其他书集") },
                                        leadingIcon = {
                                            Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = null)
                                        },
                                        onClick = {
                                            showCollectionOverflowMenu = false
                                            collectionForMove = activeCollection
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("重命名书集") },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.Edit, contentDescription = null)
                                        },
                                        onClick = {
                                            showCollectionOverflowMenu = false
                                            collectionPendingRename = activeCollection
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                "解散书集",
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Rounded.FolderDelete,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                            )
                                        },
                                        onClick = {
                                            showCollectionOverflowMenu = false
                                            collectionPendingDissolve = activeCollection
                                        },
                                    )
                                }
                            }
                        },
                    )
                }

                else -> {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                        ),
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "墨",
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp,
                                            fontFamily = FontFamily.Serif,
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = if (isComicTab) "墨阅 · 漫画" else "墨阅",
                                    style = MaterialTheme.typography.titleLarge,
                                )
                            }
                        },
                        actions = {
                            IconButton(onClick = { viewModel.toggleSearchActive(true) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = "搜索书架",
                                )
                            }
                            IconButton(onClick = viewModel::toggleLayoutMode) {
                                Icon(
                                    imageVector = if (isGridMode) {
                                        Icons.AutoMirrored.Rounded.ViewList
                                    } else {
                                        Icons.Rounded.GridView
                                    },
                                    contentDescription = if (isGridMode) "切换列表视图" else "切换封面视图",
                                )
                            }
                            Box {
                                IconButton(onClick = { showOverflowMenu = true }) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "更多选项",
                                    )
                                }
                                DropdownMenu(
                                    expanded = showOverflowMenu,
                                    onDismissRequest = { showOverflowMenu = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("新建书集") },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.CreateNewFolder, contentDescription = null)
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            createCollectionInitialBookId = null
                                            createCollectionParentId = null
                                            showCreateCollectionDialog = true
                                        },
                                    )
                                    HorizontalDivider()
                                    SortMenuItems(
                                        currentMode = uiState.sortMode,
                                        onSelect = { mode ->
                                            showOverflowMenu = false
                                            viewModel.setSortMode(mode)
                                        },
                                    )
                                    HorizontalDivider()
                                    if (isComicTab) {
                                        DropdownMenuItem(
                                            text = { Text("导入漫画文件（支持多选）") },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null)
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                launchComicFilePicker()
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("导入图片文件夹（支持多层书集）") },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                openComicFolderLauncher.launch(null)
                                            },
                                        )
                                    } else {
                                        DropdownMenuItem(
                                            text = { Text("导入 TXT / EPUB（支持多选）") },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.LibraryAdd, contentDescription = null)
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                launchNovelFilePicker()
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("批量导入小说文件夹") },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                openNovelFolderLauncher.launch(null)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("新建 TXT 书籍") },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.EditNote, contentDescription = null)
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                showCreateTxtDialog = true
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("导入内置示例书") },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.AutoStories, contentDescription = null)
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                viewModel.importSampleBooks()
                                            },
                                        )
                                    }
                                }
                            }
                        },
                    )
                }
            }
        },
        floatingActionButton = {
            if (!uiState.isSearchActive && (activeCollection != null || uiState.totalBookCount > 0 || uiState.collections.isNotEmpty())) {
                ExtendedFloatingActionButton(
                    onClick = {
                        if (isComicTab) {
                            showComicImportSheet = true
                        } else {
                            showNovelActionSheet = true
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    text = {
                        Text(
                            when {
                                activeCollection != null -> "导入到此书集"
                                isComicTab -> "导入漫画"
                                else -> "导入 / 新建"
                            },
                        )
                    },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val isSearching = uiState.searchQuery.isNotBlank()

            when {
                isSearching -> {
                    if (uiState.searchResults.isEmpty()) {
                        EmptySearchResultsState(onClear = { viewModel.updateSearchQuery("") })
                    } else {
                        BooksFlatContent(
                            books = uiState.searchResults,
                            isGridMode = isGridMode,
                            summaryLabel = "共找到 ${uiState.searchResults.size} 本匹配书籍",
                            collectionDisplayNames = uiState.collectionPathLabels,
                            onOpenBook = onOpenBook,
                            onBookLongPress = { bookForActionSheet = it },
                            onEditMetadata = { bookForEditMetadata = it },
                            onEditTxtBook = onEditTxtBook,
                            onMoveToCollection = { bookForMoveToCollection = it },
                            onRequestDelete = { bookPendingDeletion = it },
                        )
                    }
                }

                activeCollection != null -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        CollectionBreadcrumbBar(
                            breadcrumbs = uiState.collectionBreadcrumbs,
                            collectionDisplayNames = uiState.collectionDisplayNames,
                            onRootClick = viewModel::closeCollection,
                            onCrumbClick = { viewModel.openCollection(it.id) },
                        )
                        if (uiState.activeCollectionEntries.isEmpty()) {
                            EmptyCollectionState(
                                collectionName = uiState.activeCollectionDisplayName,
                                onAddBooks = { collectionForAddBooks = activeCollection },
                                onCreateSubCollection = {
                                    createCollectionInitialBookId = null
                                    createCollectionParentId = activeCollection.id
                                    showCreateCollectionDialog = true
                                },
                                onImportHere = {
                                    if (isComicTab) {
                                        showComicImportSheet = true
                                    } else {
                                        showNovelActionSheet = true
                                    }
                                },
                            )
                        } else {
                            val summaryText = buildString {
                                append(uiState.sortMode.label)
                                if (uiState.activeCollectionSubCollectionCount > 0) {
                                    append(" · ${uiState.activeCollectionSubCollectionCount} 个子书集")
                                }
                                append(" · 共 ${uiState.activeCollectionTotalBookCount} 本")
                            }
                            ShelfEntriesContent(
                                entries = uiState.activeCollectionEntries,
                                summaryText = summaryText,
                                isGridMode = isGridMode,
                                onOpenBook = onOpenBook,
                                onBookLongPress = { bookForActionSheet = it },
                                onEditMetadata = { bookForEditMetadata = it },
                                onEditTxtBook = onEditTxtBook,
                                onMoveToCollection = { bookForMoveToCollection = it },
                                onRequestDeleteBook = { bookPendingDeletion = it },
                                onOpenCollection = { viewModel.openCollection(it.id) },
                                onCollectionLongPress = { collectionForActionSheet = it },
                                onAddBooksToCollection = { collectionForAddBooks = it },
                                onCreateSubCollection = { parent ->
                                    createCollectionInitialBookId = null
                                    createCollectionParentId = parent.id
                                    showCreateCollectionDialog = true
                                },
                                onMoveCollection = { collectionForMove = it },
                                onRenameCollection = { collectionPendingRename = it },
                                onDissolveCollection = { collectionPendingDissolve = it },
                            )
                        }
                    }
                }

                uiState.totalBookCount == 0 && uiState.collections.isEmpty() -> {
                    if (isComicTab) {
                        EmptyComicShelfState(
                            onImportComicFile = launchComicFilePicker,
                            onImportComicFolder = { openComicFolderLauncher.launch(null) },
                        )
                    } else {
                        EmptyBookshelfState(
                            onImportLocal = launchNovelFilePicker,
                            onImportNovelFolder = { openNovelFolderLauncher.launch(null) },
                            onCreateTxt = { showCreateTxtDialog = true },
                            onImportSamples = viewModel::importSampleBooks,
                        )
                    }
                }

                else -> {
                    val summaryText = if (isComicTab) {
                        "${uiState.sortMode.label} · 共 ${uiState.totalBookCount} 部漫画"
                    } else {
                        "${uiState.sortMode.label} · 共 ${uiState.totalBookCount} 本藏书"
                    }
                    ShelfEntriesContent(
                        entries = uiState.shelfEntries,
                        summaryText = summaryText,
                        isGridMode = isGridMode,
                        onOpenBook = onOpenBook,
                        onBookLongPress = { bookForActionSheet = it },
                        onEditMetadata = { bookForEditMetadata = it },
                        onEditTxtBook = onEditTxtBook,
                        onMoveToCollection = { bookForMoveToCollection = it },
                        onRequestDeleteBook = { bookPendingDeletion = it },
                        onOpenCollection = { viewModel.openCollection(it.id) },
                        onCollectionLongPress = { collectionForActionSheet = it },
                        onAddBooksToCollection = { collectionForAddBooks = it },
                        onCreateSubCollection = { parent ->
                            createCollectionInitialBookId = null
                            createCollectionParentId = parent.id
                            showCreateCollectionDialog = true
                        },
                        onMoveCollection = { collectionForMove = it },
                        onRenameCollection = { collectionPendingRename = it },
                        onDissolveCollection = { collectionPendingDissolve = it },
                    )
                }
            }
        }
    }

    if (uiState.isImporting) {
        val progress = uiState.importProgress
        Dialog(onDismissRequest = {}) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.8.dp,
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = progress.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (progress.totalCount > 0) {
                        val fraction = (progress.completedCount.toFloat() / progress.totalCount.toFloat())
                            .coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = progress.detail.ifBlank { "处理中…" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "${progress.completedCount} / ${progress.totalCount}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else if (progress.detail.isNotBlank()) {
                        Text(
                            text = progress.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    bookForActionSheet?.let { targetItem ->
        BookActionsBottomSheet(
            item = targetItem,
            onDismiss = { bookForActionSheet = null },
            onOpen = { onOpenBook(targetItem.book) },
            onEditMetadata = { bookForEditMetadata = targetItem.book },
            onEditTxt = if (targetItem.book.format == BookFormat.TXT) {
                { onEditTxtBook(targetItem.book) }
            } else {
                null
            },
            onMoveToCollection = { bookForMoveToCollection = targetItem },
            onRequestDelete = { bookPendingDeletion = targetItem.book },
        )
    }

    bookForEditMetadata?.let { targetBook ->
        EditBookMetadataDialog(
            book = targetBook,
            onDismiss = { bookForEditMetadata = null },
            onConfirm = { newTitle, newAuthor ->
                bookForEditMetadata = null
                viewModel.updateBookMetadata(targetBook.id, newTitle, newAuthor)
            },
        )
    }

    if (showNovelActionSheet) {
        ModalBottomSheet(
            onDismissRequest = { showNovelActionSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
            ) {
                Text(
                    text = if (activeCollection != null) {
                        "导入到「${uiState.activeCollectionDisplayName}」"
                    } else {
                        "导入或新建小说"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("导入本地 TXT / EPUB（支持多选）") },
                    supportingContent = { Text("可单选或长按批量多选电子书，支持智能分章与插图") },
                    leadingContent = { Icon(Icons.Rounded.LibraryAdd, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        showNovelActionSheet = false
                        launchNovelFilePicker()
                    },
                )
                ListItem(
                    headlineContent = { Text("批量导入小说文件夹") },
                    supportingContent = { Text("递归扫描目录中的 TXT / EPUB，自动按文件夹创建多层书集") },
                    leadingContent = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        showNovelActionSheet = false
                        openNovelFolderLauncher.launch(null)
                    },
                )
                if (activeCollection == null) {
                    ListItem(
                        headlineContent = { Text("新建 TXT 书籍") },
                        supportingContent = { Text("在墨阅内直接创建并编辑本地 TXT 文档") },
                        leadingContent = { Icon(Icons.Rounded.EditNote, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable {
                            showNovelActionSheet = false
                            showCreateTxtDialog = true
                        },
                    )
                }
            }
        }
    }

    if (showCreateTxtDialog) {
        CreateTxtBookDialog(
            onDismiss = { showCreateTxtDialog = false },
            onCreate = { title, author, chapterTitle, body, openEditor ->
                showCreateTxtDialog = false
                viewModel.createTxtBook(
                    title = title,
                    author = author,
                    initialChapterTitle = chapterTitle,
                    initialBody = body,
                    onCreated = { created ->
                        if (openEditor) {
                            onEditTxtBook(created)
                        }
                    },
                )
            },
        )
    }

    collectionForActionSheet?.let { targetFolder ->
        CollectionActionsBottomSheet(
            folder = targetFolder,
            onDismiss = { collectionForActionSheet = null },
            onOpen = { viewModel.openCollection(targetFolder.collection.id) },
            onAddBooks = { collectionForAddBooks = targetFolder.collection },
            onCreateSubCollection = {
                createCollectionInitialBookId = null
                createCollectionParentId = targetFolder.collection.id
                showCreateCollectionDialog = true
            },
            onMoveCollection = { collectionForMove = targetFolder.collection },
            onRename = { collectionPendingRename = targetFolder.collection },
            onDissolve = { collectionPendingDissolve = targetFolder.collection },
        )
    }

    bookForMoveToCollection?.let { targetItem ->
        MoveToCollectionDialog(
            book = targetItem.book,
            bookDisplayTitle = targetItem.displayTitle,
            collectionOptions = uiState.collectionHierarchyOptions,
            onDismiss = { bookForMoveToCollection = null },
            onSelectCollection = { targetCollectionId ->
                viewModel.moveBookToCollection(targetItem.book.id, targetCollectionId)
                bookForMoveToCollection = null
            },
            onCreateNewCollectionAndMove = {
                bookForMoveToCollection = null
                createCollectionInitialBookId = targetItem.book.id
                createCollectionParentId = activeCollection?.id
                showCreateCollectionDialog = true
            },
        )
    }

    collectionForMove?.let { targetCollection ->
        val displayName = uiState.collectionDisplayNames[targetCollection.id] ?: targetCollection.name
        val forbidden = uiState.collectionDescendantIds[targetCollection.id].orEmpty() + targetCollection.id
        MoveCollectionDialog(
            collection = targetCollection,
            collectionDisplayName = displayName,
            collectionOptions = uiState.collectionHierarchyOptions,
            forbiddenTargetIds = forbidden,
            onDismiss = { collectionForMove = null },
            onSelectParent = { newParentId ->
                collectionForMove = null
                viewModel.moveCollectionToParent(targetCollection.id, newParentId)
            },
        )
    }

    if (showCreateCollectionDialog) {
        val dialogTitle = when {
            createCollectionInitialBookId != null -> "新建书集并移入"
            createCollectionParentId != null -> "新建子书集"
            else -> "新建书集"
        }
        CreateOrRenameCollectionDialog(
            title = dialogTitle,
            confirmLabel = "创建",
            initialName = "",
            onDismiss = {
                showCreateCollectionDialog = false
                createCollectionInitialBookId = null
                createCollectionParentId = null
            },
            onConfirm = { newName ->
                val initialBookId = createCollectionInitialBookId
                val parentId = createCollectionParentId
                showCreateCollectionDialog = false
                createCollectionInitialBookId = null
                createCollectionParentId = null
                viewModel.createCollection(
                    name = newName,
                    initialBookId = initialBookId,
                    parentId = parentId,
                )
            },
        )
    }

    collectionPendingRename?.let { target ->
        CreateOrRenameCollectionDialog(
            title = "重命名书集",
            confirmLabel = "保存",
            initialName = target.name,
            onDismiss = { collectionPendingRename = null },
            onConfirm = { newName ->
                collectionPendingRename = null
                viewModel.renameCollection(target.id, newName)
            },
        )
    }

    collectionForAddBooks?.let { targetCollection ->
        val displayName = uiState.collectionDisplayNames[targetCollection.id] ?: targetCollection.name
        AddBooksToCollectionDialog(
            collectionDisplayName = displayName,
            ungroupedBooks = uiState.ungroupedBooks,
            onDismiss = { collectionForAddBooks = null },
            onConfirmAdd = { selectedIds ->
                collectionForAddBooks = null
                viewModel.addBooksToCollection(targetCollection.id, selectedIds)
            },
        )
    }

    collectionPendingDissolve?.let { target ->
        val displayName = uiState.collectionDisplayNames[target.id] ?: target.name
        val hasParent = target.parentId != null && uiState.collections.any { it.id == target.parentId }
        ConfirmDissolveCollectionDialog(
            collectionDisplayName = displayName,
            hasParent = hasParent,
            onDismiss = { collectionPendingDissolve = null },
            onConfirmDissolve = {
                collectionPendingDissolve = null
                viewModel.deleteCollection(target.id)
            },
        )
    }

    if (showComicImportSheet) {
        ModalBottomSheet(
            onDismissRequest = { showComicImportSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
            ) {
                Text(
                    text = if (activeCollection != null) {
                        "导入漫画到「${uiState.activeCollectionDisplayName}」"
                    } else {
                        "导入本地漫画"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("导入漫画文件（支持批量多选）") },
                    supportingContent = { Text("可单选或长按批量多选 CBZ / ZIP / PDF / 图包 EPUB / 7Z / RAR") },
                    leadingContent = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        showComicImportSheet = false
                        launchComicFilePicker()
                    },
                )
                ListItem(
                    headlineContent = { Text("导入本地图片文件夹（支持多层书集）") },
                    supportingContent = { Text("单个散图文件夹导入为漫画；大文件夹自动按层级创建书集，最小文件夹作为一本漫画") },
                    leadingContent = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        showComicImportSheet = false
                        openComicFolderLauncher.launch(null)
                    },
                )
            }
        }
    }

    bookPendingDeletion?.let { target ->
        AlertDialog(
            onDismissRequest = { bookPendingDeletion = null },
            title = { Text(if (target.isComic) "移除漫画" else "删除书籍") },
            text = {
                Text(
                    if (target.isComic && !target.sourceUri.isNullOrBlank()) {
                        "确定要从书架移除《${target.title}》吗？仅清除墨阅内的阅读进度和缓存，不会删除手机原文件。"
                    } else {
                        "确定要从书架中删除《${target.title}》吗？本地缓存正文、书签和搜索记录也会一并清除。"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteBook(target)
                        bookPendingDeletion = null
                    },
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { bookPendingDeletion = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun SortMenuItems(
    currentMode: BookshelfSortMode,
    onSelect: (BookshelfSortMode) -> Unit,
) {
    BookshelfSortMode.entries.forEach { mode ->
        DropdownMenuItem(
            text = { Text("排序：${mode.label}") },
            leadingIcon = {
                Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null)
            },
            trailingIcon = {
                if (currentMode == mode) {
                    Icon(Icons.Rounded.Check, contentDescription = null)
                }
            },
            onClick = { onSelect(mode) },
        )
    }
}

@Composable
private fun CollectionBreadcrumbBar(
    breadcrumbs: List<BookCollection>,
    collectionDisplayNames: Map<String, String>,
    onRootClick: () -> Unit,
    onCrumbClick: (BookCollection) -> Unit,
) {
    val scrollState = rememberScrollState()
    LaunchedEffect(breadcrumbs.size) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onRootClick),
        ) {
            Text(
                text = "主书架",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        breadcrumbs.forEachIndexed { idx, col ->
            val isLast = idx == breadcrumbs.lastIndex
            val label = collectionDisplayNames[col.id] ?: col.name
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .size(16.dp),
            )
            Surface(
                color = if (isLast) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !isLast) { onCrumbClick(col) },
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isLast) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

@Composable
private fun ShelfEntriesContent(
    entries: List<BookshelfEntry>,
    summaryText: String,
    isGridMode: Boolean,
    onOpenBook: (Book) -> Unit,
    onBookLongPress: (BookshelfBookItem) -> Unit,
    onEditMetadata: (Book) -> Unit,
    onEditTxtBook: (Book) -> Unit,
    onMoveToCollection: (BookshelfBookItem) -> Unit,
    onRequestDeleteBook: (Book) -> Unit,
    onOpenCollection: (BookCollection) -> Unit,
    onCollectionLongPress: (BookshelfEntry.CollectionFolder) -> Unit,
    onAddBooksToCollection: (BookCollection) -> Unit,
    onCreateSubCollection: (BookCollection) -> Unit,
    onMoveCollection: (BookCollection) -> Unit,
    onRenameCollection: (BookCollection) -> Unit,
    onDissolveCollection: (BookCollection) -> Unit,
) {
    if (isGridMode) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 92.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item(
                key = "shelf_summary",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                ShelfSummaryHeader(summaryText = summaryText)
            }

            items(
                items = entries,
                key = { it.key },
            ) { entry ->
                when (entry) {
                    is BookshelfEntry.CollectionFolder -> {
                        CollectionGridTile(
                            folder = entry,
                            onOpen = { onOpenCollection(entry.collection) },
                            onLongPress = { onCollectionLongPress(entry) },
                        )
                    }
                    is BookshelfEntry.SingleBook -> {
                        BookGridTile(
                            item = entry.item,
                            onOpen = { onOpenBook(entry.item.book) },
                            onLongPress = { onBookLongPress(entry.item) },
                        )
                    }
                }
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "shelf_summary") {
                ShelfSummaryHeader(summaryText = summaryText)
            }

            items(
                items = entries,
                key = { it.key },
            ) { entry ->
                when (entry) {
                    is BookshelfEntry.CollectionFolder -> {
                        BookshelfCollectionListCard(
                            folder = entry,
                            onOpen = { onOpenCollection(entry.collection) },
                            onAddBooks = { onAddBooksToCollection(entry.collection) },
                            onCreateSubCollection = { onCreateSubCollection(entry.collection) },
                            onMoveCollection = { onMoveCollection(entry.collection) },
                            onRename = { onRenameCollection(entry.collection) },
                            onDissolve = { onDissolveCollection(entry.collection) },
                        )
                    }
                    is BookshelfEntry.SingleBook -> {
                        BookshelfBookCard(
                            item = entry.item,
                            onOpen = { onOpenBook(entry.item.book) },
                            onEditMetadata = { onEditMetadata(entry.item.book) },
                            onEditTxt = if (entry.item.book.format == BookFormat.TXT) {
                                { onEditTxtBook(entry.item.book) }
                            } else {
                                null
                            },
                            onMoveToCollection = { onMoveToCollection(entry.item) },
                            onRequestDelete = { onRequestDeleteBook(entry.item.book) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BooksFlatContent(
    books: List<BookshelfBookItem>,
    isGridMode: Boolean,
    summaryLabel: String,
    collectionDisplayNames: Map<String, String>,
    onOpenBook: (Book) -> Unit,
    onBookLongPress: (BookshelfBookItem) -> Unit,
    onEditMetadata: (Book) -> Unit,
    onEditTxtBook: (Book) -> Unit,
    onMoveToCollection: (BookshelfBookItem) -> Unit,
    onRequestDelete: (Book) -> Unit,
) {
    if (isGridMode) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 92.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item(
                key = "flat_summary",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                ShelfSummaryHeader(summaryText = summaryLabel)
            }

            items(
                items = books,
                key = { it.book.id },
            ) { item ->
                val tag = item.book.collectionId?.let { collectionDisplayNames[it] }
                BookGridTile(
                    item = item,
                    collectionTag = tag,
                    onOpen = { onOpenBook(item.book) },
                    onLongPress = { onBookLongPress(item) },
                )
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "flat_summary") {
                ShelfSummaryHeader(summaryText = summaryLabel)
            }

            items(
                items = books,
                key = { it.book.id },
            ) { item ->
                val tag = item.book.collectionId?.let { collectionDisplayNames[it] }
                BookshelfBookCard(
                    item = item,
                    collectionTag = tag,
                    onOpen = { onOpenBook(item.book) },
                    onEditMetadata = { onEditMetadata(item.book) },
                    onEditTxt = if (item.book.format == BookFormat.TXT) {
                        { onEditTxtBook(item.book) }
                    } else {
                        null
                    },
                    onMoveToCollection = { onMoveToCollection(item) },
                    onRequestDelete = { onRequestDelete(item.book) },
                )
            }
        }
    }
}

@Composable
private fun ShelfSummaryHeader(
    summaryText: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = summaryText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptySearchResultsState(onClear: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "未找到匹配的书籍",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        TextButton(onClick = onClear) {
            Text("清空筛选条件")
        }
    }
}

@Composable
private fun EmptyCollectionState(
    collectionName: String,
    onAddBooks: () -> Unit,
    onCreateSubCollection: () -> Unit,
    onImportHere: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.FolderOpen,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "书集「$collectionName」暂无内容",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "可批量导入到此书集、添加已有书籍，或创建下级子书集",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(18.dp))
        Button(
            onClick = onImportHere,
            shape = RoundedCornerShape(12.dp),
        ) {
            Icon(Icons.Rounded.LibraryAdd, contentDescription = null)
            Spacer(modifier = Modifier.width(6.dp))
            Text("批量导入到此书集")
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = onAddBooks,
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("添加已有书籍")
            }
            OutlinedButton(
                onClick = onCreateSubCollection,
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("新建子书集")
            }
        }
    }
}

@Composable
private fun EmptyBookshelfState(
    onImportLocal: () -> Unit,
    onImportNovelFolder: () -> Unit,
    onCreateTxt: () -> Unit,
    onImportSamples: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "墨阅",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "案头尚空，请君入卷",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "支持本地 TXT / EPUB 批量多选与文件夹导入\n内置 OpenCC 繁转简、多层书集与双模式全文搜索",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 22.sp,
                )
                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    onClick = onImportLocal,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Rounded.LibraryAdd, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("导入本地 TXT / EPUB（支持多选）")
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onImportNovelFolder,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("批量导入小说文件夹（自动建书集）")
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onCreateTxt,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Rounded.EditNote, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("新建 TXT 书籍")
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onImportSamples,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Rounded.AutoStories, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("导入内置示例书（即刻体验）")
                }
            }
        }
    }
}

@Composable
private fun EmptyComicShelfState(
    onImportComicFile: () -> Unit,
    onImportComicFolder: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.CollectionsBookmark,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "漫卷未开，静候佳作",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "支持 CBZ/ZIP、图包 EPUB、PDF、7Z/RAR 批量多选及本地图片文件夹\n导入大文件夹自动创建多层书集，最小文件夹作为一本漫画",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 22.sp,
                )
                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    onClick = onImportComicFile,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("导入漫画文件（支持批量多选）")
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onImportComicFolder,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("导入本地图片文件夹（支持多层书集）")
                }
            }
        }
    }
}
