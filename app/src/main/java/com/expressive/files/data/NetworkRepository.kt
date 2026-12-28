package com.expressive.files.data

import android.content.ComponentCallbacks2
import android.content.Context
import android.util.LruCache
import com.expressive.files.data.security.NetworkSecretsStore
import com.expressive.files.domain.fileops.AtomicFileOperations
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import com.thegrizzlylabs.sardineandroid.impl.OkHttpSardine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import java.io.File
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.EnumSet
import kotlin.coroutines.CoroutineContext

/**
 * SMB (smbj), FTP (commons-net), and WebDAV (sardine-android) client repository.
 * Server configs and passwords are stored inside a Tink AEAD-encrypted DataStore
 * (`network_secrets_v2.tink`) anchored to Android Keystore, with lazy migration from
 * legacy `EncryptedSharedPreferences`.
 */
class NetworkRepository(private val context: Context) {
    private data class CachedRemoteListing(
        val fetchedAtMillis: Long,
        val entries: List<RemoteEntry>
    )

    // Bounded remote listing cache (max 16 directories, 15s TTL) to avoid repeating SMB/FTP/WebDAV round-trips.
    private val remoteListingCache = LruCache<String, CachedRemoteListing>(16)

    fun invalidateRemoteListingCache() {
        synchronized(remoteListingCache) { remoteListingCache.evictAll() }
    }

