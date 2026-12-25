// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.data.model.PlaylistPlayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.util.UUID
import kotlin.random.Random

class PlaylistQueueSelectorTest {
    private val base = LocalDateTime.of(2026, 12, 1, 20, 0)

    private fun time(minutes: Long) = base.plusMinutes(minutes)

    /**
     * Shorthand for building entries: one per item, index = position
     */
    private fun entry(
        index: Int,
        played: Boolean = false,
        positionTicks: Long = 0L,
        lastPlayed: LocalDateTime? = null,
        id: UUID = UUID.randomUUID(),
    ) = PlaylistEntryState(
        id = id,
        played = played,
        positionTicks = positionTicks,
        lastPlayedDate = lastPlayed,
        index = index,
    )

    private fun unplayed(count: Int) = (0 until count).map { entry(it) }

    // ---------- NORMAL ----------

    @Test
    fun `normal plays every entry from the start`() {
        val entries = unplayed(5)
        val result = PlaylistQueueSelector.normal(entries)
        assertEquals(listOf(0, 1, 2, 3, 4), result.indices)
        assertEquals(0L, result.startPositionTicks)
    }

    @Test
    fun `normal covers more than 100 entries`() {
        val entries = unplayed(597)
        val result = PlaylistQueueSelector.normal(entries)
        assertEquals(597, result.indices.size)
        assertEquals((0 until 597).toList(), result.indices)
    }

    @Test
    fun `normal starts at startIndex and continues to the end`() {
        val result = PlaylistQueueSelector.normal(unplayed(5), startIndex = 2)
        assertEquals(listOf(2, 3, 4), result.indices)
    }

    @Test
    fun `normal with startIndex past the end is empty`() {
        val result = PlaylistQueueSelector.normal(unplayed(5), startIndex = 5)
        assertTrue(result.indices.isEmpty())
    }

    @Test
    fun `normal with negative startIndex starts at the first entry`() {
        val result = PlaylistQueueSelector.normal(unplayed(3), startIndex = -4)
        assertEquals(listOf(0, 1, 2), result.indices)
    }

    @Test
    fun `normal startItemId wins over startIndex`() {
        val entries = unplayed(5)
        val result = PlaylistQueueSelector.normal(entries, startIndex = 1, startItemId = entries[3].id)
        assertEquals(listOf(3, 4), result.indices)
    }

    @Test
    fun `normal startItemId uses the first occurrence of a duplicated item`() {
        val dup = UUID.randomUUID()
        val entries = listOf(entry(0), entry(1, id = dup), entry(2), entry(3, id = dup))
        val result = PlaylistQueueSelector.normal(entries, startItemId = dup)
        assertEquals(listOf(1, 2, 3), result.indices)
    }

    @Test
    fun `normal unknown startItemId falls back to startIndex`() {
        val result = PlaylistQueueSelector.normal(unplayed(5), startIndex = 3, startItemId = UUID.randomUUID())
        assertEquals(listOf(3, 4), result.indices)
    }

    @Test
    fun `normal includes played entries`() {
        val entries = listOf(entry(0, played = true), entry(1), entry(2, played = true))
        assertEquals(listOf(0, 1, 2), PlaylistQueueSelector.normal(entries).indices)
    }

    @Test
    fun `normal shuffle is a permutation of every entry and ignores startIndex`() {
        val entries = unplayed(300)
        val result = PlaylistQueueSelector.normal(entries, startIndex = 250, shuffle = true, random = Random(42))
        assertEquals(300, result.indices.size)
        assertEquals((0 until 300).toSet(), result.indices.toSet())
        assertNotEquals((0 until 300).toList(), result.indices)
        assertEquals(0L, result.startPositionTicks)
    }

    @Test
    fun `normal shuffle is deterministic for a given random source`() {
        val entries = unplayed(50)
        val a = PlaylistQueueSelector.normal(entries, shuffle = true, random = Random(7))
        val b = PlaylistQueueSelector.normal(entries, shuffle = true, random = Random(7))
        assertEquals(a, b)
    }

