package com.moyue.reader.ui.bookshelf

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderDelete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Output
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.moyue.reader.domain.model.Book
import com.moyue.reader.domain.model.BookCollection
import com.moyue.reader.domain.model.ReaderSettings

@Composable
internal fun CreateOrRenameCollectionDialog(
    title: String,
    confirmLabel: String,
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    val trimmed = name.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 40) name = it },
                    label = { Text("书集名称") },
                    placeholder = { Text("例如：科幻经典、武侠合集") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (trimmed.isNotEmpty()) {
                                onConfirm(trimmed)
                            }
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(trimmed) },
                enabled = trimmed.isNotEmpty(),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
internal fun MoveToCollectionDialog(
    book: Book,
    bookDisplayTitle: String,
    collectionOptions: List<CollectionHierarchyOption>,
    onDismiss: () -> Unit,
    onSelectCollection: (String?) -> Unit,
    onCreateNewCollectionAndMove: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("整理书集")
                Text(
                    text = "《$bookDisplayTitle》",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (book.collectionId != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectCollection(null) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Output,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "移出书集（放回主书架）",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }

                if (collectionOptions.isEmpty()) {
                    Text(
                        text = "暂无书集，可立即新建一个书集并将本书移入。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(
                            items = collectionOptions,
                            key = { it.collection.id },
                        ) { option ->
                            val isCurrent = book.collectionId == option.collection.id
                            val indentDp = (option.depth.coerceAtMost(4) * 14).dp
                            val subtitle = when {
                                option.subCollectionCount > 0 ->
                                    "${option.subCollectionCount} 个子书集 · 共 ${option.totalBookCount} 本"
                                else -> "共 ${option.totalBookCount} 本"
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectCollection(option.collection.id) }
                                    .padding(start = 8.dp + indentDp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = if (isCurrent) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = option.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                RadioButton(
                                    selected = isCurrent,
                                    onClick = { onSelectCollection(option.collection.id) },
                                )
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = onCreateNewCollectionAndMove,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CreateNewFolder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("新建书集并移入")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}

@Composable
internal fun MoveCollectionDialog(
    collection: BookCollection,
    collectionDisplayName: String,
    collectionOptions: List<CollectionHierarchyOption>,
    forbiddenTargetIds: Set<String>,
    onDismiss: () -> Unit,
    onSelectParent: (String?) -> Unit,
) {
    val availableTargets = remember(collection.id, collectionOptions, forbiddenTargetIds) {
        collectionOptions.filter { option ->
            option.collection.id != collection.id && option.collection.id !in forbiddenTargetIds
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("移动书集")
                Text(
                    text = "「$collectionDisplayName」",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (collection.parentId != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectParent(null) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Output,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "移回主书架（顶级书集）",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }

                if (availableTargets.isEmpty()) {
                    Text(
                        text = "暂无其他可移入的目标书集。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(
                            items = availableTargets,
                            key = { it.collection.id },
                        ) { option ->
                            val isCurrentParent = collection.parentId == option.collection.id
                            val indentDp = (option.depth.coerceAtMost(4) * 14).dp
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectParent(option.collection.id) }
                                    .padding(start = 8.dp + indentDp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = if (isCurrentParent) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = option.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = option.pathLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                RadioButton(
                                    selected = isCurrentParent,
                                    onClick = { onSelectParent(option.collection.id) },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}

@Composable
internal fun AddBooksToCollectionDialog(
    collectionDisplayName: String,
    ungroupedBooks: List<BookshelfBookItem>,
    onDismiss: () -> Unit,
    onConfirmAdd: (List<String>) -> Unit,
) {
    val selectedIds = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("添加书籍到「$collectionDisplayName」")
                if (ungroupedBooks.isNotEmpty()) {
                    Text(
                        text = "已选 ${selectedIds.size} / ${ungroupedBooks.size} 本主书架书籍",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        text = {
            if (ungroupedBooks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                ) {
                    Text(
                        text = "主书架暂无未分组的书籍。你可以先导入新书，或将其他书集中的书籍移出后再添加。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(
                        items = ungroupedBooks,
                        key = { it.book.id },
                    ) { item ->
                        val checked = item.book.id in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    if (checked) {
                                        selectedIds.remove(item.book.id)
                                    } else {
                                        selectedIds.add(item.book.id)
                                    }
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    if (isChecked) {
                                        if (item.book.id !in selectedIds) selectedIds.add(item.book.id)
                                    } else {
                                        selectedIds.remove(item.book.id)
                                    }
                                },
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.displayTitle,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.displayAuthor,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirmAdd(selectedIds.toList()) },
                enabled = selectedIds.isNotEmpty(),
            ) {
                Text(if (selectedIds.isEmpty()) "添加" else "添加 (${selectedIds.size})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
internal fun ConfirmDissolveCollectionDialog(
    collectionDisplayName: String,
    hasParent: Boolean = false,
    onDismiss: () -> Unit,
    onConfirmDissolve: () -> Unit,
) {
    val destination = if (hasParent) "上级书集" else "主书架"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("解散书集") },
        text = {
            Text("解散书集「$collectionDisplayName」不会删除里面的书籍和子书集，所有内容将移回$destination。")
        },
        confirmButton = {
            TextButton(onClick = onConfirmDissolve) {
                Text("解散书集", color = MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
internal fun ConfirmDeleteCollectionDialog(
    collectionDisplayName: String,
    subCollectionCount: Int,
    totalBookCount: Int,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit,
) {
    val message = when {
        subCollectionCount > 0 && totalBookCount > 0 ->
            "确定要彻底删除书集「$collectionDisplayName」吗？\n\n" +
                "将同时删除其中的 $subCollectionCount 个子书集和 $totalBookCount 本书籍记录及本地缓存（直连手机外部路径的原文件不会被删除），此操作不可恢复。"
        totalBookCount > 0 ->
            "确定要彻底删除书集「$collectionDisplayName」吗？\n\n" +
                "将同时删除其中的 $totalBookCount 本书籍记录及本地缓存（直连手机外部路径的原文件不会被删除），此操作不可恢复。"
        subCollectionCount > 0 ->
            "确定要彻底删除书集「$collectionDisplayName」吗？\n\n" +
                "将同时删除其中的 $subCollectionCount 个子书集，此操作不可恢复。"
        else ->
            "确定要删除空书集「$collectionDisplayName」吗？"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除书集") },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirmDelete) {
                Text("删除书集", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
internal fun BatchMoveBooksToCollectionDialog(
    selectedCount: Int,
    collectionOptions: List<CollectionHierarchyOption>,
    onDismiss: () -> Unit,
    onSelectCollection: (String?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("批量移入书集")
                Text(
                    text = "已选 $selectedCount 本书籍",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectCollection(null) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Output,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "移出书集（放回主书架）",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }

                if (collectionOptions.isEmpty()) {
                    Text(
                        text = "当前书架暂无书集。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(
                            items = collectionOptions,
                            key = { it.collection.id },
                        ) { option ->
                            val indentDp = (option.depth.coerceAtMost(4) * 14).dp
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectCollection(option.collection.id) }
                                    .padding(start = 8.dp + indentDp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = option.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "共 ${option.totalBookCount} 本",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookActionsBottomSheet(
    item: BookshelfBookItem,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onEditMetadata: () -> Unit,
    onEditTxt: (() -> Unit)? = null,
    onPackToCbz: (() -> Unit)? = null,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onEnterMultiSelect: () -> Unit,
    onMoveToCollection: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val book = item.book

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = item.displayTitle,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.displayAuthor,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            ListItem(
                headlineContent = { Text("打开阅读") },
                leadingContent = {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    onDismiss()
                    onOpen()
                },
            )
            ListItem(
                headlineContent = { Text("修改书名 / 作者") },
                supportingContent = { Text("仅修改书架信息，不改动原书籍文件") },
                leadingContent = {
                    Icon(Icons.Rounded.Edit, contentDescription = null)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    onDismiss()
                    onEditMetadata()
                },
            )
            if (onEditTxt != null) {
                ListItem(
                    headlineContent = { Text("编辑 TXT 内容") },
                    supportingContent = { Text("修改章节正文、增删章节或导出 TXT") },
                    leadingContent = {
                        Icon(Icons.Rounded.EditNote, contentDescription = null)
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        onDismiss()
                        onEditTxt()
                    },
                )
            }
            if (onPackToCbz != null) {
                ListItem(
                    headlineContent = { Text("打包为 CBZ 格式") },
                    supportingContent = { Text("将散图文件夹打包为 .cbz 并同步替换原散图") },
                    leadingContent = {
                        Icon(Icons.Rounded.FolderZip, contentDescription = null)
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        onDismiss()
                        onPackToCbz()
                    },
                )
            }
            ListItem(
                headlineContent = { Text("分享书籍") },
                supportingContent = { Text("通过系统通用接口分享给其他应用") },
                leadingContent = {
                    Icon(Icons.Rounded.Share, contentDescription = null)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    onDismiss()
                    onShare()
                },
            )
            ListItem(
                headlineContent = { Text("导出到文件夹") },
                supportingContent = { Text("保存到手机指定目录（散图自动导出为 CBZ）") },
                leadingContent = {
                    Icon(Icons.Rounded.FileDownload, contentDescription = null)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    onDismiss()
                    onExport()
                },
            )
            ListItem(
                headlineContent = {
                    Text(if (book.collectionId == null) "移入书集" else "更换或移出书集")
                },
                leadingContent = {
                    Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = null)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    onDismiss()
                    onMoveToCollection()
                },
            )
            ListItem(
                headlineContent = { Text("批量多选") },
                supportingContent = { Text("选中多本书籍批量导出、分享、打包或删除") },
                leadingContent = {
                    Icon(Icons.Rounded.Checklist, contentDescription = null)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    onDismiss()
                    onEnterMultiSelect()
                },
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            ListItem(
                headlineContent = {
                    Text("删除书籍", color = MaterialTheme.colorScheme.error)
                },
                leadingContent = {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    onDismiss()
                    onRequestDelete()
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CollectionActionsBottomSheet(
    folder: BookshelfEntry.CollectionFolder,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onAddBooks: () -> Unit,
    onCreateSubCollection: () -> Unit,
    onMoveCollection: () -> Unit,
    onPackCbz: (() -> Unit)? = null,
    onRename: () -> Unit,
    onDissolve: () -> Unit,
    onDelete: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = folder.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val summary = if (folder.subCollectionCount > 0) {
                    "${folder.subCollectionCount} 个子书集 · 共 ${folder.totalBookCount} 本书籍"
                } else {
                    "共 ${folder.totalBookCount} 本书籍"
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            ListItem(
                headlineContent = { Text("打开书集") },
                leadingContent = {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    onDismiss()
                    onOpen()
                },
            )
            ListItem(
                headlineContent = { Text("添加书籍") },
                leadingContent = {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    onDismiss()
                    onAddBooks()
                },
            )
            ListItem(
                headlineContent = { Text("新建子书集") },
                leadingContent = {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = null)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    onDismiss()
                    onCreateSubCollection()
                },
            )
            if (onPackCbz != null) {
                ListItem(
                    headlineContent = { Text("打包书集内散图漫画为 CBZ") },
                    supportingContent = { Text("共 ${folder.comicFolderBookCount} 部散图漫画，同步替换原散图") },
                    leadingContent = {
                        Icon(Icons.Rounded.FolderZip, contentDescription = null)
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        onDismiss()
                        onPackCbz()
                    },
                )
            }
            ListItem(
                headlineContent = { Text("移动到其他书集") },
                leadingContent = {
                    Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = null)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    onDismiss()
                    onMoveCollection()
                },
            )
            ListItem(
                headlineContent = { Text("重命名书集") },
                leadingContent = {
                    Icon(Icons.Rounded.Edit, contentDescription = null)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    onDismiss()
                    onRename()
                },
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            ListItem(
                headlineContent = { Text("解散书集") },
                supportingContent = { Text("保留内部书籍与子书集，仅移除当前书集壳") },
                leadingContent = {
                    Icon(
                        Icons.Rounded.FolderDelete,
                        contentDescription = null,
                    )
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    onDismiss()
                    onDissolve()
                },
            )
            ListItem(
                headlineContent = {
                    Text("删除书集", color = MaterialTheme.colorScheme.error)
                },
                supportingContent = {
                    Text(
                        text = if (folder.totalBookCount > 0 || folder.subCollectionCount > 0) {
                            "连同内部子书集和书籍记录及缓存一并删除（不删外部原文件）"
                        } else {
                            "永久删除该空书集"
                        },
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                    )
                },
                leadingContent = {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    onDismiss()
                    onDelete()
                },
            )
        }
    }
}

@Composable
internal fun EditBookMetadataDialog(
    book: Book,
    onDismiss: () -> Unit,
    onConfirm: (title: String, author: String) -> Unit,
) {
    var title by remember(book.id, book.title) { mutableStateOf(book.title) }
    var author by remember(book.id, book.author) {
        mutableStateOf(if (book.author == "未知作者") "" else book.author)
    }
    val trimmedTitle = title.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改书名与作者") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "此修改仅保存在墨阅书架数据库中，不会修改手机上的原始书籍文件。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= 120) title = it },
                    label = { Text("书名") },
                    placeholder = { Text("请输入书名") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = author,
                    onValueChange = { if (it.length <= 80) author = it },
                    label = { Text("作者") },
                    placeholder = { Text("留空则显示「未知作者」") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (trimmedTitle.isNotEmpty()) {
                                onConfirm(trimmedTitle, author.trim().ifBlank { "未知作者" })
                            }
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(trimmedTitle, author.trim().ifBlank { "未知作者" })
                },
                enabled = trimmedTitle.isNotEmpty(),
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
internal fun CreateTxtBookDialog(
    onDismiss: () -> Unit,
    onCreate: (
        title: String,
        author: String,
        initialChapterTitle: String,
        initialBody: String,
        openEditorAfterCreate: Boolean,
    ) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var chapterTitle by remember { mutableStateOf("第一章") }
    var body by remember { mutableStateOf("") }
    var openEditor by remember { mutableStateOf(true) }

    val trimmedTitle = title.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建 TXT 书籍") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= 120) title = it },
                    label = { Text("书名 *") },
                    placeholder = { Text("例如：我的随笔、新建小说") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = author,
                    onValueChange = { if (it.length <= 80) author = it },
                    label = { Text("作者（可选）") },
                    placeholder = { Text("留空则显示「未知作者」") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = chapterTitle,
                    onValueChange = { if (it.length <= 80) chapterTitle = it },
                    label = { Text("起始章节标题") },
                    placeholder = { Text("例如：第一章 开端") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("初始正文（可选）") },
                    placeholder = { Text("可先留空，创建后在编辑器中继续写作…") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { openEditor = !openEditor }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "创建后立即进入 TXT 编辑器",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = openEditor,
                        onCheckedChange = { openEditor = it },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onCreate(
                        trimmedTitle,
                        author.trim().ifBlank { "未知作者" },
                        chapterTitle.trim().ifBlank { "第一章" },
                        body,
                        openEditor,
                    )
                },
                enabled = trimmedTitle.isNotEmpty(),
            ) {
                Text("创建")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}
