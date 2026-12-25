// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
@file:UseSerializers(UUIDSerializer::class)

package com.github.damontecres.wholphin.services

import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.damontecres.wholphin.data.ServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import org.jellyfin.sdk.model.serializer.UUIDSerializer
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The item last started from a server playlist on this device
 *
 * @param index the entry's 0-based index in the playlist's server order, or -1 if unknown
 * @param timestamp when it started, in epoch milliseconds
 */
@Serializable
data class PlaylistBookmark(
    val playlistId: UUID,
    val itemId: UUID,
    val index: Int = -1,
    val timestamp: Long = 0L,
)

/**
 * Bookmarks of one server + user, most recent first, at most one per playlist
 */
@Serializable
data class PlaylistBookmarks(
    val bookmarks: List<PlaylistBookmark> = emptyList(),
) {
    fun find(playlistId: UUID): PlaylistBookmark? = bookmarks.firstOrNull { it.playlistId == playlistId }

    /**
     * Returns a copy with [bookmark] first, replacing any older bookmark of the same playlist, keeping at most [max]
     */
    fun record(
        bookmark: PlaylistBookmark,
        max: Int = MAX_BOOKMARKS,
    ): PlaylistBookmarks =
        PlaylistBookmarks(
            (listOf(bookmark) + bookmarks.filter { it.playlistId != bookmark.playlistId }).take(max.coerceAtLeast(1)),
        )

    /**
     * Returns a copy without the bookmark of [playlistId]
     */
    fun remove(playlistId: UUID): PlaylistBookmarks = PlaylistBookmarks(bookmarks.filter { it.playlistId != playlistId })

    companion object {
        const val MAX_BOOKMARKS = 50
    }
}

/**
 * One queued entry of a server playlist
 *
 * @param itemId the media item id
 * @param index the entry's 0-based index in the playlist's server order, or -1 if unknown
 */
data class PlaylistQueueEntryRef(
    val itemId: UUID,
    val index: Int,
)

/**
 * Where a playback queue came from, when it was built from a server playlist
 *
 * The player only reports the item id of what started. When an item appears more than once in the queue, the
 * started entry is worked out from the previously started one (see [PlaylistEntryTracker.locate]).
 *
 * @param indexByItemId the entry index in the playlist's server order for every item fetched from the playlist
 * (first occurrence), or -1 for each item if the list was fetched in another order or filtered
 * @param queue the queued playlist entries in play order (additional parts and intros are not entries); null means
 * one entry per [indexByItemId] key in map order
 */
class ServerPlaylistSource(
    val playlistId: UUID,
    val indexByItemId: Map<UUID, Int>,
    queue: List<PlaylistQueueEntryRef>? = null,
) {
    private val queue: List<PlaylistQueueEntryRef> =
        queue ?: indexByItemId.map { (itemId, index) -> PlaylistQueueEntryRef(itemId, index) }
    private val queueItemIds: List<UUID> = this.queue.map { it.itemId }

    /**
     * Queue position of the entry started last, -1 before the first
     */
    private var cursor = -1

    /**
     * Records that [itemId] started and returns its playlist entry, or null if it is not an entry of this queue
     */
    @Synchronized
    fun entryStarted(itemId: UUID): PlaylistQueueEntryRef? {
        val position = PlaylistEntryTracker.locate(queueItemIds, cursor, itemId) ?: return null
        cursor = position
        return queue[position]
    }

    override fun toString(): String = "ServerPlaylistSource(playlistId=$playlistId, entries=${queue.size})"
}

/**
 * Pure logic that decides which queue entry started when only its item id is known
 */
object PlaylistEntryTracker {
    /**
     * Returns the queue position of [itemId] given the position [cursor] of the entry started before it (-1 if
     * none), or null if [itemId] is not queued.
     *
     * An item queued once is that entry. For an item queued several times, in this order: the entry right after
     * the cursor (next, or the first start), right before it (previous), the cursor itself (restart), the first
     * occurrence after the cursor (skipped ahead), the first occurrence (a jump; the player also jumps to the first
     * occurrence of an item chosen from the queue).
     */
    fun locate(
        queueItemIds: List<UUID>,
        cursor: Int,
        itemId: UUID,
    ): Int? {
        val first = queueItemIds.indexOf(itemId)
        if (first < 0) return null
        if (queueItemIds.lastIndexOf(itemId) == first) return first
        for (candidate in intArrayOf(cursor + 1, cursor - 1, cursor)) {
            if (queueItemIds.getOrNull(candidate) == itemId) return candidate
        }
        for (position in (cursor + 1).coerceAtLeast(0) until queueItemIds.size) {
            if (queueItemIds[position] == itemId) return position
        }
        return first
    }
}

