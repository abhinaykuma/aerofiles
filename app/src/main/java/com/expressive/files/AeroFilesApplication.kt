package com.expressive.files

import kotlinx.coroutines.launch
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.expressive.files.data.VaultCryptoDelegate
import com.expressive.files.ui.components.ThumbnailLoader
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Custom Application entry point hardening AeroFiles across Android 10 (API 29) through Android 17:
 * - Provides memory-bounded Coil 3 ImageLoader with PDF/APK/Audio/Video fetchers
 * - Trims Coil and repository caches automatically on OS memory pressure
 * - Captures uncaught exceptions into cacheDir/last_crash.txt for diagnostics
 */
class AeroFilesApplication : Application(), SingletonImageLoader.Factory {

    override fun newImageLoader(context: Context): ImageLoader = ThumbnailLoader.get(context)

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            ThumbnailLoader.trimMemory(this, level)
        }
        memoryTrimListeners.forEach { listener -> runCatching { listener(level) } }
    }

    @Suppress("DEPRECATION")
    override fun onLowMemory() {
        super.onLowMemory()
        onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }

    companion object {
        private val memoryTrimListeners = CopyOnWriteArraySet<(Int) -> Unit>()

        fun registerMemoryTrimListener(listener: (Int) -> Unit): () -> Unit {
            memoryTrimListeners += listener
            return { memoryTrimListeners -= listener }
        }
    }

    override fun onCreate() {
        super.onCreate()
        installCrashRecorder()
        // Clear any leftover decrypted Vault preview files from abnormal exit or process kill.
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { VaultCryptoDelegate.wipePreviewCache(this@AeroFilesApplication) }
        }
    }

    private fun installCrashRecorder() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val report = buildString {
                    appendLine("AeroFiles v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    appendLine("SDK=${android.os.Build.VERSION.SDK_INT} Thread=${thread.name}")
                    appendLine(sw.toString())
                }
                File(cacheDir, "last_crash.txt").writeText(report)
            }
            previous?.uncaughtException(thread, throwable)
        }
    }
}
