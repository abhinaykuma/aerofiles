package com.expressive.files

import com.expressive.files.data.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class WorkspaceTest {
    @Test fun paneParentStaysOnItsVolume() {
        assertNull(paneParent("/storage/0", "/storage/0"))
        assertNull(paneParent("/storage/02/Download", "/storage/0"))
        assertEquals(File("/storage/0").path, paneParent("/storage/0/DCIM", "/storage/0"))
    }

    @Test fun recentOutputsAreNewestFirstAndBounded() {
        assertEquals(listOf("b","a","c"), recentPaths(listOf("b","a"), listOf("a","c")))
        assertEquals(30, recentPaths((1..40).map { it.toString() }, emptyList()).size)
    }

    @Test fun destinationUsesDocumentsUntilOverridden() {
        val docs = File("/storage/0/Documents")
        assertEquals(File(docs, "AeroFiles"), outputFolder(docs, null))
        assertEquals(File("/storage/0/DCIM"), outputFolder(docs, "/storage/0/DCIM"))
        assertEquals(File(docs, "AeroFiles"), outputFolder(docs, ""))
    }

    @Test fun videoCacheInvalidatesAfterReplacement() {
        val key = videoPreviewKey("/a", 1L, 2L, 192)
        assertNotEquals(key, videoPreviewKey("/a", 2L, 2L, 192))
        assertNotEquals(key, videoPreviewKey("/a", 1L, 3L, 192))
        assertNotEquals(key, videoPreviewKey("/a", 1L, 2L, 320))
    }

    @Test fun stagedEditsNeverPublishTemporaryOrVaultPaths() {
        val cache = File("/data/cache")
        val vault = File("/data/files/vault")
        assertFalse(isPublishable(File(cache, "external_open/doc.pdf"), cache, vault))
        assertFalse(isPublishable(File(vault, "doc.pdf"), cache, vault))
        assertTrue(isPublishable(File("/sdcard/Documents/doc.pdf"), cache, vault))
    }
}
