package com.expressive.files.perf

/** Only these labels can leave the frame callback. Never retain FrameData or user content. */
internal enum class SurfaceTag {
    STARTUP, OVERVIEW, TOOLS, IMAGES, VIDEOS, CATEGORY, FILES, SETTINGS, SEARCH, OTHER;

    companion object {
        fun fromLabel(label: String?): SurfaceTag =
            entries.firstOrNull { it.name == label } ?: STARTUP
    }
}

internal data class FrameTotal(val frames: Long, val janky: Long, val maxUiNs: Long)

/** Android can deliver frames on a metrics thread while the activity pauses on main. */
internal class FrameSummary {
    private val frames = LongArray(SurfaceTag.entries.size)
    private val janky = LongArray(frames.size)
    private val longest = LongArray(frames.size)

    @Synchronized
    fun record(surface: SurfaceTag, uiNs: Long, isJank: Boolean) {
        val i = surface.ordinal
        frames[i]++
        if (isJank) janky[i]++
        longest[i] = maxOf(longest[i], uiNs)
    }

    @Synchronized
    fun drain(): Map<SurfaceTag, FrameTotal> = buildMap {
        for (tag in SurfaceTag.entries) {
            val i = tag.ordinal
            if (frames[i] > 0L) put(tag, FrameTotal(frames[i], janky[i], longest[i]))
        }
        frames.fill(0L)
        janky.fill(0L)
        longest.fill(0L)
    }
}
