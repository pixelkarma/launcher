package com.pixelkarma.pkrocket

internal fun folderLabel(title: String, empty: Boolean): String {
    val name = title.trimEnd()
    if (empty) return name.removeSuffix("…").removeSuffix("...") + "...?"
    return if (name.endsWith("…") || name.endsWith("...")) name else "$name…"
}
