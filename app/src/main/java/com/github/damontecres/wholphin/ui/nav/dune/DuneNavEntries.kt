// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.nav.dune

import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.nav.NavDrawerItem
import com.github.damontecres.wholphin.ui.nav.ServerNavDrawerItem

/**
 * The buttons of the DUNE top navigation row, in DUNE's order (HomeToolbar.kt: avatar, search,
 * home, live TV, random, settings, favorites).
 *
 * Every entry of Wholphin's left drawer stays reachable under the DUNE theme:
 * - profile, search, home, now playing, discover, favorites and settings are buttons here
 * - random is DUNE's own button: it opens the details of a random movie
 * - libraries (pinned and the drawer's "More" ones) are the library buttons under the home carousel,
 *   see [duneLibraryEntries]
 */
enum class DuneNavEntry {
    USER,
    SEARCH,
    HOME,
    NOW_PLAYING,
    DISCOVER,
    RANDOM,
    SETTINGS,
    FAVORITES,
}

/**
 * The buttons to show, given the optional drawer entries that are currently available
 *
 * @param nowPlaying music is playing (the drawer shows its "Now playing" entry then)
 * @param discover the drawer offers Discover (a Seerr server is active)
 */
fun duneNavEntries(
    nowPlaying: Boolean,
    discover: Boolean,
): List<DuneNavEntry> =
    buildList {
        add(DuneNavEntry.USER)
        add(DuneNavEntry.SEARCH)
        add(DuneNavEntry.HOME)
        if (nowPlaying) add(DuneNavEntry.NOW_PLAYING)
        if (discover) add(DuneNavEntry.DISCOVER)
        add(DuneNavEntry.RANDOM)
        add(DuneNavEntry.SETTINGS)
        add(DuneNavEntry.FAVORITES)
    }

/**
 * Whether the drawer currently offers Discover (pinned or under "More")
 */
fun duneDiscoverAvailable(
    items: List<NavDrawerItem>,
    moreItems: List<NavDrawerItem>,
): Boolean = items.any { it == NavDrawerItem.Discover } || moreItems.any { it == NavDrawerItem.Discover }

/**
 * The libraries for the home library buttons: the drawer's pinned libraries in the user's drawer
 * order, then the unpinned ones (the drawer's "More" section) in the same order. Built-in entries
 * (Favorites, Discover) are top row buttons instead.
 */
fun duneLibraryEntries(
    items: List<NavDrawerItem>,
    moreItems: List<NavDrawerItem>,
): List<ServerNavDrawerItem> = (items + moreItems).filterIsInstance<ServerNavDrawerItem>().distinctBy { it.itemId }

/**
 * The top row is shown on the home page only, as in DUNE (its other screens have no toolbar row).
 * Other pages are left with Back, which always leads back to home.
 */
fun duneShowsTopNav(destination: Destination): Boolean = destination is Destination.Home
