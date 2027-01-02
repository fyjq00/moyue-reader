package com.moyue.reader.domain.model

data class BookCollection(
    val id: String,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val shelfType: String = BookshelfTab.NOVEL.name,
    val parentId: String? = null,
)

data class DeleteCollectionResult(
    val deletedCollectionCount: Int,
    val deletedBookCount: Int,
)

/**
 * Collects [rootCollectionId] and all of its nested descendant collection IDs in a cycle-safe manner.
 * Returns an empty set if [rootCollectionId] is not present in [allCollections].
 */
fun collectSubtreeCollectionIds(
    rootCollectionId: String,
    allCollections: List<BookCollection>,
): Set<String> {
    if (allCollections.none { it.id == rootCollectionId }) return emptySet()
    val childrenByParent = HashMap<String?, MutableList<String>>()
    for (col in allCollections) {
        childrenByParent.getOrPut(col.parentId) { ArrayList() }.add(col.id)
    }
    val result = LinkedHashSet<String>()
    val queue = ArrayDeque<String>()
    if (result.add(rootCollectionId)) {
        queue.addLast(rootCollectionId)
    }
    while (queue.isNotEmpty()) {
        val current = queue.removeFirst()
        val children = childrenByParent[current].orEmpty()
        for (childId in children) {
            if (result.add(childId)) {
                queue.addLast(childId)
            }
        }
    }
    return result
}
