package com.expressive.files.data

/** Calculate Overview totals without building a second list of documents and lists per type. */
internal fun inventoryBuckets(
    categories: List<FileCategory>,
    documents: Set<FileCategory>,
    indexed: List<FileItem>,
    downloads: List<FileItem>,
    recents: List<FileItem>,
    bookmarks: List<FileItem>
): List<CategoryBucket> {
    val counts = IntArray(FileCategory.entries.size)
    val sizes = LongArray(counts.size)
    for (row in indexed) {
        counts[row.category.ordinal]++
        sizes[row.category.ordinal] += row.sizeBytes
    }
    return categories.map { category ->
        val special = when (category) {
            FileCategory.DOWNLOADS -> downloads
            FileCategory.RECENTS -> recents
            FileCategory.BOOKMARKS -> bookmarks
            else -> null
        }
        val count = when {
            special != null -> special.size
            category == FileCategory.DOCUMENTS -> documents.sumOf { counts[it.ordinal] }
            else -> counts[category.ordinal]
        }
        val bytes = when {
            special != null -> special.sumOf { it.sizeBytes }
            category == FileCategory.DOCUMENTS -> documents.sumOf { sizes[it.ordinal] }
            else -> sizes[category.ordinal]
        }
        CategoryBucket(category, category.label, bytes, formatFileSize(bytes), count)
    }
}

/** Same first-path-wins and stable timestamp order as distinctBy + sortedByDescending + take(30). */
internal fun recentWindow(outputs: List<FileItem>, indexed: List<FileItem>): List<FileItem> {
    val limit = 30
    val seen = HashSet<String>()
    val recent = ArrayList<FileItem>(limit)
    fun offer(row: FileItem) {
        if (!seen.add(row.path)) return
        if (recent.size == limit && row.modifiedMillis <= recent.last().modifiedMillis) return
        // Insert after equal timestamps so tied rows keep their original order.
        var low = 0
        var high = recent.size
        while (low < high) {
            val mid = (low + high) / 2
            if (recent[mid].modifiedMillis >= row.modifiedMillis) low = mid + 1 else high = mid
        }
        if (recent.size == limit) recent.removeAt(limit - 1)
        recent.add(low, row)
    }
    outputs.forEach { offer(it) }
    indexed.forEach { offer(it) }
    return recent
}
