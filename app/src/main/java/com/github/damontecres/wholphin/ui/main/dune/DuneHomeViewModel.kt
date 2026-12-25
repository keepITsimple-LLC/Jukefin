// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.main.dune

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.PlaylistPlayMode
import com.github.damontecres.wholphin.services.BackdropService
import com.github.damontecres.wholphin.services.ImageUrlService
import com.github.damontecres.wholphin.services.NavDrawerService
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.services.PlaylistBookmark
import com.github.damontecres.wholphin.services.PlaylistBookmarkService
import com.github.damontecres.wholphin.services.ScreensaverService
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.main.settings.Library
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.nav.ServerNavDrawerItem
import com.github.damontecres.wholphin.ui.nav.dune.duneLibraryEntries
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

/**
 * Data for the DUNE home header: the featured carousel, the library buttons and the resume
 * playlist button.
 *
 * The carousel part is ported from DUNE (Sam42a/DUNE, GPL-2.0)
 * app/src/main/java/org/jellyfin/androidtv/ui/home/carousel/CarouselViewModel.kt.
 * It is a separate view model so the carousel query never delays the home rows.
 */
@HiltViewModel
class DuneHomeViewModel
    @Inject
    constructor(
        private val api: ApiClient,
        private val serverRepository: ServerRepository,
        private val imageUrlService: ImageUrlService,
        private val backdropService: BackdropService,
        private val navDrawerService: NavDrawerService,
        private val navigationManager: NavigationManager,
        private val playlistBookmarkService: PlaylistBookmarkService,
        screensaverService: ScreensaverService,
    ) : ViewModel() {
        private val _carousel = MutableStateFlow<DuneCarouselState>(DuneCarouselState.Loading)
        val carousel: StateFlow<DuneCarouselState> = _carousel

        private val _activeIndex = MutableStateFlow(0)
        val activeIndex: StateFlow<Int> = _activeIndex

        private val _resumePlaylist = MutableStateFlow<DuneResumePlaylist?>(null)

        /**
         * The playlist bookmarked most recently on this device for the current server and user, if it
         * still exists on the server
         */
        val resumePlaylist: StateFlow<DuneResumePlaylist?> = _resumePlaylist

        /**
         * The libraries for the library buttons: the drawer's libraries in the user's drawer order,
         * pinned first, then the unpinned ones (the drawer's "More" section)
         */
        val libraries: StateFlow<List<ServerNavDrawerItem>> =
            navDrawerService.state
                .map { duneLibraryEntries(it.items, it.moreItems) }
                .distinctUntilChanged()
                .stateIn(
                    viewModelScope,
                    SharingStarted.Eagerly,
                    navDrawerService.state.value.let { duneLibraryEntries(it.items, it.moreItems) },
                )

        /**
         * Whether the in-app screensaver covers the screen (the carousel then stops advancing)
         */
        val screensaverShowing: StateFlow<Boolean> =
            screensaverService.state
                .map { it.show }
                .distinctUntilChanged()
                .stateIn(viewModelScope, SharingStarted.Eagerly, screensaverService.state.value.show)

        /** Updated by the carousel; read when a reload result arrives */
        @Volatile
        private var carouselFocused = false

        private var loadJob: Job? = null

        init {
            reload()
        }

        fun onCarouselFocusChanged(focused: Boolean) {
            carouselFocused = focused
        }

        /**
         * Reload the carousel and the resume playlist, e.g. when the home page is shown again.
         * See [duneCarouselAfterReload] for what happens to the current slides.
         */
        fun reload() {
            if (loadJob?.isActive == true) return
            loadJob =
                viewModelScope.launchIO {
                    val user =
                        serverRepository.currentUserDtoFlow
                            .filterNotNull()
                            .first()
                    val items =
                        try {
                            fetchFeaturedItems(user.id, user.configuration?.latestItemsExcludes.orEmpty())
                        } catch (ex: CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            Timber.e(ex, "Error loading DUNE carousel")
                            null
                        }
                    Timber.d("DUNE carousel: %s items", items?.size)
                    val next =
                        duneCarouselAfterReload(
                            previous = (_carousel.value as? DuneCarouselState.Success)?.items,
                            previousIndex = _activeIndex.value,
                            result = items,
                            carouselFocused = carouselFocused,
                            key = { it.id },
                        )
                    _carousel.update { next.items?.let { DuneCarouselState.Success(it) } ?: DuneCarouselState.Empty }
                    _activeIndex.update { next.activeIndex }

                    val resume =
                        try {
                            findResumePlaylist(user.id)
                        } catch (ex: CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            Timber.w(ex, "Error finding the playlist to resume")
                            null
                        }
                    Timber.d("DUNE resume playlist: %s", resume?.playlistId)
                    _resumePlaylist.update { resume }
                }
        }

        /**
         * DUNE's default carousel query: up to 15 unplayed movies, newest production year first.
         *
         * DUNE CarouselViewModel.loadFeaturedItems with the default preferences
         * carousel_sort_by = RELEASE_DATE (ItemSortBy.PRODUCTION_YEAR) and
         * carousel_include_series = false.
         *
         * Libraries the user excluded from "latest media" (the Jellyfin user setting
         * latestItemsExcludes, which the home rows honour too) do not feed the carousel: with
         * exclusions, each remaining library is queried on its own and the results are merged.
         */
        private suspend fun fetchFeaturedItems(
            userId: UUID,
            excludes: List<UUID>,
        ): List<DuneCarouselItem> {
            val dtos =
                if (excludes.isEmpty()) {
                    fetchFeatured(userId, null)
                } else {
                    carouselLibraries(navDrawerService.state.value.allLibraries, excludes)
                        .flatMap { fetchFeatured(userId, it.itemId) }
                        .distinctBy { it.id }
                        .sortedWith(
                            compareByDescending<BaseItemDto> { it.productionYear ?: 0 }
                                .thenByDescending { it.dateCreated },
                        ).take(CAROUSEL_LIMIT)
                }
            return dtos.map { DuneCarouselItem.from(it, imageUrlService) }
        }

        private suspend fun fetchFeatured(
            userId: UUID,
            parentId: UUID?,
        ): List<BaseItemDto> {
            val request =
                GetItemsRequest(
                    userId = userId,
                    parentId = parentId,
                    includeItemTypes = listOf(BaseItemKind.MOVIE),
                    filters = listOf(ItemFilter.IS_UNPLAYED),
                    // Only movies that have a backdrop, so no slide has an empty picture half.
                    // The second sort key keeps the order stable within one year.
                    imageTypes = listOf(ImageType.BACKDROP),
                    sortBy = listOf(ItemSortBy.PRODUCTION_YEAR, ItemSortBy.DATE_CREATED),
                    sortOrder = listOf(SortOrder.DESCENDING, SortOrder.DESCENDING),
                    limit = CAROUSEL_LIMIT,
                    recursive = true,
                    enableImageTypes = listOf(ImageType.BACKDROP, ImageType.THUMB, ImageType.LOGO),
                    fields = listOf(ItemFields.OVERVIEW, ItemFields.DATE_CREATED),
                    enableTotalRecordCount = false,
                )
            return api.itemsApi
                .getItems(request)
                .content.items
        }

        /**
         * Every playlist of the user on the server, checked against the local bookmarks through
         * [PlaylistBookmarkService.get]. Playlists that no longer exist are never offered.
         */
        private suspend fun findResumePlaylist(userId: UUID): DuneResumePlaylist? {
            val playlists =
                api.itemsApi
                    .getItems(
                        GetItemsRequest(
                            userId = userId,
                            includeItemTypes = listOf(BaseItemKind.PLAYLIST),
                            recursive = true,
                            enableUserData = false,
                            enableImages = false,
                            enableTotalRecordCount = false,
                            limit = PLAYLIST_LIMIT,
                        ),
                    ).content.items
            val bookmarks = mutableMapOf<UUID, PlaylistBookmark>()
            playlists.forEach { playlist ->
                playlistBookmarkService.get(playlist.id)?.let { bookmarks[playlist.id] = it }
            }
            return duneMostRecentPlaylist(playlists.map { it.id to it.name.orEmpty() }, bookmarks)
        }

        fun setActiveIndex(index: Int) {
            val size = (_carousel.value as? DuneCarouselState.Success)?.items?.size ?: return
            _activeIndex.update { index.coerceIn(0, size - 1) }
        }

        /**
         * Open the details page, using the same destination as a click on a home row card
         */
        fun openItem(item: DuneCarouselItem) {
            navigationManager.navigateTo(item.item.destination())
        }

        /**
         * Open a library the same way as its nav drawer entry
         */
        fun openLibrary(library: ServerNavDrawerItem) {
            navigationManager.navigateToFromDrawer(library.destination)
        }

        /**
         * Start the playlist in resume mode, the same as the "Resume playlist" button of its page
         */
        fun resumePlaylist(playlist: DuneResumePlaylist) {
            navigationManager.navigateTo(
                Destination.PlaybackList(itemId = playlist.playlistId, mode = PlaylistPlayMode.RESUME),
            )
        }

        /**
         * The DUNE home page has no full screen backdrop; remove the one left by the previous page
         */
        fun clearBackdrop() {
            viewModelScope.launchIO { backdropService.clearBackdrop() }
        }

        companion object {
            const val CAROUSEL_LIMIT = 15
            const val PLAYLIST_LIMIT = 500
        }
    }

/**
 * Libraries that may hold movies for the carousel, without the ones the user excluded from
 * "latest media". Playlists and collections only point at items of other libraries.
 */
fun carouselLibraries(
    libraries: List<Library>,
    excludes: List<UUID>,
): List<Library> =
    libraries.filter {
        it.itemId !in excludes &&
            !it.isRecordingFolder &&
            it.collectionType !in NON_MOVIE_COLLECTIONS
    }

private val NON_MOVIE_COLLECTIONS =
    setOf(
        CollectionType.TVSHOWS,
        CollectionType.MUSIC,
        CollectionType.MUSICVIDEOS,
        CollectionType.LIVETV,
        CollectionType.PLAYLISTS,
        CollectionType.BOXSETS,
        CollectionType.BOOKS,
        CollectionType.PHOTOS,
    )

sealed interface DuneCarouselState {
    data object Loading : DuneCarouselState

    data class Success(
        val items: List<DuneCarouselItem>,
    ) : DuneCarouselState

    data object Empty : DuneCarouselState
}
