package com.pixelkarma.pkrocket

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsRecoveryTest {
    private val settings = mapOf(
        "home" to """[{"title":"Work","children":["example.app"]}]""",
        "hidden" to """["example.hidden"]""", "rename:example.app" to "Mail",
        "theme" to "night", "clockFont" to "Roboto Slab", "alignment" to 2,
        "notification_dots" to true, "haptic_menu" to false
    )

    @Test fun existingInstallCanRecoverAfterPreferencesDisappear() {
        val original = settings + (DOWNLOADED_UPDATE_VERSION to "0.2.17")
        val backup = missingSettings(original, emptyMap<String, Any>())
        assertEquals(settings, missingSettings(backup, emptyMap<String, Any>()))
    }

    @Test fun newerValuesAndEmptyFoldersArePreserved() {
        val current = settings + mapOf("home" to "[]", "alignment" to 0, "notification_dots" to false)
        assertEquals(emptyMap<String, Any>(), missingSettings(settings, current))
        assertEquals(mapOf("theme" to "night"), missingSettings(settings, current - "theme"))
    }
}
