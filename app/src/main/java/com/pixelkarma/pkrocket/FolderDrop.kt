package com.pixelkarma.pkrocket

internal data class FolderDrop(val index: Int, val highlightName: Boolean)

internal fun folderDrop(
    childIndex: Int?,
    childCount: Int,
    expanded: Boolean,
    rowFraction: Float
): FolderDrop? = when {
    childIndex != null -> FolderDrop(childIndex + if (rowFraction < .5f) 0 else 1, false)
    // The center of every folder header accepts apps. Keep the edges for insertion lines.
    rowFraction >= .25f && rowFraction < .75f -> FolderDrop(childCount, true)
    expanded && rowFraction >= .75f -> FolderDrop(0, false)
    else -> null
}
