package com.moyue.reader.ui.navigation

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.moyue.reader.di.AppContainer
import com.moyue.reader.ui.bookshelf.BookshelfScreen
import com.moyue.reader.ui.bookshelf.BookshelfViewModel
import com.moyue.reader.ui.comic.ComicReaderScreen
import com.moyue.reader.ui.comic.ComicReaderViewModel
import com.moyue.reader.ui.editor.TxtEditorScreen
import com.moyue.reader.ui.editor.TxtEditorViewModel
import com.moyue.reader.ui.reader.ReaderScreen
import com.moyue.reader.ui.reader.ReaderViewModel
import com.moyue.reader.ui.search.SearchScreen
import com.moyue.reader.ui.search.SearchViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private object MoYueRoutes {
    const val BOOKSHELF = "bookshelf"
    const val READER = "reader/{bookId}"
    const val COMIC_READER = "comic/{bookId}"
    const val TXT_EDITOR = "txt_editor/{bookId}/{chapterIndex}"
    const val SEARCH = "search/{bookId}/{chapterIndex}/{charOffset}"

    fun reader(bookId: String): String = "reader/${Uri.encode(bookId)}"

    fun comicReader(bookId: String): String = "comic/${Uri.encode(bookId)}"

    fun txtEditor(bookId: String, chapterIndex: Int = 0): String =
        "txt_editor/${Uri.encode(bookId)}/$chapterIndex"

    fun search(
        bookId: String,
        chapterIndex: Int,
        charOffset: Int,
    ): String = "search/${Uri.encode(bookId)}/$chapterIndex/$charOffset"
}

private object SearchJumpKeys {
    const val CHAPTER = "jump_chapter"
    const val OFFSET = "jump_offset"
    const val KEYWORD = "jump_keyword"
    const val TXT_EDITED = "txt_edited"
}

private data class IncomingUriMeta(
    val sanitizedName: String,
    val fileSize: Long,
)

private fun resolveIncomingUriMeta(context: Context, uri: Uri): IncomingUriMeta {
    var displayName: String? = null
    var fileSize = -1L

    if (uri.scheme == ContentResolver.SCHEME_FILE) {
        val file = uri.path?.let { File(it) }
        if (file != null) {
            displayName = file.name
            if (file.exists() && file.isFile) {
                fileSize = file.length()
            }
        }
    } else {
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                        displayName = cursor.getString(nameIndex)?.takeIf { it.isNotBlank() }
                    }
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                        fileSize = cursor.getLong(sizeIndex)
                    }
                }
            }
        } catch (_: SecurityException) {
            // Let importBook surface permission failure if stream cannot be opened either
        }
    }

    val rawName = displayName
        ?: uri.lastPathSegment?.takeIf { it.isNotBlank() }
        ?: "imported_book.txt"

    return IncomingUriMeta(
        sanitizedName = sanitizeIncomingFileName(rawName),
        fileSize = fileSize,
    )
}

private fun sanitizeIncomingFileName(fileName: String): String {
    val baseName = fileName.substringAfterLast('/').substringAfterLast('\\').trim()
    val cleaned = baseName
        .replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_")
        .trimStart('.', ' ')
        .trimEnd()
    return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") {
        "imported_book.txt"
    } else {
        cleaned
    }
}

