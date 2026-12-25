// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.main.dune

import com.github.damontecres.wholphin.services.PlaylistBookmark
import com.github.damontecres.wholphin.ui.main.settings.Library
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.junit.Assert
import org.junit.Test
import java.util.UUID

class DuneHomeRulesTest {
    private val a = "a"
    private val b = "b"
    private val c = "c"

    private fun reload(
        previous: List<String>?,
        previousIndex: Int,
        result: List<String>?,
        focused: Boolean = false,
    ) = duneCarouselAfterReload(previous, previousIndex, result, focused) { it }

    @Test
    fun firstLoadShowsSlidesFromTheStart() {
        Assert.assertEquals(DuneCarouselReload(listOf(a, b), 0), reload(null, 0, listOf(a, b)))
    }

    @Test
    fun reloadStaysOnTheSameItem() {
        Assert.assertEquals(DuneCarouselReload(listOf(c, a, b), 2), reload(listOf(a, b), 1, listOf(c, a, b)))
    }

    @Test
    fun reloadWithoutTheShownItemStartsOver() {
        Assert.assertEquals(DuneCarouselReload(listOf(a, c), 0), reload(listOf(a, b), 1, listOf(a, c)))
    }

    @Test
    fun emptyReloadRemovesTheSlides() {
        Assert.assertEquals(DuneCarouselReload<String>(null, 0), reload(listOf(a, b), 1, emptyList()))
        Assert.assertEquals(DuneCarouselReload<String>(null, 0), reload(null, 0, emptyList(), focused = true))
    }

    @Test
    fun emptyReloadKeepsTheSlidesWhileFocused() {
        Assert.assertEquals(DuneCarouselReload(listOf(a, b), 1), reload(listOf(a, b), 1, emptyList(), focused = true))
    }

    @Test
    fun failedReloadKeepsWhatIsShown() {
        Assert.assertEquals(DuneCarouselReload(listOf(a, b), 1), reload(listOf(a, b), 1, null))
        Assert.assertEquals(DuneCarouselReload<String>(null, 0), reload(null, 0, null))
    }

    private val p1 = UUID.randomUUID()
    private val p2 = UUID.randomUUID()
    private val p3 = UUID.randomUUID()

    private fun bookmark(
        playlistId: UUID,
        timestamp: Long,
    ) = PlaylistBookmark(playlistId, UUID.randomUUID(), 3, timestamp)

    @Test
    fun mostRecentBookmarkWins() {
        val playlists = listOf(p1 to "One", p2 to "Two", p3 to "Three")
        val bookmarks = mapOf(p1 to bookmark(p1, 100), p2 to bookmark(p2, 300), p3 to bookmark(p3, 200))
        Assert.assertEquals(DuneResumePlaylist(p2, "Two", 300), duneMostRecentPlaylist(playlists, bookmarks))
    }

    @Test
    fun bookmarkOfAPlaylistThatIsGoneIsIgnored() {
        // p2 was rebuilt under a new id: its bookmark is newest, but the playlist is not on the server
        val playlists = listOf(p1 to "One", p3 to "Three")
        val bookmarks = mapOf(p1 to bookmark(p1, 100), p2 to bookmark(p2, 900))
        Assert.assertEquals(DuneResumePlaylist(p1, "One", 100), duneMostRecentPlaylist(playlists, bookmarks))
    }

    @Test
    fun noBookmarkNoButton() {
        Assert.assertNull(duneMostRecentPlaylist(listOf(p1 to "One"), emptyMap()))
        Assert.assertNull(duneMostRecentPlaylist(emptyList(), mapOf(p1 to bookmark(p1, 100))))
    }

    @Test
    fun equalTimesFirstListedWins() {
        val playlists = listOf(p1 to "One", p2 to "Two")
        val bookmarks = mapOf(p1 to bookmark(p1, 100), p2 to bookmark(p2, 100))
        Assert.assertEquals(p1, duneMostRecentPlaylist(playlists, bookmarks)?.playlistId)
    }

    @Test
    fun bookmarkStoredUnderTheWrongIdIsIgnored() {
        Assert.assertNull(duneMostRecentPlaylist(listOf(p1 to "One"), mapOf(p1 to bookmark(p2, 100))))
    }

    private fun library(
        type: CollectionType,
        recording: Boolean = false,
    ) = Library(UUID.randomUUID(), type.name, BaseItemKind.COLLECTION_FOLDER, type, recording)

    @Test
    fun carouselLibrariesSkipExcludedAndNonMovieLibraries() {
        val movies = library(CollectionType.MOVIES)
        val excluded = library(CollectionType.MOVIES)
        val mixed = library(CollectionType.UNKNOWN)
        val shows = library(CollectionType.TVSHOWS)
        val playlists = library(CollectionType.PLAYLISTS)
        val collections = library(CollectionType.BOXSETS)
        val recordings = library(CollectionType.UNKNOWN, recording = true)
        Assert.assertEquals(
            listOf(movies, mixed),
            carouselLibraries(
                listOf(movies, excluded, mixed, shows, playlists, collections, recordings),
                listOf(excluded.itemId),
            ),
        )
    }
}
