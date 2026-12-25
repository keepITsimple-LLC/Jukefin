// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.playback.extras

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Puts sound and picture back in sync after the audio track's clock broke.
 *
 * On some TVs (seen on a Sony MediaTek set with Dolby passthrough over HDMI ARC) two quick seeks can make the
 * device reset the playback head of the new audio track while it runs. Media3 notices about ten seconds later,
 * logs "Spurious audio timestamp (frame position mismatch)" hundreds of times a second and from then on runs
 * the picture ahead of the sound by the audio that is still buffered, until the next seek.
 *
 * Media3 reports this only through its log, so this taps the log. On the fault it seeks to the position that
 * was heard, which makes Media3 open a new audio track with a clean clock. See [AudioClockRecoveryLogic].
 */
@OptIn(UnstableApi::class)
class AudioClockRecovery(
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) {
    // Created on first use: a playback session is also built in plain unit tests, where there is no main looper
    @Volatile
    private var mainHandler: Handler? = null
    private var attached = false
    private val busy = AtomicBoolean(false)

    @Volatile
    private var player: ExoPlayer? = null

    @Volatile
    private var enabled = true

    private var recoveriesForItem = 0
    private var lastRecoveryAtMs: Long? = null
    private var lastIgnoreReason: String? = null

    /**
     * Call on the main thread right before a new media item is set on [player].
     *
     * @param enabled the setting "Fix audio sync after a seek"
     */
    fun attach(
        player: Player,
        enabled: Boolean,
    ) {
        this.enabled = enabled
        this.player = player as? ExoPlayer
        recoveriesForItem = 0
        lastIgnoreReason = null
        if (mainHandler == null) mainHandler = Handler(Looper.getMainLooper())
        attached = true
        Media3LogTap.listener = this
    }

    /**
     * A warning of Media3's audio output. Called on Media3's playback thread, hundreds of times a second while
     * the fault lasts, so at most one a second is handed to the main thread.
     */
    internal fun onSpuriousTimestamp(message: String) {
        if (!enabled || player == null) return
        val handler = mainHandler ?: return
        if (!busy.compareAndSet(false, true)) return
        handler.post {
            try {
                handle(message)
            } finally {
                handler.postDelayed({ busy.set(false) }, HANDOFF_INTERVAL_MS)
            }
        }
    }

    private fun handle(message: String) {
        val player = player ?: return
        if (!enabled || player.isReleased) return
        val sampleRate = player.audioFormat?.sampleRate?.takeIf { it > 0 } ?: DEFAULT_SAMPLE_RATE
        val decision =
            AudioClockRecoveryLogic.decide(
                fault = AudioClockFault.parse(message),
                sampleRate = sampleRate,
                positionMs = player.currentPosition,
                seekable = player.isCurrentMediaItemSeekable,
                recoveriesForItem = recoveriesForItem,
                msSinceLastRecovery = lastRecoveryAtMs?.let { clock() - it },
            )
        when (decision) {
            is AudioClockRecoveryLogic.Decision.SeekTo -> {
                recoveriesForItem++
                lastRecoveryAtMs = clock()
                lastIgnoreReason = null
                Timber.w(
                    "AudioRecovery: audio clock fault, picture %s ms ahead of the sound; " +
                        "re-opening the audio at %s ms (recovery %s for this item)",
                    decision.aheadMs,
                    decision.positionMs,
                    recoveriesForItem,
                )
                player.seekTo(decision.positionMs)
            }

            is AudioClockRecoveryLogic.Decision.Ignore -> {
                if (decision.reason != lastIgnoreReason) {
                    lastIgnoreReason = decision.reason
                    Timber.i("AudioRecovery: audio timestamp warning left alone (%s)", decision.reason)
                }
            }
        }
    }

    fun release() {
        player = null
        if (!attached) return
        attached = false
        if (Media3LogTap.listener === this) Media3LogTap.listener = null
        mainHandler?.removeCallbacksAndMessages(null)
        busy.set(false)
    }

    companion object {
        private const val HANDOFF_INTERVAL_MS = 1_000L
        private const val DEFAULT_SAMPLE_RATE = 48_000
    }
}

/**
 * Media3's logger, passing everything on unchanged and showing the audio output's timestamp warnings to the
 * [AudioClockRecovery] of the playback that is running.
 */
@OptIn(UnstableApi::class)
internal object Media3LogTap : Log.Logger {
    private val delegate = Log.Logger.DEFAULT

    @Volatile
    var listener: AudioClockRecovery? = null
        set(value) {
            if (value != null && !installed) {
                installed = true
                Log.setLogger(this)
            }
            field = value
        }

    @Volatile
    private var installed = false

    override fun d(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) = delegate.d(tag, message, throwable)

    override fun i(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) = delegate.i(tag, message, throwable)

    override fun w(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        delegate.w(tag, message, throwable)
        if (tag == AudioClockFault.TAG && message.startsWith(AudioClockFault.PREFIX)) {
            listener?.onSpuriousTimestamp(message)
        }
    }

    override fun e(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) = delegate.e(tag, message, throwable)
}
