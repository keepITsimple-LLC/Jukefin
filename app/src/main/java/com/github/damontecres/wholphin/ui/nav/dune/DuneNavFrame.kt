// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.nav.dune

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.services.SetupDestination
import com.github.damontecres.wholphin.ui.components.TimeDisplay
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.nav.DestinationContent
import com.github.damontecres.wholphin.ui.nav.NavDrawerViewModel
import com.github.damontecres.wholphin.ui.preferences.PreferenceScreenOption
import com.github.damontecres.wholphin.ui.tryRequestFocus

/**
 * Replaces [com.github.damontecres.wholphin.ui.nav.NavDrawer] under the DUNE theme: no left drawer.
 *
 * - Home: the DUNE top navigation row ([DuneTopNav]) above the page, which uses the full width.
 *   Back on home moves focus to the row's Home button; Back while the row has focus is not handled
 *   here, so it leaves the app as before. Down from the row after such a Back returns focus to
 *   where it was.
 * - Other pages: the page alone at the full width (DUNE shows its toolbar row on home only) with
 *   the clock in the top right corner when it is turned on. Back leads back to home.
 *
 * Uses the drawer's own view model, so every action is the one the drawer performs.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DuneNavFrame(
    destination: Destination,
    preferences: UserPreferences,
    user: JellyfinUser,
    server: JellyfinServer,
    onClearBackdrop: () -> Unit,
    viewModel: NavDrawerViewModel,
    modifier: Modifier = Modifier,
) {
    if (!duneShowsTopNav(destination)) {
        Box(modifier = modifier) {
            DestinationContent(
                destination = destination,
                preferences = preferences,
                onClearBackdrop = onClearBackdrop,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(start = DuneNavStyle.pageStartPadding, end = DuneNavStyle.pageEndPadding),
            )
            if (preferences.appPreferences.interfacePreferences.showClock) {
                TimeDisplay()
            }
        }
        return
    }

    val serviceState by viewModel.serviceState.collectAsState()
    val entries =
        remember(serviceState.nowPlayingEnabled, serviceState.items, serviceState.moreItems) {
            duneNavEntries(
                nowPlaying = serviceState.nowPlayingEnabled,
                discover = duneDiscoverAvailable(serviceState.items, serviceState.moreItems),
            )
        }
    val userImageUrl = remember(user) { viewModel.getUserImage(user) }
    val context = LocalContext.current
    val homeFocusRequester = remember { FocusRequester() }
    val contentFocusRequester = remember { FocusRequester() }
    var topNavHasFocus by remember { mutableStateOf(false) }
    var returnAfterBack by remember { mutableStateOf(false) }

    // Back on home: to the top row (instead of opening the drawer). A second Back is not handled
    // here and leaves the app.
    BackHandler(enabled = !topNavHasFocus) {
        returnAfterBack = contentFocusRequester.saveFocusedChild()
        homeFocusRequester.tryRequestFocus("dune_nav_back")
    }

    Column(modifier = modifier) {
        DuneTopNav(
            entries = entries,
            user = user,
            userImageUrl = userImageUrl,
            homeFocusRequester = homeFocusRequester,
            onClick = { entry ->
                returnAfterBack = false
                when (entry) {
                    DuneNavEntry.USER -> {
                        viewModel.navigateToSetup(SetupDestination.UserList(server))
                    }

                    DuneNavEntry.SEARCH -> {
                        viewModel.navigationManager.navigateToFromDrawer(Destination.Search())
                    }

                    DuneNavEntry.HOME -> {
                        viewModel.navigationManager.reloadHome()
                        onClearBackdrop.invoke()
                    }

                    DuneNavEntry.NOW_PLAYING -> {
                        viewModel.navigationManager.navigateTo(Destination.NowPlaying)
                    }

                    DuneNavEntry.DISCOVER -> {
                        viewModel.navigationManager.navigateToFromDrawer(Destination.Discover)
                    }

                    DuneNavEntry.RANDOM -> {
                        viewModel.openRandomMovie(context, user.id)
                    }

                    DuneNavEntry.SETTINGS -> {
                        viewModel.navigationManager.navigateTo(Destination.Settings(PreferenceScreenOption.BASIC))
                    }

                    DuneNavEntry.FAVORITES -> {
                        viewModel.navigationManager.navigateToFromDrawer(Destination.Favorites)
                    }
                }
            },
            onDownKey = {
                if (returnAfterBack) {
                    returnAfterBack = false
                    contentFocusRequester.restoreFocusedChild()
                } else {
                    false
                }
            },
            modifier = Modifier.onFocusChanged { topNavHasFocus = it.hasFocus },
        )
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .focusRequester(contentFocusRequester)
                    .focusGroup(),
        ) {
            DestinationContent(
                destination = destination,
                preferences = preferences,
                onClearBackdrop = onClearBackdrop,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = DuneNavStyle.homeHorizontalPadding),
            )
        }
    }
}
