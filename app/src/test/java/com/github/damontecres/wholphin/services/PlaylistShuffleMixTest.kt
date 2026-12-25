// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.data.model.PlaylistPlayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID
import kotlin.random.Random

/**
 * Upstream issue 885: a shuffled playlist of several series must mix the series, not play one series after another
 */
class PlaylistShuffleMixTest {
    /**
     * Three series of 10 episodes each, in playlist order A1..A10, B1..B10, C1..C10
     */
    private val seriesOf = (0 until 30).associateWith { it / 10 }

    private val entries =
        (0 until 30).map {
            PlaylistEntryState(UUID.randomUUID(), played = false, positionTicks = 0L, lastPlayedDate = null, index = it)
        }

    private fun seriesChanges(indices: List<Int>) = indices.zipWithNext().count { (a, b) -> seriesOf[a] != seriesOf[b] }

    @Test
    fun `shuffle mixes the series`() {
        repeat(20) { seed ->
            val indices = PlaylistQueueSelector.select(entries, PlaylistPlayMode.NORMAL, shuffle = true, random = Random(seed)).indices
            assertEquals((0 until 30).toList(), indices.sorted())
            // Grouped by series would give exactly 2 changes; a random order gives about 20
            assertTrue("seed $seed: ${seriesChanges(indices)} changes", seriesChanges(indices) > 2)
        }
    }

    @Test
    fun `shuffle unwatched mixes the series`() {
        repeat(20) { seed ->
            val indices =
                PlaylistQueueSelector.select(entries, PlaylistPlayMode.SHUFFLE_UNWATCHED, random = Random(seed)).indices
            assertEquals((0 until 30).toList(), indices.sorted())
            assertTrue("seed $seed: ${seriesChanges(indices)} changes", seriesChanges(indices) > 2)
        }
    }

    @Test
    fun `average mixing is close to a random order`() {
        val total =
            (0 until 50).sumOf { seed ->
                seriesChanges(PlaylistQueueSelector.normal(entries, shuffle = true, random = Random(seed)).indices)
            }
        // Expected about 29 * 20 / 29 = 20 changes per order
        assertTrue("average ${total / 50.0}", total / 50.0 > 15)
    }
}