/**
 * Device-local per-playlist bookmarks, stored per server and user with [KeyValueService]
 */
@Singleton
class PlaylistBookmarkService
    @Inject
    constructor(
        private val keyValueService: KeyValueService,
        private val serverRepository: ServerRepository,
    ) {
        /**
         * The bookmark of [playlistId] for the current server and user, or null
         */
        suspend fun get(playlistId: UUID): PlaylistBookmark? {
            val key = storageKey() ?: return null
            return try {
                keyValueService.get<PlaylistBookmarks>(key).first()?.find(playlistId)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "Could not read playlist bookmarks")
                null
            }
        }

        /**
         * Record that [itemId] started playing from a queue built from [source]. Items that are not entries of the
         * playlist (intros, additional parts) are ignored. For an item that appears more than once, the bookmark
         * stores the index of the entry that started (see [ServerPlaylistSource.entryStarted]).
         */
        suspend fun onItemStarted(
            source: ServerPlaylistSource,
            itemId: UUID,
            timestamp: Long = System.currentTimeMillis(),
            exactIndex: Int? = null,
        ) {
            val entry = exactIndex?.let { PlaylistQueueEntryRef(itemId, it) } ?: source.entryStarted(itemId) ?: return
            record(PlaylistBookmark(source.playlistId, itemId, entry.index, timestamp))
        }

        suspend fun record(bookmark: PlaylistBookmark) {
            if (update("save playlist bookmark") { it.record(bookmark) }) {
                Timber.d("Playlist bookmark: %s", bookmark)
            }
        }

        /**
         * Remove the bookmark of [playlistId] for the current server and user, for example after the playlist was
         * replaced by a rebuilt one
         */
        suspend fun clear(playlistId: UUID) {
            if (update("clear playlist bookmark") { it.remove(playlistId) }) {
                Timber.d("Playlist bookmark cleared: %s", playlistId)
            }
        }

        /**
         * Remove the bookmark of [playlistId] for the given user and server, which need not be the current ones (a
         * rebuild that finished after a user switch)
         */
        suspend fun clearFor(
            userId: UUID,
            serverId: UUID,
            playlistId: UUID,
        ) {
            if (update("clear playlist bookmark", storageKey(userId, serverId)) { it.remove(playlistId) }) {
                Timber.d("Playlist bookmark cleared: %s", playlistId)
            }
        }

        /**
         * Atomic read-modify-write of the stored bookmarks; unreadable stored JSON is replaced.
         * Returns false if no user is signed in or the write failed.
         */
        private suspend fun update(
            what: String,
            storageKeyOverride: String? = null,
            block: (PlaylistBookmarks) -> PlaylistBookmarks,
        ): Boolean {
            val key = storageKeyOverride ?: storageKey() ?: return false
            return try {
                val prefKey = stringPreferencesKey(key)
                val json = keyValueService.json
                keyValueService.dataStore.updateData { preferences ->
                    val current =
                        preferences[prefKey]
                            ?.let {
                                runCatching { json.decodeFromString(PlaylistBookmarks.serializer(), it) }.getOrNull()
                            }
                            ?: PlaylistBookmarks()
                    val updated = block(current)
                    preferences.toMutablePreferences().apply {
                        set(prefKey, json.encodeToString(PlaylistBookmarks.serializer(), updated))
                    }
                }
                true
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "Could not %s", what)
                false
            }
        }

        /**
         * The key used by [KeyValueService] for user-scoped values: `<userId>_playlist_bookmarks_<serverId>`
         */
        private fun storageKey(): String? {
            val user = serverRepository.currentUser ?: return null
            return storageKey(user.id, user.serverId)
        }

        private fun storageKey(
            userId: UUID,
            serverId: UUID,
        ): String = "${userId}_${KEY_PREFIX}_$serverId"

        companion object {
            const val KEY_PREFIX = "playlist_bookmarks"
        }
    }
