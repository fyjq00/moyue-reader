package com.moyue.reader.ui.bookshelf

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal sealed interface DraggedShelfItem {
    val key: String
    val displayTitle: String

    data class BookItem(
        val item: BookshelfBookItem,
    ) : DraggedShelfItem {
        override val key: String get() = "book_${item.book.id}"
        override val displayTitle: String get() = item.displayTitle
    }

    data class CollectionItem(
        val folder: BookshelfEntry.CollectionFolder,
    ) : DraggedShelfItem {
        override val key: String get() = "collection_${folder.collection.id}"
        override val displayTitle: String get() = folder.displayName
    }
}

internal data class CollectionDropTarget(
    val key: String,
    val targetCollectionId: String?,
    val label: String,
    val boundsInRoot: Rect,
)

internal data class DraggableShelfBounds(
    val item: DraggedShelfItem,
    val boundsInRoot: Rect,
)

internal object BookshelfDragTargetResolver {

    /**
     * Checks whether [dragged] can be dropped into [targetCollectionId] (`null` means root shelf).
     * Prevents no-op drops into the same parent/collection as well as self/descendant cycles.
     */
    fun canDropInto(
        dragged: DraggedShelfItem,
        targetCollectionId: String?,
        collectionDescendantIds: Map<String, Set<String>>,
    ): Boolean {
        return when (dragged) {
            is DraggedShelfItem.BookItem -> {
                dragged.item.book.collectionId != targetCollectionId
            }

            is DraggedShelfItem.CollectionItem -> {
                val sourceId = dragged.folder.collection.id
                if (targetCollectionId == sourceId) return false
                if (targetCollectionId == dragged.folder.collection.parentId) return false
                if (targetCollectionId != null &&
                    targetCollectionId in collectionDescendantIds[sourceId].orEmpty()
                ) {
                    return false
                }
                true
            }
        }
    }

    fun findHoveredDropTarget(
        pointerInRoot: Offset,
        targets: Collection<CollectionDropTarget>,
        dragged: DraggedShelfItem,
        collectionDescendantIds: Map<String, Set<String>>,
    ): CollectionDropTarget? {
        return targets
            .asSequence()
            .filter { target ->
                target.boundsInRoot.contains(pointerInRoot) &&
                    canDropInto(dragged, target.targetCollectionId, collectionDescendantIds)
            }
            .minByOrNull { target ->
                val dx = target.boundsInRoot.center.x - pointerInRoot.x
                val dy = target.boundsInRoot.center.y - pointerInRoot.y
                dx * dx + dy * dy
            }
    }

    fun findDraggableAt(
        pointerInRoot: Offset,
        sources: Collection<DraggableShelfBounds>,
    ): DraggableShelfBounds? {
        return sources.firstOrNull { it.boundsInRoot.contains(pointerInRoot) }
    }
}

@Stable
internal class BookshelfDragState {
    var pendingLongPressKey by mutableStateOf<String?>(null)
    var draggedItem by mutableStateOf<DraggedShelfItem?>(null)
        private set
    var pointerInRoot by mutableStateOf(Offset.Zero)
        private set
    var hoveredTarget by mutableStateOf<CollectionDropTarget?>(null)
        private set

    val dropTargets = mutableStateMapOf<String, CollectionDropTarget>()
    val draggableSources = mutableStateMapOf<String, DraggableShelfBounds>()

    val isDragging: Boolean
        get() = draggedItem != null

    fun registerDropTarget(target: CollectionDropTarget) {
        dropTargets[target.key] = target
    }

    fun unregisterDropTarget(key: String) {
        dropTargets.remove(key)
        if (hoveredTarget?.key == key) {
            hoveredTarget = null
        }
    }

    fun registerDraggableSource(bounds: DraggableShelfBounds) {
        draggableSources[bounds.item.key] = bounds
    }

    fun unregisterDraggableSource(key: String) {
        draggableSources.remove(key)
    }

    fun startDrag(
        item: DraggedShelfItem,
        initialPointerInRoot: Offset,
        collectionDescendantIds: Map<String, Set<String>>,
    ) {
        pendingLongPressKey = null
        draggedItem = item
        pointerInRoot = initialPointerInRoot
        hoveredTarget = BookshelfDragTargetResolver.findHoveredDropTarget(
            pointerInRoot = initialPointerInRoot,
            targets = dropTargets.values,
            dragged = item,
            collectionDescendantIds = collectionDescendantIds,
        )
    }

