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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.UUID

/**
 * Review MAJOR 1: a playlist that holds the same item more than once must bookmark and resume the entry that played,
 * not the first occurrence.
 */
class PlaylistDuplicateBookmarkTest {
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

    private val playlistId = UUID.randomUUID()
    private val bump = UUID.randomUUID()
    private val ep1 = UUID.randomUUID()
    private val ep2 = UUID.randomUUID()
    private val ep3 = UUID.randomUUID()

    /**
     * Server order: ep1, bump, ep2, bump, ep3, bump
     */
    private val order = listOf(ep1, bump, ep2, bump, ep3, bump)

    @Before
    fun setup() {
        every { serverRepository.currentUser } returns user(serverId, userId)
        service = PlaylistBookmarkService(KeyValueService(dataStore), serverRepository)
    }

    private fun sourceFor(queueIndices: List<Int>): ServerPlaylistSource {
        val indexByItemId = LinkedHashMap<UUID, Int>()
        order.forEachIndexed { index, id -> indexByItemId.putIfAbsent(id, index) }
        return ServerPlaylistSource(
            playlistId,
            indexByItemId,
            queueIndices.map { PlaylistQueueEntryRef(order[it], it) },
        )
    }

    private fun entries(playedUpTo: Int = -1) =
        order.mapIndexed { index, id ->
            PlaylistEntryState(id, played = index <= playedUpTo, positionTicks = 0L, lastPlayedDate = null, index = index)
        }

    // ---------- PlaylistEntryTracker ----------

    @Test
    fun `locate returns null for an item that is not queued`() {
        assertNull(PlaylistEntryTracker.locate(order, -1, UUID.randomUUID()))
    }

    @Test
    fun `locate returns the only occurrence regardless of the cursor`() {
        assertEquals(2, PlaylistEntryTracker.locate(order, -1, ep2))
        assertEquals(2, PlaylistEntryTracker.locate(order, 5, ep2))
    }

    @Test
    fun `locate follows next, previous and restart for a repeated item`() {
        // next from ep2 (2) -> bump at 3
        assertEquals(3, PlaylistEntryTracker.locate(order, 2, bump))
        // previous from ep2 (2) -> bump at 1, when the entry after ep2 is not the bump
        assertEquals(1, PlaylistEntryTracker.locate(listOf(ep1, bump, ep2, ep3, bump), 2, bump))
        // restart of the bump at 5
        assertEquals(5, PlaylistEntryTracker.locate(order, 5, bump))
        // first start of a queue that begins with the bump
        assertEquals(0, PlaylistEntryTracker.locate(listOf(bump, ep1, bump), -1, bump))
        // X, Y, X: going back from Y is taken as going forward (next is the far more common case)
        assertEquals(5, PlaylistEntryTracker.locate(order, 4, bump))
    }

    @Test
    fun `locate skips ahead to the next occurrence after the cursor, else the first`() {
        // several entries skipped: the first occurrence after the cursor
        val ids = listOf(ep1, bump, ep2, ep3, ep1, bump)
        assertEquals(5, PlaylistEntryTracker.locate(ids, 3, bump))
        // nothing after or next to the cursor: the first occurrence
        assertEquals(0, PlaylistEntryTracker.locate(listOf(bump, ep1, bump, ep2, ep3, ep1), 5, bump))
    }

    // ---------- ServerPlaylistSource + PlaylistBookmarkService ----------

    @Test
    fun `playing through the queue bookmarks each occurrence at its own index`() =
        runBlocking<Unit> {
            val source = sourceFor(order.indices.toList())
            val expected = mutableListOf<Int>()
            order.forEach { id ->
                service.onItemStarted(source, id)
                expected.add(service.get(playlistId)!!.index)
            }
            assertEquals(listOf(0, 1, 2, 3, 4, 5), expected)
        }

    @Test
    fun `a queue starting mid playlist bookmarks the right occurrence`() =
        runBlocking<Unit> {
            // Resume queue that starts at entry 3 (the second bump)
            val source = sourceFor(listOf(3, 4, 5))
            service.onItemStarted(source, bump)
            assertEquals(3, service.get(playlistId)!!.index)
            service.onItemStarted(source, ep3)
            service.onItemStarted(source, bump)
            assertEquals(5, service.get(playlistId)!!.index)
            // restart of the same entry
            service.onItemStarted(source, bump)
            assertEquals(5, service.get(playlistId)!!.index)
        }

