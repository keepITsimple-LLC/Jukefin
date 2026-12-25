// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.data.model.Playlist
import com.github.damontecres.wholphin.data.model.PlaylistItem
import com.github.damontecres.wholphin.data.model.PlaylistPlayMode
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import com.github.damontecres.wholphin.ui.gt
import com.github.damontecres.wholphin.util.GetItemsRequestHandler
import kotlinx.coroutines.CancellationException
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.playlistsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetPlaylistItemsRequest
import timber.log.Timber
import java.util.UUID
import kotlin.random.Random

/**
 * Builds a playback queue covering a whole Jellyfin server playlist.
 *
 * The ordered entry list is fetched once in pages as slim items (user data, no media sources, chapters or trickplay).
 * Order and start are decided client-side by [PlaylistQueueSelector]. Full item details are fetched later, just
 * before each item plays (see [hydratePlaylistItem]).
 */
class ServerPlaylistQueue(
    private val api: ApiClient,
    private val serverRepository: ServerRepository,
) {
    /**
     * @param sortAndDirection the list sort, used only for [PlaylistPlayMode.NORMAL] without shuffle
     * @param filter the list filter, used only for [PlaylistPlayMode.NORMAL]
     * @param bookmark the device-local bookmark of this playlist, used only for [PlaylistPlayMode.RESUME]
     */
    suspend fun create(
        playlistId: UUID,
        mode: PlaylistPlayMode,
        startIndex: Int?,
        startItemId: UUID?,
        shuffled: Boolean,
        sortAndDirection: SortAndDirection?,
        filter: GetItemsFilter,
        random: Random = Random.Default,
        bookmark: PlaylistBookmark? = null,
    ): PlaylistCreationResult {
        val listView = mode == PlaylistPlayMode.NORMAL
        val sort =
            if (listView && !shuffled) {
                sortAndDirection ?: SERVER_ORDER
            } else {
                SERVER_ORDER
            }
        val usedFilter = if (listView) filter else GetItemsFilter()
        val items = fetchAll(playlistId, sort, usedFilter)
        val entries = items.mapIndexed { index, dto -> dto.toEntryState(index) }
        val selection =
            PlaylistQueueSelector.select(
                entries = entries,
                mode = mode,
                startIndex = startIndex,
                startItemId = startItemId,
                shuffle = shuffled,
                random = random,
                bookmarkItemId = bookmark?.itemId,
                bookmarkIndex = bookmark?.index ?: -1,
            )
        Timber.d(
            "Playlist %s: mode=%s, entries=%s, queued=%s, startPositionTicks=%s, bookmark=%s",
            playlistId,
            mode,
            items.size,
            selection.indices.size,
            selection.startPositionTicks,
            bookmark,
        )
        // Indices are only meaningful when the whole list was fetched in server order
        val serverOrder = sort == SERVER_ORDER && usedFilter == GetItemsFilter()
        val indexByItemId = LinkedHashMap<UUID, Int>(items.size)
        items.forEachIndexed { index, dto -> indexByItemId.putIfAbsent(dto.id, if (serverOrder) index else -1) }
        // Every queued entry with its own index, so a repeated item is bookmarked at the entry that played
        val queuedEntries = selection.indices.map { PlaylistQueueEntryRef(items[it].id, if (serverOrder) it else -1) }
        val queue = selection.indices.map { items[it] }.withAdditionalParts(queuedEntries)
        return PlaylistCreationResult.Success(
            playlist = Playlist(queue),
            startPositionMs = selection.startPositionTicks / TICKS_PER_MS,
            source = ServerPlaylistSource(playlistId, indexByItemId, queuedEntries),
        )
    }

    private suspend fun fetchAll(
        playlistId: UUID,
        sortAndDirection: SortAndDirection,
        filter: GetItemsFilter,
    ): List<BaseItemDto> {
        val request =
            filter.applyTo(
                GetItemsRequest(
                    userId = serverRepository.currentUser?.id,
                    parentId = playlistId,
                    fields = SlimItemFields,
                    enableUserData = true,
                    sortBy = listOf(sortAndDirection.sort),
                    sortOrder = listOf(sortAndDirection.direction),
                    excludeLocationTypes = listOf(LocationType.VIRTUAL),
                ),
            )
        val items = mutableListOf<BaseItemDto>()
        // Folder queries collapse repeated media on some servers. Use actual membership for server order.
        val membership = sortAndDirection == SERVER_ORDER && filter == GetItemsFilter()
        while (items.size < MAX_ENTRIES) {
            val page = if (membership) {
                api.playlistsApi.getPlaylistItems(
                    GetPlaylistItemsRequest(
                        playlistId = playlistId,
                        userId = requireNotNull(request.userId),
                        fields = SlimItemFields,
                        enableUserData = true,
                        startIndex = items.size,
                        limit = PAGE_SIZE,
                    ),
                ).content
            } else {
                GetItemsRequestHandler.execute(
                    api,
                    GetItemsRequestHandler.prepare(request, items.size, PAGE_SIZE, true),
                ).content
            }
            items.addAll(page.items)
            // Stop on an empty page or when the server's count is reached (a server may cap the page size)
            if (page.items.isEmpty() || items.size >= page.totalRecordCount) break
        }
        if (items.size >= MAX_ENTRIES) {
            Timber.w("Playlist %s: queue cut at %s entries", playlistId, MAX_ENTRIES)
        }
        return items.take(MAX_ENTRIES).filter { it.locationType != LocationType.VIRTUAL }
    }

    private suspend fun List<BaseItemDto>.withAdditionalParts(slots: List<PlaylistQueueEntryRef>): List<PlaylistItem> =
        buildList {
            this@withAdditionalParts.forEachIndexed { index, dto ->
                add(PlaylistItem.Media(BaseItem(dto, false), slots[index].index))
                if (dto.partCount.gt(1)) {
                    api.videosApi
                        .getAdditionalPart(dto.id)
                        .content.items
                        .forEach { add(PlaylistItem.Media(BaseItem(it, false))) }
                }
            }
        }

    companion object {
        const val PAGE_SIZE = 500
        // Jukefin 2026-12-23: never build a queue that playback would truncate.
        const val MAX_ENTRIES = com.github.damontecres.wholphin.services.recipes.PLAYLIST_ENTRY_LIMIT
        private const val TICKS_PER_MS = 10_000L

        val SERVER_ORDER = SortAndDirection(ItemSortBy.DEFAULT, SortOrder.ASCENDING)

        /**
         * Fields for queue entries: enough for titles and images in the queue, not for playback
         */
        val SlimItemFields =
            listOf(
                ItemFields.PRIMARY_IMAGE_ASPECT_RATIO,
            )
    }
}

