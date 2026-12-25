// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.test.user
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.UUID

/**
 * Tests for [PlaylistBookmarkService.clear] and [PlaylistBookmarks.remove].
 *
 * Uses an in-memory DataStore: with the file-based one, repeated writes in one test fail on Windows hosts
 * ("Unable to rename ... multiple instances of DataStore"), which made these tests depend on the host OS.
 */
class PlaylistBookmarkClearTest {
    private class InMemoryDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()

        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }

    private val serverRepository: ServerRepository = mockk()
    private val serverId = UUID.randomUUID()
    private val userId = UUID.randomUUID()
    private val dataStore = InMemoryDataStore()
    private lateinit var service: PlaylistBookmarkService

    @Before
    fun setup() {
        every { serverRepository.currentUser } returns user(serverId, userId)
        service = PlaylistBookmarkService(KeyValueService(dataStore), serverRepository)
    }

    private fun source(
        playlistId: UUID,
        vararg itemIds: UUID,
    ) = ServerPlaylistSource(playlistId, itemIds.mapIndexed { index, id -> id to index }.toMap())

    private suspend fun storedBookmarks(): PlaylistBookmarks {
        val key = "${userId}_${PlaylistBookmarkService.KEY_PREFIX}_$serverId"
        val text = dataStore.data.first()[stringPreferencesKey(key)] ?: return PlaylistBookmarks()
        return KeyValueService(dataStore).json.decodeFromString(PlaylistBookmarks.serializer(), text)
    }

    @Test
    fun `remove drops only the given playlist`() {
        val a = PlaylistBookmark(UUID.randomUUID(), UUID.randomUUID(), 1, 1L)
        val b = PlaylistBookmark(UUID.randomUUID(), UUID.randomUUID(), 2, 2L)
        val bookmarks = PlaylistBookmarks(listOf(b, a))
        assertEquals(listOf(b), bookmarks.remove(a.playlistId).bookmarks)
        assertEquals(listOf(a), bookmarks.remove(b.playlistId).bookmarks)
        assertEquals(bookmarks, bookmarks.remove(UUID.randomUUID()))
        assertEquals(PlaylistBookmarks(), PlaylistBookmarks().remove(a.playlistId))
    }

    @Test
    fun `clear removes only the bookmark of the given playlist`() =
        runBlocking<Unit> {
            val oldPlaylist = UUID.randomUUID()
            val otherPlaylist = UUID.randomUUID()
            val itemId = UUID.randomUUID()
            service.onItemStarted(source(oldPlaylist, itemId), itemId, timestamp = 1L)
            service.onItemStarted(source(otherPlaylist, itemId), itemId, timestamp = 2L)
            assertEquals(2, storedBookmarks().bookmarks.size)

            service.clear(oldPlaylist)

            assertNull(service.get(oldPlaylist))
            assertEquals(itemId, service.get(otherPlaylist)?.itemId)
            assertEquals(1, storedBookmarks().bookmarks.size)

            // Clearing a playlist without a bookmark changes nothing
            service.clear(UUID.randomUUID())
            assertEquals(1, storedBookmarks().bookmarks.size)
        }

    @Test
    fun `clear only affects the current server and user`() =
        runBlocking<Unit> {
            val playlistId = UUID.randomUUID()
            val itemId = UUID.randomUUID()
            service.onItemStarted(source(playlistId, itemId), itemId)

            every { serverRepository.currentUser } returns user(serverId, UUID.randomUUID())
            service.clear(playlistId)

            every { serverRepository.currentUser } returns user(serverId, userId)
            assertEquals(itemId, service.get(playlistId)?.itemId)
        }

    @Test
    fun `clear with no user does nothing`() =
        runBlocking<Unit> {
            every { serverRepository.currentUser } returns null
            service.clear(UUID.randomUUID())
            assertEquals(0, dataStore.data.first().asMap().size)
        }
}
