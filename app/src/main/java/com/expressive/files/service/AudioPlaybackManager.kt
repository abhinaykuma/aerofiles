package com.expressive.files.service

import androidx.core.graphics.get
import androidx.core.graphics.scale
import androidx.core.net.toUri
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.expressive.files.data.AudioPlaybackState
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileOpener
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

@Immutable
data class AudioPaletteColors(
    val backdrop: Color = Color(0xFF4D2337),
    val pillContainer: Color = Color(0xFF633249),
    val bottomDock: Color = Color(0xFF3E1B2B),
    val accentPill: Color = Color(0xFFEBC3D4),
    val onAccentPill: Color = Color(0xFF361224)
)

@Immutable
data class SyncedLyricLine(
    val timeMs: Long,
    val text: String
)

@Immutable
data class AudioTrackDetails(
    val path: String = "",
    val title: String = "",
    val artist: String = "Unknown Artist",
    val album: String = "Single / Unknown Album",
    val bitrateKbps: String = "",
    val sampleRateHz: String = "",
    val lyrics: String? = null,
    val syncedLyrics: List<SyncedLyricLine> = emptyList(),
    val artwork: Bitmap? = null,
    val palette: AudioPaletteColors = AudioPaletteColors()
)

/**
 * Persistent Media3 PlaybackService controller managing queue playback, shuffle, repeat,
 * dynamic album-art color extraction, and ID3/.lrc lyrics/specs extraction.
 */
