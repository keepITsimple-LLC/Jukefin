// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.data.model.Playlist
import com.github.damontecres.wholphin.data.model.PlaylistItem
import com.github.damontecres.wholphin.data.model.PlaylistPlayMode
import com.github.damontecres.wholphin.test.assertIs
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import com.github.damontecres.wholphin.ui.successQueryResult
import com.github.damontecres.wholphin.ui.successResponse
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.playlistsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.operations.ItemsApi
import org.jellyfin.sdk.api.operations.PlaylistsApi
import org.jellyfin.sdk.api.operations.UserLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetPlaylistItemsRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.util.UUID
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [30])
class ServerPlaylistQueueTest {
    private val api: ApiClient = mockk()
    private val itemsApi: ItemsApi = mockk()
    private val userLibraryApi: UserLibraryApi = mockk()
    private val serverRepository: ServerRepository = mockk()
    private val playlistId = UUID.randomUUID()
    private val requests = mutableListOf<GetItemsRequest>()
    private val entries = mutableListOf<GetPlaylistItemsRequest>()
    private val playlistApi: PlaylistsApi = mockk()
    private val userId = UUID.randomUUID()

    private lateinit var queue: ServerPlaylistQueue

    @Before
    fun setup() {
        every { api.itemsApi } returns itemsApi
        every { api.userLibraryApi } returns userLibraryApi
        every { api.playlistsApi } returns playlistApi
        val user = mockk<com.github.damontecres.wholphin.data.model.JellyfinUser>()
        every { user.id } returns userId
        every { serverRepository.currentUser } returns user
        queue = ServerPlaylistQueue(api, serverRepository)
    }

    private fun video(
        played: Boolean = false,
        positionTicks: Long = 0L,
        lastPlayed: LocalDateTime? = null,
    ): BaseItemDto {
        val id = UUID.randomUUID()
        return BaseItemDto(
            id = id,
            type = BaseItemKind.VIDEO,
            name = "Video $id",
            userData =
                UserItemDataDto(
                    playbackPositionTicks = positionTicks,
                    playCount = if (played) 1 else 0,
                    isFavorite = false,
                    lastPlayedDate = lastPlayed,
                    played = played,
                    key = "",
                    itemId = id,
                ),
        )
    }

    /**
     * Serve [items] like the server: honour startIndex and limit, report the total
     */
    private fun serve(items: List<BaseItemDto>) {
        coEvery { playlistApi.getPlaylistItems(any<GetPlaylistItemsRequest>()) } answers {
            val request = firstArg<GetPlaylistItemsRequest>()
            entries.add(request)
            val start = request.startIndex ?: 0
            val end = (start + (request.limit ?: items.size)).coerceAtMost(items.size)
            successQueryResult(items.subList(start.coerceAtMost(end), end), items.size)
        }
        coEvery { itemsApi.getItems(any<GetItemsRequest>()) } answers {
            val request = firstArg<GetItemsRequest>()
            requests.add(request)
            val start = request.startIndex ?: 0
            val end = (start + (request.limit ?: items.size)).coerceAtMost(items.size)
            successQueryResult(items.subList(start.coerceAtMost(end), end), items.size)
        }
    }

    @Test
    fun `whole playlist is fetched in pages and fully queued`() =
        runTest {
            val items = (0 until 1234).map { video() }
            serve(items)

            val result =
                queue.create(
                    playlistId = playlistId,
                    mode = PlaylistPlayMode.NORMAL,
                    startIndex = 0,
                    startItemId = null,
                    shuffled = false,
                    sortAndDirection = null,
                    filter = GetItemsFilter(),
                )
            assertIs<PlaylistCreationResult.Success>(result)
            assertEquals(items.map { it.id }, result.playlist.items.map { it.id })
            assertEquals(0L, result.startPositionMs)

            assertEquals(3, entries.size)
            assertEquals(listOf(0, 500, 1000), entries.map { it.startIndex })
            assertTrue(entries.all { it.limit == ServerPlaylistQueue.PAGE_SIZE })
            assertTrue(entries.all { it.playlistId == playlistId && it.userId == userId })
            assertTrue(requests.isEmpty())
            assertTrue(entries.all { it.enableUserData == true })
            assertTrue(entries.all { it.fields == ServerPlaylistQueue.SlimItemFields })
        }

