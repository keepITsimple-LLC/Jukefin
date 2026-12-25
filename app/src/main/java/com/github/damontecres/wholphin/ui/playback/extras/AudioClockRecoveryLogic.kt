// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.playback.extras

/**
 * One "Spurious audio timestamp (frame position mismatch)" warning of Media3's audio output, parsed.
 *
 * @param timestampFrames frames played according to the audio track's timestamp
 * @param playbackPositionUs position according to the audio track's playback head, in microseconds
 * @param writtenFrames frames written to the audio track so far
 */
data class AudioClockFault(
    val timestampFrames: Long,
    val playbackPositionUs: Long,
    val writtenFrames: Long,
) {
    /**
     * True if the playback head claims far more audio was played than was ever written to the track.
     *
     * That cannot happen. It is what Media3 computes after the device reset the raw head position of a running
     * track (seen on a Sony MediaTek TV with Dolby passthrough after two quick seeks): Media3 reads the step
     * backwards as a 32 bit wrap and adds 2^32 frames. From then on the player's clock follows the frames written
     * instead of the frames played, so the picture runs ahead of the sound by the audio that is still buffered.
     */
    fun isFalseWrap(sampleRate: Int): Boolean {
        if (sampleRate <= 0) return false
        val writtenUs = writtenFrames * 1_000_000L / sampleRate
        return playbackPositionUs - writtenUs > FALSE_WRAP_MARGIN_US
    }

    /**
     * How far the player's clock runs ahead of the sound that is heard, in milliseconds
     */
    fun aheadMs(sampleRate: Int): Long {
        if (sampleRate <= 0) return 0L
        return ((writtenFrames - timestampFrames) * 1000L / sampleRate).coerceIn(0L, MAX_REWIND_MS)
    }

    companion object {
        /** Log tag of Media3's audio output (androidx.media3.exoplayer.audio.AudioTrackAudioOutput) */
        const val TAG = "AudioTrackAudioOutput"
        const val PREFIX = "Spurious audio timestamp (frame position mismatch): "

        const val FALSE_WRAP_MARGIN_US = 60_000_000L
        const val MAX_REWIND_MS = 15_000L

        /**
         * Parses the warning text. The five numbers are: timestamp position in frames, timestamp system time,
         * system time, playback head position in microseconds, written frames.
         */
        fun parse(message: String): AudioClockFault? {
            if (!message.startsWith(PREFIX)) return null
            val numbers = message.substring(PREFIX.length).split(",").map { it.trim().toLongOrNull() ?: return null }
            if (numbers.size != 5) return null
            return AudioClockFault(
                timestampFrames = numbers[0],
                playbackPositionUs = numbers[3],
                writtenFrames = numbers[4],
            )
        }
    }
}

object AudioClockRecoveryLogic {
    /** At most this many recoveries for one queue item, so a device that always faults cannot loop */
    const val MAX_RECOVERIES_PER_ITEM = 3

    /** No second recovery within this time of the previous one */
    const val COOLDOWN_MS = 5_000L

    sealed interface Decision {
        /** Seek to [positionMs]; the player's clock was [aheadMs] ahead of the sound */
        data class SeekTo(
            val positionMs: Long,
            val aheadMs: Long,
        ) : Decision

        data class Ignore(
            val reason: String,
        ) : Decision
    }

    /**
     * What to do about one warning.
     *
     * @param fault the parsed warning, null if it could not be parsed
     * @param sampleRate sample rate of the audio that is playing
     * @param positionMs the player's current position
     * @param seekable whether the current item can be seeked
     * @param recoveriesForItem recoveries already done for the current queue item
     * @param msSinceLastRecovery time since the previous recovery, null if there was none
     */
    fun decide(
        fault: AudioClockFault?,
        sampleRate: Int,
        positionMs: Long,
        seekable: Boolean,
        recoveriesForItem: Int,
        msSinceLastRecovery: Long?,
    ): Decision =
        when {
            fault == null -> Decision.Ignore("not parsed")
            !fault.isFalseWrap(sampleRate) -> Decision.Ignore("playback head is within the written audio")
            !seekable -> Decision.Ignore("item is not seekable")
            recoveriesForItem >= MAX_RECOVERIES_PER_ITEM -> Decision.Ignore("already recovered $recoveriesForItem times for this item")
            msSinceLastRecovery != null && msSinceLastRecovery < COOLDOWN_MS -> Decision.Ignore("recovered ${msSinceLastRecovery} ms ago")
            else -> {
                val ahead = fault.aheadMs(sampleRate)
                Decision.SeekTo((positionMs - ahead).coerceAtLeast(0L), ahead)
            }
        }
}
