// Jukefin, 2026-12-21. GPL-2.0. See CHANGES.md.
package com.github.damontecres.wholphin.ui.playback.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

class BoundaryTest {
    // Paused player, 750 ms trailing seek debounce and 1250 ms preview lifetime.
    // Compose restarts the timeout only on a different LaunchedEffect key.
    private fun reverse(initial: Long, step: Long, reversal: Long): Long {
        var pending: SeekRequest? = null
        var expireAt = 0L
        var seekAt = Long.MAX_VALUE
        var player = initial
        fun press(now: Long, delta: Long): Long {
            if (now >= seekAt) player = pending?.targetMs ?: player
            if (now >= expireAt) pending = null
            val target = timelineStep(pending?.targetMs ?: player, 60_000L, delta)!!
            val next = SeekRequest(target)
            if (next != pending) expireAt = now + 1_250L
            pending = next
            seekAt = now + 750L
            return target
        }
        for (time in listOf(0L, 600L, 1_200L)) press(time, step)
        return press(1_500L, reversal)
    }

    @Test
    fun repeatedRewindsKeepTheStartPending() {
        assertEquals(30_000L, reverse(5_000L, -10_000L, 30_000L))
    }

    @Test
    fun repeatedForwardsKeepTheEndPending() {
        assertEquals(50_000L, reverse(55_000L, 30_000L, -10_000L))
    }
}