    /**
     * Updates the drag pointer position and returns `true` when the hovered target changed to a new valid target.
     */
    fun updateDrag(
        newPointerInRoot: Offset,
        collectionDescendantIds: Map<String, Set<String>>,
    ): Boolean {
        pointerInRoot = newPointerInRoot
        val currentItem = draggedItem ?: return false
        val previousKey = hoveredTarget?.key
        val next = BookshelfDragTargetResolver.findHoveredDropTarget(
            pointerInRoot = newPointerInRoot,
            targets = dropTargets.values,
            dragged = currentItem,
            collectionDescendantIds = collectionDescendantIds,
        )
        hoveredTarget = next
        return next != null && next.key != previousKey
    }

    fun endDrag(): Pair<DraggedShelfItem, CollectionDropTarget>? {
        val item = draggedItem
        val target = hoveredTarget
        pendingLongPressKey = null
        draggedItem = null
        hoveredTarget = null
        return if (item != null && target != null) item to target else null
    }

    fun cancelDrag() {
        pendingLongPressKey = null
        draggedItem = null
        hoveredTarget = null
    }

    fun isValidTargetForCurrentDrag(
        targetCollectionId: String?,
        collectionDescendantIds: Map<String, Set<String>>,
    ): Boolean {
        val current = draggedItem ?: return false
        return BookshelfDragTargetResolver.canDropInto(
            dragged = current,
            targetCollectionId = targetCollectionId,
            collectionDescendantIds = collectionDescendantIds,
        )
    }
}

@Composable
internal fun rememberBookshelfDragState(): BookshelfDragState = remember { BookshelfDragState() }

/**
 * Waits for a long press on [down] without interfering with taps or scroll gestures.
 * Returns the latest [PointerInputChange] if the finger remained down within [touchSlop]
 * until [androidx.compose.ui.platform.ViewConfiguration.longPressTimeoutMillis], or `null` otherwise.
 */
internal suspend fun AwaitPointerEventScope.awaitUnmovedLongPress(
    down: PointerInputChange,
    touchSlop: Float,
): PointerInputChange? {
    var current = down
    val startPos = down.position
    val timeoutMs = viewConfiguration.longPressTimeoutMillis
    return try {
        withTimeout(timeoutMs) {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeout null
                if (!change.pressed) return@withTimeout null
                if (change.isConsumed) return@withTimeout null
                if ((change.position - startPos).getDistance() > touchSlop) return@withTimeout null
                current = change
            }
        }
        null
    } catch (_: PointerEventTimeoutCancellationException) {
        current
    }
}

@Composable
internal fun BookshelfDragOverlay(
    draggedItem: DraggedShelfItem,
    hoveredTarget: CollectionDropTarget?,
    pointerInContainer: Offset,
    containerWidthPx: Int,
) {
    val density = LocalDensity.current
    val marginPx = with(density) { 12.dp.roundToPx() }
    val liftAboveFingerPx = with(density) { 58.dp.roundToPx() }
    val fallbackWidthPx = with(density) { 200.dp.roundToPx() }
    var overlayWidthPx by remember { mutableIntStateOf(0) }

    val effectiveWidthPx = if (overlayWidthPx > 0) overlayWidthPx else fallbackWidthPx
    val maxOffsetX = (containerWidthPx - effectiveWidthPx - marginPx).coerceAtLeast(marginPx)
    val offsetX = (pointerInContainer.x.roundToInt() - effectiveWidthPx / 2)
        .coerceIn(marginPx, maxOffsetX)
    val offsetY = (pointerInContainer.y.roundToInt() - liftAboveFingerPx).coerceAtLeast(marginPx)

    val isCollection = draggedItem is DraggedShelfItem.CollectionItem
    val borderColor = if (hoveredTarget != null) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline
    }

    Surface(
        modifier = Modifier
            .offset { IntOffset(offsetX, offsetY) }
            .onSizeChanged { overlayWidthPx = it.width }
            .widthIn(min = 168.dp, max = 250.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f),
        border = BorderStroke(if (hoveredTarget != null) 2.dp else 1.dp, borderColor),
        shadowElevation = 10.dp,
        tonalElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (hoveredTarget != null) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = if (isCollection) {
                        Icons.Rounded.Folder
                    } else {
                        Icons.AutoMirrored.Rounded.MenuBook
                    },
                    contentDescription = null,
                    tint = if (hoveredTarget != null) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    },
                    modifier = Modifier.padding(7.dp),
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = draggedItem.displayTitle,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (hoveredTarget != null) {
                        if (hoveredTarget.targetCollectionId == null) {
                            "松手移回「${hoveredTarget.label}」"
                        } else {
                            "松手移入「${hoveredTarget.label}」"
                        }
                    } else {
                        "拖到书集上松手即可移入"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hoveredTarget != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    fontWeight = if (hoveredTarget != null) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