@Composable
fun MoYueNavHost(
    appContainer: AppContainer,
    pendingExternalUri: StateFlow<Uri?>,
    onExternalUriConsumed: () -> Unit,
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val importMutex = remember { Mutex() }

    val externalUri by pendingExternalUri.collectAsStateWithLifecycle()
    var isImportingExternal by remember { mutableStateOf(false) }
    var importErrorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(externalUri) {
        val uri = externalUri ?: return@LaunchedEffect
        onExternalUriConsumed()
        coroutineScope.launch {
            importMutex.withLock {
                isImportingExternal = true
                try {
                    val targetBook = withContext(Dispatchers.IO) {
                        val incomingMeta = resolveIncomingUriMeta(context, uri)
                        val existingMatch = if (incomingMeta.fileSize > 0L) {
                            appContainer.bookRepository.observeBooks().first().firstOrNull { existing ->
                                val existingFile = File(existing.sourceFilePath)
                                existingFile.exists() &&
                                    existingFile.name == incomingMeta.sanitizedName &&
                                    existingFile.length() == incomingMeta.fileSize
                            }
                        } else {
                            null
                        }
                        existingMatch ?: appContainer.bookRepository.importBook(uri)
                    }
                    val targetRoute = if (targetBook.isComic) {
                        MoYueRoutes.comicReader(targetBook.id)
                    } else {
                        MoYueRoutes.reader(targetBook.id)
                    }
                    navController.navigate(targetRoute) {
                        popUpTo(MoYueRoutes.BOOKSHELF) {
                            inclusive = false
                        }
                        launchSingleTop = true
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    importErrorMessage = t.message?.takeIf { it.isNotBlank() }
                        ?: "无法读取或解析该文件，请确认其为支持的电子书或漫画格式。"
                } finally {
                    isImportingExternal = false
                }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = MoYueRoutes.BOOKSHELF,
    ) {
        composable(route = MoYueRoutes.BOOKSHELF) {
            val viewModel: BookshelfViewModel = viewModel(
                factory = BookshelfViewModel.factory(
                    bookRepository = appContainer.bookRepository,
                    preferencesStore = appContainer.preferencesStore,
                    chineseConverter = appContainer.chineseConverter,
                    sampleBooksImporter = appContainer.sampleBooksImporter,
                ),
            )
            BookshelfScreen(
                viewModel = viewModel,
                onOpenBook = { book ->
                    if (book.isComic) {
                        navController.navigate(MoYueRoutes.comicReader(book.id))
                    } else {
                        navController.navigate(MoYueRoutes.reader(book.id))
                    }
                },
                onEditTxtBook = { book ->
                    navController.navigate(
                        MoYueRoutes.txtEditor(book.id, book.currentChapterIndex),
                    )
                },
            )
        }

        composable(
            route = MoYueRoutes.TXT_EDITOR,
            arguments = listOf(
                navArgument("bookId") { type = NavType.StringType },
                navArgument("chapterIndex") { type = NavType.IntType },
            ),
        ) { backStackEntry ->
            val encodedBookId = backStackEntry.arguments?.getString("bookId").orEmpty()
            val bookId = Uri.decode(encodedBookId)
            val chapterIndex = backStackEntry.arguments?.getInt("chapterIndex") ?: 0

            val editorViewModel: TxtEditorViewModel = viewModel(
                factory = TxtEditorViewModel.factory(
                    bookId = bookId,
                    initialChapterIndex = chapterIndex,
                    bookRepository = appContainer.bookRepository,
                ),
            )

            TxtEditorScreen(
                viewModel = editorViewModel,
                onBack = { didModify ->
                    if (didModify) {
                        navController.previousBackStackEntry?.savedStateHandle?.set(
                            SearchJumpKeys.TXT_EDITED,
                            true,
                        )
                    }
                    navController.popBackStack()
                },
            )
        }

        composable(
            route = MoYueRoutes.COMIC_READER,
            arguments = listOf(
                navArgument("bookId") { type = NavType.StringType },
            ),
        ) { backStackEntry ->
            val encodedBookId = backStackEntry.arguments?.getString("bookId").orEmpty()
            val bookId = Uri.decode(encodedBookId)

            val comicViewModel: ComicReaderViewModel = viewModel(
                factory = ComicReaderViewModel.factory(
                    context = context,
                    bookId = bookId,
                    bookRepository = appContainer.bookRepository,
                    preferencesStore = appContainer.preferencesStore,
                    applicationScope = appContainer.applicationScope,
                ),
            )

            ComicReaderScreen(
                viewModel = comicViewModel,
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = MoYueRoutes.READER,
            arguments = listOf(
                navArgument("bookId") { type = NavType.StringType },
            ),
        ) { backStackEntry ->
            val encodedBookId = backStackEntry.arguments?.getString("bookId").orEmpty()
            val bookId = Uri.decode(encodedBookId)

            val readerViewModel: ReaderViewModel = viewModel(
                factory = ReaderViewModel.factory(
                    bookId = bookId,
                    initialChapter = -1,
                    initialOffset = 0,
                    initialHighlight = null,
                    bookRepository = appContainer.bookRepository,
                    preferencesStore = appContainer.preferencesStore,
                    chineseConverter = appContainer.chineseConverter,
                    applicationScope = appContainer.applicationScope,
                ),
            )

            val savedStateHandle = backStackEntry.savedStateHandle
            val jumpChapter by savedStateHandle
                .getStateFlow<Int?>(SearchJumpKeys.CHAPTER, null)
                .collectAsStateWithLifecycle()
            val jumpOffset by savedStateHandle
                .getStateFlow<Int?>(SearchJumpKeys.OFFSET, null)
                .collectAsStateWithLifecycle()
            val jumpKeyword by savedStateHandle
                .getStateFlow<String?>(SearchJumpKeys.KEYWORD, null)
                .collectAsStateWithLifecycle()

            LaunchedEffect(jumpChapter, jumpOffset, jumpKeyword) {
                val targetChapter = jumpChapter
                if (targetChapter != null) {
                    readerViewModel.jumpToSearchResult(
                        chapterIndex = targetChapter,
                        charOffset = jumpOffset ?: 0,
                        keyword = jumpKeyword,
                    )
                    savedStateHandle.remove<Int>(SearchJumpKeys.CHAPTER)
                    savedStateHandle.remove<Int>(SearchJumpKeys.OFFSET)
                    savedStateHandle.remove<String>(SearchJumpKeys.KEYWORD)
                }
            }

            val txtEdited by savedStateHandle
                .getStateFlow<Boolean>(SearchJumpKeys.TXT_EDITED, false)
                .collectAsStateWithLifecycle()

            LaunchedEffect(txtEdited) {
                if (txtEdited) {
                    readerViewModel.reloadCurrentChapterAfterEdit()
                    savedStateHandle.remove<Boolean>(SearchJumpKeys.TXT_EDITED)
                }
            }

            ReaderScreen(
                viewModel = readerViewModel,
                chineseConverter = appContainer.chineseConverter,
                onBack = { navController.popBackStack() },
                onOpenSearch = { id, chapterIndex, charOffset ->
                    navController.navigate(
                        MoYueRoutes.search(
                            bookId = id,
                            chapterIndex = chapterIndex,
                            charOffset = charOffset,
                        ),
                    )
                },
                onEditTxt = { id, chapterIndex ->
                    navController.navigate(MoYueRoutes.txtEditor(id, chapterIndex))
                },
            )
        }

        composable(
            route = MoYueRoutes.SEARCH,
            arguments = listOf(
                navArgument("bookId") { type = NavType.StringType },
                navArgument("chapterIndex") { type = NavType.IntType },
                navArgument("charOffset") { type = NavType.IntType },
            ),
        ) { backStackEntry ->
            val encodedBookId = backStackEntry.arguments?.getString("bookId").orEmpty()
            val bookId = Uri.decode(encodedBookId)
            val chapterIndex = backStackEntry.arguments?.getInt("chapterIndex") ?: 0
            val charOffset = backStackEntry.arguments?.getInt("charOffset") ?: 0

            val searchViewModel: SearchViewModel = viewModel(
                factory = SearchViewModel.factory(
                    bookId = bookId,
                    currentChapterIndex = chapterIndex,
                    currentCharOffset = charOffset,
                    bookRepository = appContainer.bookRepository,
                    preferencesStore = appContainer.preferencesStore,
                    chineseConverter = appContainer.chineseConverter,
                ),
            )

            SearchScreen(
                viewModel = searchViewModel,
                onBack = { navController.popBackStack() },
                onMatchClick = { targetChapter, targetOffset, keyword ->
                    navController.previousBackStackEntry?.savedStateHandle?.apply {
                        set(SearchJumpKeys.CHAPTER, targetChapter)
                        set(SearchJumpKeys.OFFSET, targetOffset)
                        set(SearchJumpKeys.KEYWORD, keyword)
                    }
                    navController.popBackStack()
                },
            )
        }
    }

    if (isImportingExternal) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                    Text(
                        text = "正在导入并打开书籍…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }

    importErrorMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { importErrorMessage = null },
            title = { Text(text = "无法打开文件") },
            text = { Text(text = message) },
            confirmButton = {
                TextButton(onClick = { importErrorMessage = null }) {
                    Text(text = "确定")
                }
            },
        )
    }
}
