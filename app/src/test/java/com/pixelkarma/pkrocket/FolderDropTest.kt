package com.pixelkarma.pkrocket

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FolderDropTest {
    @Test fun headersHighlightAndAppendRegardlessOfExpansionOrContents() {
        for (expanded in listOf(false, true)) {
            for (count in listOf(0, 3)) {
                for (position in listOf(.25f, .5f, .74f)) {
                    assertEquals(FolderDrop(count, true), folderDrop(null, count, expanded, position))
                }
            }
        }
    }

    @Test fun edgesAndChildRowsKeepTheirInsertionPositions() {
        assertNull(folderDrop(null, 3, true, .1f))
        assertNull(folderDrop(null, 3, false, .9f))
        assertEquals(FolderDrop(0, false), folderDrop(null, 3, true, .75f))
        assertEquals(FolderDrop(1, false), folderDrop(1, 3, true, .4f))
        assertEquals(FolderDrop(2, false), folderDrop(1, 3, true, .6f))
    }
}
