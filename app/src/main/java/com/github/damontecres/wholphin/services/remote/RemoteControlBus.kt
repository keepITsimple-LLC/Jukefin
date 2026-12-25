// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.remote

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import org.jellyfin.sdk.model.api.OutboundWebSocketMessage
import timber.log.Timber
import java.util.UUID

/**
 * The video player as seen by server remote control. Implemented by
 * [com.github.damontecres.wholphin.ui.playback.PlaybackRemoteTarget].
 */
interface RemotePlayer {
    /** Server audio stream index */
    fun setAudioStream(index: Int)

    /** App subtitle index (server index or TrackIndex.DISABLED) */
    fun setSubtitleStream(index: Int)

    /** Add items after the current one ([next]) or at the end of the queue */
    suspend fun enqueue(
        ids: List<UUID>,
        next: Boolean,
    )

    /** Apply a pending remote Play request (queue, streams) once this player started */
    fun applyPending(pending: RemotePendingStart)

    /**
     * What to send with the playback report of [itemId]. [withQueue]: the report may carry the play queue (the
     * server stores NowPlayingQueue only from playback-stopped reports).
     */
    fun report(
        itemId: UUID,
        withQueue: Boolean,
    ): RemoteReport?
}

/**
 * Queue and stream choices of a remote Play command, applied by the next player that starts
 */
data class RemotePendingStart(
    /** Replace the queue with these items (null = keep the queue the player built) */
    val queueIds: List<UUID>?,
    val startIndex: Int,
    val streams: RemoteStreams,
    val createdAtMs: Long,
)

/**
 * Process-wide bridge between the one server WebSocket subscription ([ServerSocketHub]) and its consumers: the
 * activity ([RemoteCommandHandler]) and the video player view model. A plain object so the player needs no
 * constructor change.
 */
object RemoteControlBus {
    private val _messages = MutableSharedFlow<OutboundWebSocketMessage>(extraBufferCapacity = 64)

    /** Every message the server sends on the WebSocket */
    val messages: SharedFlow<OutboundWebSocketMessage> = _messages

    @Volatile
    var player: RemotePlayer? = null
        private set

    @Volatile
    private var pending: RemotePendingStart? = null

    internal fun emit(message: OutboundWebSocketMessage) {
        if (!_messages.tryEmit(message)) Timber.w("Remote message dropped: %s", message.javaClass.simpleName)
    }

    fun attach(target: RemotePlayer) {
        player = target
        val request = pending
        pending = null
        if (request != null && System.currentTimeMillis() - request.createdAtMs < PENDING_TIMEOUT_MS) {
            target.applyPending(request)
        }
    }

    fun detach(target: RemotePlayer) {
        if (player === target) player = null
    }

    /** Remember queue / stream choices for the player that the remote Play command is about to start */
    fun setPending(request: RemotePendingStart?) {
        pending = request
    }

    /** Called by the playback reporter; null when no remote-aware player is running */
    fun report(
        itemId: UUID,
        withQueue: Boolean = false,
    ): RemoteReport? =
        try {
            player?.report(itemId, withQueue)
        } catch (ex: Exception) {
            Timber.w(ex, "Remote report failed")
            null
        }

    private const val PENDING_TIMEOUT_MS = 60_000L
}
