// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.test.user
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID

class PlaylistBookmarkServiceTest {
    @get:Rule
    val temporaryFolder: TemporaryFolder =
        TemporaryFolder
            .builder()
            .assureDeletion()
            .build()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val serverRepository: ServerRepository = mockk()
    private val serverId = UUID.randomUUID()
    private val userId = UUID.randomUUID()

    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var service: PlaylistBookmarkService

    @Before
    fun setup() {
        dataStore =
            PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(temporaryFolder.root, "key_value.preferences_pb") },
            )
        every { serverRepository.currentUser } returns user(serverId, userId)
        service = PlaylistBookmarkService(KeyValueService(dataStore), serverRepository)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun source(
        playlistId: UUID,
        vararg itemIds: UUID,
    ) = ServerPlaylistSource(playlistId, itemIds.mapIndexed { index, id -> id to index }.toMap())

    @Test
    fun `records the started entry with its server index`() =
        runBlocking<Unit> {
            val playlistId = UUID.randomUUID()
            val items = List(3) { UUID.randomUUID() }
            service.onItemStarted(source(playlistId, *items.toTypedArray()), items[2], timestamp = 1234L)

            assertEquals(PlaylistBookmark(playlistId, items[2], 2, 1234L), service.get(playlistId))
            assertNull(service.get(UUID.randomUUID()))
        }

    @Test
    fun `ignores items that are not entries of the playlist`() =
        runBlocking<Unit> {
            val playlistId = UUID.randomUUID()
            val items = List(2) { UUID.randomUUID() }
            val source = source(playlistId, *items.toTypedArray())
            service.onItemStarted(source, items[0], timestamp = 1L)
            // For example an intro or an additional part
            service.onItemStarted(source, UUID.randomUUID(), timestamp = 2L)

            assertEquals(items[0], service.get(playlistId)?.itemId)
        }

    @Test
    fun `keeps one bookmark per playlist, the latest`() =
        runBlocking<Unit> {
            val playlistId = UUID.randomUUID()
            val items = List(3) { UUID.randomUUID() }
            val source = source(playlistId, *items.toTypedArray())
            service.onItemStarted(source, items[0], timestamp = 1L)
            service.onItemStarted(source, items[1], timestamp = 2L)

            assertEquals(PlaylistBookmark(playlistId, items[1], 1, 2L), service.get(playlistId))
            val stored = storedBookmarks()
            assertEquals(1, stored.bookmarks.size)
        }

    @Test
    fun `stores unknown server index as -1`() =
        runBlocking<Unit> {
            val playlistId = UUID.randomUUID()
            val itemId = UUID.randomUUID()
            service.onItemStarted(ServerPlaylistSource(playlistId, mapOf(itemId to -1)), itemId, timestamp = 5L)
            assertEquals(-1, service.get(playlistId)?.index)
        }

    @Test
    fun `bookmarks are scoped per server and user`() =
        runBlocking<Unit> {
            val playlistId = UUID.randomUUID()
            val itemId = UUID.randomUUID()
            service.onItemStarted(source(playlistId, itemId), itemId)

            every { serverRepository.currentUser } returns user(serverId, UUID.randomUUID())
            assertNull(service.get(playlistId))
            every { serverRepository.currentUser } returns user(UUID.randomUUID(), userId)
            assertNull(service.get(playlistId))
            every { serverRepository.currentUser } returns user(serverId, userId)
            assertEquals(itemId, service.get(playlistId)?.itemId)
        }

    @Test
    fun `no user means no bookmark`() =
        runBlocking<Unit> {
            every { serverRepository.currentUser } returns null
            val playlistId = UUID.randomUUID()
            val itemId = UUID.randomUUID()
            service.onItemStarted(source(playlistId, itemId), itemId)
            assertNull(service.get(playlistId))
            assertEquals(0, dataStore.data.first().asMap().size)
        }

    @Test
    fun `unreadable stored value is replaced`() =
        runBlocking<Unit> {
            dataStore.updateData { prefs ->
                prefs.toMutablePreferences().apply { set(stringPreferencesKey(key()), "not json") }
            }
            val playlistId = UUID.randomUUID()
            assertNull(service.get(playlistId))

            val itemId = UUID.randomUUID()
            service.onItemStarted(source(playlistId, itemId), itemId)
            assertEquals(itemId, service.get(playlistId)?.itemId)
        }

    @Test
    fun `record keeps the most recent playlists up to the limit`() {
        var bookmarks = PlaylistBookmarks()
        val playlists = List(PlaylistBookmarks.MAX_BOOKMARKS + 5) { UUID.randomUUID() }
        playlists.forEachIndexed { index, id ->
            bookmarks = bookmarks.record(PlaylistBookmark(id, UUID.randomUUID(), index, index.toLong()))
        }
        assertEquals(PlaylistBookmarks.MAX_BOOKMARKS, bookmarks.bookmarks.size)
        assertEquals(playlists.last(), bookmarks.bookmarks.first().playlistId)
        assertNull(bookmarks.find(playlists.first()))

        // Re-recording an old playlist moves it to the front without growing the list
        val again = bookmarks.record(PlaylistBookmark(playlists[10], UUID.randomUUID(), 0, 99L))
        assertEquals(PlaylistBookmarks.MAX_BOOKMARKS, again.bookmarks.size)
        assertEquals(playlists[10], again.bookmarks.first().playlistId)
        assertEquals(1, again.bookmarks.count { it.playlistId == playlists[10] })
    }

    @Test
    fun `record with a small limit`() {
        val a = PlaylistBookmark(UUID.randomUUID(), UUID.randomUUID())
        val b = PlaylistBookmark(UUID.randomUUID(), UUID.randomUUID())
        assertEquals(listOf(b), PlaylistBookmarks().record(a, max = 1).record(b, max = 1).bookmarks)
    }

    private fun key() = "${userId}_${PlaylistBookmarkService.KEY_PREFIX}_$serverId"

    private suspend fun storedBookmarks(): PlaylistBookmarks {
        val text = dataStore.data.first()[stringPreferencesKey(key())]!!
        return KeyValueService(dataStore).json.decodeFromString(PlaylistBookmarks.serializer(), text)
    }
}