    @Test
    fun `empty input gives an empty selection in every mode`() {
        PlaylistPlayMode.entries.forEach { mode ->
            val result = PlaylistQueueSelector.select(emptyList(), mode, shuffle = true)
            assertEquals(mode.name, PlaylistQueueSelection.EMPTY, result)
        }
    }

    // ---------- RESUME: server fallback (no bookmark) ----------

    @Test
    fun `resume with nothing played starts at the first entry`() {
        val result = PlaylistQueueSelector.resume(unplayed(4))
        assertEquals(listOf(0, 1, 2, 3), result.indices)
        assertEquals(0L, result.startPositionTicks)
    }

    @Test
    fun `resume with no anchor starts at the first unplayed entry and continues strictly`() {
        val entries = listOf(entry(0, played = true), entry(1), entry(2, played = true), entry(3))
        val result = PlaylistQueueSelector.resume(entries)
        assertEquals(listOf(1, 2, 3), result.indices)
    }

    @Test
    fun `resume starts on a partly watched last-played entry at its position`() {
        val entries =
            listOf(
                entry(0, played = true, lastPlayed = time(1)),
                entry(1, positionTicks = 12_345_000L, lastPlayed = time(2)),
                entry(2),
                entry(3),
            )
        val result = PlaylistQueueSelector.resume(entries)
        assertEquals(listOf(1, 2, 3), result.indices)
        assertEquals(12_345_000L, result.startPositionTicks)
    }

    @Test
    fun `resume starts after a played last-played entry`() {
        val entries =
            listOf(
                entry(0, played = true, lastPlayed = time(1)),
                entry(1, played = true, lastPlayed = time(2)),
                entry(2),
                entry(3),
            )
        val result = PlaylistQueueSelector.resume(entries)
        assertEquals(listOf(2, 3), result.indices)
        assertEquals(0L, result.startPositionTicks)
    }

    @Test
    fun `resume starts on a last-played entry that is unplayed with no position`() {
        val entries =
            listOf(
                entry(0, lastPlayed = time(5)),
                entry(1),
                entry(2),
            )
        val result = PlaylistQueueSelector.resume(entries)
        assertEquals(listOf(0, 1, 2), result.indices)
        assertEquals(0L, result.startPositionTicks)
    }

    @Test
    fun `resume uses the most recent date, not the highest index`() {
        val entries =
            listOf(
                entry(0, played = true, lastPlayed = time(1)),
                entry(1, played = true, lastPlayed = time(9)),
                entry(2),
                entry(3, played = true, lastPlayed = time(3)),
                entry(4),
            )
        val result = PlaylistQueueSelector.resume(entries)
        assertEquals(listOf(2, 3, 4), result.indices)
    }

    @Test
    fun `resume continues strictly and includes played entries after the start`() {
        val entries =
            listOf(
                entry(0, played = true, lastPlayed = time(10)),
                entry(1, played = true, lastPlayed = time(1)),
                entry(2),
                entry(3, played = true, lastPlayed = time(2)),
                entry(4),
            )
        val result = PlaylistQueueSelector.resume(entries)
        assertEquals(listOf(1, 2, 3, 4), result.indices)
        assertEquals(0L, result.startPositionTicks)
    }

    @Test
    fun `resume starts a partly watched entry after the anchor at its position`() {
        val entries =
            listOf(
                entry(0, played = true, lastPlayed = time(10)),
                entry(1, positionTicks = 500_000L, lastPlayed = time(1)),
                entry(2),
            )
        val result = PlaylistQueueSelector.resume(entries)
        assertEquals(listOf(1, 2), result.indices)
        assertEquals(500_000L, result.startPositionTicks)
    }

    @Test
    fun `resume with a played last entry as anchor wraps to the first unplayed entry`() {
        val entries =
            listOf(
                entry(0, played = true, lastPlayed = time(1)),
                entry(1),
                entry(2, played = true, lastPlayed = time(2)),
                entry(3),
                entry(4, played = true, lastPlayed = time(3)),
            )
        val result = PlaylistQueueSelector.resume(entries)
        assertEquals(listOf(1, 2, 3, 4), result.indices)
    }

