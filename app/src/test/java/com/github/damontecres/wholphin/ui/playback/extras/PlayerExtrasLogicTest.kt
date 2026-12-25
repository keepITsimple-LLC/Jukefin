// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.playback.extras

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerExtrasLogicTest {
    // ---------- Stop after this item ----------

    @Test
    fun `item end advances when stop after is off`() {
        val decision = PlayerExtrasLogic.onItemEnded(PlayerExtrasState())
        assertFalse(decision.stop)
        assertEquals(PlayerExtrasState(), decision.newState)
    }

    @Test
    fun `item end stops and clears stop after when armed`() {
        val decision = PlayerExtrasLogic.onItemEnded(PlayerExtrasState(stopAfterCurrent = true))
        assertTrue(decision.stop)
        assertFalse(decision.newState.stopAfterCurrent)
    }

    @Test
    fun `item end keeps a running sleep timer`() {
        val state = PlayerExtrasState().withSleepTimer(30, nowMs = 1_000L)
        val decision = PlayerExtrasLogic.onItemEnded(state)
        assertFalse(decision.stop)
        assertEquals(state, decision.newState)
    }

    @Test
    fun `stop after values from intents`() {
        assertEquals(true, PlayerExtrasLogic.parseStopAfter("true", current = false))
        assertEquals(true, PlayerExtrasLogic.parseStopAfter(" ON ", current = false))
        assertEquals(false, PlayerExtrasLogic.parseStopAfter("0", current = true))
        assertEquals(true, PlayerExtrasLogic.parseStopAfter("toggle", current = false))
        assertEquals(false, PlayerExtrasLogic.parseStopAfter("toggle", current = true))
        assertNull(PlayerExtrasLogic.parseStopAfter("maybe", current = true))
        assertNull(PlayerExtrasLogic.parseStopAfter(null, current = true))
    }

    // ---------- Sleep timer ----------

    @Test
    fun `sleep timer sets the end time and turns off with zero`() {
        val on = PlayerExtrasState().withSleepTimer(45, nowMs = 10_000L)
        assertEquals(45, on.sleepMinutes)
        assertEquals(10_000L + 45 * 60_000L, on.sleepEndsAtMs)
        assertTrue(on.sleepTimerActive)
        assertTrue(on.anyActive)

        val off = on.withSleepTimer(0, nowMs = 20_000L)
        assertEquals(0, off.sleepMinutes)
        assertNull(off.sleepEndsAtMs)
        assertFalse(off.anyActive)
    }

    @Test
    fun `sleep remaining time never goes negative`() {
        val state = PlayerExtrasState().withSleepTimer(15, nowMs = 0L)
        assertEquals(15 * 60_000L, PlayerExtrasLogic.sleepRemainingMs(state, 0L))
        assertEquals(60_000L, PlayerExtrasLogic.sleepRemainingMs(state, 14 * 60_000L))
        assertEquals(0L, PlayerExtrasLogic.sleepRemainingMs(state, 16 * 60_000L))
        assertNull(PlayerExtrasLogic.sleepRemainingMs(PlayerExtrasState(), 0L))
    }

    @Test
    fun `minutes left round up`() {
        assertEquals(0, PlayerExtrasLogic.minutesLeft(0L))
        assertEquals(1, PlayerExtrasLogic.minutesLeft(1L))
        assertEquals(1, PlayerExtrasLogic.minutesLeft(60_000L))
        assertEquals(2, PlayerExtrasLogic.minutesLeft(60_001L))
        assertEquals(0, PlayerExtrasLogic.minutesLeft(-5_000L))
    }

    @Test
    fun `sleep minutes from intents`() {
        assertEquals(0, PlayerExtrasLogic.parseSleepMinutes("0"))
        assertEquals(90, PlayerExtrasLogic.parseSleepMinutes(" 90 "))
        assertEquals(PlayerExtrasLogic.MAX_SLEEP_MINUTES, PlayerExtrasLogic.parseSleepMinutes("1440"))
        assertNull(PlayerExtrasLogic.parseSleepMinutes("1441"))
        assertNull(PlayerExtrasLogic.parseSleepMinutes("-1"))
        assertNull(PlayerExtrasLogic.parseSleepMinutes("soon"))
        assertNull(PlayerExtrasLogic.parseSleepMinutes(null))
    }

    @Test
    fun `menu choices`() {
        assertEquals(listOf(0, 15, 30, 45, 60, 90, 120), PlayerExtrasLogic.SLEEP_CHOICES_MINUTES)
    }

    // ---------- Video decoder reset ----------

    private val hd720 = VideoDecoderKey(1280, 720, "h264")
    private val hd1080 = VideoDecoderKey(1920, 1080, "h264")

    @Test
    fun `same resolution and codec keeps the decoder`() {
        assertFalse(VideoDecoderKey.needsReset(hd1080, VideoDecoderKey(1920, 1080, "H264")))
    }

    @Test
    fun `resolution change resets the decoder`() {
        assertTrue(VideoDecoderKey.needsReset(hd720, hd1080))
        assertTrue(VideoDecoderKey.needsReset(hd1080, hd720))
        assertTrue(VideoDecoderKey.needsReset(hd1080, VideoDecoderKey(1920, 800, "h264")))
    }

    @Test
    fun `codec change resets the decoder`() {
        assertTrue(VideoDecoderKey.needsReset(hd1080, VideoDecoderKey(1920, 1080, "hevc")))
    }

    @Test
    fun `unknown values never force a reset`() {
        assertFalse(VideoDecoderKey.needsReset(null, hd1080))
        assertFalse(VideoDecoderKey.needsReset(hd720, null))
        assertFalse(VideoDecoderKey.needsReset(VideoDecoderKey(null, null, "h264"), hd1080))
        assertFalse(VideoDecoderKey.needsReset(VideoDecoderKey(1280, 720, null), VideoDecoderKey(1280, 720, "h264")))
        // A known codec change still counts when the sizes are unknown
        assertTrue(VideoDecoderKey.needsReset(VideoDecoderKey(null, null, "h264"), VideoDecoderKey(null, null, "hevc")))
    }

    // ---------- Session ----------

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `sleep timer fires once and clears the state`() =
        runTest {
            var stops = 0
            val session = PlayerExtrasSession(backgroundScope, { stops++ }, clock = { testScheduler.currentTime })
            session.setSleepTimer(15)
            assertTrue(session.state.value.sleepTimerActive)
            advanceTimeBy(15 * 60_000L - 1)
            runCurrent()
            assertEquals(0, stops)
            advanceTimeBy(2)
            runCurrent()
            assertEquals(1, stops)
            assertEquals(PlayerExtrasState(), session.state.value)
            session.close()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `changing the sleep timer replaces the running one`() =
        runTest {
            var stops = 0
            val session = PlayerExtrasSession(backgroundScope, { stops++ }, clock = { testScheduler.currentTime })
            session.setSleepTimer(15)
            advanceTimeBy(10 * 60_000L)
            session.setSleepTimer(30)
            advanceTimeBy(20 * 60_000L)
            runCurrent()
            assertEquals(0, stops)
            session.setSleepTimer(0)
            advanceTimeBy(60 * 60_000L)
            runCurrent()
            assertEquals(0, stops)
            assertFalse(session.state.value.anyActive)
            session.close()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `stop after fires on item end and closing clears everything`() =
        runTest {
            var stops = 0
            val session = PlayerExtrasSession(backgroundScope, { stops++ }, clock = { testScheduler.currentTime })
            assertFalse(session.onItemEnded())
            session.toggleStopAfter()
            session.setSleepTimer(60)
            assertTrue(session.onItemEnded())
            assertEquals(1, stops)
            // Stopping clears the sleep timer too
            assertFalse(session.state.value.anyActive)
            assertFalse(session.onItemEnded())

            session.setStopAfter(true)
            session.close()
            assertFalse(session.state.value.anyActive)
            // A closed session ignores everything
            session.setStopAfter(true)
            assertFalse(session.onItemEnded())
            assertEquals(1, stops)
        }

    @Test
    fun `the hub tracks the newest open session`() {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val first = PlayerExtrasHub.open(scope) {}
        val second = PlayerExtrasHub.open(scope) {}
        assertEquals(second, PlayerExtrasHub.current.value)
        first.close()
        assertEquals(second, PlayerExtrasHub.current.value)
        second.close()
        assertNull(PlayerExtrasHub.current.value)
    }
}
