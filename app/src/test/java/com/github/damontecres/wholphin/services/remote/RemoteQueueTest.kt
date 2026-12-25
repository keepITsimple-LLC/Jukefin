// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class RemoteQueueTest {
    private val playlistId = UUID.fromString("00000000-0000-0000-0000-000000000042")
    private val ids = List(6) { UUID.randomUUID() }

    @Test
    fun entryKeyForServerPlaylist() {
        assertEquals("00000000000000000000000000000042:450", RemoteQueue.entryKey(playlistId, 450, 3))
    }

    @Test
    fun entryKeyFallsBackToQueueIndex() {
        assertEquals("queue:3", RemoteQueue.entryKey(null, 450, 3))
        assertEquals("queue:3", RemoteQueue.entryKey(playlistId, null, 3))
        assertEquals("queue:3", RemoteQueue.entryKey(playlistId, -1, 3))
    }

    @Test
    fun currentIndexPrefersPlaylistIndex() {
        val dup = ids.take(3) + ids[1] + ids.drop(3)
        assertEquals(3, RemoteQueue.currentIndex(dup, 3, ids[1]))
        assertEquals(1, RemoteQueue.currentIndex(dup, 1, ids[1]))
        // Stale index: nearest occurrence after it, else the first one
        assertEquals(3, RemoteQueue.currentIndex(dup, 2, ids[1]))
        assertEquals(1, RemoteQueue.currentIndex(dup, 5, ids[1]))
        assertEquals(-1, RemoteQueue.currentIndex(dup, 0, UUID.randomUUID()))
    }

    @Test
    fun queueFromServerPlaylistUsesEntryIndices() {
        // Queue starts at entry 8 of the playlist
        val queueIds = ids.drop(2)
        val indexByItemId = ids.withIndex().associate { (i, id) -> id to i + 6 }
        val queue = RemoteQueue.buildQueue(queueIds, playlistId, indexByItemId)
        assertEquals(4, queue.size)
        assertEquals(queueIds[0], queue[0].id)
        assertEquals("00000000000000000000000000000042:8", queue[0].playlistItemId)
        assertEquals("00000000000000000000000000000042:11", queue[3].playlistItemId)
    }

    @Test
    fun queueWithoutPlaylistUsesQueueIndices() {
        val queue = RemoteQueue.buildQueue(ids, null, null)
        assertEquals("queue:0", queue[0].playlistItemId)
        assertEquals("queue:5", queue[5].playlistItemId)
    }

    @Test
    fun reportIncludesQueueOnlyWhenAsked() {
        val indexByItemId = ids.withIndex().associate { (i, id) -> id to i }
        val first = RemoteQueue.report(ids, 2, ids[2], playlistId, indexByItemId, includeQueue = true)
        assertEquals("00000000000000000000000000000042:2", first.playlistItemId)
        assertEquals(6, first.queue?.size)
        val later = RemoteQueue.report(ids, 3, ids[3], playlistId, indexByItemId, includeQueue = false)
        assertEquals("00000000000000000000000000000042:3", later.playlistItemId)
        assertNull(later.queue)
    }

    @Test
    fun reportForIntroNotInPlaylist() {
        val intro = UUID.randomUUID()
        val queueIds = listOf(intro) + ids
        val indexByItemId = ids.withIndex().associate { (i, id) -> id to i }
        val report = RemoteQueue.report(queueIds, 0, intro, playlistId, indexByItemId, includeQueue = false)
        assertEquals("queue:0", report.playlistItemId)
    }

    @Test
    fun reportForUnknownItem() {
        val report = RemoteQueue.report(ids, 0, UUID.randomUUID(), null, null, includeQueue = true)
        assertNull(report.playlistItemId)
        assertEquals(6, report.queue?.size)
    }

    @Test
    fun longQueueIsReportedFromTheCurrentEntry() {
        val long = List(RemoteQueue.MAX_REPORTED_QUEUE + 500) { UUID.randomUUID() }
        val report = RemoteQueue.report(long, 700, long[700], null, null, includeQueue = true)
        val queue = report.queue!!
        assertEquals(800, queue.size)
        assertEquals(long[700], queue[0].id)
        assertEquals("queue:700", queue[0].playlistItemId)
        assertEquals("queue:1499", queue.last().playlistItemId)
        val atStart = RemoteQueue.report(long, 0, long[0], null, null, includeQueue = true)
        assertEquals(RemoteQueue.MAX_REPORTED_QUEUE, atStart.queue?.size)
    }

    @Test
    fun emptyQueueIsNotSent() {
        val report = RemoteQueue.report(emptyList(), 0, ids[0], null, null, includeQueue = true)
        assertNull(report.queue)
    }
}
