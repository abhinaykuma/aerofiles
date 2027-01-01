package com.expressive.files.data

/**
 * Read-only view over a finished, sorted repository result. The repository owns path
 * uniqueness. Callers must never mutate the backing list after publishing it.
 */
internal class DirectoryListing private constructor(
    private val rows: List<FileItem>,
    private val tags: Map<ColorTag, DirectoryListing>?
) : AbstractList<FileItem>(), RandomAccess {
    override val size get() = rows.size
    override fun get(index: Int) = rows[index]

    // Composition keys must be constant-time even for a refresh of a large, nearly identical list.
    val identity = Any()

    fun forTag(tag: ColorTag?): DirectoryListing = when {
        tag == null -> this
        tags != null -> tags[tag] ?: EMPTY
        else -> fromUnique(rows.filter { it.colorTag == tag })
    }

    companion object {
        private val EMPTY = DirectoryListing(emptyList(), emptyMap())

        // Only cached categories need to serve new filters synchronously during navigation.
        fun fromUnique(rows: List<FileItem>, indexTags: Boolean = false): DirectoryListing {
            if (rows.isEmpty()) return EMPTY
            if (!indexTags) return DirectoryListing(rows, null)
            val groups = mutableMapOf<ColorTag, MutableList<FileItem>>()
            for (row in rows) {
                val tag = row.colorTag ?: continue
                groups.getOrPut(tag) { ArrayList() }.add(row)
            }
            return DirectoryListing(rows, groups.mapValues { fromUnique(it.value) })
        }
    }
}

/** Drag selection accesses individual indices. Avoid mapping the whole directory on every page. */
internal fun List<FileItem>.pathView(): List<String> = object : AbstractList<String>() {
    override val size get() = this@pathView.size
    override fun get(index: Int) = this@pathView[index].path
}
