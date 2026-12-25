package com.moyue.reader.ui.editor

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TxtEditorScreen(
    viewModel: TxtEditorViewModel,
    onBack: (didModify: Boolean) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var didModifyAny by remember { mutableStateOf(false) }
    var showUnsavedExitDialog by remember { mutableStateOf(false) }
    var pendingChapterSwitch by remember { mutableStateOf<Int?>(null) }
    var showChapterSheet by remember { mutableStateOf(false) }
    var showAddChapterDialog by remember { mutableStateOf(false) }
    var chapterPendingDelete by remember { mutableStateOf<Int?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            didModifyAny = true
            viewModel.exportToUri(uri)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { msg ->
            if (msg.contains("已保存") || msg.contains("已新增") || msg.contains("已删除")) {
                didModifyAny = true
            }
            snackbarHostState.showSnackbar(msg)
        }
    }

    fun attemptExit() {
        if (uiState.hasUnsavedChanges) {
            showUnsavedExitDialog = true
        } else {
            onBack(didModifyAny)
        }
    }

    BackHandler { attemptExit() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                navigationIcon = {
                    IconButton(onClick = ::attemptExit) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                title = {
                    Column(
                        modifier = Modifier.clickable(enabled = uiState.chapters.isNotEmpty()) {
                            showChapterSheet = true
                        },
                    ) {
                        Text(
                            text = uiState.book?.title ?: "TXT 编辑器",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val chapterLabel = if (uiState.chapters.isNotEmpty()) {
                            "第 ${uiState.currentChapterIndex + 1}/${uiState.chapters.size} 章 · 点击切换"
                        } else {
                            "TXT 编辑"
                        }
                        Text(
                            text = chapterLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showChapterSheet = true },
                        enabled = !uiState.isLoading && uiState.chapters.isNotEmpty(),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.List,
                            contentDescription = "章节目录",
                        )
                    }
                    IconButton(
                        onClick = { showAddChapterDialog = true },
                        enabled = !uiState.isLoading && !uiState.isSaving && uiState.book != null,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "新增章节",
                        )
                    }
                    IconButton(
                        onClick = {
                            val suggested = "${uiState.book?.title ?: "未命名"}.txt"
                            exportLauncher.launch(suggested)
                        },
                        enabled = !uiState.isLoading && !uiState.isSaving && uiState.book != null,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileDownload,
                            contentDescription = "导出 TXT",
                        )
                    }
                    TextButton(
                        onClick = {
                            viewModel.saveCurrentChapter { didModifyAny = true }
                        },
                        enabled = !uiState.isLoading && !uiState.isSaving && uiState.book != null,
                    ) {
                        if (uiState.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = if (uiState.hasUnsavedChanges) "保存*" else "保存",
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
        ) {
            when {
                uiState.isLoading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                uiState.errorMessage != null -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = uiState.errorMessage ?: "无法编辑该文件",
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(onClick = { onBack(didModifyAny) }) {
                            Text("返回")
                        }
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = uiState.chapterTitle,
                            onValueChange = viewModel::updateChapterTitle,
                            label = { Text("章节标题") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "本章正文（${uiState.bodyCharCount} 字）",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (uiState.hasUnsavedChanges) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(8.dp),
                                ) {
                                    Text(
                                        text = "未保存",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = uiState.bodyText,
                            onValueChange = viewModel::updateBodyText,
                            placeholder = { Text("在此输入或修改章节正文内容…") },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 16.sp,
                                lineHeight = 26.sp,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                }
            }
        }
    }

    if (showChapterSheet) {
        ModalBottomSheet(
            onDismissRequest = { showChapterSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "选择编辑章节（共 ${uiState.chapters.size} 章）",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    TextButton(
                        onClick = {
                            showChapterSheet = false
                            showAddChapterDialog = true
                        },
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("新增章节")
                    }
                }
                HorizontalDivider()
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp),
                    contentPadding = PaddingValues(vertical = 6.dp),
                ) {
                    itemsIndexed(uiState.chapters) { idx, chapter ->
                        val isCurrent = idx == uiState.currentChapterIndex
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = chapter.title,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            supportingContent = {
                                val volPrefix = chapter.volumeTitle?.let { "$it · " }.orEmpty()
                                Text("$volPrefix${chapter.charCount} 字")
                            },
                            trailingContent = {
                                if (uiState.chapters.size > 1) {
                                    IconButton(
                                        onClick = {
                                            showChapterSheet = false
                                            chapterPendingDelete = idx
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "删除章节",
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable {
                                showChapterSheet = false
                                if (idx != uiState.currentChapterIndex) {
                                    if (uiState.hasUnsavedChanges) {
                                        pendingChapterSwitch = idx
                                    } else {
                                        viewModel.selectChapter(idx)
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (showAddChapterDialog) {
        var newTitle by remember { mutableStateOf("第 ${uiState.chapters.size + 1} 章") }
        AlertDialog(
            onDismissRequest = { showAddChapterDialog = false },
            title = { Text("新增章节") },
            text = {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    label = { Text("章节标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val title = newTitle.trim().ifEmpty { "第 ${uiState.chapters.size + 1} 章" }
                        showAddChapterDialog = false
                        viewModel.addNewChapter(title)
                    },
                ) {
                    Text("创建")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddChapterDialog = false }) {
                    Text("取消")
                }
            },
        )
    }

    chapterPendingDelete?.let { targetIdx ->
        val title = uiState.chapters.getOrNull(targetIdx)?.title ?: "第 ${targetIdx + 1} 章"
        AlertDialog(
            onDismissRequest = { chapterPendingDelete = null },
            title = { Text("删除章节") },
            text = { Text("确定要从 TXT 文件中删除「$title」吗？此操作会直接更新书籍内容。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        chapterPendingDelete = null
                        viewModel.deleteChapter(targetIdx)
                    },
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { chapterPendingDelete = null }) {
                    Text("取消")
                }
            },
        )
    }

    if (showUnsavedExitDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedExitDialog = false },
            title = { Text("保存更改？") },
            text = { Text("当前章节还有未保存的修改，是否保存后再离开？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUnsavedExitDialog = false
                        viewModel.saveCurrentChapter {
                            didModifyAny = true
                            onBack(true)
                        }
                    },
                ) {
                    Text("保存并退出")
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            showUnsavedExitDialog = false
                            onBack(didModifyAny)
                        },
                    ) {
                        Text("不保存", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { showUnsavedExitDialog = false }) {
                        Text("继续编辑")
                    }
                }
            },
        )
    }

    pendingChapterSwitch?.let { targetIdx ->
        AlertDialog(
            onDismissRequest = { pendingChapterSwitch = null },
            title = { Text("切换章节前保存？") },
            text = { Text("当前章节有未保存的修改，是否先保存再切换？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingChapterSwitch = null
                        viewModel.saveCurrentChapter {
                            didModifyAny = true
                            viewModel.selectChapter(targetIdx)
                        }
                    },
                ) {
                    Text("保存并切换")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingChapterSwitch = null
                        viewModel.selectChapter(targetIdx)
                    },
                ) {
                    Text("放弃修改", color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }
}