class AudioPlaybackManager(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(AudioPlaybackState())
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _trackDetails = MutableStateFlow<AudioTrackDetails?>(null)
    val trackDetails: StateFlow<AudioTrackDetails?> = _trackDetails.asStateFlow()

    private val detailsCache = LruCache<String, AudioTrackDetails>(24)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var positionTickerJob: Job? = null
    private var pendingPlayAction: (() -> Unit)? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            syncTicker(isPlaying)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncFromController()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _state.update { it.copy(isShuffled = shuffleModeEnabled) }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            _state.update { it.copy(repeatMode = repeatMode) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            syncFromController()
        }
    }

    private fun ensureConnected(onReady: (MediaController) -> Unit) {
        val existing = controller
        if (existing != null) {
            if (existing.isConnected) {
                onReady(existing)
                return
            } else {
                existing.removeListener(playerListener)
                controller = null
                controllerFuture?.let { runCatching { MediaController.releaseFuture(it) } }
                controllerFuture = null
            }
        }
        pendingPlayAction = {
            controller?.let(onReady)
        }
        if (controllerFuture != null) return

        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            if (controllerFuture !== future) {
                runCatching { MediaController.releaseFuture(future) }
                return@addListener
            }
            val mc = runCatching { future.get() }.getOrNull()
            if (mc != null) {
                mc.addListener(playerListener)
                controller = mc
                pendingPlayAction?.invoke()
                pendingPlayAction = null
            } else {
                controllerFuture = null
                pendingPlayAction = null
                runCatching { MediaController.releaseFuture(future) }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun playQueue(tracks: List<FileItem>, startIndex: Int, expandNowPlaying: Boolean = true) {
        if (tracks.isEmpty()) return
        val safeIdx = startIndex.coerceIn(0, tracks.lastIndex)
        _state.update {
            it.copy(
                queue = tracks,
                currentIndex = safeIdx,
                isNowPlayingExpanded = expandNowPlaying
            )
        }
        loadDetailsForTrack(tracks[safeIdx])

        ensureConnected { mc ->
            val mediaItems = tracks.map { track -> buildMediaItem(track) }
            mc.setMediaItems(mediaItems, safeIdx, 0L)
            mc.prepare()
            mc.play()
            syncFromController()
        }
    }

    fun shuffleAndPlay(tracks: List<FileItem>, expandNowPlaying: Boolean = true) {
        if (tracks.isEmpty()) return
        val randomIdx = tracks.indices.random()
        _state.update {
            it.copy(
                queue = tracks,
                currentIndex = randomIdx,
                isShuffled = true,
                isNowPlayingExpanded = expandNowPlaying
            )
        }
        loadDetailsForTrack(tracks[randomIdx])

        ensureConnected { mc ->
            val mediaItems = tracks.map { buildMediaItem(it) }
            mc.setMediaItems(mediaItems, randomIdx, 0L)
            mc.shuffleModeEnabled = true
            mc.prepare()
            mc.play()
            syncFromController()
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val queue = _state.value.queue
        if (index !in queue.indices) return
        _state.update { it.copy(currentIndex = index) }
        loadDetailsForTrack(queue[index])
        ensureConnected { mc ->
            mc.seekToDefaultPosition(index)
            if (!mc.isPlaying) mc.play()
            syncFromController()
        }
    }

    fun removeFromQueue(index: Int) {
        val currentQueue = _state.value.queue
        if (index !in currentQueue.indices || currentQueue.size <= 1) return
        val curIdx = _state.value.currentIndex
        if (index == curIdx) return
        val newQueue = currentQueue.toMutableList().apply { removeAt(index) }
        val adjustedCurrent = if (index < curIdx) (curIdx - 1).coerceAtLeast(0) else curIdx
        _state.update { it.copy(queue = newQueue, currentIndex = adjustedCurrent) }
        controller?.removeMediaItem(index)
    }

    fun stopPlayback() {
        syncTicker(false)
        controller?.let { mc ->
            mc.stop()
            mc.clearMediaItems()
        }
        _positionMs.value = 0L
        _trackDetails.value = null
        _state.value = AudioPlaybackState()
    }

    fun togglePlayPause() {
        ensureConnected { mc ->
            if (mc.isPlaying) mc.pause() else mc.play()
            syncFromController()
        }
    }

    fun skipNext() {
        val queueSize = _state.value.queue.size
        if (queueSize <= 1) return
        ensureConnected { mc ->
            if (mc.hasNextMediaItem()) {
                mc.seekToNextMediaItem()
            } else if (_state.value.queue.isNotEmpty()) {
                mc.seekToDefaultPosition(0)
            }
            if (!mc.isPlaying) mc.play()
            syncFromController()
        }
    }

    fun skipPrevious() {
        ensureConnected { mc ->
            if (mc.currentPosition > 3_500L || _state.value.queue.size <= 1) {
                mc.seekTo(0L)
            } else if (mc.hasPreviousMediaItem()) {
                mc.seekToPreviousMediaItem()
            } else if (_state.value.queue.isNotEmpty()) {
                mc.seekToDefaultPosition(_state.value.queue.lastIndex)
            }
            if (!mc.isPlaying) mc.play()
            syncFromController()
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        _positionMs.value = clamped
        controller?.seekTo(clamped)
    }

    fun toggleShuffle() {
        ensureConnected { mc ->
            mc.shuffleModeEnabled = !mc.shuffleModeEnabled
            _state.update { it.copy(isShuffled = mc.shuffleModeEnabled) }
        }
    }

    fun cycleRepeatMode() {
        ensureConnected { mc ->
            val next = when (mc.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            mc.repeatMode = next
            _state.update { it.copy(repeatMode = next) }
        }
    }

    fun expandNowPlaying() {
        if (_state.value.currentTrack != null) {
            _state.update { it.copy(isNowPlayingExpanded = true) }
        }
    }

    fun collapseNowPlaying() {
        _state.update { it.copy(isNowPlayingExpanded = false) }
    }

    fun syncBookmarkOnQueue(bookmarks: Set<String>) {
        _state.update { state ->
            if (state.queue.isEmpty()) state
            else state.copy(
                queue = state.queue.map { it.copy(isBookmarked = it.path in bookmarks) }
            )
        }
    }

    private fun buildMediaItem(track: FileItem): MediaItem {
        val uri = FileOpener.resolveContentUri(context, track)
            ?: track.contentUri?.takeIf { it.isNotBlank() }?.let { it.toUri() }
            ?: if (track.path.startsWith("content://") || track.path.startsWith("file://")) {
                track.path.toUri()
            } else {
                Uri.fromFile(File(track.path))
            }
        return MediaItem.Builder()
            .setMediaId(track.path)
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.name.substringBeforeLast('.'))
                    .setArtist(track.artist ?: "Unknown Artist")
                    .setAlbumTitle(track.album ?: track.parentPath.substringAfterLast('/'))
                    .build()
            )
            .build()
    }

    private fun syncFromController() {
        val mc = controller ?: return
        val idx = mc.currentMediaItemIndex
        val dur = mc.duration.takeIf { it > 0L }
            ?: _state.value.queue.getOrNull(idx)?.durationMs?.takeIf { it > 0L }
            ?: 1L
        val pos = mc.currentPosition.coerceIn(0L, dur)
        val queue = _state.value.queue
        if (idx in queue.indices && idx != _state.value.currentIndex) {
            loadDetailsForTrack(queue[idx])
        }
        _positionMs.value = pos
        _state.update {
            it.copy(
                currentIndex = if (idx in queue.indices) idx else it.currentIndex,
                isPlaying = mc.isPlaying,
                durationMs = dur,
                isShuffled = mc.shuffleModeEnabled,
                repeatMode = mc.repeatMode
            )
        }
        syncTicker(mc.isPlaying)
    }

    private fun syncTicker(isPlaying: Boolean) {
        if (isPlaying) {
            if (positionTickerJob?.isActive == true) return
            positionTickerJob = scope.launch {
                while (true) {
                    val mc = controller
                    if (mc != null) {
                        val cur = _state.value
                        val dur = (mc.duration.takeIf { it > 0L } ?: cur.durationMs).coerceAtLeast(1L)
                        _positionMs.value = mc.currentPosition.coerceIn(0L, dur)
                        if (mc.isPlaying != cur.isPlaying || dur != cur.durationMs) {
                            _state.update {
                                it.copy(
                                    isPlaying = mc.isPlaying,
                                    durationMs = dur
                                )
                            }
                        }
                    }
                    delay(200L)
                }
            }
        } else {
            positionTickerJob?.cancel()
            positionTickerJob = null
        }
    }

    private fun loadDetailsForTrack(track: FileItem) {
        detailsCache.get(track.path)?.let { cached ->
            _trackDetails.value = cached
            return
        }
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                extractDetailsAndPalette(track)
            }
            detailsCache.put(track.path, loaded)
            if (_state.value.currentTrack?.path == track.path) {
                _trackDetails.value = loaded
            }
        }
    }

    private fun extractDetailsAndPalette(track: FileItem): AudioTrackDetails {
        val title = track.name.substringBeforeLast('.')
        var artist = track.artist
        var album = track.album
        var bitrateKbps = ""
        var sampleRateHz = ""
        var bitmap: Bitmap? = null

        val isContentPath = track.path.startsWith("content://")
        val contentUri = when {
            isContentPath -> track.path.toUri()
            !track.contentUri.isNullOrBlank() -> track.contentUri.toUri()
            else -> null
        }
        val physicalFile = if (!isContentPath) File(track.path).takeIf { it.exists() && it.canRead() } else null

        val mmr = MediaMetadataRetriever()
        try {
            runCatching {
                when {
                    physicalFile != null -> mmr.setDataSource(physicalFile.absolutePath)
                    contentUri != null -> mmr.setDataSource(context, contentUri)
                    else -> mmr.setDataSource(track.path)
                }
                if (artist.isNullOrBlank()) {
                    artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                }
                if (album.isNullOrBlank()) {
                    album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                }
                val br = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
                if (br != null && br > 0L) bitrateKbps = "${br / 1000L} kbps"
                val sr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toLongOrNull()
                } else {
                    null
                }
                if (sr != null && sr > 0L) sampleRateHz = "${sr / 1000.0} kHz"

                mmr.embeddedPicture?.let { bytes ->
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (max(bounds.outWidth, bounds.outHeight) / sample > 720) sample *= 2
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                    bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                }
            }
        } finally {
            runCatching { mmr.release() }
        }

        val (plainLyrics, syncedLines) = extractLyricsForAudio(
            track = track,
            audioFile = physicalFile,
            contentUri = contentUri,
            title = title,
            artist = artist
        )
        val palette = bitmap?.let { extractTonalPalette(it) } ?: AudioPaletteColors()

        return AudioTrackDetails(
            path = track.path,
            title = title,
            artist = artist?.takeIf { it.isNotBlank() } ?: "Unknown Artist",
            album = album?.takeIf { it.isNotBlank() } ?: track.parentPath.substringAfterLast('/').ifBlank { "Music" },
            bitrateKbps = bitrateKbps,
            sampleRateHz = sampleRateHz,
            lyrics = plainLyrics,
            syncedLyrics = syncedLines,
            artwork = bitmap,
            palette = palette
        )
    }

    private fun extractTonalPalette(bitmap: Bitmap): AudioPaletteColors {
        val tiny = bitmap.scale(24, 24, true)
        var bestHue = 330f
        var bestSat = 0.48f
        var bestScore = -1f
        val hsv = FloatArray(3)

        for (y in 0 until tiny.height) {
            for (x in 0 until tiny.width) {
                val px = tiny[x, y]
                android.graphics.Color.colorToHSV(px, hsv)
                val sat = hsv[1]
                val v = hsv[2]
                // Prefer colorful mid-tones over washed white or pure black
                if (v in 0.14f..0.92f && sat > 0.16f) {
                    val score = sat * (1f - kotlin.math.abs(v - 0.55f))
                    if (score > bestScore) {
                        bestScore = score
                        bestHue = hsv[0]
                        bestSat = sat
                    }
                }
            }
        }
        if (tiny != bitmap) tiny.recycle()

        if (bestScore < 0f) {
            return AudioPaletteColors()
        }

        fun hsvColor(h: Float, s: Float, v: Float): Color {
            val argb = android.graphics.Color.HSVToColor(floatArrayOf(h, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))
            return Color(argb)
        }

        val clampedSat = bestSat.coerceIn(0.32f, 0.56f)
        return AudioPaletteColors(
            backdrop = hsvColor(bestHue, clampedSat, 0.30f),
            pillContainer = hsvColor(bestHue, (clampedSat * 0.9f), 0.39f),
            bottomDock = hsvColor(bestHue, clampedSat, 0.23f),
            accentPill = hsvColor(bestHue, 0.26f, 0.91f),
            onAccentPill = hsvColor(bestHue, 0.58f, 0.16f)
        )
    }

    private fun extractLyricsForAudio(
        track: FileItem,
        audioFile: File?,
        contentUri: Uri?,
        title: String,
        artist: String?
    ): Pair<String?, List<SyncedLyricLine>> {
        val baseName = audioFile?.nameWithoutExtension ?: track.name.substringBeforeLast('.')
        val candidateNames = buildList {
            if (baseName.isNotBlank()) add("$baseName.lrc")
            if (title.isNotBlank()) {
                add("$title.lrc")
                if (!artist.isNullOrBlank()) {
                    add("$artist - $title.lrc")
                    add("${artist}_$title.lrc")
                }
            }
        }.distinctBy { it.lowercase() }

        val root = Environment.getExternalStorageDirectory()
        val searchDirs = buildList {
            audioFile?.parentFile?.let { add(it) }
            add(File(root, "Lyrics"))
            add(File(root, "Music/Lyrics"))
            add(File(root, "Music"))
            add(File(root, "Download"))
            add(File(root, "Downloads"))
        }.distinctBy { it.absolutePath }

        var lrcRaw: String? = null
        for (dir in searchDirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            for (cand in candidateNames) {
                val direct = File(dir, cand)
                if (direct.exists() && direct.canRead()) {
                    lrcRaw = runCatching { readLyrics(direct.inputStream()) }.getOrNull()
                    if (!lrcRaw.isNullOrBlank()) break
                }
            }
            if (!lrcRaw.isNullOrBlank()) break
            val matchedInDir = dir.listFiles()?.firstOrNull { f ->
                f.isFile && f.extension.equals("lrc", ignoreCase = true) &&
                    candidateNames.any { it.equals(f.name, ignoreCase = true) }
            }
            if (matchedInDir != null && matchedInDir.canRead()) {
                lrcRaw = runCatching { readLyrics(matchedInDir.inputStream()) }.getOrNull()
                if (!lrcRaw.isNullOrBlank()) break
            }
        }

        val rawText = lrcRaw ?: extractEmbeddedId3Lyrics(track, audioFile, contentUri)
        if (rawText.isNullOrBlank()) return null to emptyList()
        return parseLrcContent(rawText)
    }

    private fun parseLrcContent(rawText: String): Pair<String?, List<SyncedLyricLine>> {
        val lrcRegex = Regex("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?\\]")
        val synced = mutableListOf<SyncedLyricLine>()
        val plainLines = mutableListOf<String>()

        rawText.lines().forEach { line ->
            val matches = lrcRegex.findAll(line).toList()
            val cleanText = line.replace(lrcRegex, "").trim()
            if (matches.isNotEmpty()) {
                if (cleanText.isNotBlank()) {
                    plainLines += cleanText
                    matches.forEach { m ->
                        val min = m.groupValues[1].toLongOrNull() ?: 0L
                        val sec = m.groupValues[2].toLongOrNull() ?: 0L
                        val fracRaw = m.groupValues[3]
                        val msPart = when (fracRaw.length) {
                            0 -> 0L
                            1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                            2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                            else -> (fracRaw.take(3).toLongOrNull() ?: 0L)
                        }
                        synced += SyncedLyricLine(
                            timeMs = (min * 60_000L) + (sec * 1_000L) + msPart,
                            text = cleanText
                        )
                    }
                }
            } else {
                val trimmed = line.trim()
                if (trimmed.isNotBlank() && !trimmed.startsWith("[")) {
                    plainLines += trimmed
                }
            }
        }

        val sortedSynced = synced.sortedBy { it.timeMs }
        val plain = plainLines.joinToString("\n").ifBlank { rawText.trim().takeIf { it.isNotBlank() } }
        return plain to sortedSynced
    }

    private fun readLyrics(input: java.io.InputStream): String = input.use {
        val bytes = ByteArray(512 * 1024 + 1)
        var count = 0
        while (count < bytes.size) {
            val n = it.read(bytes, count, bytes.size - count)
            if (n < 0) break
            count += n
        }
        require(count < bytes.size) { "Lyrics exceed 512 KB" }
        String(bytes, 0, count, Charsets.UTF_8)
    }

    suspend fun importLyricsFromUri(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val track = _state.value.currentTrack ?: throw IllegalStateException("No track playing")
            val rawText = context.contentResolver.openInputStream(uri)?.let(::readLyrics)
                ?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Selected lyrics file is empty")
            applyRawLyricsToCurrentTrack(track, rawText)
        }
    }

    suspend fun searchDeviceLyricsForCurrentTrack(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val track = _state.value.currentTrack ?: throw IllegalStateException("No track playing")
            val details = _trackDetails.value
            val cleanTitle = (details?.title ?: track.name.substringBeforeLast('.'))
                .lowercase().replace(Regex("[^a-z0-9\\s]"), " ").trim()
            val tokens = cleanTitle.split(Regex("\\s+")).filter { it.length >= 3 }

            val root = Environment.getExternalStorageDirectory()
            val trackParent = if (!track.path.startsWith("content://")) File(track.path).parentFile else null
            val dirs = listOfNotNull(
                trackParent,
                File(root, "Lyrics"),
                File(root, "Music/Lyrics"),
                File(root, "Music"),
                File(root, "Download"),
                File(root, "Downloads"),
                File(root, "Documents")
            ).distinctBy { it.absolutePath }

            var foundText: String? = null
            var scanned = 0
            for (d in dirs) {
                if (!d.exists() || !d.isDirectory || scanned >= 600) continue
                val queue = ArrayDeque<File>()
                queue.add(d)
                while (queue.isNotEmpty() && scanned < 600 && foundText == null) {
                    val cur = queue.removeFirst()
                    cur.listFiles().orEmpty().forEach { f ->
                        if (scanned >= 600 || foundText != null) return@forEach
                        if (f.isDirectory && !f.name.startsWith(".")) {
                            queue.addLast(f)
                        } else if (f.isFile && (f.extension.equals("lrc", true) || f.extension.equals("txt", true))) {
                            scanned++
                            val lname = f.nameWithoutExtension.lowercase()
                            val hit = lname == cleanTitle ||
                                (tokens.isNotEmpty() && tokens.all { t -> lname.contains(t) })
                            if (hit && f.canRead() && f.length() <= 512_000L) {
                                val raw = runCatching { readLyrics(f.inputStream()) }.getOrNull()
                                if (!raw.isNullOrBlank()) foundText = raw
                            }
                        }
                    }
                }
                if (foundText != null) break
            }

            val raw = foundText ?: throw IllegalStateException("No matching .lrc file found on device — try importing a .lrc file")
            applyRawLyricsToCurrentTrack(track, raw)
        }
    }

    private fun applyRawLyricsToCurrentTrack(track: FileItem, rawText: String): Int {
        val (plain, synced) = parseLrcContent(rawText)
        val existing = _trackDetails.value?.takeIf { it.path == track.path } ?: AudioTrackDetails(path = track.path)
        val updated = existing.copy(
            lyrics = plain ?: rawText,
            syncedLyrics = synced
        )
        detailsCache.put(track.path, updated)
        _trackDetails.value = updated

        // Persist sidecar .lrc beside track when writable so synced lyrics load automatically next time
        if (!track.path.startsWith("content://")) {
            runCatching {
                val audioFile = File(track.path)
                val parentDir = audioFile.parentFile
                if (parentDir != null && parentDir.canWrite()) {
                    val lrcTarget = File(parentDir, "${audioFile.nameWithoutExtension}.lrc")
                    if (!lrcTarget.exists()) {
                        lrcTarget.writeText(rawText, Charsets.UTF_8)
                    }
                }
            }
        }
        return if (synced.isNotEmpty()) synced.size else (plain?.lines()?.size ?: 1)
    }

    private fun extractEmbeddedId3Lyrics(
        track: FileItem,
        file: File?,
        contentUri: Uri?
    ): String? = runCatching {
        val isMp3 = (file?.name ?: track.name).endsWith(".mp3", true) ||
            track.mimeType.equals("audio/mpeg", ignoreCase = true)
        if (!isMp3) return@runCatching null
        if (file != null && file.exists() && file.length() > 60L * 1024L * 1024L) return@runCatching null
        val rawStream = when {
            file != null && file.exists() -> file.inputStream()
            contentUri != null -> context.contentResolver.openInputStream(contentUri)
            else -> null
        } ?: return@runCatching null
        rawStream.buffered().use { ins ->
            val header = ByteArray(10)
            if (ins.read(header) < 10) return@use null
            if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
                return@use null
            }
            val major = header[3].toInt() and 0xFF
            if (major !in 3..4) return@use null
            val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
                ((header[7].toInt() and 0x7F) shl 14) or
                ((header[8].toInt() and 0x7F) shl 7) or
                (header[9].toInt() and 0x7F)
            val safeLen = tagSize.coerceAtMost(512_000)
            val data = ByteArray(safeLen)
            var total = 0
            while (total < safeLen) {
                val r = ins.read(data, total, safeLen - total)
                if (r <= 0) break
                total += r
            }
            var pos = 0
            while (pos + 10 <= total) {
                val id = String(data, pos, 4, Charsets.US_ASCII)
                if (id[0] == '\u0000') break
                val frameSize = if (major == 4) {
                    ((data[pos + 4].toInt() and 0x7F) shl 21) or
                        ((data[pos + 5].toInt() and 0x7F) shl 14) or
                        ((data[pos + 6].toInt() and 0x7F) shl 7) or
                        (data[pos + 7].toInt() and 0x7F)
                } else {
                    ((data[pos + 4].toInt() and 0xFF) shl 24) or
                        ((data[pos + 5].toInt() and 0xFF) shl 16) or
                        ((data[pos + 6].toInt() and 0xFF) shl 8) or
                        (data[pos + 7].toInt() and 0xFF)
                }
                pos += 10
                if (frameSize <= 0 || pos + frameSize > total) break
                if (id == "USLT" && frameSize > 4) {
                    val enc = data[pos].toInt() and 0xFF
                    val charset = when (enc) {
                        1, 2 -> Charsets.UTF_16
                        3 -> Charsets.UTF_8
                        else -> Charsets.ISO_8859_1
                    }
                    // Skip encoding (1 byte) + language (3 bytes) + short descriptor
                    var textStart = pos + 4
                    if (enc == 1 || enc == 2) {
                        while (textStart + 1 < pos + frameSize) {
                            if (data[textStart] == 0.toByte() && data[textStart + 1] == 0.toByte()) {
                                textStart += 2
                                break
                            }
                            textStart += 2
                        }
                    } else {
                        while (textStart < pos + frameSize) {
                            if (data[textStart] == 0.toByte()) {
                                textStart++
                                break
                            }
                            textStart++
                        }
                    }
                    if (textStart < pos + frameSize) {
                        val txt = String(data, textStart, (pos + frameSize) - textStart, charset)
                            .trim('\u0000', ' ', '\r', '\n')
                        if (txt.isNotBlank()) return@use txt
                    }
                }
                pos += frameSize
            }
            null
        }
    }.getOrNull()

    fun trimMemoryCaches(level: Int) {
        @Suppress("DEPRECATION")
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE) {
            detailsCache.evictAll()
        } else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            detailsCache.trimToSize(detailsCache.maxSize() / 2)
        }
    }

    fun release() {
        positionTickerJob?.cancel()
        positionTickerJob = null
        pendingPlayAction = null
        controller?.removeListener(playerListener)
        controllerFuture?.let { runCatching { MediaController.releaseFuture(it) } }
        controllerFuture = null
        controller = null
        detailsCache.evictAll()
        _trackDetails.value = null
    }
}
