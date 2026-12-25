// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.playback.extras

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamType
import timber.log.Timber

/**
 * Forces a fresh video decoder when the next queue item's resolution or codec differs from the current one.
 *
 * The fork moves between queue items by setting a new media item on the same ExoPlayer, so the video renderer
 * may keep its codec and only reconfigure it. Some MediaTek TVs then keep showing black after a 720p to 1080p
 * change. [ExoPlayer.stop] resets the renderers, which releases the codec; the following prepare creates a new one.
 *
 * Also logs how long each item change takes until the first video frame, to compare the setting on and off.
 */
@OptIn(UnstableApi::class)
class VideoDecoderReset {
    private var lastKey: VideoDecoderKey? = null
    private var listenedPlayer: ExoPlayer? = null

    private var changeStartedAtMs = 0L
    private var endedAtMs = 0L
    private var pendingReset: Boolean? = null

    private val listener =
        object : AnalyticsListener {
            override fun onPlaybackStateChanged(
                eventTime: AnalyticsListener.EventTime,
                state: Int,
            ) {
                if (state == Player.STATE_ENDED) endedAtMs = SystemClock.elapsedRealtime()
            }

            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                Timber.i("DecoderReset: video decoder initialized %s in %s ms", decoderName, initializationDurationMs)
            }

            override fun onVideoDecoderReleased(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
            ) {
                Timber.i("DecoderReset: video decoder released %s", decoderName)
            }

            override fun onRenderedFirstFrame(
                eventTime: AnalyticsListener.EventTime,
                output: Any,
                renderTimeMs: Long,
            ) {
                val reset = pendingReset ?: return
                pendingReset = null
                val now = SystemClock.elapsedRealtime()
                Timber.i(
                    "DecoderReset: first frame %s ms after the item change, %s ms after the previous item ended (reset=%s)",
                    now - changeStartedAtMs,
                    if (endedAtMs > 0) now - endedAtMs else -1,
                    reset,
                )
                endedAtMs = 0L
            }
        }

    /**
     * Call on the main thread right before a new media item is set on [player] for [source].
     *
     * @param enabled the setting "Reset video decoder when the resolution changes"
     */
    fun beforeSetMediaItem(
        player: Player,
        source: MediaSourceInfo,
        enabled: Boolean,
    ) {
        val exoPlayer = player as? ExoPlayer
        if (exoPlayer == null) {
            // Only the ExoPlayer backend
            lastKey = null
            return
        }
        if (listenedPlayer !== exoPlayer) {
            listenedPlayer?.let { if (!it.isReleased) it.removeAnalyticsListener(listener) }
            exoPlayer.addAnalyticsListener(listener)
            listenedPlayer = exoPlayer
            lastKey = null
        }
        val nextKey =
            source.mediaStreams
                ?.firstOrNull { it.type == MediaStreamType.VIDEO }
                ?.let { VideoDecoderKey(it.width, it.height, it.codec) }
        val previousKey = lastKey
        lastKey = nextKey
        if (exoPlayer.playbackState != Player.STATE_ENDED) endedAtMs = 0L
        changeStartedAtMs = SystemClock.elapsedRealtime()

        val differs = VideoDecoderKey.needsReset(previousKey, nextKey)
        val reset = enabled && differs && exoPlayer.playbackState != Player.STATE_IDLE
        pendingReset = reset
        if (differs) {
            Timber.i("DecoderReset: video %s -> %s, reset=%s", previousKey, nextKey, reset)
        }
        if (reset) {
            // Resets the renderers (foreground mode is off), which releases the video codec
            exoPlayer.stop()
        }
    }

    fun release() {
        listenedPlayer = null
        lastKey = null
        pendingReset = null
    }
}
