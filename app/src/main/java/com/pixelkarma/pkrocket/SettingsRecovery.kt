package com.pixelkarma.pkrocket

import android.content.SharedPreferences

internal const val DOWNLOADED_UPDATE_VERSION = "downloaded_update_version"

// Keep existing values authoritative, including false, zero and intentionally empty lists.
internal fun missingSettings(source: Map<String, *>, destination: Map<String, *>) =
    source.filter { (key, value) ->
        key != DOWNLOADED_UPDATE_VERSION && key !in destination &&
            (value is String || value is Int || value is Boolean)
    }

internal fun SharedPreferences.restoreMissingFrom(source: SharedPreferences) {
    val missing = missingSettings(source.all, all)
    if (missing.isEmpty()) return
    val editor = edit()
    for ((key, value) in missing) {
        when (value) {
            is String -> editor.putString(key, value)
            is Int -> editor.putInt(key, value)
            is Boolean -> editor.putBoolean(key, value)
        }
    }
    editor.apply()
}
