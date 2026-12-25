// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.main.dune

import com.github.damontecres.wholphin.services.PlaylistBookmark
import java.util.UUID

/**
 * Result of a carousel reload
 *
 * @param items the slides to show, or null for no carousel
 * @param activeIndex the slide to show
 */
data class DuneCarouselReload<T>(
    val items: List<T>?,
    val activeIndex: Int,
)

/**
 * What the carousel shows after a reload.
 *
 * - The request failed ([result] is null): keep the current slides (or none).
 * - It returned nothing: no carousel, except while the carousel has focus, where the old slides stay
 *   so focus is not lost; the next reload removes them.
 * - It returned slides: show them, staying on the slide of the same item if it is still there.
 *
 * @param previous the current slides, or null if there is no carousel
 * @param previousIndex the current slide
 * @param key identifies an item across reloads
 */
fun <T, K> duneCarouselAfterReload(
    previous: List<T>?,
    previousIndex: Int,
    result: List<T>?,
    carouselFocused: Boolean,
    key: (T) -> K,
): DuneCarouselReload<T> =
    when {
        result == null -> {
            DuneCarouselReload(previous, previousIndex)
        }

        result.isEmpty() -> {
            if (carouselFocused && !previous.isNullOrEmpty()) {
                DuneCarouselReload(previous, previousIndex)
            } else {
                DuneCarouselReload(null, 0)
            }
        }

        else -> {
            val currentKey = previous?.getOrNull(previousIndex)?.let(key)
            val index = if (currentKey == null) 0 else result.indexOfFirst { key(it) == currentKey }.coerceAtLeast(0)
            DuneCarouselReload(result, index)
        }
    }

/**
 * The playlist for the home "Resume" button
 */
data class DuneResumePlaylist(
    val playlistId: UUID,
    val name: String,
    val timestamp: Long,
)

/**
 * The playlist bookmarked most recently on this device, among the playlists that exist on the server.
 * Bookmarks of playlists that are gone (deleted, or replaced by a rebuild with a new id) are ignored.
 * On equal times the playlist listed first wins.
 *
 * @param playlists id and name of every playlist of the user on the server
 * @param bookmarks the local bookmark of each playlist that has one
 */
fun duneMostRecentPlaylist(
    playlists: List<Pair<UUID, String>>,
    bookmarks: Map<UUID, PlaylistBookmark>,
): DuneResumePlaylist? =
    playlists
        .mapNotNull { (id, name) ->
            bookmarks[id]
                ?.takeIf { it.playlistId == id }
                ?.let { DuneResumePlaylist(id, name, it.timestamp) }
        }.maxByOrNull { it.timestamp }
