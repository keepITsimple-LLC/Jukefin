// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.playback.extras

/**
 * State of the fork's player extras for one playback session: "Stop after this item" and the sleep timer
 *
 * @param stopAfterCurrent whether playback stops when the item that is playing ends by itself
 * @param sleepMinutes the chosen sleep timer length, 0 when off
 * @param sleepEndsAtMs when the sleep timer fires, on the elapsed-realtime clock, or null when off
 */
data class PlayerExtrasState(
    val stopAfterCurrent: Boolean = false,
    val sleepMinutes: Int = 0,
    val sleepEndsAtMs: Long? = null,
) {
    val sleepTimerActive: Boolean get() = sleepEndsAtMs != null

    /**
     * Whether anything is armed, used to show the indicator
     */
    val anyActive: Boolean get() = stopAfterCurrent || sleepTimerActive

    /**
     * Returns the state with the sleep timer set to [minutes] from [nowMs], or off for 0
     */
    fun withSleepTimer(
        minutes: Int,
        nowMs: Long,
    ): PlayerExtrasState =
        if (minutes <= 0) {
            copy(sleepMinutes = 0, sleepEndsAtMs = null)
        } else {
            copy(sleepMinutes = minutes, sleepEndsAtMs = nowMs + minutes * MS_PER_MINUTE)
        }

    companion object {
        const val MS_PER_MINUTE = 60_000L
    }
}

/**
 * What happens when the item that is playing ends by itself
 *
 * @param stop whether playback stops instead of moving to the next item
 * @param newState the state afterwards: "stop after" clears itself once it fired
 */
data class ItemEndedDecision(
    val stop: Boolean,
    val newState: PlayerExtrasState,
)

/**
 * Pure functions behind the player extras, kept free of Android types for unit tests
 */
object PlayerExtrasLogic {
    /** Sleep timer choices in minutes offered in the player menu, 0 = off */
    val SLEEP_CHOICES_MINUTES = listOf(0, 15, 30, 45, 60, 90, 120)

    /** Longest sleep timer accepted from an intent: one day */
    const val MAX_SLEEP_MINUTES = 24 * 60

    /**
     * Decide what happens when the current item ended by itself (not by a skip or a manual stop)
     */
    fun onItemEnded(state: PlayerExtrasState): ItemEndedDecision =
        if (state.stopAfterCurrent) {
            ItemEndedDecision(stop = true, newState = state.copy(stopAfterCurrent = false))
        } else {
            ItemEndedDecision(stop = false, newState = state)
        }

    /**
     * Milliseconds left on the sleep timer at [nowMs], or null when it is off. Never negative.
     */
    fun sleepRemainingMs(
        state: PlayerExtrasState,
        nowMs: Long,
    ): Long? = state.sleepEndsAtMs?.let { (it - nowMs).coerceAtLeast(0L) }

    /**
     * Whole minutes left, rounded up so that "1 min" shows until the timer fires
     */
    fun minutesLeft(remainingMs: Long): Int =
        ((remainingMs.coerceAtLeast(0L) + PlayerExtrasState.MS_PER_MINUTE - 1) / PlayerExtrasState.MS_PER_MINUTE).toInt()

    /**
     * Validates sleep timer minutes from an intent: 0 is off, 1 to [MAX_SLEEP_MINUTES] is a timer, anything else is null
     */
    fun parseSleepMinutes(value: String?): Int? {
        val minutes = value?.trim()?.toIntOrNull() ?: return null
        return minutes.takeIf { it in 0..MAX_SLEEP_MINUTES }
    }

    /**
     * Parses a "stop after" intent value: true/false (also 1/0, yes/no, on/off) or toggle.
     * Returns the new value given the [current] one, or null if the value is not understood.
     */
    fun parseStopAfter(
        value: String?,
        current: Boolean,
    ): Boolean? =
        when (value?.trim()?.lowercase()) {
            "true", "1", "yes", "on" -> true
            "false", "0", "no", "off" -> false
            "toggle" -> !current
            else -> null
        }
}

/**
 * What identifies the video decoder configuration of a queue item: resolution and codec
 */
data class VideoDecoderKey(
    val width: Int?,
    val height: Int?,
    val codec: String?,
) {
    companion object {
        /**
         * Whether moving from [previous] to [next] should get a fresh video decoder: true when both are known and
         * the resolution or the codec differs. Unknown values on either side never force a reset.
         */
        fun needsReset(
            previous: VideoDecoderKey?,
            next: VideoDecoderKey?,
        ): Boolean {
            if (previous == null || next == null) return false
            val sizeKnown =
                previous.width != null && previous.height != null && next.width != null && next.height != null
            val sizeDiffers = sizeKnown && (previous.width != next.width || previous.height != next.height)
            val codecDiffers =
                previous.codec != null && next.codec != null && !previous.codec.equals(next.codec, ignoreCase = true)
            return sizeDiffers || codecDiffers
        }
    }
}
