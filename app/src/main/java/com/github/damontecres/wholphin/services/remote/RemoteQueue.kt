// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.remote

import org.jellyfin.sdk.model.api.QueueItem
import java.util.UUID

/**
 * What the player reports to the server with a playback report, so that `GET /Sessions` shows which playlist entry
 * plays ([playlistItemId], every report) and the play queue ([queue]: only in playback-stopped reports, the only ones
 * from which Jellyfin 12.4 stores NowPlayingQueue, and only when the queue changed).
 */
data class RemoteReport(
    val playlistItemId: String?,
    val queue: List<QueueItem>?,
    /** Current audio / subtitle stream (server index, null = none or default); live, unlike the per-item snapshot */
    val audioStreamIndex: Int? = null,
    val subtitleStreamIndex: Int? = null,
    /** Whether [audioStreamIndex] / [subtitleStreamIndex] are known for the reported item */
    val streamsKnown: Boolean = false,
)

/**
 * Pure helpers for the play queue the app reports to the server.
 *
 * Every queue entry gets a playlist item id: `PLAYLISTID:ENTRYINDEX` (playlist id without dashes, 0-based entry
 * index in the server playlist) when the queue was built from a server playlist, otherwise `queue:QUEUEINDEX`.
 */
object RemoteQueue {
    const val QUEUE_PREFIX = "queue:"

    fun entryKey(
        playlistId: UUID?,
        entryIndex: Int?,
        queueIndex: Int,
    ): String =
        if (playlistId != null && entryIndex != null && entryIndex >= 0) {
            "${playlistId.toString().replace("-", "")}:$entryIndex"
        } else {
            "$QUEUE_PREFIX$queueIndex"
        }

    /**
     * Index of [itemId] in [ids]: [playlistIndex] when it holds the item, else the nearest occurrence after it,
     * else the first occurrence; -1 if absent.
     */
    fun currentIndex(
        ids: List<UUID>,
        playlistIndex: Int,
        itemId: UUID,
    ): Int {
        if (ids.getOrNull(playlistIndex) == itemId) return playlistIndex
        val after = (playlistIndex + 1 until ids.size).firstOrNull { ids[it] == itemId }
        return after ?: ids.indexOf(itemId)
    }

    /**
     * @param indexByItemId the server playlist entry index per item id (null when the queue is not a server playlist)
     */
    fun buildQueue(
        ids: List<UUID>,
        playlistId: UUID?,
        indexByItemId: Map<UUID, Int>?,
        from: Int = 0,
        max: Int = MAX_REPORTED_QUEUE,
        entryIndices: List<Int?>? = null,
    ): List<QueueItem> {
        val start = from.coerceIn(0, ids.size)
        val end = (start + max).coerceAtMost(ids.size)
        return (start until end).map { queueIndex ->
            val id = ids[queueIndex]
            QueueItem(id = id, playlistItemId = entryKey(playlistId, if (entryIndices == null) indexByItemId?.get(id) else entryIndices.getOrNull(queueIndex), queueIndex))
        }
    }

    /** Longer queues are reported as a window that starts at the current entry */
    const val MAX_REPORTED_QUEUE = 1000

    fun report(
        ids: List<UUID>,
        playlistIndex: Int,
        itemId: UUID,
        playlistId: UUID?,
        indexByItemId: Map<UUID, Int>?,
        includeQueue: Boolean,
        entryIndices: List<Int?>? = null,
    ): RemoteReport {
        val index = currentIndex(ids, playlistIndex, itemId)
        val key =
            if (index < 0) {
                null
            } else {
                entryKey(playlistId, if (entryIndices == null) indexByItemId?.get(itemId) else entryIndices.getOrNull(index), index)
            }
        return RemoteReport(
            playlistItemId = key,
            queue =
                if (includeQueue && ids.isNotEmpty()) {
                    val from = if (ids.size <= MAX_REPORTED_QUEUE) 0 else index.coerceAtLeast(0)
                    buildQueue(ids, playlistId, indexByItemId, from, entryIndices = entryIndices)
                } else {
                    null
                },
        )
    }
}
