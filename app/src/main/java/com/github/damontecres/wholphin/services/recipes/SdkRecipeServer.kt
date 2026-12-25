// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.playlistsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CreatePlaylistDto
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlaylistUserPermissions
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.UpdatePlaylistDto
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetPlaylistItemsRequest
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import java.util.UUID

/** [RecipeItemSource] on the Jellyfin SDK: `/Items` in pages, user data on, no images */
class SdkRecipeItemSource(
    private val api: ApiClient,
    private val userId: UUID,
    private val complete: Boolean = false,
) : RecipeItemSource {
    override suspend fun items(query: RecipeItemQuery): List<RecipeItem> {
        val request =
            GetItemsRequest(
                userId = userId,
                parentId = query.parentId,
                recursive = query.recursive,
                ids = query.ids.ifEmpty { null },
                includeItemTypes = query.types.map { it.kind },
                genres = query.genres.ifEmpty { null },
                tags = query.tags.ifEmpty { null },
                studios = query.studios.ifEmpty { null },
                personIds = query.personIds.ifEmpty { null },
                years = query.years.ifEmpty { null },
                officialRatings = query.officialRatings.ifEmpty { null },
                minCommunityRating = query.minCommunityRating,
                isFavorite = if (query.favoritesOnly) true else null,
                isPlayed = if (query.unplayedOnly) false else null,
                isMissing = if (RecipeItemType.EPISODE in query.types) false else null,
                excludeLocationTypes = listOf(LocationType.VIRTUAL),
                fields =
                    buildList {
                        if (query.withTags) add(ItemFields.TAGS)
                        if (query.withPath) add(ItemFields.PATH)
                    },
                enableImages = false,
                enableUserData = true,
                sortBy = listOf(ItemSortBy.SORT_NAME, ItemSortBy.DATE_CREATED),
                sortOrder = listOf(SortOrder.ASCENDING),
                enableTotalRecordCount = true,
            )
        val seen = HashSet<UUID>()
        return readRecipePages(complete) { offset ->
            val page = api.itemsApi.getItems(request.copy(startIndex = offset, limit = PAGE_SIZE)).content
            val rows = page.items.map { dto ->
                if (complete && !seen.add(dto.id)) throw IncompleteRecipeSource()
                dto.toRecipeItem()
            }
            page.totalRecordCount to rows
        }
    }

    companion object {
        const val PAGE_SIZE = RECIPE_PAGE_SIZE

        val RecipeItemType.kind: BaseItemKind
            get() =
                when (this) {
                    RecipeItemType.MOVIE -> BaseItemKind.MOVIE
                    RecipeItemType.SERIES -> BaseItemKind.SERIES
                    RecipeItemType.EPISODE -> BaseItemKind.EPISODE
                    RecipeItemType.VIDEO -> BaseItemKind.VIDEO
                }

        fun BaseItemDto.toRecipeItem(): RecipeItem? {
            if (locationType == LocationType.VIRTUAL) return null
            val itemType =
                when (type) {
                    BaseItemKind.MOVIE -> RecipeItemType.MOVIE
                    BaseItemKind.SERIES -> RecipeItemType.SERIES
                    BaseItemKind.EPISODE -> RecipeItemType.EPISODE
                    BaseItemKind.VIDEO -> RecipeItemType.VIDEO
                    else -> return null
                }
            return RecipeItem(
                id = id,
                type = itemType,
                name = name.orEmpty(),
                seriesId = seriesId,
                season = parentIndexNumber,
                episode = indexNumber,
                played = userData?.played ?: false,
                runtimeTicks = runTimeTicks,
                tags = tags.orEmpty(),
                path = path,
            )
        }
    }
}

class SdkRecipePlaylistGateway(
    private val api: ApiClient,
    private val userId: UUID,
    private val checkIdentity: () -> Unit = {},
) : RecipePlaylistGateway {
    override suspend fun entries(playlistId: UUID): List<RecipePlaylistEntry>? {
        val out = ArrayList<RecipePlaylistEntry>()
        var expected: Int? = null
        try {
            while (true) {
                checkIdentity()
                val page =
                    api.playlistsApi
                        .getPlaylistItems(
                            GetPlaylistItemsRequest(
                                playlistId = playlistId,
                                userId = userId,
                                startIndex = out.size,
                                limit = PAGE_SIZE,
                                enableImages = false,
                                enableUserData = false,
                            ),
                        ).content
                if (expected == null) expected = page.totalRecordCount
                check(expected == page.totalRecordCount) { "Playlist size changed during read" }
                page.items.mapTo(out) { RecipePlaylistEntry(it.id, it.playlistItemId) }
                check(page.totalRecordCount <= MAX_ENTRIES && out.size <= page.totalRecordCount) { "Incomplete playlist" }
                if (out.size == page.totalRecordCount) break
                check(page.items.isNotEmpty()) { "Missing playlist page" }
            }
        } catch (ex: InvalidStatusException) {
            if (ex.status == 404 && expected == null) return null
            throw ex
        }
        return out
    }

    override suspend fun create(
        name: String,
        ids: List<UUID>,
    ): UUID {
        checkIdentity()
        return api.playlistsApi
            .createPlaylist(
                CreatePlaylistDto(
                    name = name,
                    ids = ids,
                    userId = userId,
                    mediaType = MediaType.VIDEO,
                    users = listOf(PlaylistUserPermissions(userId, true)),
                    isPublic = false,
                ),
            ).content.id
            .toUUIDOrNull() ?: throw IllegalStateException("The server did not return the new playlist's id")
    }

    override suspend fun replace(playlistId: UUID, ids: List<UUID>) {
        checkIdentity()
        // Body, not query parameters. Omit name and sharing settings: change membership only.
        api.playlistsApi.updatePlaylist(playlistId, UpdatePlaylistDto(ids = ids))
    }

    override suspend fun named(name: String): List<UUID> {
        checkIdentity()
        val page = api.itemsApi.getItems(
            GetItemsRequest(
                userId = userId,
                recursive = true,
                includeItemTypes = listOf(BaseItemKind.PLAYLIST),
                enableImages = false,
                enableUserData = false,
                enableTotalRecordCount = true,
            ),
        ).content
        check(page.items.size == page.totalRecordCount) { "Incomplete playlist listing" }
        return page.items.filter { it.name.equals(name, ignoreCase = true) }.map { it.id }
    }

    override suspend fun delete(playlistId: UUID) {
        checkIdentity()
        api.libraryApi.deleteItem(playlistId)
    }

    companion object {
        const val PAGE_SIZE = 500
        const val MAX_ENTRIES = PLAYLIST_ENTRY_LIMIT // Jukefin 2026-12-23
    }
}