    @Test
    fun `intros and additional parts do not move the bookmark`() =
        runBlocking<Unit> {
            val source = sourceFor(order.indices.toList())
            service.onItemStarted(source, ep1)
            service.onItemStarted(source, UUID.randomUUID())
            assertEquals(0, service.get(playlistId)!!.index)
            service.onItemStarted(source, bump)
            assertEquals(1, service.get(playlistId)!!.index)
        }

    @Test
    fun `stop in the second copy then resume starts at that copy`() =
        runBlocking<Unit> {
            val source = sourceFor(order.indices.toList())
            order.take(4).forEach { service.onItemStarted(source, it) }
            val bookmark = service.get(playlistId)!!
            assertEquals(bump, bookmark.itemId)
            assertEquals(3, bookmark.index)

            // the second bump was watched to the end: resume continues after it
            val played = PlaylistQueueSelector.resume(entries(playedUpTo = 3), bookmark.itemId, bookmark.index)
            assertEquals(listOf(4, 5), played.indices)
            // stopped part way through the second bump: it is resumed itself
            val partly = PlaylistQueueSelector.resume(entries(playedUpTo = 2), bookmark.itemId, bookmark.index)
            assertEquals(listOf(3, 4, 5), partly.indices)
        }

    @Test
    fun `bookmark survives a new service instance (app restart)`() =
        runBlocking<Unit> {
            val source = sourceFor(order.indices.toList())
            order.take(6).forEach { service.onItemStarted(source, it) }
            val restarted = PlaylistBookmarkService(KeyValueService(dataStore), serverRepository)
            val bookmark = restarted.get(playlistId)!!
            assertEquals(bump, bookmark.itemId)
            assertEquals(5, bookmark.index)
        }

    @Test
    fun `old stored bookmarks without the new behaviour are read unchanged`() =
        runBlocking<Unit> {
            // Format written by the earlier version: same fields, first-occurrence index
            val key = "${userId}_${PlaylistBookmarkService.KEY_PREFIX}_$serverId"
            val json =
                """{"bookmarks":[{"playlistId":"$playlistId","itemId":"$bump","index":1,"timestamp":5}]}"""
            dataStore.updateData { prefs -> prefs.toMutablePreferences().apply { set(stringPreferencesKey(key), json) } }
            val bookmark = service.get(playlistId)!!
            assertEquals(PlaylistBookmark(playlistId, bump, 1, 5L), bookmark)
            // resumes at the first copy, as before
            val result = PlaylistQueueSelector.resume(entries(playedUpTo = 1), bookmark.itemId, bookmark.index)
            assertEquals(listOf(2, 3, 4, 5), result.indices)
        }

    @Test
    fun `clearFor removes the bookmark of a user that is not current`() =
        runBlocking<Unit> {
            val source = sourceFor(order.indices.toList())
            service.onItemStarted(source, ep1)
            every { serverRepository.currentUser } returns user(serverId, UUID.randomUUID())
            service.clearFor(userId, serverId, playlistId)
            every { serverRepository.currentUser } returns user(serverId, userId)
            assertNull(service.get(playlistId))
        }

    // ---------- Selector fallbacks ----------

    @Test
    fun `changed playlist uses the occurrence nearest to the stored index`() {
        // Playlist changed: bump now at 1, 4 and 7; the bookmark said index 5
        val ids = listOf(ep1, bump, ep2, ep3, bump, ep1, ep2, bump)
        val list =
            ids.mapIndexed { index, id ->
                PlaylistEntryState(id, played = false, positionTicks = 0L, lastPlayedDate = null, index = index)
            }
        assertEquals(4, PlaylistQueueSelector.findBookmarkAnchor(list, bump, 5))
        assertEquals(7, PlaylistQueueSelector.findBookmarkAnchor(list, bump, 9))
        assertEquals(1, PlaylistQueueSelector.findBookmarkAnchor(list, bump, 2))
        // exact index still wins
        assertEquals(7, PlaylistQueueSelector.findBookmarkAnchor(list, bump, 7))
    }

    @Test
    fun `start index and start item id together pick the exact repeated entry`() {
        val list = entries()
        assertEquals(listOf(3, 4, 5), PlaylistQueueSelector.normal(list, startIndex = 3, startItemId = bump).indices)
        // mismatch: the item id wins (first occurrence), as before
        assertEquals((1..5).toList(), PlaylistQueueSelector.normal(list, startIndex = 2, startItemId = bump).indices)
        assertEquals(listOf(3, 4, 5), PlaylistQueueSelector.unwatched(list, startIndex = 3, startItemId = bump).indices)
    }
}