    @Test
    fun `resume does not wrap when the anchor is not the last entry`() {
        val entries =
            listOf(
                entry(0),
                entry(1, played = true, lastPlayed = time(5)),
                entry(2, played = true, lastPlayed = time(1)),
                entry(3, played = true, lastPlayed = time(2)),
            )
        val result = PlaylistQueueSelector.resume(entries)
        assertEquals(listOf(2, 3), result.indices)
    }

    @Test
    fun `resume wrap starts a partly watched first unplayed entry at its position`() {
        val entries =
            listOf(
                entry(0, played = true, lastPlayed = time(1)),
                entry(1, positionTicks = 777L),
                entry(2, played = true, lastPlayed = time(2)),
            )
        val result = PlaylistQueueSelector.resume(entries)
        assertEquals(listOf(1, 2), result.indices)
        assertEquals(777L, result.startPositionTicks)
    }

    @Test
    fun `resume with every entry played and the last entry as anchor starts from the first entry`() {
        val entries =
            listOf(
                entry(0, played = true, lastPlayed = time(1)),
                entry(1, played = true, lastPlayed = time(2)),
                entry(2, played = true, lastPlayed = time(3)),
            )
        val result = PlaylistQueueSelector.resume(entries)
        assertEquals(listOf(0, 1, 2), result.indices)
        assertEquals(0L, result.startPositionTicks)
    }

    @Test
    fun `resume with every entry played and a middle anchor starts after the anchor`() {
        val entries =
            listOf(
                entry(0, played = true, lastPlayed = time(1)),
                entry(1, played = true, lastPlayed = time(3)),
                entry(2, played = true, lastPlayed = time(2)),
            )
        assertEquals(listOf(2), PlaylistQueueSelector.resume(entries).indices)
    }

    @Test
    fun `resume tie on lastPlayedDate goes to the higher index`() {
        val entries =
            listOf(
                entry(0, played = true, lastPlayed = time(1)),
                entry(1, played = true, lastPlayed = time(4)),
                entry(2, played = true, lastPlayed = time(4)),
                entry(3),
                entry(4),
            )
        assertEquals(2, PlaylistQueueSelector.findResumeAnchor(entries))
        assertEquals(listOf(3, 4), PlaylistQueueSelector.resume(entries).indices)
    }

    @Test
    fun `resume tie between partly watched entries goes to the higher index`() {
        val entries =
            listOf(
                entry(0, positionTicks = 100L, lastPlayed = time(4)),
                entry(1, positionTicks = 200L, lastPlayed = time(4)),
                entry(2),
            )
        val result = PlaylistQueueSelector.resume(entries)
        assertEquals(listOf(1, 2), result.indices)
        assertEquals(200L, result.startPositionTicks)
    }

    @Test
    fun `resume duplicate item prefers the occurrence after a played entry and before an unplayed one`() {
        // A short clip appears between episodes; its user data is shared by every occurrence
        val clip = UUID.randomUUID()
        val clipDate = time(20)
        val entries =
            listOf(
                entry(0, played = true, lastPlayed = time(1)),
                entry(1, played = true, lastPlayed = clipDate, id = clip),
                entry(2, played = true, lastPlayed = time(10)),
                entry(3, played = true, lastPlayed = clipDate, id = clip),
                entry(4),
                entry(5, played = true, lastPlayed = clipDate, id = clip),
                entry(6),
            )
        assertEquals(3, PlaylistQueueSelector.findResumeAnchor(entries))
        assertEquals(listOf(4, 5, 6), PlaylistQueueSelector.resume(entries).indices)
    }

    @Test
    fun `resume duplicate item with no matching occurrence uses the first occurrence`() {
        val dup = UUID.randomUUID()
        val date = time(30)
        val entries =
            listOf(
                entry(0, played = true, lastPlayed = date, id = dup),
                entry(1, played = true, lastPlayed = time(1)),
                entry(2, played = true, lastPlayed = date, id = dup),
                entry(3, played = true, lastPlayed = time(2)),
                entry(4),
            )
        // Occurrence 0 has no previous entry; occurrence 2 is followed by a played entry
        assertEquals(0, PlaylistQueueSelector.findResumeAnchor(entries))
        assertEquals(listOf(1, 2, 3, 4), PlaylistQueueSelector.resume(entries).indices)
    }

