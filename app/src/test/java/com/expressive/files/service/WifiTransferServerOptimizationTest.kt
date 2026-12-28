package com.expressive.files.service

import fi.iki.elonen.NanoHTTPD
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.lang.reflect.Proxy
import java.util.zip.GZIPInputStream

class WifiTransferServerOptimizationTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun mockSession(
        route: String = "/",
        params: Map<String, List<String>> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
        method: NanoHTTPD.Method = NanoHTTPD.Method.GET
    ): NanoHTTPD.IHTTPSession {
        val type = NanoHTTPD.IHTTPSession::class.java
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, m, _ ->
            when (m.name) {
                "getHeaders" -> headers
                "getMethod" -> method
                "getUri" -> route
                "getParameters" -> params
                else -> error("Unexpected session call: ${m.name}")
            }
        } as NanoHTTPD.IHTTPSession
    }

    @Test
    fun browsePagination_limitsItemsPerPageAndClampsOutOfRangePages() {
        repeat(500) { idx ->
            temp.newFile("file_${idx.toString().padStart(4, '0')}.txt").writeText("ok")
        }
        val server = WifiTransferServer(rootDir = temp.root, port = 0)

        val page1 = server.serve(
            mockSession(params = mapOf("path" to listOf(""), "page" to listOf("1"), "pageSize" to listOf("75")))
        ).use { resp ->
            assertEquals(200, resp.status.requestStatus)
            resp.data.readBytes().toString(Charsets.UTF_8)
        }
        assertTrue(page1.contains("Page 1 of 7 (500 items)"))
        assertTrue(page1.contains("file_0000.txt"))
        assertFalse(page1.contains("file_0075.txt"))

        val clamped = server.serve(
            mockSession(params = mapOf("path" to listOf(""), "page" to listOf("999"), "pageSize" to listOf("1000")))
        ).use { resp ->
            assertEquals(200, resp.status.requestStatus)
            resp.data.readBytes().toString(Charsets.UTF_8)
        }
        // pageSize clamped to MAX_PAGE_SIZE = 100 -> 500 items = 5 pages -> page 5
        assertTrue(clamped.contains("Page 5 of 5 (500 items)"))
        assertTrue(clamped.contains("file_0499.txt"))
        assertFalse(clamped.contains("file_0000.txt"))
    }

    @Test
    fun browseGzipNegotiation_compressesHtmlWhenAcceptedAndNeverCompressesDownloads() {
        repeat(200) { idx ->
            temp.newFile("doc_${idx.toString().padStart(3, '0')}.pdf").writeText("pdf")
        }
        val binary = temp.newFile("photo.jpg").apply { writeBytes(ByteArray(2048) { (it % 127).toByte() }) }
        val server = WifiTransferServer(rootDir = temp.root, port = 0)

        val plainBytes = server.serve(mockSession(headers = emptyMap())).use { resp ->
            assertNull(resp.getHeader("Content-Encoding"))
            assertEquals("Accept-Encoding", resp.getHeader("Vary"))
            resp.data.readBytes()
        }

        val gzippedBytes = server.serve(
            mockSession(headers = mapOf("accept-encoding" to "deflate, gzip;q=0.9"))
        ).use { resp ->
            assertEquals("gzip", resp.getHeader("Content-Encoding"))
            assertEquals("Accept-Encoding", resp.getHeader("Vary"))
            resp.data.readBytes()
        }
        assertTrue("Expected gzip wire bytes (${gzippedBytes.size}) < plain (${plainBytes.size})", gzippedBytes.size < plainBytes.size)
        val roundTrip = GZIPInputStream(gzippedBytes.inputStream()).readBytes()
        assertEquals(plainBytes.toString(Charsets.UTF_8), roundTrip.toString(Charsets.UTF_8))

        // q=0 must disable gzip
        server.serve(mockSession(headers = mapOf("accept-encoding" to "gzip;q=0"))).use { resp ->
            assertNull(resp.getHeader("Content-Encoding"))
        }

        // Binary download must never be gzipped
        server.serve(
            mockSession(
                route = "/download",
                params = mapOf("path" to listOf(binary.name)),
                headers = mapOf("accept-encoding" to "gzip")
            )
        ).use { resp ->
            assertNull(resp.getHeader("Content-Encoding"))
            assertEquals(2048, resp.data.readBytes().size)
        }
    }
}
