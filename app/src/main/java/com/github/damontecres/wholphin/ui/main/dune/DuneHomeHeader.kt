// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.main.dune

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.components.HeaderUtils
import com.github.damontecres.wholphin.ui.data.RowColumn
import com.github.damontecres.wholphin.ui.main.HomePageHeader
import com.github.damontecres.wholphin.ui.theme.isDuneTheme
import com.github.damontecres.wholphin.ui.tryRequestFocus
import com.github.damontecres.wholphin.util.HomeRowLoadingState
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hook for [com.github.damontecres.wholphin.ui.main.HomePage].
 *
 * With the DUNE theme, the DUNE header (featured carousel and the button row) is placed above
 * [content] in a column, and [content] receives a modifier that fills the remaining height.
 * The header is deliberately a sibling of the home rows, not their `headerComposable`: the rows'
 * container redirects focus that enters it to the last focused row (its `focusProperties.onEnter`),
 * and that redirect would also apply to focus groups placed inside it.
 *
 * With any other theme, [content] is called with [modifier] unchanged and nothing else is drawn.
 *
 * @param showClock not used under DUNE: the DUNE home page shows no clock (the top navigation row
 * sits where the clock would be)
 * @param content receives the modifier for the rows and whether the DUNE look is active
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun DuneHomeFrame(
    homeRows: List<HomeRowLoadingState>,
    position: RowColumn,
    showClock: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (contentModifier: Modifier, isDune: Boolean) -> Unit,
) {
    if (!isDuneTheme()) {
        content(modifier, false)
        return
    }
    Column(modifier = modifier) {
        DuneHomeHeader(
            homeRows = homeRows,
            position = position,
        )
        content(
            Modifier
                .fillMaxWidth()
                .weight(1f),
            true,
        )
    }
}

/**
 * Header used by the stock themes (the upstream default of HomePageContent's headerComposable)
 */
fun stockHomeHeader(showLogo: Boolean): @Composable (BaseItem?) -> Unit =
    { focusedItem ->
        HomePageHeader(
            item = focusedItem,
            showLogo = showLogo,
            modifier = HeaderUtils.modifier,
        )
    }

/**
 * No focused-item header under the DUNE theme (the carousel replaces it)
 */
val duneNoHeader: @Composable (BaseItem?) -> Unit = { }

/**
 * No backdrop updates under the DUNE theme: the home page shows artwork only inside the carousel
 */
val duneNoBackdrop: (BaseItem) -> Unit = { }

private enum class DuneHeaderFocus {
    NONE,
    CAROUSEL,
    PILL,
}

private const val RESUME_KEY = "dune_resume_playlist"

/**
 * Featured carousel plus the button row under it (resume playlist, then the libraries).
 *
 * Focus path:
 * - carousel: left / right change the slide (left on the first slide and right with a single slide
 *   keep focus), down goes to the last focused button (or the rows if there are no buttons), up
 *   goes to the top navigation row.
 * - buttons: up goes to the carousel, down enters the rows, which return focus to the last
 *   focused row.
 * - rows: up from the first row enters this header and lands on the last focused button
 *   (or the carousel if there are no buttons).
 * - focus put back into the header from outside (Down from the top navigation row after Back)
 *   returns to the button if a button had focus last, else the carousel.
 * - after opening an item from the carousel, a library or the resume playlist from a button,
 *   coming back puts focus back on the carousel or that button.
 * - when no home row has items, the carousel (or the first button) takes the initial focus.
 *
 * The buttons are shown while this header has focus, while nothing has been focused yet, or while
 * the first home row has focus. Below the first row they are removed at once (no animation, so the
 * rows are laid out once, not on every frame) and the rows get the height, the way DUNE's library
 * row scrolls away under its fixed carousel.
 */