    @Test
    fun `resume duplicate item at the end counts a missing next entry as not played`() {
        val dup = UUID.randomUUID()
        val date = time(30)
        val entries =
            listOf(
                entry(0, played = true, lastPlayed = date, id = dup),
                entry(1),
                entry(2, played = true, lastPlayed = time(1)),
                entry(3, played = true, lastPlayed = date, id = dup),
            )
        assertEquals(3, PlaylistQueueSelector.findResumeAnchor(entries))
        // Played anchor is the last entry, so start at the first unplayed entry
        assertEquals(listOf(1, 2, 3), PlaylistQueueSelector.resume(entries).indices)
    }

    @Test
    fun `resume duplicate partly watched item resumes the matching occurrence`() {
        val dup = UUID.randomUUID()
        val date = time(30)
        val entries =
            listOf(
                entry(0, positionTicks = 900L, lastPlayed = date, id = dup),
                entry(1, played = true, lastPlayed = time(1)),
                entry(2, positionTicks = 900L, lastPlayed = date, id = dup),
                entry(3),
            )
        val result = PlaylistQueueSelector.resume(entries)
        assertEquals(listOf(2, 3), result.indices)
        assertEquals(900L, result.startPositionTicks)
    }

    @Test
    fun `resume sorts input by index`() {
        val entries =
            listOf(
                entry(3),
                entry(1, played = true, lastPlayed = time(2)),
                entry(0, played = true, lastPlayed = time(1)),
                entry(2),
            )
        assertEquals(listOf(2, 3), PlaylistQueueSelector.resume(entries).indices)
    }

    @Test
    fun `findResumeAnchor is null when nothing was played`() {
        assertNull(PlaylistQueueSelector.findResumeAnchor(unplayed(3)))
    }

    // ---------- RESUME: device-local bookmark ----------

    /**
     * Overlapping playlists: the newest lastPlayedDate (entry 4) comes from another playlist,
     * the bookmark of this playlist points at an earlier entry.
     */
    private fun overlapping(bookmarkEntry: PlaylistEntryState) =
        listOf(
            entry(0, played = true, lastPlayed = time(1)),
            entry(1, played = true, lastPlayed = time(2)),
            bookmarkEntry,
            entry(3),
            entry(4, played = true, lastPlayed = time(100)),
            entry(5),
        )

    @Test
    fun `resume bookmark partly watched starts on it at its position`() {
        val bookmarked = entry(2, positionTicks = 3_000L, lastPlayed = time(3))
        val result = PlaylistQueueSelector.resume(overlapping(bookmarked), bookmarkItemId = bookmarked.id)
        assertEquals(listOf(2, 3, 4, 5), result.indices)
        assertEquals(3_000L, result.startPositionTicks)
    }

    @Test
    fun `resume bookmark played starts after it`() {
        val bookmarked = entry(2, played = true, lastPlayed = time(3))
        val result = PlaylistQueueSelector.resume(overlapping(bookmarked), bookmarkItemId = bookmarked.id)
        assertEquals(listOf(3, 4, 5), result.indices)
        assertEquals(0L, result.startPositionTicks)
    }

    @Test
    fun `resume bookmark unplayed with no position starts on it from the beginning`() {
        val bookmarked = entry(2, lastPlayed = time(3))
        val result = PlaylistQueueSelector.resume(overlapping(bookmarked), bookmarkItemId = bookmarked.id)
        assertEquals(listOf(2, 3, 4, 5), result.indices)
        assertEquals(0L, result.startPositionTicks)
    }

    @Test
    fun `resume bookmark wins over a newer lastPlayedDate`() {
        val bookmarked = entry(2, played = true, lastPlayed = time(3))
        val entries = overlapping(bookmarked)
        assertEquals(4, PlaylistQueueSelector.findResumeAnchor(entries))
        assertEquals(listOf(3, 4, 5), PlaylistQueueSelector.resume(entries, bookmarkItemId = bookmarked.id).indices)
    }

