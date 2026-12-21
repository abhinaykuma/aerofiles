package com.expressive.files.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Environment
import com.expressive.files.data.FileOpener
import com.expressive.files.data.formatFileSize
import fi.iki.elonen.NanoHTTPD
import java.io.File
import java.io.FileInputStream
import java.net.Inet4Address
import java.net.InetAddress
import com.expressive.files.domain.fileops.AtomicFileOperations
import java.net.URLEncoder

/**
 * Embedded NanoHTTPD Wi-Fi PC Transfer server.
 * Serves a responsive browser UI to browse, download, and upload phone files over local Wi-Fi.
 */
class WifiTransferServer(
    private val rootDir: File = Environment.getExternalStorageDirectory(),
    port: Int = 8080,
    password: String? = null,
    bindAddress: String? = null
) : NanoHTTPD(bindAddress, port) {

    private val auth = password?.let {
        require(it.isNotBlank())
        ("Basic " + java.util.Base64.getEncoder().encodeToString("aero:$it".toByteArray())).toByteArray()
    }

    override fun serve(session: IHTTPSession): Response {
        if (auth != null && !java.security.MessageDigest.isEqual(
                auth, session.headers["authorization"].orEmpty().toByteArray())) {
            return newFixedLengthResponse(Response.Status.UNAUTHORIZED, MIME_PLAINTEXT, "Authentication required").apply {
                addHeader("WWW-Authenticate", "Basic realm=\"AeroFiles\", charset=\"UTF-8\"")
            }
        }
        val uriPath = session.uri
        return when {
            session.method == Method.POST && uriPath == "/upload" -> handleUpload(session)
            uriPath == "/download" -> handleDownload(session)
            else -> handleBrowse(session)
        }.apply { addHeader("Cache-Control", "no-store") }
    }

    private fun safeResolve(relative: String): File? {
        return runCatching {
            val clean = relative.trimStart('/', '\\')
            val candidate = if (clean.isEmpty()) rootDir else File(rootDir, clean)
            val canonicalRoot = rootDir.canonicalPath
            val rootPrefix = if (canonicalRoot.endsWith(File.separator)) {
                canonicalRoot
            } else {
                "$canonicalRoot${File.separator}"
            }
            val resolved = candidate.canonicalFile
            val candidateCanonical = resolved.path
            if (candidateCanonical == canonicalRoot || candidateCanonical.startsWith(rootPrefix)) {
                resolved.takeUnless {
                    it.relativeTo(rootDir.canonicalFile).toPath().any { part -> part.toString().startsWith(".") }
                }
            } else {
                null
            }
        }.getOrNull()
    }

    private fun isInsideRoot(target: File): Boolean {
        return runCatching {
            val canonicalRoot = rootDir.canonicalPath
            val rootPrefix = if (canonicalRoot.endsWith(File.separator)) {
                canonicalRoot
            } else {
                "$canonicalRoot${File.separator}"
            }
            val candidateCanonical = target.canonicalPath
            candidateCanonical == canonicalRoot || candidateCanonical.startsWith(rootPrefix)
        }.getOrDefault(false)
    }

    private fun handleBrowse(session: IHTTPSession): Response {
        val rel = session.parameters["path"]?.firstOrNull() ?: ""
        val dir = safeResolve(rel) ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Invalid path")
        if (!dir.exists() || !dir.isDirectory) {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Directory not found")
        }

        val encodedCurrent = URLEncoder.encode(rel, "UTF-8")
        val parentRel = rel.trimEnd('/').substringBeforeLast('/', "")
        val itemsHtml = dir.listFiles().orEmpty()
            .filter { !it.name.startsWith(".") }
            .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
            .joinToString("") { file ->
                val childRel = if (rel.isEmpty()) file.name else "${rel.trimEnd('/')}/${file.name}"
                val encodedChild = URLEncoder.encode(childRel, "UTF-8")
                val link = if (file.isDirectory) {
                    "<a href='/?path=$encodedChild'>📁 ${escapeHtml(file.name)}</a>"
                } else {
                    "<a href='/download?path=$encodedChild'>📄 ${escapeHtml(file.name)}</a>"
                }
                val size = if (file.isDirectory) "Folder" else formatFileSize(file.length())
                "<tr><td>$link</td><td class='sz'>$size</td></tr>"
            }

        val html = """
            <!doctype html>
            <html>
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>AeroFiles Wi-Fi Transfer</title>
              <style>
                body { font-family: system-ui, sans-serif; background:#0f1117; color:#eef0f8; margin:0; padding:24px; }
                .card { max-width:860px; margin:0 auto; background:#191b23; border-radius:24px; padding:24px; }
                h1 { margin-top:0; font-size:24px; }
                .up { display:inline-block; background:#282a33; color:#b8c4ff; padding:8px 14px; border-radius:999px; text-decoration:none; margin-bottom:16px; }
                form { display:flex; gap:10px; margin:16px 0; flex-wrap:wrap; }
                input[type=file] { background:#232530; padding:10px; border-radius:14px; color:#fff; flex:1; }
                button { background:#b8c4ff; color:#001453; border:none; padding:10px 18px; border-radius:999px; font-weight:700; cursor:pointer; }
                table { width:100%; border-collapse:collapse; }
                td { padding:10px 8px; border-bottom:1px solid #2a2c37; }
                a { color:#d8e0ff; text-decoration:none; }
                .sz { text-align:right; color:#9da3b8; font-size:13px; }
              </style>
            </head>
            <body>
              <div class="card">
                <h1>AeroFiles Wi-Fi PC Transfer</h1>
                <div>Path: /${escapeHtml(rel)}</div>
                <form method="POST" action="/upload?path=$encodedCurrent" enctype="multipart/form-data">
                  <input type="file" name="file" required />
                  <button type="submit">Upload to Phone</button>
                </form>
                ${if (rel.isNotEmpty()) "<a class='up' href='/?path=${URLEncoder.encode(parentRel, "UTF-8")}'>⬆ Up One Level</a>" else ""}
                <table>$itemsHtml</table>
              </div>
            </body>
            </html>
        """.trimIndent()
        return newFixedLengthResponse(Response.Status.OK, "text/html", html)
    }

    private fun handleDownload(session: IHTTPSession): Response {
        val rel = session.parameters["path"]?.firstOrNull() ?: ""
        val file = safeResolve(rel) ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Invalid path")
        if (!file.exists() || !file.isFile) {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "File not found")
        }
        val mime = FileOpener.resolveMimeType(file.name)
        return try {
            val res = newFixedLengthResponse(Response.Status.OK, mime, FileInputStream(file), file.length())
            val safeHeaderName = file.name.replace("\"", "_").replace("\r", "").replace("\n", "")
            res.addHeader("Content-Disposition", "attachment; filename=\"$safeHeaderName\"")
            res
        } catch (e: Exception) {
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Download failed: ${e.message}")
        }
    }

    @Synchronized
    private fun handleUpload(session: IHTTPSession): Response {
        val rel = session.parameters["path"]?.firstOrNull() ?: ""
        val targetDir = safeResolve(rel) ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Invalid path")
        if (!targetDir.exists() || !targetDir.isDirectory) {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Target directory not found")
        }
        val files = HashMap<String, String>()
        return try {
            session.parseBody(files)
            val tmpPath = files["file"]?.takeIf { it.isNotBlank() }
                ?: return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Missing upload")
            val rawName = session.parameters["file"]?.firstOrNull() ?: "uploaded_file"
            val safeName = AtomicFileOperations.sanitizeExternalFileName(File(rawName).name)
            val dest = AtomicFileOperations.uniqueChild(targetDir, safeName)
            if (!isInsideRoot(dest)) {
                return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "Invalid upload path")
            }
            AtomicFileOperations.atomicCopy(File(tmpPath), dest)
            val resp = newFixedLengthResponse(Response.Status.REDIRECT, MIME_HTML, "")
            resp.addHeader("Location", "/?path=${URLEncoder.encode(rel, "UTF-8")}")
            resp
        } catch (e: Exception) {
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Upload failed: ${e.message}")
        }
    }

    private fun escapeHtml(text: String): String =
        text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")

    companion object {
        internal fun lanAddress(addresses: List<InetAddress>): String? =
            addresses.filterIsInstance<Inet4Address>().firstOrNull {
                !it.isLoopbackAddress && !it.isAnyLocalAddress && !it.isLinkLocalAddress && !it.isMulticastAddress
            }?.hostAddress

        @Suppress("DEPRECATION")
        fun resolveDeviceIpAddress(context: Context): String? {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
            // The default network may be a VPN or mobile data, even with a working local Wi-Fi.
            val active = cm.activeNetwork
            return (listOfNotNull(active) + cm.allNetworks).distinct().firstNotNullOfOrNull { network ->
                val caps = cm.getNetworkCapabilities(network) ?: return@firstNotNullOfOrNull null
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@firstNotNullOfOrNull null
                lanAddress(cm.getLinkProperties(network)?.linkAddresses.orEmpty().map { it.address })
            }
        }
    }
}
