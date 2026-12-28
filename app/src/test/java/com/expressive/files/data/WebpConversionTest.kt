package com.expressive.files.data

import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebpConversionTest {

    @Test
    fun webpCompatibilityHelpers_respectApi30LosslessAndLegacyQuality100() {
        assertTrue(ImageProcessor.isNativeWebpLosslessSupported(Build.VERSION_CODES.R))
        assertFalse(ImageProcessor.isNativeWebpLosslessSupported(Build.VERSION_CODES.Q))
        assertEquals(
            100,
            ImageProcessor.effectiveWebpQuality(quality = 80, lossless = true, sdkInt = Build.VERSION_CODES.Q)
        )
        assertEquals(
            80,
            ImageProcessor.effectiveWebpQuality(quality = 80, lossless = true, sdkInt = Build.VERSION_CODES.R)
        )
        assertEquals(
            75,
            ImageProcessor.effectiveWebpQuality(quality = 75, lossless = false, sdkInt = Build.VERSION_CODES.Q)
        )
    }

    @Test
    fun calculateCompressionSavingsPercent_handlesShrinkAndExpansion() {
        assertEquals(60, ImageProcessor.calculateCompressionSavingsPercent(1_000_000L, 400_000L))
        assertEquals(-25, ImageProcessor.calculateCompressionSavingsPercent(1_000_000L, 1_250_000L))
        assertEquals(0, ImageProcessor.calculateCompressionSavingsPercent(0L, 500L))
    }

    @Test
    fun estimateConvertedSizeBytes_scalesDownWhenResizeEdgeIsProvided() {
        val fullSize = ImageProcessor.estimateConvertedSizeBytes(
            width = 4000,
            height = 3000,
            originalBytes = 4_200_000L,
            fmt = ImageOutputFormat.WEBP,
            quality = 82,
            webpLossless = false,
            maxResizeEdgePx = null
        )
        val resizedSize = ImageProcessor.estimateConvertedSizeBytes(
            width = 4000,
            height = 3000,
            originalBytes = 4_200_000L,
            fmt = ImageOutputFormat.WEBP,
            quality = 82,
            webpLossless = false,
            maxResizeEdgePx = 1080
        )
        assertTrue("Expected resized estimate ($resizedSize) < full estimate ($fullSize)", resizedSize < fullSize)
        assertTrue(resizedSize >= 512L)
    }
}