    @Test
    fun `normal mode honours list sort, filter and start index`() =
        runTest {
            val items = (0 until 150).map { video() }
            serve(items)

            val result =
                queue.create(
                    playlistId = playlistId,
                    mode = PlaylistPlayMode.NORMAL,
                    startIndex = 120,
                    startItemId = null,
                    shuffled = false,
                    sortAndDirection = SortAndDirection(ItemSortBy.SORT_NAME, SortOrder.DESCENDING),
                    filter = GetItemsFilter(played = false),
                )
            assertIs<PlaylistCreationResult.Success>(result)
            assertEquals(items.drop(120).map { it.id }, result.playlist.items.map { it.id })
            assertEquals(listOf(ItemSortBy.SORT_NAME), requests.first().sortBy)
            assertEquals(listOf(SortOrder.DESCENDING), requests.first().sortOrder)
            assertEquals(false, requests.first().isPlayed)
        }

    @Test
    fun `repeated items are read from playlist membership not a deduplicated folder`() =
        runTest {
            val a = video()
            val b = video()
            serve(listOf(a, b, a, b))
            val result = queue.create(playlistId, PlaylistPlayMode.NORMAL, 2, null, false, null, GetItemsFilter())
            assertIs<PlaylistCreationResult.Success>(result)
            assertEquals(listOf(a.id, b.id), result.playlist.items.map { it.id })
            assertEquals(listOf(2, 3), result.playlist.items.map { (it as PlaylistItem.Media).serverEntryIndex })
            assertTrue(requests.isEmpty())
            assertEquals(playlistId, entries.single().playlistId)
        }

    @Test
    fun `normal shuffle covers every entry`() =
        runTest {
            val items = (0 until 600).map { video() }
            serve(items)

            val result =
                queue.create(
                    playlistId = playlistId,
                    mode = PlaylistPlayMode.NORMAL,
                    startIndex = 0,
                    startItemId = null,
                    shuffled = true,
                    sortAndDirection = SortAndDirection(ItemSortBy.SORT_NAME, SortOrder.ASCENDING),
                    filter = GetItemsFilter(),
                    random = Random(5),
                )
            assertIs<PlaylistCreationResult.Success>(result)
            assertEquals(600, result.playlist.items.size)
            assertEquals(items.map { it.id }.toSet(), result.playlist.items.map { it.id }.toSet())
            // Shuffle is client-side over the server order
            assertTrue(entries.isNotEmpty() && requests.isEmpty())
        }

    @Test
    fun `resume mode ignores list sort and filter and returns the start position`() =
        runTest {
            val base = LocalDateTime.of(2026, 12, 1, 20, 0)
            val items =
                listOf(
                    video(played = true, lastPlayed = base),
                    video(positionTicks = 600_000_000L, lastPlayed = base.plusHours(1)),
                    video(),
                    video(played = true),
                    video(),
                )
            serve(items)

            val result =
                queue.create(
                    playlistId = playlistId,
                    mode = PlaylistPlayMode.RESUME,
                    startIndex = null,
                    startItemId = null,
                    shuffled = false,
                    sortAndDirection = SortAndDirection(ItemSortBy.SORT_NAME, SortOrder.DESCENDING),
                    filter = GetItemsFilter(played = true),
                )
            assertIs<PlaylistCreationResult.Success>(result)
            // Strict continuation: played entry 3 stays in the queue
            assertEquals(items.drop(1).map { it.id }, result.playlist.items.map { it.id })
            assertEquals(60_000L, result.startPositionMs)
            assertEquals(playlistId, entries.first().playlistId)
            assertTrue(requests.isEmpty())
        }

    @Test
    fun `unwatched modes leave out played entries`() =
        runTest {
            val items = listOf(video(played = true), video(), video(played = true), video())
            serve(items)

            val unwatched =
                queue.create(playlistId, PlaylistPlayMode.UNWATCHED, null, null, false, null, GetItemsFilter())
            assertIs<PlaylistCreationResult.Success>(unwatched)
            assertEquals(listOf(items[1].id, items[3].id), unwatched.playlist.items.map { it.id })

            val shuffled =
                queue.create(playlistId, PlaylistPlayMode.SHUFFLE_UNWATCHED, null, null, false, null, GetItemsFilter())
            assertIs<PlaylistCreationResult.Success>(shuffled)
            assertEquals(setOf(items[1].id, items[3].id), shuffled.playlist.items.map { it.id }.toSet())
        }

