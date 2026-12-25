// Jukefin, 2026-12-21. GPL-2.0. See CHANGES.md.
package com.github.damontecres.wholphin.ui.playback.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimelineTest {
    @Test
    fun invalidDurationCannotSeek() {
        assertNull(timelineStep(0L, -1L, 30_000L))
        assertNull(timelineStep(0L, 0L, -10_000L))
        assertEquals(0f, timelineRatio(100L, 0L), 0f)
    }

    @Test
    fun bufferAndPlayheadStayOnTheTrack() {
        assertEquals(0f, timelineRatio(-1, 200), 0f)
        assertEquals(0.25f, timelineRatio(50, 200), 0.0001f)
        assertEquals(1f, timelineRatio(201, 200), 0f)
    }

    @Test
    fun burstUsesLastRequestedPositionBeforePlayerCatchesUp() {
        val first = timelineStep(5_827, 65_000, 30_000)!!
        assertEquals(35_827L, first)
        assertEquals(25_827L, timelineStep(first, 65_000, -10_000)!!)
    }

    @Test
    fun clampBothWaysWithoutLongOverflow() {
        assertEquals(0L, timelineStep(5, 65_000, -10_000)!!)
        assertEquals(65_000L, timelineStep(50_000, 65_000, 30_000)!!)
        assertEquals(Long.MAX_VALUE, timelineStep(Long.MAX_VALUE - 1, Long.MAX_VALUE, 10)!!)
        assertEquals(0L, timelineStep(1, Long.MAX_VALUE, Long.MIN_VALUE)!!)
    }
}
