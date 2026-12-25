// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.playback

import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.Playlist
import com.github.damontecres.wholphin.data.model.PlaylistItem
import com.github.damontecres.wholphin.services.remote.RemoteCommands
import com.github.damontecres.wholphin.services.remote.RemoteControlBus
import com.github.damontecres.wholphin.services.remote.RemotePendingStart
import com.github.damontecres.wholphin.services.remote.RemotePlayer
import com.github.damontecres.wholphin.services.remote.RemoteQueue
import com.github.damontecres.wholphin.services.remote.RemoteReport
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.onMain
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.PlaystateMessage
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import timber.log.Timber
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * Server remote control for one [PlaybackViewModel]: receives its playstate commands from [RemoteControlBus],
 * changes streams and the queue on request, and supplies the queue / playlist entry for the playback reports.
 */
internal class PlaybackRemoteTarget(
    private val vm: PlaybackViewModel,
) : RemotePlayer {
    /** The queue last sent to the server; compared by identity (every queue change makes a new [Playlist]) */
    @Volatile
    private var reportedQueue: Playlist? = null

    override fun setAudioStream(index: Int) {
        vm.changeAudioStream(index)
    }

    override fun setSubtitleStream(index: Int) {
        vm.changeSubtitleStream(index)
    }

    override suspend fun enqueue(
        ids: List<UUID>,
        next: Boolean,
    ) {
        val items = fetchItems(ids)
        if (items.isEmpty()) return
        vm.updateQueueForRemote { state ->
            state.copy(
                playlist = Playlist(RemoteCommands.enqueue(state.playlist.items, state.playlistIndex, items, next)),
            )
        }
        Timber.i("Remote enqueue: %s items, next=%s", items.size, next)
    }

    override fun applyPending(pending: RemotePendingStart) {
        vm.viewModelScope.launchIO {
            vm.initJob.join()
            val queueIds = pending.queueIds
            val expected = queueIds?.getOrNull(pending.startIndex)
            if (queueIds != null && expected != null) {
                val state = vm.state.value
                val current = state.playlist.items.getOrNull(state.playlistIndex)
                if (current?.id == expected) {
                    val items = fetchItems(queueIds)
                    val index = RemoteQueue.currentIndex(items.map { it.id }, pending.startIndex, expected)
                    if (index >= 0) {
                        vm.updateQueueForRemote { it.copy(playlist = Playlist(items), playlistIndex = index) }
                        Timber.i("Remote queue: %s items, index %s", items.size, index)
                    }
                } else {
                    Timber.w("Remote queue not applied, the player started %s", current?.id)
                }
            }
            val streams = pending.streams
            if (streams.isEmpty) return@launchIO
            val playback =
                withTimeoutOrNull(STREAM_WAIT) {
                    vm.state.first { s ->
                        s.currentPlayback != null && (expected == null || s.currentPlayback.item.id == expected)
                    }
                }?.currentPlayback ?: return@launchIO
            val sourceId = streams.mediaSourceId
            if (!sourceId.isNullOrBlank() && sourceId != playback.mediaSourceInfo.id) {
                Timber.i("Remote play: media source %s", sourceId)
                vm.changeStreams(
                    item = playback.item,
                    sourceId = sourceId,
                    audioIndex = streams.audioIndex ?: playback.audioIndex,
                    subtitleIndex = streams.subtitleIndex ?: playback.subtitleIndex,
                    positionMs = onMain { vm.player.currentPosition },
                )
                return@launchIO
            }
            streams.audioIndex?.takeIf { it != playback.audioIndex }?.let { vm.changeAudioStream(it) }
            streams.subtitleIndex?.takeIf { it != playback.subtitleIndex }?.let { vm.changeSubtitleStream(it).join() }
        }
    }

    override fun report(
        itemId: UUID,
        withQueue: Boolean,
    ): RemoteReport {
        val state = vm.state.value
        val playlist = state.playlist
        val includeQueue = withQueue && playlist !== reportedQueue
        val source = vm.serverPlaylistSource
        val report =
            RemoteQueue.report(
                ids = playlist.items.map { it.id },
                playlistIndex = state.playlistIndex,
                itemId = itemId,
                playlistId = source?.playlistId,
                indexByItemId = source?.indexByItemId,
                includeQueue = includeQueue,
                entryIndices = playlist.items.map { (it as? PlaylistItem.Media)?.serverEntryIndex },
            )
        if (includeQueue) reportedQueue = playlist
        val playback = state.currentPlayback?.takeIf { it.item.id == itemId } ?: return report
        return report.copy(
            audioStreamIndex = playback.audioIndex.takeIf { it >= 0 },
            subtitleStreamIndex = playback.subtitleIndex.takeIf { it >= 0 },
            streamsKnown = true,
        )
    }

    private suspend fun fetchItems(ids: List<UUID>): List<PlaylistItem> {
        val byId = HashMap<UUID, BaseItem>(ids.size)
        ids.distinct().chunked(FETCH_CHUNK).forEach { chunk ->
            vm.api.itemsApi
                .getItems(
                    GetItemsRequest(
                        userId = vm.serverRepository.currentUser?.id,
                        ids = chunk,
                        enableUserData = true,
                    ),
                ).content.items
                .forEach { byId[it.id] = BaseItem(it) }
        }
        return ids.mapNotNull { id -> byId[id]?.let { PlaylistItem.Media(it) } }
    }

    companion object {
        private val STREAM_WAIT = 60.seconds
        private const val FETCH_CHUNK = 100

        /**
         * The playstate commands for [vm]. While collected, [vm] is the player that server remote control talks to.
         */
        fun playstateMessages(vm: PlaybackViewModel): Flow<PlaystateMessage> {
            val target = PlaybackRemoteTarget(vm)
            return RemoteControlBus.messages
                .filterIsInstance<PlaystateMessage>()
                .onStart { RemoteControlBus.attach(target) }
                .onCompletion { RemoteControlBus.detach(target) }
        }
    }
}