    @Test
    fun `slim queue item is hydrated with full details`() =
        runTest {
            val slim = video()
            val full = slim.copy(mediaSources = emptyList(), overview = "details")
            coEvery { userLibraryApi.getItem(slim.id) } returns successResponse(full)

            val slimItem = PlaylistItem.Media(BaseItem(slim, false))
            assertTrue(slimItem.needsDetails)
            val hydrated = api.hydratePlaylistItem(slimItem)
            assertEquals("details", hydrated.item.data.overview)
            assertTrue(!hydrated.needsDetails)

            // Already complete: no second request, same instance
            assertSame(hydrated, api.hydratePlaylistItem(hydrated))
            coVerify(exactly = 1) { userLibraryApi.getItem(slim.id) }
        }

    @Test
    fun `failed hydration returns the slim item`() =
        runTest {
            val slim = video()
            coEvery { userLibraryApi.getItem(slim.id) } throws RuntimeException("offline")
            val slimItem = PlaylistItem.Media(BaseItem(slim, false))
            assertSame(slimItem, api.hydratePlaylistItem(slimItem))
        }

    @Test
    fun `replaceEntry replaces only the given occurrence`() {
        val dto = video()
        val first = PlaylistItem.Media(BaseItem(dto, false))
        val second = PlaylistItem.Media(BaseItem(dto, false))
        val playlist = Playlist(listOf(first, second))
        val replacement = PlaylistItem.Media(BaseItem(dto.copy(overview = "new"), false))

        val updated = playlist.replaceEntry(second, replacement)
        assertSame(first, updated.items[0])
        assertSame(replacement, updated.items[1])
        assertNotSame(playlist, updated)
        assertSame(playlist, playlist.replaceEntry(first, first))
    }

    @Test
    fun `resume mode uses the bookmark over the newest lastPlayedDate`() =
        runTest {
            val base = LocalDateTime.of(2026, 12, 1, 20, 0)
            val items =
                listOf(
                    video(played = true, lastPlayed = base),
                    video(played = true, lastPlayed = base.plusMinutes(1)),
                    video(),
                    video(played = true, lastPlayed = base.plusDays(3)),
                    video(),
                )
            serve(items)
            val bookmark = PlaylistBookmark(playlistId, items[1].id, 1, 0L)

            val result =
                queue.create(
                    playlistId,
                    PlaylistPlayMode.RESUME,
                    null,
                    null,
                    false,
                    null,
                    GetItemsFilter(),
                    bookmark = bookmark,
                )
            assertIs<PlaylistCreationResult.Success>(result)
            assertEquals(items.drop(2).map { it.id }, result.playlist.items.map { it.id })

            val withoutBookmark =
                queue.create(playlistId, PlaylistPlayMode.RESUME, null, null, false, null, GetItemsFilter())
            assertIs<PlaylistCreationResult.Success>(withoutBookmark)
            assertEquals(listOf(items[4].id), withoutBookmark.playlist.items.map { it.id })
        }

    @Test
    fun `source holds server indices only for server order`() =
        runTest {
            val items = (0 until 5).map { video() }
            serve(items)

            val serverOrder =
                queue.create(playlistId, PlaylistPlayMode.NORMAL, 0, null, true, null, GetItemsFilter())
            assertIs<PlaylistCreationResult.Success>(serverOrder)
            val source = serverOrder.source!!
            assertEquals(playlistId, source.playlistId)
            assertEquals(items.mapIndexed { index, dto -> dto.id to index }.toMap(), source.indexByItemId)

            val sorted =
                queue.create(
                    playlistId,
                    PlaylistPlayMode.NORMAL,
                    0,
                    null,
                    false,
                    SortAndDirection(ItemSortBy.SORT_NAME, SortOrder.ASCENDING),
                    GetItemsFilter(),
                )
            assertIs<PlaylistCreationResult.Success>(sorted)
            assertEquals(items.associate { it.id to -1 }, sorted.source!!.indexByItemId)

            val filtered =
                queue.create(playlistId, PlaylistPlayMode.NORMAL, 0, null, false, null, GetItemsFilter(favorite = true))
            assertIs<PlaylistCreationResult.Success>(filtered)
            assertTrue(filtered.source!!.indexByItemId.values.all { it == -1 })
        }
}
