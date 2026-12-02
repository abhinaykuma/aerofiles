package com.expressive.files.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import com.thegrizzlylabs.sardineandroid.impl.OkHttpSardine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import java.io.File
import java.io.FileOutputStream
import java.util.EnumSet

/**
 * SMB (smbj), FTP (commons-net), and WebDAV (sardine-android) client repository.
 * All credentials are stored strictly inside EncryptedSharedPreferences (allowBackup="false").
 */
class NetworkRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private val securePrefs by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "aerofiles_network_secrets",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun loadSavedConnections(): List<NetworkConnectionConfig> {
        val raw = securePrefs.getString("saved_connections", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<NetworkConnectionConfig>>(raw) }
            .getOrDefault(emptyList())
    }

    fun saveConnection(config: NetworkConnectionConfig, password: String) {
        val current = loadSavedConnections().filterNot { it.id == config.id } + config
        securePrefs.edit()
            .putString("saved_connections", json.encodeToString(current))
            .putString("pwd_${config.id}", password)
            .apply()
    }

    fun getPassword(connectionId: String): String =
        securePrefs.getString("pwd_$connectionId", "") ?: ""

    fun deleteConnection(connectionId: String) {
        val current = loadSavedConnections().filterNot { it.id == connectionId }
        securePrefs.edit()
            .putString("saved_connections", json.encodeToString(current))
            .remove("pwd_$connectionId")
            .apply()
    }

    suspend fun listRemoteDirectory(
        config: NetworkConnectionConfig,
        password: String,
        subPath: String = ""
    ): Result<List<RemoteEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            when (config.protocol) {
                NetworkProtocol.SMB.name -> listSmb(config, password, subPath)
                NetworkProtocol.FTP.name -> listFtp(config, password, subPath)
                NetworkProtocol.WEBDAV.name -> listWebDav(config, password, subPath)
                else -> emptyList()
            }
        }
    }

    suspend fun downloadRemoteFile(
        config: NetworkConnectionConfig,
        password: String,
        remotePath: String,
        fileName: String,
        destDir: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            destDir.mkdirs()
            val outFile = File(destDir, fileName)
            when (config.protocol) {
                NetworkProtocol.SMB.name -> downloadSmb(config, password, remotePath, outFile)
                NetworkProtocol.FTP.name -> downloadFtp(config, password, remotePath, outFile)
                NetworkProtocol.WEBDAV.name -> downloadWebDav(config, password, remotePath, outFile)
                else -> throw IllegalStateException("Unknown protocol")
            }
            outFile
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
                    (sess.connectShare(shareName) as DiskShare).use { share ->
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

    private fun downloadSmb(config: NetworkConnectionConfig, password: String, remotePath: String, outFile: File) {
        SMBClient().use { smb ->
            smb.connect(config.host, config.port.takeIf { it > 0 } ?: 445).use { conn ->
                conn.authenticate(AuthenticationContext(config.username, password.toCharArray(), "")).use { sess ->
                    val shareName = config.shareOrBasePath.trim('/').ifBlank { "Shared" }
                    (sess.connectShare(shareName) as DiskShare).use { share ->
                        share.openFile(
                            remotePath,
                            EnumSet.of(AccessMask.GENERIC_READ),
                            null,
                            SMB2ShareAccess.ALL,
                            SMB2CreateDisposition.FILE_OPEN,
                            null
                        ).use { smbFile ->
                            smbFile.inputStream.use { input ->
                                FileOutputStream(outFile).use { output -> input.copyTo(output) }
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
            ftp.connect(config.host, config.port.takeIf { it > 0 } ?: 21)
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
            runCatching { ftp.logout(); ftp.disconnect() }
        }
    }

    private fun downloadFtp(config: NetworkConnectionConfig, password: String, remotePath: String, outFile: File) {
        val ftp = FTPClient()
        try {
            ftp.connect(config.host, config.port.takeIf { it > 0 } ?: 21)
            ftp.login(config.username.ifBlank { "anonymous" }, password)
            ftp.enterLocalPassiveMode()
            ftp.setFileType(FTP.BINARY_FILE_TYPE)
            FileOutputStream(outFile).use { fos ->
                if (!ftp.retrieveFile(remotePath, fos)) {
                    throw IllegalStateException("FTP download failed")
                }
            }
        } finally {
            runCatching { ftp.logout(); ftp.disconnect() }
        }
    }

    private fun listWebDav(config: NetworkConnectionConfig, password: String, subPath: String): List<RemoteEntry> {
        val sardine = OkHttpSardine()
        if (config.username.isNotBlank()) sardine.setCredentials(config.username, password)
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

    private fun downloadWebDav(config: NetworkConnectionConfig, password: String, remotePath: String, outFile: File) {
        val sardine = OkHttpSardine()
        if (config.username.isNotBlank()) sardine.setCredentials(config.username, password)
        val fullUrl = if (remotePath.startsWith("http")) remotePath else {
            val scheme = if (config.port == 443) "https" else "http"
            "$scheme://${config.host}:${config.port}$remotePath"
        }
        sardine.get(fullUrl).use { input ->
            FileOutputStream(outFile).use { output -> input.copyTo(output) }
        }
    }

    private fun buildWebDavUrl(config: NetworkConnectionConfig, subPath: String): String {
        val cleanHost = config.host.removePrefix("https://").removePrefix("http://").trimEnd('/')
        val scheme = if (config.host.startsWith("http://") || config.port == 80) "http" else "https"
        val base = config.shareOrBasePath.trim('/').let { if (it.isEmpty()) "" else "/$it" }
        val sub = subPath.trim('/').let { if (it.isEmpty()) "" else "/$it" }
        return "$scheme://$cleanHost:${config.port}$base$sub/"
    }
}
