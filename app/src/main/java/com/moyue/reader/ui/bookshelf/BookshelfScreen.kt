package com.moyue.reader.ui.bookshelf

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FolderDelete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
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
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

    var showCreateCollectionDialog by remember { mutableStateOf(false) }
    var createCollectionInitialBookId by remember { mutableStateOf<String?>(null) }
    var collectionPendingRename by remember { mutableStateOf<BookCollection?>(null) }
    var collectionPendingDissolve by remember { mutableStateOf<BookCollection?>(null) }
    var collectionForAddBooks by remember { mutableStateOf<BookCollection?>(null) }

    BackHandler(enabled = uiState.isSearchActive) {
        viewModel.toggleSearchActive(false)
    }
    BackHandler(enabled = !uiState.isSearchActive && uiState.activeCollection != null) {
        viewModel.closeCollection()
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importBookUri(uri)
        }
    }

    val openComicFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.importComicFolderUri(treeUri)
        }
    }

    val launchNovelFilePicker = {
        openDocumentLauncher.launch(
            arrayOf(
                "text/plain",
                "application/epub+zip",
                "application/octet-stream",
                "*/*",
            ),
        )
    }

    val launchComicFilePicker = {
        openDocumentLauncher.launch(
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

    val activeCollection = uiState.activeCollection
    val isGridMode = uiState.layoutMode == BookshelfLayoutMode.GRID
    val isComicTab = uiState.activeTab == BookshelfTab.COMIC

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
                            IconButton(onClick = viewModel::closeCollection) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "返回书架",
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
                                Text(
                                    text = "共 ${uiState.activeCollectionBooks.size} 本",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        actions = {
                            TextButton(
                                onClick = { collectionForAddBooks = activeCollection },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Text("添加书籍")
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
                                            showCreateCollectionDialog = true
                                        },
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("排序：最近阅读") },
                                        leadingIcon = {
                                            Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null)
                                        },
                                        trailingIcon = {
                                            if (uiState.sortMode == BookshelfSortMode.RECENTLY_READ) {
                                                Icon(Icons.Rounded.Check, contentDescription = null)
                                            }
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            viewModel.setSortMode(BookshelfSortMode.RECENTLY_READ)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("排序：最近添加") },
                                        leadingIcon = {
                                            Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null)
                                        },
                                        trailingIcon = {
                                            if (uiState.sortMode == BookshelfSortMode.RECENTLY_ADDED) {
                                                Icon(Icons.Rounded.Check, contentDescription = null)
                                            }
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            viewModel.setSortMode(BookshelfSortMode.RECENTLY_ADDED)
                                        },
                                    )
                                    HorizontalDivider()
                                    if (isComicTab) {
                                        DropdownMenuItem(
                                            text = { Text("导入漫画文件") },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null)
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                launchComicFilePicker()
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("导入本地图片文件夹") },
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
            if (uiState.totalBookCount > 0 && activeCollection == null) {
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
                    text = { Text(if (isComicTab) "导入漫画" else "导入 / 新建") },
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
                            collectionDisplayNames = uiState.collectionDisplayNames,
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
                    if (uiState.activeCollectionBooks.isEmpty()) {
                        EmptyCollectionState(
                            collectionName = uiState.activeCollectionDisplayName,
                            onAddBooks = { collectionForAddBooks = activeCollection },
                        )
                    } else {
                        BooksFlatContent(
                            books = uiState.activeCollectionBooks,
                            isGridMode = isGridMode,
                            summaryLabel = "${uiState.sortMode.label} · ${uiState.activeCollectionBooks.size} 本书籍",
                            collectionDisplayNames = emptyMap(),
                            onOpenBook = onOpenBook,
                            onBookLongPress = { bookForActionSheet = it },
                            onEditMetadata = { bookForEditMetadata = it },
                            onEditTxtBook = onEditTxtBook,
                            onMoveToCollection = { bookForMoveToCollection = it },
                            onRequestDelete = { bookPendingDeletion = it },
                        )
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
                            onCreateTxt = { showCreateTxtDialog = true },
                            onImportSamples = viewModel::importSampleBooks,
                        )
                    }
                }

                else -> {
                    MainShelfContent(
                        entries = uiState.shelfEntries,
                        totalBookCount = uiState.totalBookCount,
                        isComicTab = isComicTab,
                        sortMode = uiState.sortMode,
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
                        onRenameCollection = { collectionPendingRename = it },
                        onDissolveCollection = { collectionPendingDissolve = it },
                    )
                }
            }
        }
    }

    if (uiState.isImporting) {
        Dialog(onDismissRequest = {}) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier.padding(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 3.dp,
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = uiState.importingMessage,
                        style = MaterialTheme.typography.bodyLarge,
                    )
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
                    text = "添加或新建小说",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("导入本地 TXT / EPUB") },
                    supportingContent = { Text("从手机存储挑选电子书，支持智能分章与插图") },
                    leadingContent = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        showNovelActionSheet = false
                        launchNovelFilePicker()
                    },
                )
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
            onRename = { collectionPendingRename = targetFolder.collection },
            onDissolve = { collectionPendingDissolve = targetFolder.collection },
        )
    }

    bookForMoveToCollection?.let { targetItem ->
        MoveToCollectionDialog(
            book = targetItem.book,
            bookDisplayTitle = targetItem.displayTitle,
            collections = uiState.collections,
            collectionDisplayNames = uiState.collectionDisplayNames,
            collectionBookCounts = uiState.collectionBookCounts,
            onDismiss = { bookForMoveToCollection = null },
            onSelectCollection = { targetCollectionId ->
                viewModel.moveBookToCollection(targetItem.book.id, targetCollectionId)
                bookForMoveToCollection = null
            },
            onCreateNewCollectionAndMove = {
                bookForMoveToCollection = null
                createCollectionInitialBookId = targetItem.book.id
                showCreateCollectionDialog = true
            },
        )
    }

    if (showCreateCollectionDialog) {
        CreateOrRenameCollectionDialog(
            title = if (createCollectionInitialBookId != null) "新建书集并移入" else "新建书集",
            confirmLabel = "创建",
            initialName = "",
            onDismiss = {
                showCreateCollectionDialog = false
                createCollectionInitialBookId = null
            },
            onConfirm = { newName ->
                val initialBookId = createCollectionInitialBookId
                showCreateCollectionDialog = false
                createCollectionInitialBookId = null
                viewModel.createCollection(name = newName, initialBookId = initialBookId)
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
        ConfirmDissolveCollectionDialog(
            collectionDisplayName = displayName,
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
                    text = "导入本地漫画",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("导入漫画文件") },
                    supportingContent = { Text("支持 CBZ / ZIP / PDF / 图包 EPUB / 7Z / RAR") },
                    leadingContent = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        showComicImportSheet = false
                        launchComicFilePicker()
                    },
                )
                ListItem(
                    headlineContent = { Text("导入本地图片文件夹") },
                    supportingContent = { Text("直连手机目录与子章节文件夹，不占额外空间") },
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
private fun MainShelfContent(
    entries: List<BookshelfEntry>,
    totalBookCount: Int,
    isComicTab: Boolean,
    sortMode: BookshelfSortMode,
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
    onRenameCollection: (BookCollection) -> Unit,
    onDissolveCollection: (BookCollection) -> Unit,
) {
    val summaryText = if (isComicTab) {
        "${sortMode.label} · 共 $totalBookCount 部漫画"
    } else {
        "${sortMode.label} · 共 $totalBookCount 本藏书"
    }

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
            text = "书集「$collectionName」暂无书籍",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "可从主书架挑选书籍移入此书集统一归档",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(18.dp))
        Button(
            onClick = onAddBooks,
            shape = RoundedCornerShape(12.dp),
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null)
            Spacer(modifier = Modifier.width(6.dp))
            Text("添加书籍到书集")
        }
    }
}

@Composable
private fun EmptyBookshelfState(
    onImportLocal: () -> Unit,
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
                    text = "支持本地 TXT（智能编码与分章）及 EPUB 电子书\n内置 OpenCC 繁转简与双模式全文搜索",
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
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("导入本地 TXT / EPUB")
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
                    text = "支持 CBZ/ZIP、图包 EPUB、PDF、7Z/RAR 及本地图片文件夹\n直连原文件不占双倍存储 · 支持条漫、日漫右翻、切白边与双页拆分",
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
                    Text("导入漫画文件（CBZ / PDF / EPUB / 7Z / RAR）")
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onImportComicFolder,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("导入本地图片文件夹")
                }
            }
        }
    }
}