fun BaseItemDto.toEntryState(index: Int): PlaylistEntryState =
    PlaylistEntryState(
        id = id,
        played = userData?.played ?: false,
        positionTicks = userData?.playbackPositionTicks ?: 0L,
        lastPlayedDate = userData?.lastPlayedDate,
        index = index,
    )

/**
 * Returns true if this queue entry lacks the details needed to start playback (it is a slim queue item)
 */
val PlaylistItem.needsDetails: Boolean
    get() =
        this is PlaylistItem.Media &&
            item.data.mediaSources == null &&
            item.type != BaseItemKind.TV_CHANNEL &&
            item.type != BaseItemKind.PROGRAM

/**
 * Fetch full details for a slim queue entry. Returns the same instance if nothing is needed or the request fails
 * twice (one retry for a short network error).
 */
suspend fun ApiClient.hydratePlaylistItem(playlistItem: PlaylistItem): PlaylistItem {
    if (!playlistItem.needsDetails) return playlistItem
    repeat(HYDRATE_ATTEMPTS) { attempt ->
        try {
            val full = userLibraryApi.getItem(playlistItem.id).content
            return (playlistItem as PlaylistItem.Media).copy(item = playlistItem.item.copy(data = full))
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            Timber.w(ex, "Could not fetch details for queue item %s (attempt %s)", playlistItem.id, attempt + 1)
        }
    }
    return playlistItem
}

private const val HYDRATE_ATTEMPTS = 2

/**
 * Replace one queue entry by identity (so a duplicated item only replaces the given occurrence)
 */
fun Playlist.replaceEntry(
    old: PlaylistItem,
    new: PlaylistItem,
): Playlist {
    if (old === new) return this
    val index = items.indexOfFirst { it === old }
    if (index < 0) return this
    return Playlist(items.toMutableList().also { it[index] = new })
}
