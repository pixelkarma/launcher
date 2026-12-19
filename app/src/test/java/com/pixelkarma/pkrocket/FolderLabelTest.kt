package com.pixelkarma.pkrocket

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderLabelTest {
    @Test fun emptyMarkerFollowsContentsWithoutChangingTheName() {
        for (name in listOf("Work", "Work…", "Work...  ")) {
            assertEquals("Work...?", folderLabel(name, true))
            assertEquals(if (name.trimEnd().endsWith("...")) "Work..." else "Work…", folderLabel(name, false))
        }
    }
}