    @Test
    fun `resume bookmark item missing from the playlist falls back to the server anchor`() {
        val entries = overlapping(entry(2, played = true, lastPlayed = time(3)))
        val result = PlaylistQueueSelector.resume(entries, bookmarkItemId = UUID.randomUUID(), bookmarkIndex = 2)
        // Fallback anchor is entry 4 (newest date, played), so start at entry 5
        assertEquals(listOf(5), result.indices)
    }

    @Test
    fun `resume without bookmark falls back to the server anchor`() {
        val entries = overlapping(entry(2, played = true, lastPlayed = time(3)))
        assertEquals(listOf(5), PlaylistQueueSelector.resume(entries, bookmarkItemId = null).indices)
    }

    @Test
    fun `resume bookmark on the played last entry wraps to the first unplayed entry`() {
        val last = entry(3, played = true, lastPlayed = time(1))
        val entries = listOf(entry(0, played = true), entry(1), entry(2, played = true), last)
        val result = PlaylistQueueSelector.resume(entries, bookmarkItemId = last.id)
        assertEquals(listOf(1, 2, 3), result.indices)
    }

    @Test
    fun `resume bookmark on the played last entry with every entry played starts from the first entry`() {
        val last = entry(2, played = true)
        val entries = listOf(entry(0, played = true), entry(1, played = true), last)
        val result = PlaylistQueueSelector.resume(entries, bookmarkItemId = last.id)
        assertEquals(listOf(0, 1, 2), result.indices)
    }

    @Test
    fun `resume bookmark on an unplayed last entry starts on it`() {
        val last = entry(2, positionTicks = 10L)
        val entries = listOf(entry(0), entry(1, played = true), last)
        val result = PlaylistQueueSelector.resume(entries, bookmarkItemId = last.id)
        assertEquals(listOf(2), result.indices)
        assertEquals(10L, result.startPositionTicks)
    }

    @Test
    fun `resume bookmark continues strictly through played entries`() {
        val bookmarked = entry(1, played = true)
        val entries =
            listOf(
                entry(0),
                bookmarked,
                entry(2, played = true),
                entry(3),
                entry(4, played = true),
            )
        val result = PlaylistQueueSelector.resume(entries, bookmarkItemId = bookmarked.id)
        assertEquals(listOf(2, 3, 4), result.indices)
    }

    @Test
    fun `resume bookmark of a duplicated item uses the bookmarked index`() {
        val dup = UUID.randomUUID()
        val entries =
            listOf(
                entry(0, played = true, id = dup),
                entry(1, played = true),
                entry(2, played = true, id = dup),
                entry(3),
                entry(4, played = true, id = dup),
                entry(5),
            )
        assertEquals(listOf(5), PlaylistQueueSelector.resume(entries, dup, bookmarkIndex = 4).indices)
        assertEquals(listOf(1, 2, 3, 4, 5), PlaylistQueueSelector.resume(entries, dup, bookmarkIndex = 0).indices)
        // Unknown index: occurrence after a played entry and before an unplayed one
        assertEquals(listOf(3, 4, 5), PlaylistQueueSelector.resume(entries, dup, bookmarkIndex = -1).indices)
    }

    @Test
    fun `select passes the bookmark to resume`() {
        val bookmarked = entry(2, played = true, lastPlayed = time(3))
        val result =
            PlaylistQueueSelector.select(
                overlapping(bookmarked),
                PlaylistPlayMode.RESUME,
                bookmarkItemId = bookmarked.id,
                bookmarkIndex = 2,
            )
        assertEquals(listOf(3, 4, 5), result.indices)
    }

    // ---------- UNWATCHED ----------

    @Test
    fun `unwatched keeps every unplayed entry in order`() {
        val entries =
            listOf(
                entry(0, played = true),
                entry(1),
                entry(2, played = true),
                entry(3, positionTicks = 50L),
                entry(4),
            )
        val result = PlaylistQueueSelector.unwatched(entries)
        assertEquals(listOf(1, 3, 4), result.indices)
        assertEquals(0L, result.startPositionTicks)
    }

