package com.expressive.files

import com.expressive.files.data.*
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.service.WifiTransferServer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FeedbackTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun wifiServesActualPortWithoutCachingPrivateListings() {
        temp.newFile("receipt.txt")
        val server = WifiTransferServer(temp.root, 0, "test")
        server.start()
        try {
            val url = java.net.URI("http://127.0.0.1:${server.listeningPort}/").toURL()
            fun connect() = (url.openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 3000
            }
            assertEquals(401, connect().responseCode)
            val request = connect()
            request.setRequestProperty("Authorization", "Basic " +
                java.util.Base64.getEncoder().encodeToString("aero:test".toByteArray()))
            assertTrue(request.inputStream.bufferedReader().use { it.readText() }.contains("receipt.txt"))
            assertEquals("no-store", request.getHeaderField("Cache-Control"))
        } finally {
            server.stop()
        }
    }

    @Test fun springProfilesHaveDistinctReboundAndResponse() {
        val original = MotionSpecs.currentFeel
        try {
            val specs = MotionFeel.entries.associateWith {
                MotionSpecs.currentFeel = it
                MotionSpecs.expressiveSpring<Float>()
            }
            val quick = specs.getValue(MotionFeel.SNAPPY)
            val playful = specs.getValue(MotionFeel.EXPRESSIVE)
            val soft = specs.getValue(MotionFeel.GENTLE)
            assertTrue(quick.stiffness > playful.stiffness && playful.stiffness > soft.stiffness)
            assertTrue(playful.dampingRatio < 0.75f)
            assertTrue(quick.dampingRatio >= 0.88f)
            assertEquals(1f, soft.dampingRatio, 0.001f)
        } finally { MotionSpecs.currentFeel = original }
    }

    @Test fun bookmarksArePerVideoAndClearedAtCompletion() {
        val first = videoBookmarkKey("/Movies/a.mp4", 42)
        assertNotEquals(first, videoBookmarkKey("/Movies/b.mp4", 42))
        assertNotEquals(first, videoBookmarkKey("/Movies/a.mp4", 333))
        assertFalse(first.contains("Movies"))
        assertEquals(1234L, videoCheckpoint(1234, 5000, false))
        assertEquals(0L, videoCheckpoint(5000, 5000, false))
        assertEquals(0L, videoCheckpoint(4900, 5000, true))
        assertNull(videoCheckpoint(0, -1, false))
    }

    @Test fun cleanerUsesAllScannedFilesAndIgnoresNewArrivals() {
        repeat(75) { temp.newFile("file$it").writeText("x".repeat(it + 1)) }
        temp.newFile(".nomedia")
        val group = MessagingCleanerRepository().scanGroup("test", "app" to "photos", listOf(temp.root.path))
        temp.newFile("later")
        val snapshot = requireNotNull(group)
        assertEquals(50, snapshot.items.size)
        assertEquals(75, snapshot.scannedPaths.size)
        assertEquals(2850L, snapshot.totalBytes)
        assertFalse(snapshot.scannedPaths.any { it.endsWith("later") || it.endsWith(".nomedia") })
    }

    @Test fun wifiNeverAdvertisesLoopbackOrIpv6() {
        val ips = listOf("127.0.0.1", "::1", "0.0.0.0", "169.254.22.1", "192.168.1.110")
            .map { java.net.InetAddress.getByName(it) }
        assertNull(WifiTransferServer.lanAddress(ips.dropLast(1)))
        assertEquals("192.168.1.110", WifiTransferServer.lanAddress(ips))
    }

    @Test fun repeatedExternalOpensIgnoreTemporaryNames() {
        val uri = "content://media/external/video/media/302"
        assertEquals(videoIdentity("/cache/external_open/1_clip.mp4", uri, "a"),
            videoIdentity("/cache/external_open/2_clip.mp4", uri, "b"))
        assertEquals("/Movies/clip.mp4", videoIdentity("/Movies/clip.mp4", uri, "a"))
    }
}
