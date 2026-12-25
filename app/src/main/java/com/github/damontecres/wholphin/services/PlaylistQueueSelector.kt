// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.data.model.PlaylistPlayMode
import java.time.LocalDateTime
import java.util.UUID
import kotlin.math.abs
import kotlin.random.Random

/**
 * The watched state of one entry of a server playlist, reduced to what queue selection needs
 *
 * @param id the media item id (the same item may appear more than once in a playlist)
 * @param played whether the item is marked played
 * @param positionTicks the saved resume position in ticks
 * @param lastPlayedDate when the item was last played, if ever
 * @param index the 0-based position of the entry in the list it was taken from
 */
data class PlaylistEntryState(
    val id: UUID,
    val played: Boolean,
    val positionTicks: Long,
    val lastPlayedDate: LocalDateTime?,
    val index: Int,
) {
    val partlyWatched: Boolean get() = !played && positionTicks > 0
}

/**
 * The chosen queue: entry indices in play order, and the start position of the first entry
 */
data class PlaylistQueueSelection(
    val indices: List<Int>,
    val startPositionTicks: Long = 0L,
) {
    companion object {
        val EMPTY = PlaylistQueueSelection(emptyList())
    }
}

/**
 * Pure functions that decide the order and the start of a queue built from a server playlist.
 *
 * Input lists must contain each entry once with a unique [PlaylistEntryState.index]. They are sorted by index first.
 */
object PlaylistQueueSelector {
    fun select(
        entries: List<PlaylistEntryState>,
        mode: PlaylistPlayMode,
        startIndex: Int? = null,
        startItemId: UUID? = null,
        shuffle: Boolean = false,
        random: Random = Random.Default,
        bookmarkItemId: UUID? = null,
        bookmarkIndex: Int = -1,
    ): PlaylistQueueSelection =
        when (mode) {
            PlaylistPlayMode.NORMAL -> normal(entries, startIndex, startItemId, shuffle, random)
            PlaylistPlayMode.RESUME -> resume(entries, bookmarkItemId, bookmarkIndex)
            PlaylistPlayMode.UNWATCHED -> unwatched(entries, startIndex, startItemId)
            PlaylistPlayMode.SHUFFLE_UNWATCHED -> shuffleUnwatched(entries, random)
        }

    /**
     * Every entry, either shuffled or starting at the requested entry and continuing to the end.
     *
     * [startItemId] wins over [startIndex]; an unknown [startItemId] falls back to [startIndex].
     * A [startIndex] past the end gives an empty selection. Both are ignored when [shuffle] is true.
     */
    fun normal(
        entries: List<PlaylistEntryState>,
        startIndex: Int? = null,
        startItemId: UUID? = null,
        shuffle: Boolean = false,
        random: Random = Random.Default,
    ): PlaylistQueueSelection {
        val list = entries.sortedBy { it.index }
        if (list.isEmpty()) return PlaylistQueueSelection.EMPTY
        if (shuffle) {
            return PlaylistQueueSelection(list.map { it.index }.shuffled(random))
        }
        val start = startPosition(list, startIndex, startItemId)
        return PlaylistQueueSelection(list.drop(start).map { it.index })
    }

    /**
     * Continue the playlist from where it was last watched on this device, as a programme order.
     *
     * 1. The anchor is the entry holding [bookmarkItemId] (the item last started from this playlist on this
     *    device). If the item appears more than once, the entry at [bookmarkIndex] is used when it holds the item,
     *    otherwise the duplicate rule of [findResumeAnchor].
     * 2. Without a bookmark, or when its item is no longer in the playlist, the anchor is [findResumeAnchor].
     * 3. A partly watched anchor is the start, at its saved position. An unplayed anchor with no saved position
     *    is the start, from the beginning. A played anchor: the start is the entry after it.
     * 4. A played anchor that is the last entry: the start is the first unplayed entry, or the first entry when
     *    every entry is played. The same applies when there is no anchor at all.
     * 5. From the start, every entry to the end of the playlist is queued, played or not.
     *
     * The first queued entry starts at its saved position if it is partly watched.
     */
    fun resume(
        entries: List<PlaylistEntryState>,
        bookmarkItemId: UUID? = null,
        bookmarkIndex: Int = -1,
    ): PlaylistQueueSelection {
        val list = entries.sortedBy { it.index }
        if (list.isEmpty()) return PlaylistQueueSelection.EMPTY
        val anchor = bookmarkItemId?.let { findBookmarkAnchor(list, it, bookmarkIndex) } ?: findResumeAnchor(list)
        val firstUnplayedOrFirst = list.indexOfFirst { !it.played }.coerceAtLeast(0)
        val start =
            when {
                anchor == null -> firstUnplayedOrFirst
                !list[anchor].played -> anchor
                anchor + 1 < list.size -> anchor + 1
                else -> firstUnplayedOrFirst
            }
        return list.drop(start).toSelection(resumeFirst = true)
    }

