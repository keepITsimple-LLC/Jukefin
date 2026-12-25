// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.playback.extras

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * The player extras of one playback page: "Stop after this item", the sleep timer and the video decoder reset.
 *
 * Created by the playback view model with [PlayerExtrasHub.open] and closed with it, so everything armed here is
 * cleared when playback ends or is stopped by hand.
 *
 * @param scope where the sleep timer runs (the view model's scope)
 * @param onStopRequested stops playback the normal way (leave the playback page)
 * @param clock elapsed-realtime clock in milliseconds
 */
class PlayerExtrasSession(
    private val scope: CoroutineScope,
    private val onStopRequested: () -> Unit,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) : AutoCloseable {
    private val _state = MutableStateFlow(PlayerExtrasState())
    val state: StateFlow<PlayerExtrasState> = _state

    @Volatile var activePlaylist: java.util.UUID? = null

    val decoderReset = VideoDecoderReset()

    val audioRecovery = AudioClockRecovery()

    private var sleepJob: Job? = null

    @Volatile
    private var closed = false

    val stopAfterArmed: Boolean get() = _state.value.stopAfterCurrent

    fun now(): Long = clock()

    fun setStopAfter(armed: Boolean) {
        if (closed) return
        _state.update { it.copy(stopAfterCurrent = armed) }
        Timber.i("Stop after this item: %s", armed)
    }

    fun toggleStopAfter() = setStopAfter(!_state.value.stopAfterCurrent)

    /**
     * Start the sleep timer for [minutes], replacing a running one; 0 turns it off
     */
    fun setSleepTimer(minutes: Int) {
        if (closed) return
        sleepJob?.cancel()
        sleepJob = null
        val newState = _state.value.withSleepTimer(minutes, clock())
        _state.update { it.copy(sleepMinutes = newState.sleepMinutes, sleepEndsAtMs = newState.sleepEndsAtMs) }
        Timber.i("Sleep timer: %s min", newState.sleepMinutes)
        if (newState.sleepEndsAtMs != null) {
            sleepJob =
                scope.launch {
                    delay(newState.sleepMinutes * PlayerExtrasState.MS_PER_MINUTE)
                    requestStop("sleep timer")
                }
        }
    }

    /**
     * Called when the item that is playing ended by itself.
     *
     * @return true if playback was stopped and must not advance to the next item
     */
    fun onItemEnded(): Boolean {
        if (closed) return false
        val decision = PlayerExtrasLogic.onItemEnded(_state.value)
        _state.value = decision.newState
        if (decision.stop) requestStop("stop after this item")
        return decision.stop
    }

    private fun requestStop(reason: String) {
        if (closed) return
        Timber.i("Player extras: stopping playback (%s)", reason)
        sleepJob?.cancel()
        sleepJob = null
        _state.value = PlayerExtrasState()
        onStopRequested.invoke()
    }

    override fun close() {
        closed = true
        sleepJob?.cancel()
        sleepJob = null
        _state.value = PlayerExtrasState()
        decoderReset.release()
        audioRecovery.release()
        PlayerExtrasHub.unregister(this)
    }
}

/**
 * The session of the playback page that is open, if any, for the player menu, the indicator and intents
 */
object PlayerExtrasHub {
    private val _current = MutableStateFlow<PlayerExtrasSession?>(null)
    val current: StateFlow<PlayerExtrasSession?> = _current

    fun open(
        scope: CoroutineScope,
        onStopRequested: () -> Unit,
    ): PlayerExtrasSession = PlayerExtrasSession(scope, onStopRequested).also { _current.value = it }

    internal fun unregister(session: PlayerExtrasSession) {
        _current.compareAndSet(session, null)
    }
}
