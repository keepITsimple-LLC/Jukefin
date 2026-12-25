// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.nav.dune

import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.nav.NavDrawerItem
import com.github.damontecres.wholphin.ui.nav.ServerNavDrawerItem
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.junit.Assert
import org.junit.Test
import java.util.UUID

class DuneNavEntriesTest {
    private fun library(name: String): ServerNavDrawerItem {
        val id = UUID.randomUUID()
        return ServerNavDrawerItem(
            itemId = id,
            name = name,
            destination = Destination.MediaItem(id, BaseItemKind.COLLECTION_FOLDER, CollectionType.MOVIES),
            type = CollectionType.MOVIES,
        )
    }

    @Test
    fun baseEntriesInDuneOrder() {
        Assert.assertEquals(
            listOf(
                DuneNavEntry.USER,
                DuneNavEntry.SEARCH,
                DuneNavEntry.HOME,
                DuneNavEntry.RANDOM,
                DuneNavEntry.SETTINGS,
                DuneNavEntry.FAVORITES,
            ),
            duneNavEntries(nowPlaying = false, discover = false),
        )
    }

    @Test
    fun optionalEntriesAfterHome() {
        Assert.assertEquals(
            listOf(
                DuneNavEntry.USER,
                DuneNavEntry.SEARCH,
                DuneNavEntry.HOME,
                DuneNavEntry.NOW_PLAYING,
                DuneNavEntry.DISCOVER,
                DuneNavEntry.RANDOM,
                DuneNavEntry.SETTINGS,
                DuneNavEntry.FAVORITES,
            ),
            duneNavEntries(nowPlaying = true, discover = true),
        )
        Assert.assertFalse(DuneNavEntry.NOW_PLAYING in duneNavEntries(nowPlaying = false, discover = true))
        Assert.assertFalse(DuneNavEntry.DISCOVER in duneNavEntries(nowPlaying = true, discover = false))
    }

    @Test
    fun discoverFoundPinnedOrUnderMore() {
        val lib = library("Movies")
        Assert.assertTrue(duneDiscoverAvailable(listOf(NavDrawerItem.Favorites, NavDrawerItem.Discover, lib), emptyList()))
        Assert.assertTrue(duneDiscoverAvailable(listOf(lib), listOf(NavDrawerItem.Discover)))
        Assert.assertFalse(duneDiscoverAvailable(listOf(NavDrawerItem.Favorites, lib), emptyList()))
    }

    @Test
    fun everyDrawerLibraryGetsAButtonPinnedFirst() {
        val movies = library("Movies")
        val shows = library("Shows")
        val hidden = library("Hidden")
        val entries =
            duneLibraryEntries(
                items = listOf(NavDrawerItem.Favorites, shows, movies),
                moreItems = listOf(NavDrawerItem.Discover, hidden),
            )
        Assert.assertEquals(listOf(shows, movies, hidden), entries)
    }

    @Test
    fun duplicateLibraryOnlyOnce() {
        val movies = library("Movies")
        Assert.assertEquals(listOf(movies), duneLibraryEntries(listOf(movies), listOf(movies)))
    }

    @Test
    fun topRowOnHomeOnly() {
        Assert.assertTrue(duneShowsTopNav(Destination.Home()))
        Assert.assertTrue(duneShowsTopNav(Destination.Home(3L)))
        Assert.assertFalse(duneShowsTopNav(Destination.Search()))
        Assert.assertFalse(duneShowsTopNav(Destination.Favorites))
        Assert.assertFalse(duneShowsTopNav(Destination.MediaItem(UUID.randomUUID(), BaseItemKind.COLLECTION_FOLDER)))
    }
}