    /**
     * Returns the list position of the entry holding [itemId], or null if the item is not in [list].
     *
     * An item that appears more than once: the entry at [bookmarkIndex] if it holds the item; otherwise (the
     * playlist changed since) the occurrence nearest to [bookmarkIndex], the earlier one on a tie; without an index
     * the duplicate rule of [findResumeAnchor].
     *
     * [list] must be sorted by index.
     */
    fun findBookmarkAnchor(
        list: List<PlaylistEntryState>,
        itemId: UUID,
        bookmarkIndex: Int = -1,
    ): Int? {
        val occurrences = list.indices.filter { list[it].id == itemId }
        if (occurrences.size <= 1) return occurrences.firstOrNull()
        occurrences.firstOrNull { list[it].index == bookmarkIndex }?.let { return it }
        if (bookmarkIndex < 0) return pickOccurrence(list, occurrences)
        return occurrences.minBy { abs(list[it].index - bookmarkIndex) }
    }

    /**
     * Every entry not marked played, in order. The first one starts at its saved position if it is partly watched.
     *
     * If [startItemId] or [startIndex] is given, entries before that entry are left out.
     */
    fun unwatched(
        entries: List<PlaylistEntryState>,
        startIndex: Int? = null,
        startItemId: UUID? = null,
    ): PlaylistQueueSelection {
        val list = entries.sortedBy { it.index }
        if (list.isEmpty()) return PlaylistQueueSelection.EMPTY
        val start = startPosition(list, startIndex, startItemId)
        return list.drop(start).filter { !it.played }.toSelection(resumeFirst = true)
    }

    /**
     * Every entry not marked played, in a random order. Every entry starts from the beginning.
     */
    fun shuffleUnwatched(
        entries: List<PlaylistEntryState>,
        random: Random = Random.Default,
    ): PlaylistQueueSelection =
        entries
            .sortedBy { it.index }
            .filter { !it.played }
            .shuffled(random)
            .toSelection(resumeFirst = false)

    /**
     * Server-only resume anchor: the entry with the newest lastPlayedDate, ties to the higher index.
     * Returns the list position, or null if no entry has a lastPlayedDate.
     *
     * [list] must be sorted by index.
     */
    fun findResumeAnchor(list: List<PlaylistEntryState>): Int? {
        val newestDate = list.mapNotNull { it.lastPlayedDate }.maxOrNull() ?: return null
        val newest = list.indices.last { list[it].lastPlayedDate == newestDate }
        val itemId = list[newest].id
        val occurrences = list.indices.filter { list[it].id == itemId }
        if (occurrences.size == 1) return newest
        return pickOccurrence(list, occurrences)
    }

    /**
     * Among several entries holding the same item, prefer the one whose previous entry is played and whose next
     * entry is not played (or does not exist), otherwise the first one
     */
    private fun pickOccurrence(
        list: List<PlaylistEntryState>,
        occurrences: List<Int>,
    ): Int =
        occurrences.firstOrNull { pos ->
            val previous = list.getOrNull(pos - 1)
            val next = list.getOrNull(pos + 1)
            previous != null && previous.played && (next == null || !next.played)
        } ?: occurrences.first()

    private fun startPosition(
        list: List<PlaylistEntryState>,
        startIndex: Int?,
        startItemId: UUID?,
    ): Int {
        // Both given and matching: the exact entry, also for a repeated item
        if (startItemId != null && startIndex != null && list.getOrNull(startIndex)?.id == startItemId) {
            return startIndex
        }
        val byId = startItemId?.let { id -> list.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
        return byId ?: startIndex?.coerceAtLeast(0) ?: 0
    }

    private fun List<PlaylistEntryState>.toSelection(resumeFirst: Boolean): PlaylistQueueSelection {
        val first = firstOrNull() ?: return PlaylistQueueSelection.EMPTY
        return PlaylistQueueSelection(
            indices = map { it.index },
            startPositionTicks = if (resumeFirst && first.partlyWatched) first.positionTicks else 0L,
        )
    }
}
