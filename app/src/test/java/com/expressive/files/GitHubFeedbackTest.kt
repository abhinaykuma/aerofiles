package com.expressive.files

import com.expressive.files.data.*
import com.expressive.files.ui.components.VideoDecoderFallback
import com.expressive.files.ui.reactive.swipeCommits
import org.junit.Assert.*
import org.junit.Test

class GitHubFeedbackTest {
    @Test fun videoDecodeFailureRetriesOnlyOnceAndLeavesOtherErrorsAlone() {
        val fallback = VideoDecoderFallback()
        assertFalse(fallback.retry(androidx.media3.common.PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
        assertFalse(fallback.softwareOnly)
        assertTrue(fallback.retry(androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertTrue(fallback.softwareOnly)
        assertFalse(fallback.retry(androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertFalse(fallback.retry(androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
    }

    @Test fun boundsOnlyDecodeReturnsNullEvenForAValidImage() {
        var probed = false
        assertTrue(readImageBounds({ byteArrayOf(42).inputStream() }) {
            probed = it.read() == 42
            null
        })
        assertTrue(probed)
        assertFalse(readImageBounds({ null }) { error("No stream") })
    }

    @Test fun shortFlickWhenScrollingCannotCommitASwipe() {
        assertFalse(swipeCommits(0.20f, 0.65f, -3000f))
        assertFalse(swipeCommits(0.55f, 0.65f, 3200f))
        assertTrue(swipeCommits(0.7f, 0.65f, 0f))
    }

    @Test fun deletionWarningsReflectActualDestination() {
        assertTrue(StorageVolumeKind.TRASH.deletesPermanently)
        assertTrue(StorageVolumeKind.VAULT.deletesPermanently)
        assertFalse(StorageVolumeKind.INTERNAL.deletesPermanently)
        assertFalse(StorageVolumeKind.REMOVABLE.deletesPermanently)
    }

    @Test fun startupPreferenceOnlyAppliesToFreshLaunch() {
        assertEquals(AppDestination.HOME, initialDestination(false, null))
        assertEquals(AppDestination.BROWSE, initialDestination(true, null))
        assertEquals(AppDestination.TOOLS, initialDestination(true, AppDestination.TOOLS))
        assertEquals(AppDestination.BROWSE, initialDestination(false, AppDestination.BROWSE))
    }
}
