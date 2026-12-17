package com.expressive.files

import com.expressive.files.data.security.TinkKeyManager
import com.expressive.files.domain.fileops.AtomicFileOperations
import java.io.IOException
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.data.canPasteHere
import com.expressive.files.service.WifiTransferServer
import fi.iki.elonen.NanoHTTPD
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReleaseSafetyTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun transientStorageErrorKeepsKeys() {
        assertFalse(TinkKeyManager.isKeystoreOrCryptoFailure(IOException("busy")))
    }

    @Test fun emptyDirectoryCannotReplaceFile() {
        val src = temp.newFolder()
        val dest = temp.newFile().apply { writeText("original") }
        assertTrue(runCatching { AtomicFileOperations.atomicCopy(src, dest) }.isFailure)
        assertFalse(AtomicFileOperations.atomicMove(src, dest))
        assertTrue(src.exists())
        assertEquals("original", dest.readText())
    }

    @Test fun atomicWriteCannotDeleteDirectory() {
        val dir = temp.newFolder()
        assertTrue(runCatching { AtomicFileOperations.atomicWriteBytes(dir, byteArrayOf(1)) }.isFailure)
        assertTrue(dir.isDirectory)
    }

    @Test fun specialVolumesDoNotAcceptRawPaste() {
        for (kind in StorageVolumeKind.entries) {
            assertEquals(kind == StorageVolumeKind.INTERNAL || kind == StorageVolumeKind.REMOVABLE,
                FileManagerUiState(currentVolumeKind = kind).canPasteHere)
        }
    }

    @Test fun wifiProtectsEveryRouteAndRejectsHiddenSegments() {
        val server = WifiTransferServer(temp.root, 0, "secret")
        val auth = "Basic " + java.util.Base64.getEncoder().encodeToString("aero:secret".toByteArray())
        temp.newFolder(".private")
        temp.newFile(".private/inside.txt")
        temp.newFile(".hidden")
        temp.newFile("literal%20name")
        fun status(route: String, path: String, credential: String = auth): Int {
            val type = NanoHTTPD.IHTTPSession::class.java
            val session = java.lang.reflect.Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
                when (method.name) {
                    "getHeaders" -> mapOf("authorization" to credential)
                    "getMethod" -> if (route == "/upload") NanoHTTPD.Method.POST else NanoHTTPD.Method.GET
                    "getUri" -> route
                    "getParameters" -> mapOf("path" to listOf(path))
                    else -> error(method.name)
                }
            } as NanoHTTPD.IHTTPSession
            return server.serve(session).use { it.status.requestStatus }
        }
        listOf("/", "/download", "/upload").forEach {
            assertEquals(401, status(it, "", ""))
            assertEquals(401, status(it, "", "Basic wrong"))
        }
        assertEquals(404, status("/download", ".hidden"))
        assertEquals(404, status("/download", ".private/inside.txt"))
        assertEquals(404, status("/download", "../outside"))
        assertEquals(200, status("/download", "literal%20name"))
    }

    @Test fun uploadRequiresFileAndPreservesExistingName() {
        val source = temp.newFile("source").apply { writeText("new") }
        val original = temp.newFile("report.txt").apply { writeText("old") }
        val server = WifiTransferServer(temp.root, 0)
        fun upload(path: String?): Int {
            val type = NanoHTTPD.IHTTPSession::class.java
            val session = java.lang.reflect.Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
                when (method.name) {
                    "getMethod" -> NanoHTTPD.Method.POST
                    "getUri" -> "/upload"
                    "getParameters" -> mapOf("file" to listOf(original.name))
                    "parseBody" -> {
                        @Suppress("UNCHECKED_CAST")
                        val body = args[0] as MutableMap<String, String>
                        if (path != null) body["file"] = path
                        null
                    }
                    else -> error(method.name)
                }
            } as NanoHTTPD.IHTTPSession
            return server.serve(session).use { it.status.requestStatus }
        }
        assertEquals(400, upload(null))
        assertTrue(upload(source.absolutePath) in 300..399)
        assertEquals("old", original.readText())
        assertEquals("new", temp.root.listFiles().orEmpty().single { it != source && it != original }.readText())
    }
}
