// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.playback.extras

import com.github.damontecres.wholphin.ui.playback.extras.AudioClockRecoveryLogic.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioClockRecoveryLogicTest {
    // Three warnings from a TV playback trace, first, middle and last of 4,851 in 7.5 s
    private val first = "Spurious audio timestamp (frame position mismatch): 433408, 19876301609, 19876301371, 89487516165, 748032"
    private val middle = "Spurious audio timestamp (frame position mismatch): 573696, 19879221093, 19879221021, 89490432000, 889344"
    private val last = "Spurious audio timestamp (frame position mismatch): 791296, 19883754635, 19883754468, 89494965333, 1105920"

    private fun decide(
        message: String,
        sampleRate: Int = 48_000,
        positionMs: Long = 815_000L,
        seekable: Boolean = true,
        recoveries: Int = 0,
        since: Long? = null,
    ) = AudioClockRecoveryLogic.decide(AudioClockFault.parse(message), sampleRate, positionMs, seekable, recoveries, since)

    @Test
    fun `parses the warning`() {
        assertEquals(AudioClockFault(433_408L, 89_487_516_165L, 748_032L), AudioClockFault.parse(first))
    }

    @Test
    fun `other text is not parsed`() {
        assertNull(AudioClockFault.parse("Spurious audio timestamp (system clock mismatch): 1, 2, 3, 4, 5"))
        assertNull(AudioClockFault.parse("Spurious audio timestamp (frame position mismatch): 1, 2, 3, 4"))
        assertNull(AudioClockFault.parse("Spurious audio timestamp (frame position mismatch): 1, 2, x, 4, 5"))
        assertNull(AudioClockFault.parse(""))
    }

    @Test
    fun `the TV log lines are a false wrap of 2 to the 32 frames`() {
        for (line in listOf(first, middle, last)) {
            val fault = AudioClockFault.parse(line)!!
            assertTrue(fault.isFalseWrap(48_000))
            // The playback head is the timestamp position plus 2^32 frames, within a few milliseconds
            val headFrames = fault.playbackPositionUs * 48_000L / 1_000_000L
            assertTrue(headFrames - (1L shl 32) - fault.timestampFrames in -1_000L..1_000L)
            // About 6.5 s of Dolby audio was buffered the whole time (314,624 to 315,648 frames)
            assertTrue(fault.aheadMs(48_000) in 6_550L..6_580L)
        }
        assertEquals(6_554L, AudioClockFault.parse(first)!!.aheadMs(48_000))
    }

    @Test
    fun `a plain timestamp mismatch is not a false wrap`() {
        // Head position 20 s, 21 s written: the head is inside the written audio
        val fault = AudioClockFault(timestampFrames = 480_000L, playbackPositionUs = 20_000_000L, writtenFrames = 1_008_000L)
        assertFalse(fault.isFalseWrap(48_000))
        assertFalse(fault.isFalseWrap(0))
    }

    @Test
    fun `rewind is limited and never negative`() {
        assertEquals(AudioClockFault.MAX_REWIND_MS, AudioClockFault(0L, 0L, 48_000L * 60).aheadMs(48_000))
        assertEquals(0L, AudioClockFault(96_000L, 0L, 48_000L).aheadMs(48_000))
        assertEquals(0L, AudioClockFault(0L, 0L, 48_000L).aheadMs(0))
    }

    @Test
    fun `fault seeks back to the position that was heard`() {
        assertEquals(Decision.SeekTo(positionMs = 808_446L, aheadMs = 6_554L), decide(first))
    }

    @Test
    fun `seek target does not go below zero`() {
        assertEquals(Decision.SeekTo(positionMs = 0L, aheadMs = 6_554L), decide(first, positionMs = 3_000L))
    }

    @Test
    fun `left alone when it is not the false wrap`() {
        val message = "Spurious audio timestamp (frame position mismatch): 480000, 1, 1, 20000000, 1008000"
        assertTrue(decide(message) is Decision.Ignore)
        assertTrue(AudioClockRecoveryLogic.decide(null, 48_000, 0L, true, 0, null) is Decision.Ignore)
    }

    @Test
    fun `left alone when the item is not seekable`() {
        assertTrue(decide(first, seekable = false) is Decision.Ignore)
    }

    @Test
    fun `at most three recoveries for one item`() {
        assertTrue(decide(first, recoveries = 2) is Decision.SeekTo)
        assertTrue(decide(first, recoveries = 3) is Decision.Ignore)
    }

    @Test
    fun `no second recovery within the cooldown`() {
        assertTrue(decide(first, since = 4_999L) is Decision.Ignore)
        assertTrue(decide(first, since = 5_000L) is Decision.SeekTo)
    }
}
