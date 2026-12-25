// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.UUID

class WriteSafetyTest {
    private val id = UUID(3, 1)
    private val before = List(597) { UUID(1, it.toLong()) }
    private val after = before.reversed()

    private inner class Store : RecipePlaylistGateway {
        var rows = before.mapIndexed { i, uid -> RecipePlaylistEntry(uid, "e$i") }
        var fail = true
        var lostResponse = false
        var creates = 0
        var mutations = 0
        override suspend fun entries(playlistId: UUID) = rows.takeIf { playlistId == id }
        override suspend fun create(name: String, ids: List<UUID>): UUID {
            creates++
            rows = ids.mapIndexed { i, item -> RecipePlaylistEntry(item, "c$i") }
            if (lostResponse) throw IOException("lost reply")
            return id
        }
        override suspend fun delete(playlistId: UUID): Unit = error("unexpected delete")
        override suspend fun named(name: String) = if (creates > 0) listOf(id) else emptyList()
        override suspend fun replace(playlistId: UUID, ids: List<UUID>) {
            mutations++
            if (fail) throw IOException("offline")
            rows = ids.mapIndexed { i, item -> RecipePlaylistEntry(item, "n$i") }
            if (lostResponse) throw IOException("lost reply")
        }
    }

    @Test fun interruptedWriteRetainsOldOrder() = runTest {
        val store = Store()
        val ex = runCatching { RecipePlaylistWriter(store).write(id, "List", after) }.exceptionOrNull()
        assertNotNull(ex)
        assertEquals(597, store.rows.size)
        assertEquals(before, store.rows.map { it.itemId })
    }

    @Test fun noWritesWithMissingEntryId() = runTest {
        val store = Store()
        store.rows = store.rows.toMutableList().apply { this[2] = this[2].copy(entryId = null) }
        runCatching { RecipePlaylistWriter(store).write(id, "List", after) }
        assertEquals(0, store.mutations)
    }

    private class Log : WriteJournal {
        var value: WriteIntent? = null
        override fun read() = value
        override fun save(value: WriteIntent) { this.value = value }
        override fun finish() { value = null }
    }

    @Test fun noDuplicateAfterLostCreateReply() = runTest {
        val store = Store().apply { lostResponse = true }
        val log = Log()
        assertTrue(runCatching { RecipePlaylistWriter(store, log).write(null, "New", after) }.isFailure)
        val result = RecipePlaylistWriter(store, log).write(null, "New", before)
        assertEquals(id, result.playlistId)
        assertEquals(1, store.creates)
        assertEquals(after, store.rows.map { it.itemId })
    }

    @Test fun recoverReplacementForMissingPlaylistAfterLostCreateReply() = runTest {
        val gone = UUID(5, 6)
        val store = Store().apply { lostResponse = true }
        val log = Log()
        assertTrue(runCatching { RecipePlaylistWriter(store, log).write(gone, "New", after) }.isFailure)
        assertTrue(runCatching { RecipePlaylistWriter(store, log).write(UUID(6, 7), "New", before) }.isFailure)
        val result = RecipePlaylistWriter(store, log).write(gone, "New", before)
        assertEquals(id, result.playlistId)
        assertEquals(1, store.creates)
        assertEquals(id, RecipePlaylistWriter(store, log).write(gone, "New", before).playlistId)
    }

    @Test fun verifyLostReplyWithoutBlindRetry() = runTest {
        val store = Store().apply { fail = false; lostResponse = true }
        val log = Log()
        RecipePlaylistWriter(store, log).write(id, "List", after)
        RecipePlaylistWriter(store, log).write(id, "List", before)
        assertEquals(1, store.mutations)
        assertEquals(before, log.read()?.original)
    }

    @Test fun concurrentEditWins() = runTest {
        val store = Store().apply { fail = false }
        val writer = RecipePlaylistWriter(store) { store.rows = store.rows.drop(1) }
        val failure = runCatching { writer.write(id, "List", after) }.exceptionOrNull()
        assertTrue(failure is PlaylistConflict)
        assertEquals(0, store.mutations)
    }

    @Test fun staleRetryMustNotReplayUnwatchedEpisodeAfterRulesChange() = runTest {
        val store = Store()
        val log = Log()
        runCatching { RecipePlaylistWriter(store, log).write(id, "List", after) }
        store.fail = false
        RecipePlaylistWriter(store, log).write(id, "List", after.drop(1))
        assertEquals(after.drop(1), store.rows.map { it.itemId })
    }
}
