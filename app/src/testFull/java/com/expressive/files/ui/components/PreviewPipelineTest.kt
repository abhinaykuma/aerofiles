package com.expressive.files.ui.components

import com.expressive.files.BuildConfig
import com.expressive.files.data.*
import com.expressive.files.ui.screens.overviewState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import org.junit.Assert.*
import org.junit.Test

class PreviewPipelineTest {
    private val clip = FileItem(
        "1", "a.mp4", "/a.mp4", "/", StorageVolumeKind.INTERNAL, false, FileCategory.VIDEOS,
        "mp4", "video", 42, "42 B", 10, "Today", "video/mp4",
        thumbnailUri = "content://media/external/video/media/1"
    )

    @Test fun githubOverviewIgnoresBrowserUpdatesButKeepsVisibleState() {
        assertTrue(BuildConfig.OPTIMIZE_FILE_LISTINGS)
        val original = FileManagerUiState(recentFiles = listOf(clip), hasAllFilesAccess = true)
        val changed = original.copy(directoryItems = listOf(clip), searchQuery = "query",
            currentPath = "/test", selectedPaths = setOf(clip.path), statusBanner = "Working")
        assertEquals(original.overviewState(), changed.overviewState())
        assertTrue(changed.overviewState().directoryItems.isEmpty())
        assertNotEquals(original.overviewState(), original.copy(hasAllFilesAccess = false).overviewState())
        assertNotEquals(original.overviewState(), original.copy(isVaultUnlocked = true).overviewState())
        assertNotEquals(original.overviewState(), original.copy(isStorageCardExpanded = true).overviewState())
        assertNotEquals(original.overviewState(), original.copy(recentFiles = emptyList()).overviewState())
        assertNotEquals(original.overviewState(), original.copy(categoryOrder = listOf(FileCategory.VIDEOS)).overviewState())
        assertNotEquals(original.overviewState(), original.copy(appearance = AppearanceSettings(showFileExtensions = false)).overviewState())
        assertNotEquals(original.overviewState(), original.copy(cleanupScanStatus = CleanerLoadStatus.SCANNING).overviewState())
    }

    @Test fun recentAndListSizesShareABucketWithoutExceedingDecodeLimit() {
        assertEquals(previewEdge(88, 128), previewEdge(92, 256))
        assertEquals(64, previewEdge(35, 256))
        assertEquals(128, previewEdge(175, 128))
        assertEquals(48, previewEdge(40, 48))
        for (size in 64..256) assertTrue(previewEdge(size, 256) in size..minOf(size + 31, 256))
    }

    @Test fun previewIdentityTracksContentAndSizeButIgnoresBadges() {
        val model = clip.previewModel(96) as VideoPreview
        assertEquals(model, clip.copy(isBookmarked = true, formattedDate = "Now").previewModel(96))
        assertNotEquals(model, clip.copy(modifiedMillis = 11).previewModel(96))
        assertNotEquals(model, clip.copy(sizeBytes = 43).previewModel(96))
        assertNotEquals(model, clip.copy(thumbnailUri = "content://other").previewModel(96))
        assertNotEquals(model, clip.previewModel(128))
        assertEquals(clip.thumbnailUri, clip.copy(category = FileCategory.IMAGES).previewModel(96))
        assertTrue(clip.copy(extension = "pdf", category = FileCategory.PDFS).previewModel(96) is FilePreviewKey)
    }

    @Test fun foldersEncryptedFilesAndUnsupportedDocumentsNeverRequestPreviews() {
        assertNull(clip.copy(isDirectory = true).previewModel(96))
        assertNull(clip.copy(isEncrypted = true).previewModel(96))
        assertNull(clip.copy(volumeKind = StorageVolumeKind.VAULT).previewModel(96))
        assertNull(clip.copy(extension = "txt", category = FileCategory.DOCUMENTS).previewModel(96))
    }

    @Test fun duplicateRequestsShareDiskReadAndDecode() = runBlocking {
        val work = ThumbnailFlights<String>()
        val resume = CompletableDeferred<Unit>()
        var reads = 0
        var decodes = 0
        suspend fun request() = work.load("clip") {
            reads++
            resume.await()
            decodes++
            "frame"
        }
        val a = async(start = CoroutineStart.UNDISPATCHED) { request() }
        val b = async(start = CoroutineStart.UNDISPATCHED) { request() }
        resume.complete(Unit)
        assertEquals("frame", a.await())
        assertEquals("frame", b.await())
        assertEquals(1, reads)
        assertEquals(1, decodes)
    }

    @Test fun cancelledOwnerLetsWaitingRowRetryAndCancelledWaiterDoesNotStopOwner() = runBlocking {
        val work = ThumbnailFlights<String>()
        val owner = async(start = CoroutineStart.UNDISPATCHED) { work.load("clip") { awaitCancellation() } }
        val gone = async(start = CoroutineStart.UNDISPATCHED) { work.load("clip") { "gone" } }
        gone.cancelAndJoin()
        assertTrue(owner.isActive)
        val waiting = async(start = CoroutineStart.UNDISPATCHED) { work.load("clip") { "new" } }
        owner.cancelAndJoin()
        assertEquals("new", waiting.await())
        assertNull(work.load("clip") { null })
        assertEquals("later", work.load("clip") { "later" })
    }

    @Test fun slowDecodeDoesNotBlockOtherKeysAndFailureAllowsRetry() = runBlocking {
        val work = ThumbnailFlights<String>()
        val gate = Semaphore(1, 1)
        val slow = async(start = CoroutineStart.UNDISPATCHED) {
            work.load("slow") { gate.acquire(); "done" }
        }
        assertEquals("other", work.load("fast") { "other" })
        gate.release()
        assertEquals("done", slow.await())
        assertNull(work.load("bad") { error("unreadable") })
        assertEquals("retry", work.load("bad") { "retry" })
    }
}