    @Suppress("DEPRECATION")
    fun trimMemoryCaches(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE) {
            invalidateRemoteListingCache()
        } else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            synchronized(remoteListingCache) { remoteListingCache.trimToSize(remoteListingCache.maxSize() / 2) }
        }
    }

    private fun webDavClient(config: NetworkConnectionConfig, password: String): OkHttpSardine =
        OkHttpSardine().also { if (config.username.isNotBlank()) it.setCredentials(config.username, password) }

    private fun webDavScheme(config: NetworkConnectionConfig): String {
        val http = config.host.startsWith("http://", ignoreCase = true) ||
            (config.port == 80 && !config.host.startsWith("https://", ignoreCase = true))
        require(!http || !com.expressive.files.BuildConfig.IS_PLAY_STORE) {
            "Use HTTPS for WebDAV in the Google Play edition."
        }
        return if (http) "http" else "https"
    }


    private val secretsStore by lazy { NetworkSecretsStore.create(context) }

    suspend fun loadSavedConnections(): List<NetworkConnectionConfig> = withContext(Dispatchers.IO) {
        secretsStore.loadConnections()
    }

    suspend fun saveConnection(config: NetworkConnectionConfig, password: String) = withContext(Dispatchers.IO) {
        secretsStore.saveConnection(config, password)
    }

    suspend fun getPassword(connectionId: String): String = withContext(Dispatchers.IO) {
        secretsStore.getPassword(connectionId)
    }

    suspend fun deleteConnection(connectionId: String) = withContext(Dispatchers.IO) {
        secretsStore.deleteConnection(connectionId)
    }

    suspend fun listRemoteDirectory(
        config: NetworkConnectionConfig,
        password: String,
        subPath: String = "",
        forceRefresh: Boolean = false
    ): Result<List<RemoteEntry>> = withContext(Dispatchers.IO) {
        val cacheKey = "${config.id}|${config.protocol}|${config.host}:${config.port}|${config.shareOrBasePath}|$subPath"
        val cacheable = config.username.isBlank() && password.isEmpty()
        if (cacheable && !forceRefresh) {
            val cached = synchronized(remoteListingCache) { remoteListingCache.get(cacheKey) }
            if (cached != null && (System.currentTimeMillis() - cached.fetchedAtMillis) <= 15_000L) {
                return@withContext Result.success(cached.entries)
            }
        }
        runCatching {
            val listed = when (config.protocol) {
                NetworkProtocol.SMB.name -> listSmb(config, password, subPath)
                NetworkProtocol.FTP.name -> listFtp(config, password, subPath)
                NetworkProtocol.WEBDAV.name -> listWebDav(config, password, subPath)
                else -> emptyList()
            }
            if (cacheable) synchronized(remoteListingCache) {
                remoteListingCache.put(cacheKey, CachedRemoteListing(System.currentTimeMillis(), listed))
            }
            listed
        }
    }

    suspend fun downloadRemoteFile(
        config: NetworkConnectionConfig,
        password: String,
        remotePath: String,
        fileName: String,
        destDir: File
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            destDir.mkdirs()
            val safeName = File(fileName).name.ifBlank { "download" }
            val outFile = File(destDir, safeName)
            when (config.protocol) {
                NetworkProtocol.SMB.name -> downloadSmb(config, password, remotePath, outFile, coroutineContext)
                NetworkProtocol.FTP.name -> downloadFtp(config, password, remotePath, outFile, coroutineContext)
                NetworkProtocol.WEBDAV.name -> downloadWebDav(config, password, remotePath, outFile, coroutineContext)
                else -> throw IllegalStateException("Unknown protocol")
            }
            Result.success(outFile)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun listSmb(config: NetworkConnectionConfig, password: String, subPath: String): List<RemoteEntry> {
        val client = SMBClient()
        return client.use { smb ->
            val connection = smb.connect(config.host, config.port.takeIf { it > 0 } ?: 445)
            connection.use { conn ->
                val auth = AuthenticationContext(config.username, password.toCharArray(), "")
                val session = conn.authenticate(auth)
                session.use { sess ->
                    val shareName = config.shareOrBasePath.trim('/').ifBlank { "Shared" }
                    sess.connectShare(shareName).use { share ->
                        require(share is DiskShare) { "Expected an SMB disk share" }
                        val dirPath = subPath.trim('/')
                        share.list(dirPath)
                            .filter { it.fileName != "." && it.fileName != ".." }
                            .map { info ->
                                val isDir = (info.fileAttributes and 0x10L) != 0L
                                val size = info.endOfFile
                                val childPath = if (dirPath.isEmpty()) info.fileName else "$dirPath/${info.fileName}"
                                RemoteEntry(
                                    name = info.fileName,
                                    remotePath = childPath,
                                    isDirectory = isDir,
                                    sizeBytes = size,
                                    sizeLabel = if (isDir) "Folder" else formatFileSize(size)
                                )
                            }
                            .sortedWith(compareByDescending<RemoteEntry> { it.isDirectory }.thenBy { it.name })
                    }
                }
            }
        }
    }

    private fun downloadSmb(
        config: NetworkConnectionConfig,
        password: String,
        remotePath: String,
        outFile: File,
        ctx: CoroutineContext
    ) {
        SMBClient().use { smb ->
            smb.connect(config.host, config.port.takeIf { it > 0 } ?: 445).use { conn ->
                conn.authenticate(AuthenticationContext(config.username, password.toCharArray(), "")).use { sess ->
                    val shareName = config.shareOrBasePath.trim('/').ifBlank { "Shared" }
                    sess.connectShare(shareName).use { share ->
                        require(share is DiskShare) { "Expected an SMB disk share" }
                        share.openFile(
                            remotePath,
                            EnumSet.of(AccessMask.GENERIC_READ),
                            null,
                            SMB2ShareAccess.ALL,
                            SMB2CreateDisposition.FILE_OPEN,
                            null
                        ).use { smbFile ->
                            smbFile.inputStream.use { input ->
                                AtomicFileOperations.atomicWrite(outFile, allowEmpty = true) { output ->
                                    copyStreamCancellable(input, output, ctx)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun listFtp(config: NetworkConnectionConfig, password: String, subPath: String): List<RemoteEntry> {
        val ftp = FTPClient()
        try {
            ftp.connectTimeout = 8000
            ftp.setDataTimeout(java.time.Duration.ofSeconds(15))
            ftp.defaultTimeout = 15000
            ftp.connect(config.host, config.port.takeIf { it > 0 } ?: 21)
            ftp.soTimeout = 15000
            if (!ftp.login(config.username.ifBlank { "anonymous" }, password)) {
                throw IllegalStateException("FTP login failed")
            }
            ftp.enterLocalPassiveMode()
            ftp.setFileType(FTP.BINARY_FILE_TYPE)
            val base = subPath.ifBlank { config.shareOrBasePath.ifBlank { "/" } }
            return ftp.listFiles(base).map { f ->
                val childPath = if (base.endsWith("/")) "$base${f.name}" else "$base/${f.name}"
                RemoteEntry(
                    name = f.name,
                    remotePath = childPath,
                    isDirectory = f.isDirectory,
                    sizeBytes = f.size,
                    sizeLabel = if (f.isDirectory) "Folder" else formatFileSize(f.size)
                )
            }.sortedWith(compareByDescending<RemoteEntry> { it.isDirectory }.thenBy { it.name })
        } finally {
            runCatching { ftp.logout() }
            runCatching { ftp.disconnect() }
        }
    }

    private fun downloadFtp(
        config: NetworkConnectionConfig,
        password: String,
        remotePath: String,
        outFile: File,
        ctx: CoroutineContext
    ) {
        val ftp = FTPClient()
        try {
            ftp.connectTimeout = 8000
            ftp.setDataTimeout(java.time.Duration.ofSeconds(15))
            ftp.defaultTimeout = 15000
            ftp.connect(config.host, config.port.takeIf { it > 0 } ?: 21)
            ftp.soTimeout = 15000
            if (!ftp.login(config.username.ifBlank { "anonymous" }, password)) {
                throw IllegalStateException("FTP login failed")
            }
            ftp.enterLocalPassiveMode()
            ftp.setFileType(FTP.BINARY_FILE_TYPE)
            AtomicFileOperations.atomicWrite(outFile, allowEmpty = true) { fos ->
                val cancellableOut = object : FilterOutputStream(fos) {
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        ctx.ensureActive()
                        out.write(b, off, len)
                    }

                    override fun write(b: Int) {
                        ctx.ensureActive()
                        out.write(b)
                    }
                }
                if (!ftp.retrieveFile(remotePath, cancellableOut)) {
                    throw IllegalStateException("FTP download failed")
                }
            }
        } finally {
            runCatching { ftp.logout() }
            runCatching { ftp.disconnect() }
        }
    }

    private fun listWebDav(config: NetworkConnectionConfig, password: String, subPath: String): List<RemoteEntry> {
        val sardine = webDavClient(config, password)
        val baseUrl = buildWebDavUrl(config, subPath)
        val resources = sardine.list(baseUrl)
        return resources.drop(1).map { res ->
            RemoteEntry(
                name = res.name,
                remotePath = res.path,
                isDirectory = res.isDirectory,
                sizeBytes = res.contentLength,
                sizeLabel = if (res.isDirectory) "Folder" else formatFileSize(res.contentLength)
            )
        }.sortedWith(compareByDescending<RemoteEntry> { it.isDirectory }.thenBy { it.name })
    }

    private fun downloadWebDav(
        config: NetworkConnectionConfig,
        password: String,
        remotePath: String,
        outFile: File,
        ctx: CoroutineContext
    ) {
        val sardine = webDavClient(config, password)
        val fullUrl = if (remotePath.startsWith("http")) remotePath else {
            val cleanHost = config.host.removePrefix("https://").removePrefix("http://").trimEnd('/')
            val scheme = webDavScheme(config)
            "$scheme://$cleanHost:${config.port}$remotePath"
        }
        sardine.get(fullUrl).use { input ->
            AtomicFileOperations.atomicWrite(outFile, allowEmpty = true) { output ->
                copyStreamCancellable(input, output, ctx)
            }
        }
    }

    private fun copyStreamCancellable(input: InputStream, output: OutputStream, ctx: CoroutineContext) {
        val buf = ByteArray(16 * 1024)
        while (true) {
            ctx.ensureActive()
            val n = input.read(buf)
            if (n <= 0) break
            output.write(buf, 0, n)
        }
    }

    private fun buildWebDavUrl(config: NetworkConnectionConfig, subPath: String): String {
        val cleanHost = config.host.removePrefix("https://").removePrefix("http://").trimEnd('/')
        val scheme = webDavScheme(config)
        val base = config.shareOrBasePath.trim('/').let { if (it.isEmpty()) "" else "/$it" }
        val sub = subPath.trim('/').let { if (it.isEmpty()) "" else "/$it" }
        return "$scheme://$cleanHost:${config.port}$base$sub/"
    }
}