    @Test
    fun `unwatched starts a partly watched first entry at its position`() {
        val entries = listOf(entry(0, played = true), entry(1, positionTicks = 4_200L), entry(2))
        val result = PlaylistQueueSelector.unwatched(entries)
        assertEquals(listOf(1, 2), result.indices)
        assertEquals(4_200L, result.startPositionTicks)
    }

    @Test
    fun `unwatched with every entry played is empty`() {
        val entries = listOf(entry(0, played = true), entry(1, played = true))
        assertEquals(PlaylistQueueSelection.EMPTY, PlaylistQueueSelector.unwatched(entries))
    }

    @Test
    fun `unwatched honours startIndex and startItemId`() {
        val entries = listOf(entry(0), entry(1, played = true), entry(2), entry(3), entry(4, played = true), entry(5))
        assertEquals(listOf(2, 3, 5), PlaylistQueueSelector.unwatched(entries, startIndex = 1).indices)
        assertEquals(listOf(3, 5), PlaylistQueueSelector.unwatched(entries, startItemId = entries[3].id).indices)
    }

    // ---------- SHUFFLE_UNWATCHED ----------

    @Test
    fun `shuffle unwatched is a permutation of the unplayed entries`() {
        val entries = (0 until 200).map { entry(it, played = it % 3 == 0) }
        val expected = entries.filter { !it.played }.map { it.index }
        val result = PlaylistQueueSelector.shuffleUnwatched(entries, Random(1))
        assertEquals(expected.size, result.indices.size)
        assertEquals(expected.toSet(), result.indices.toSet())
        assertNotEquals(expected, result.indices)
    }

    @Test
    fun `shuffle unwatched starts from the beginning even if the first entry is partly watched`() {
        val entries = listOf(entry(0, positionTicks = 99L))
        val result = PlaylistQueueSelector.shuffleUnwatched(entries, Random(3))
        assertEquals(listOf(0), result.indices)
        assertEquals(0L, result.startPositionTicks)
    }

    @Test
    fun `shuffle unwatched with every entry played is empty`() {
        val entries = listOf(entry(0, played = true))
        assertEquals(PlaylistQueueSelection.EMPTY, PlaylistQueueSelector.shuffleUnwatched(entries))
    }

    // ---------- select ----------

    @Test
    fun `select dispatches on mode`() {
        val entries =
            listOf(
                entry(0, played = true, lastPlayed = time(1)),
                entry(1),
                entry(2, played = true),
                entry(3),
            )
        assertEquals(listOf(0, 1, 2, 3), PlaylistQueueSelector.select(entries, PlaylistPlayMode.NORMAL).indices)
        assertEquals(listOf(1, 2, 3), PlaylistQueueSelector.select(entries, PlaylistPlayMode.RESUME).indices)
        assertEquals(listOf(1, 3), PlaylistQueueSelector.select(entries, PlaylistPlayMode.UNWATCHED).indices)
        assertEquals(
            setOf(1, 3),
            PlaylistQueueSelector.select(entries, PlaylistPlayMode.SHUFFLE_UNWATCHED).indices.toSet(),
        )
    }

    @Test
    fun `mode parses intent values`() {
        assertEquals(PlaylistPlayMode.RESUME, PlaylistPlayMode.fromIntentValue("resume"))
        assertEquals(PlaylistPlayMode.UNWATCHED, PlaylistPlayMode.fromIntentValue("Unwatched"))
        assertEquals(PlaylistPlayMode.SHUFFLE_UNWATCHED, PlaylistPlayMode.fromIntentValue("shuffle_unwatched"))
        assertEquals(PlaylistPlayMode.SHUFFLE_UNWATCHED, PlaylistPlayMode.fromIntentValue("shuffle-unwatched"))
        assertEquals(PlaylistPlayMode.NORMAL, PlaylistPlayMode.fromIntentValue("normal"))
        assertNull(PlaylistPlayMode.fromIntentValue("bogus"))
        assertNull(PlaylistPlayMode.fromIntentValue(null))
    }
}
