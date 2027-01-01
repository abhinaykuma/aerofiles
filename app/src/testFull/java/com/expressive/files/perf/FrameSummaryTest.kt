package com.expressive.files.perf

import org.junit.Assert.*
import org.junit.Test

class FrameSummaryTest {
    @Test fun summariesStaySeparateAndResetAfterReporting() {
        val frames = FrameSummary()
        frames.record(SurfaceTag.OVERVIEW, 4_000_000L, false)
        frames.record(SurfaceTag.OVERVIEW, 24_000_000L, true)
        frames.record(SurfaceTag.TOOLS, 9_000_000L, false)
        val report = frames.drain()
        assertEquals(2, report.size)
        assertEquals(FrameTotal(2, 1, 24_000_000L), report[SurfaceTag.OVERVIEW])
        assertEquals(FrameTotal(1, 0, 9_000_000L), report[SurfaceTag.TOOLS])
        assertTrue(frames.drain().isEmpty())
    }

    @Test fun countersRemainBoundedAndUnknownLabelsNeverEscape() {
        val frames = FrameSummary()
        repeat(100000) { frames.record(SurfaceTag.fromLabel("/private/filename"), 11L, false) }
        val report = frames.drain()
        assertEquals(setOf(SurfaceTag.STARTUP), report.keys)
        assertEquals(100000L, report.getValue(SurfaceTag.STARTUP).frames)
        assertFalse(report.toString().contains("private"))
    }
}
