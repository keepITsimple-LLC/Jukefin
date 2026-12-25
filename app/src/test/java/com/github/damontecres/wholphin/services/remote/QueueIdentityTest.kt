// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.remote

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class QueueIdentityTest {
    val a = UUID(1, 1)
    val b = UUID(2, 1)
    val list = UUID(3, 1)

    @Test fun countsRepeatedEntries() {
        val stored = mapOf(list to listOf(a, b, a))
        assertNull(PlaylistMatcher.match(listOf(a, b, b), stored))
        assertEquals(list, PlaylistMatcher.match(listOf(a, a, b), stored))
    }

    @Test fun preservesIncomingOrderWhenMatchIsAmbiguous() {
        val stored = mapOf(list to listOf(a,b,a), UUID(9,3) to listOf(a,a,b))
        assertNull(PlaylistMatcher.match(listOf(b,a,a), stored))
    }

    @Test fun introAndRepeatedBumpKeepSeparateIdentities() {
        val report = RemoteQueue.report(listOf(UUID(7,8), a, b, a), 3, a, list,
            mapOf(a to 0, b to 1), true, listOf(null, 0, 1, 2))
        val prefix = list.toString().replace("-", "")
        assertEquals("$prefix:2", report.playlistItemId)
        assertEquals(listOf("queue:0", "$prefix:0", "$prefix:1", "$prefix:2"), report.queue!!.map { it.playlistItemId })
        val filtered = RemoteQueue.report(listOf(a,b), 1, b, list, mapOf(b to 2), false, listOf(-1,-1))
        assertEquals("queue:1", filtered.playlistItemId)
    }
}