@Composable
fun DuneHomeHeader(
    homeRows: List<HomeRowLoadingState>,
    position: RowColumn,
    modifier: Modifier = Modifier,
    viewModel: DuneHomeViewModel = hiltViewModel(),
) {
    LaunchedEffect(Unit) { viewModel.clearBackdrop() }
    LifecycleStartEffect(Unit) {
        viewModel.reload()
        onStopOrDispose { }
    }
    val carousel by viewModel.carousel.collectAsState()
    val activeIndex by viewModel.activeIndex.collectAsState()
    val libraries by viewModel.libraries.collectAsState()
    val resumePlaylist by viewModel.resumePlaylist.collectAsState()
    val screensaverShowing by viewModel.screensaverShowing.collectAsState()

    val resumeLabel = resumePlaylist?.let { stringResource(R.string.dune_resume_playlist, it.name) }
    val entries =
        remember(resumeLabel, libraries) {
            buildList {
                if (resumeLabel != null) add(DunePillEntry(RESUME_KEY, resumeLabel, showPlayIcon = true))
                libraries.forEach { add(DunePillEntry(it.id, it.name)) }
            }
        }

    val carouselFocusRequester = remember { FocusRequester() }
    val pillFocusRequesters = remember(entries.size) { List(entries.size) { FocusRequester() } }
    val pillListState = rememberLazyListState()
    var lastPill by rememberSaveable { mutableIntStateOf(0) }
    var lastHeaderFocus by rememberSaveable { mutableStateOf(DuneHeaderFocus.NONE) }
    var restoreFocus by rememberSaveable { mutableStateOf(DuneHeaderFocus.NONE) }
    var headerHasFocus by remember { mutableStateOf(false) }
    var pillsComposed by remember { mutableStateOf(false) }
    var initialFocusDone by remember { mutableStateOf(false) }
    // Set while this header requests focus itself, so its onEnter does not redirect that request
    val ownRequest = remember { AtomicBoolean(false) }

    fun requestOwn(
        requester: FocusRequester?,
        tag: String,
    ): Boolean {
        if (requester == null) return false
        ownRequest.set(true)
        try {
            return requester.tryRequestFocus(tag)
        } finally {
            ownRequest.set(false)
        }
    }

    val firstRowIndex =
        remember(homeRows) {
            homeRows.indexOfFirst { !(it is HomeRowLoadingState.Success && it.items.isEmpty()) }
        }
    val pillsVisible =
        entries.isNotEmpty() &&
            (
                headerHasFocus ||
                    restoreFocus == DuneHeaderFocus.PILL ||
                    position.row < 0 ||
                    firstRowIndex < 0 ||
                    position.row <= firstRowIndex
            )

    // Returning from a page opened here: focus what was clicked. Waits one frame so this runs after
    // the home rows have restored focus to their last row.
    LaunchedEffect(Unit) {
        val target = restoreFocus
        if (target != DuneHeaderFocus.NONE) {
            withFrameNanos { }
            when (target) {
                DuneHeaderFocus.CAROUSEL -> {
                    requestOwn(carouselFocusRequester, "dune_carousel")
                }

                DuneHeaderFocus.PILL -> {
                    requestOwn(pillRequesterIfShown(pillFocusRequesters, pillListState, lastPill), "dune_pill")
                }

                DuneHeaderFocus.NONE -> {}
            }
            restoreFocus = DuneHeaderFocus.NONE
        }
    }

    // No home row can take focus (all loaded, none with items): focus the carousel, or the first
    // button when there is no carousel, so the page is not left without focus
    val noRowFocusable =
        remember(homeRows) {
            homeRows.none { it is HomeRowLoadingState.Loading || it is HomeRowLoadingState.Pending } &&
                homeRows.none { it is HomeRowLoadingState.Success && it.items.isNotEmpty() }
        }
    LaunchedEffect(noRowFocusable, carousel, entries.isNotEmpty(), pillsComposed) {
        if (!initialFocusDone && noRowFocusable && position.row < 0 &&
            restoreFocus == DuneHeaderFocus.NONE && !headerHasFocus
        ) {
            withFrameNanos { }
            val done =
                when {
                    carousel is DuneCarouselState.Success -> {
                        requestOwn(carouselFocusRequester, "dune_initial_carousel")
                    }

                    carousel is DuneCarouselState.Empty && pillsComposed -> {
                        requestOwn(pillFocusRequesters.firstOrNull(), "dune_initial_pill")
                    }

                    else -> {
                        false
                    }
                }
            if (done) initialFocusDone = true
        }
    }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(top = DuneHomeStyle.carouselTopPadding)
                .onFocusChanged { headerHasFocus = it.hasFocus }
                .focusProperties {
                    onEnter = {
                        if (!ownRequest.get()) {
                            if (requestedFocusDirection == FocusDirection.Up) {
                                pillRequesterIfShown(pillFocusRequesters, pillListState, lastPill)
                                    ?.tryRequestFocus()
                            } else if (requestedFocusDirection == FocusDirection.Enter &&
                                lastHeaderFocus == DuneHeaderFocus.PILL &&
                                pillsComposed
                            ) {
                                pillRequesterIfShown(pillFocusRequesters, pillListState, lastPill)
                                    ?.tryRequestFocus()
                            }
                        }
                    }
                }.focusGroup(),
    ) {
        when (val state = carousel) {
            DuneCarouselState.Loading -> {
                DuneCarouselPlaceholder()
            }

            is DuneCarouselState.Success -> {
                DuneFeaturedCarousel(
                    items = state.items,
                    activeIndex = activeIndex,
                    onActiveIndexChange = viewModel::setActiveIndex,
                    onClick = {
                        restoreFocus = DuneHeaderFocus.CAROUSEL
                        viewModel.openItem(it)
                    },
                    focusRequester = carouselFocusRequester,
                    paused = screensaverShowing,
                    modifier =
                        Modifier
                            .onFocusChanged {
                                viewModel.onCarouselFocusChanged(it.hasFocus)
                                if (it.hasFocus) lastHeaderFocus = DuneHeaderFocus.CAROUSEL
                            }.focusProperties {
                                // The list state keeps its last layout after the buttons leave the
                                // composition, so only name a button while they are composed
                                down =
                                    if (pillsComposed) {
                                        pillRequesterIfShown(pillFocusRequesters, pillListState, lastPill)
                                            ?: FocusRequester.Default
                                    } else {
                                        FocusRequester.Default
                                    }
                                // Left on the first slide / right with one slide: nothing to go to
                                left = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                            },
                )
            }

            DuneCarouselState.Empty -> {}
        }
        if (pillsVisible) {
            Column {
                DisposableEffect(Unit) {
                    pillsComposed = true
                    onDispose { pillsComposed = false }
                }
                Spacer(Modifier.height(DuneHomeStyle.carouselToPillsSpacing))
                DuneLibraryPills(
                    entries = entries,
                    focusRequesters = pillFocusRequesters,
                    listState = pillListState,
                    onClick = { entry ->
                        if (entry.key == RESUME_KEY) {
                            resumePlaylist?.let {
                                restoreFocus = DuneHeaderFocus.PILL
                                viewModel.resumePlaylist(it)
                            }
                        } else {
                            libraries.firstOrNull { it.id == entry.key }?.let {
                                restoreFocus = DuneHeaderFocus.PILL
                                viewModel.openLibrary(it)
                            }
                        }
                    },
                    onFocusIndex = {
                        lastPill = it
                        lastHeaderFocus = DuneHeaderFocus.PILL
                    },
                )
            }
        }
        Spacer(Modifier.height(DuneHomeStyle.pillsToRowsSpacing))
    }
}

/**
 * The focus requester of the last focused button, or null if that button is not on screen
 * (a requester of a button that is not composed cannot take focus)
 */
private fun pillRequesterIfShown(
    requesters: List<FocusRequester>,
    listState: LazyListState,
    index: Int,
): FocusRequester? {
    val shown = listState.layoutInfo.visibleItemsInfo.any { it.index == index }
    return if (shown) {
        requesters.getOrNull(index)
    } else {
        listState.layoutInfo.visibleItemsInfo
            .firstOrNull()
            ?.index
            ?.let { requesters.getOrNull(it) }
    }
}
