// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import android.content.Context
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.services.PlaylistBookmarkService
import com.github.damontecres.wholphin.services.hilt.IoCoroutineScope
import com.github.damontecres.wholphin.ui.playback.extras.PlayerExtrasHub
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.displayPreferencesApi
import org.jellyfin.sdk.api.client.extensions.filterApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.personsApi
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.api.client.extensions.studiosApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.userViewsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetPersonsRequest
import org.jellyfin.sdk.model.api.request.GetStudiosRequest
import timber.log.Timber
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Smart playlists: stores recipes, lists what the editor's pickers offer, previews a recipe and builds its playlist.
 *
 * Everything runs in the app with the signed-in user's own account; no other machine is involved.
 *
 * The public functions and [state] are the contract with the editor screens (ui/recipes). Recipes live in the
 * user's display preferences on the server (see [RecipeStoreLayout]); the order rules are in [RecipeOrderEngine],
 * the server reads in [RecipeCatalog] and the playlist writing in [RecipePlaylistWriter].
 */
@Singleton
class PlaylistRecipeService
    @Inject
    constructor(
        private val api: ApiClient,
        private val serverRepository: ServerRepository,
        @param:ApplicationContext private val context: Context,
        @param:IoCoroutineScope private val scope: CoroutineScope,
        private val playlistBookmarkService: PlaylistBookmarkService,
    ) {
        private val storeMutex = Mutex()

        private fun ensureOwner(owner: JellyfinUser) {
            val current = serverRepository.currentUser
            check(current?.id == owner.id && current.serverId == owner.serverId &&
                serverRepository.currentServer?.id == owner.serverId && !owner.accessToken.isNullOrBlank() &&
                api.accessToken == owner.accessToken) { "Signed-in account changed" }
        }

        fun ownerKey() = serverRepository.currentUser?.let { it.serverId to it.id }

        suspend fun targetName(id: UUID): String? {
            val user = serverRepository.currentUser ?: return null
            ensureOwner(user)
            val item = api.userLibraryApi.getItem(id, user.id).content
            ensureOwner(user)
            return item.name?.takeIf { item.type == BaseItemKind.PLAYLIST && it.isNotBlank() }
        }

        private val building = AtomicBoolean(false)

        private val _state = MutableStateFlow<RecipeBuildState>(RecipeBuildState.Idle)

        /** The build started from this app. Stays [RecipeBuildState.Done] or [RecipeBuildState.Failed] until [clearState] */
        val state: StateFlow<RecipeBuildState> = _state

        /** The current user's recipes, by name */
        suspend fun list(): List<PlaylistRecipe> = load()

        suspend fun get(recipeId: UUID): PlaylistRecipe? = load().firstOrNull { it.id == recipeId }

        /** The recipe that writes [playlistId], or null if that playlist is not a smart playlist */
        suspend fun forPlaylist(playlistId: UUID): PlaylistRecipe? = load().firstOrNull { it.playlistId == playlistId }

        /**
         * Stores a new or changed recipe (matched by [PlaylistRecipe.id]). Does not build.
         *
         * @return null when stored, or a sentence saying why it could not be
         */
        suspend fun save(recipe: PlaylistRecipe, expected: PlaylistRecipe? = null): String? {
            if (building.get()) return context.getString(R.string.recipe_fail_busy)
            validate(recipe)?.let { return it }
            return try {
                val owner = serverRepository.currentUser ?: return context.getString(R.string.recipe_fail_signed_out)
                updateStore(owner) { prefs ->
                    val current = RecipeStoreLayout.decodeAll(prefs)
                    val prior = current.singleOrNull { it.id == recipe.id }
                    if (expected != null && prior != expected) throw PlaylistConflict("Recipe changed")
                    if (recipe.playlistId != null && current.any { it.id != recipe.id && it.playlistId == recipe.playlistId }) {
                        throw PlaylistConflict("Playlist already has a recipe")
                    }
                    RecipeStoreLayout.put(prefs, recipe)
                }
                Timber.i("Recipe saved: %s (%s sources)", recipe.id, recipe.sources.size)
                null
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "Recipe save failed")
                context.getString(R.string.recipe_fail_save, describe(ex))
            }
        }

        /** A refusal is not permission to empty the list. Keep both objects on failure. */
        suspend fun delete(
            recipeId: UUID,
            deletePlaylist: Boolean = false,
            confirmedName: String? = null,
        ): String? {
            if (!building.compareAndSet(false, true)) return context.getString(R.string.recipe_fail_busy)
            try {
                val user = serverRepository.currentUser ?: return context.getString(R.string.recipe_fail_signed_out)
                val recipe = list().firstOrNull { it.id == recipeId } ?: return context.getString(R.string.recipe_fail_unknown)
                val target = recipe.playlistId
                if (deletePlaylist && target != null) {
                    if (confirmedName.isNullOrBlank() || targetName(target) != confirmedName) {
                        return context.getString(R.string.recipe_target_changed)
                    }
                    if (isPlayingFrom(target) != false) return context.getString(R.string.recipe_fail_playing_unknown, recipe.name)
                    ensureOwner(user)
                    try {
                        SdkRecipePlaylistGateway(api, user.id) { ensureOwner(user) }.delete(target)
                    } catch (ex: InvalidStatusException) {
                        if (ex.status == 401 || ex.status == 403) return context.getString(R.string.recipe_delete_denied)
                        if (ex.status != 404) throw ex
                    }
                }
                ensureOwner(user)
                updateStore(user) { prefs ->
                    check(RecipeStoreLayout.decodeAll(prefs).singleOrNull { it.id == recipeId } == recipe)
                    RecipeStoreLayout.remove(prefs, recipeId)
                }
                LocalWriteJournal(context, user.serverId, user.id, recipeId).finish()
                return null
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                return context.getString(R.string.recipe_fail_delete, describe(ex))
            } finally {
                building.set(false)
            }
        }

        /**
         * What the picker for [kind] lists, by name. [mediaKind] narrows genres, tags and studios to movies or shows.
         * [search] filters by name on the server where the list is long (shows, people); null = no filter.
         */
        suspend fun options(
            kind: RecipeOptionKind,
            mediaKind: RecipeMediaKind = RecipeMediaKind.BOTH,
            search: String? = null,
        ): List<RecipeOption> {
            val user = serverRepository.currentUser ?: return emptyList()
            val term = search?.trim()?.takeIf { it.isNotEmpty() }
            return try {
                when (kind) {
                    RecipeOptionKind.SHOWS ->
                        listItems(user.id, BaseItemKind.SERIES, term).map { RecipeOption(it.id, it.name.orEmpty(), it.productionYear?.toString()) }
                    RecipeOptionKind.COLLECTIONS -> collectionOptions(user.id, term)
                    RecipeOptionKind.LIBRARIES -> libraries(user.id, RecipeMediaKind.BOTH).map { (library, type) -> RecipeOption(library.id, library.name.orEmpty(), typeName(type)) }
                    RecipeOptionKind.GENRES -> filterOptions(user.id, mediaKind, term) { it.genres.orEmpty() }
                    RecipeOptionKind.TAGS -> filterOptions(user.id, mediaKind, term) { it.tags.orEmpty() }
                    RecipeOptionKind.OFFICIAL_RATINGS -> filterOptions(user.id, mediaKind, term) { it.officialRatings.orEmpty() }
                    RecipeOptionKind.STUDIOS -> studioOptions(user.id, mediaKind, term)
                    RecipeOptionKind.PEOPLE -> peopleOptions(user.id, term)
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "Recipe options %s failed", kind)
                emptyList()
            }
        }

        /** What [recipe] would produce now; writes nothing. The recipe does not have to be saved */
        suspend fun preview(recipe: PlaylistRecipe): RecipePreview {
            val user = serverRepository.currentUser
            if (user == null || recipe.sources.isEmpty()) {
                return RecipePreview(mainItems = 0, matched = 0, fillerPool = 0, perSource = recipe.sources.map { 0 })
            }
            return try {
                val resolution = RecipeCatalog(SdkRecipeItemSource(api, user.id, complete = recipe.allMatching)).resolve(recipe)
                val usedElsewhere = RecipeFillerSharing.usedElsewhere(recipe, load(), SdkRecipePlaylistGateway(api, user.id))
                val result =
                    RecipeOrderEngine.build(
                        recipe,
                        resolution.main,
                        resolution.fillers,
                        Random(PREVIEW_SEED),
                        usedElsewhere,
                    )
                Timber.i(
                    "Recipe preview %s: %s main, filler pool %s (%s with a file name of %s found), shared %s",
                    recipe.id,
                    result.main.size,
                    result.fillerPool,
                    resolution.fillers.count { it.fileName != null },
                    resolution.fillers.size,
                    result.fillersShared,
                )
                RecipePreview(
                    mainItems = result.main.size,
                    matched = result.matched,
                    fillerPool = result.fillerPool,
                    perSource = resolution.perSource,
                    warnings = warnings(recipe, resolution, result),
                    totalEntries = result.entries.size,
                )
            } catch (ex: RecipeLengthProblem) {
                RecipePreview(0, 0, 0, emptyList(), lengthProblem = lengthMessage(ex))
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "Recipe preview failed")
                RecipePreview(
                    mainItems = 0,
                    matched = 0,
                    fillerPool = 0,
                    perSource = recipe.sources.map { 0 },
                    warnings = listOf(context.getString(R.string.recipe_warning_preview_failed, describe(ex))),
                )
            }
        }

        /**
         * A recipe that would rebuild an existing playlist: one [RecipeSource.Show] per show found in it, most
         * episodes first, and [PlaylistRecipe.playlistId] set to it. Not saved. Null if the playlist cannot be read
         * or holds nothing a recipe can describe. A show of short clips between the other entries becomes the filler
         * (see [RecipeSuggest]).
         */
        suspend fun suggestFromPlaylist(playlistId: UUID): PlaylistRecipe? {
            val user = serverRepository.currentUser ?: return null
            return try {
                val playlist = api.userLibraryApi.getItem(playlistId, user.id).content
                val entries = ArrayList<RecipeSuggestEntry>()
                while (entries.size < MAX_SUGGEST_ENTRIES) {
                    val page =
                        api.itemsApi
                            .getItems(
                                GetItemsRequest(
                                    userId = user.id,
                                    parentId = playlistId,
                                    enableImages = false,
                                    enableUserData = false,
                                    excludeLocationTypes = listOf(LocationType.VIRTUAL),
                                    startIndex = entries.size,
                                    limit = PAGE_SIZE,
                                    enableTotalRecordCount = true,
                                ),
                            ).content
                    page.items.mapTo(entries) {
                        RecipeSuggestEntry(
                            seriesId = if (it.type == BaseItemKind.EPISODE) it.seriesId else null,
                            seriesName = it.seriesName,
                            runtimeTicks = it.runTimeTicks,
                        )
                    }
                    if (page.items.isEmpty() || entries.size >= page.totalRecordCount) break
                }
                RecipeSuggest.fromEntries(UUID.randomUUID(), playlistId, playlist.name.orEmpty(), entries)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "Recipe suggestion for %s failed", playlistId)
                null
            }
        }

        /**
         * Builds the saved recipe's playlist in the application scope (it continues when the screen is left) and
         * reports through [state]. Ignored while another build runs.
         *
         * @param thenPlay passed on in [RecipeBuildState.Done] so the caller can start playback
         * @return null when the build was started, or a sentence saying why it was not (another build runs, or the
         * recipe is unknown)
         */
        fun rebuild(
            recipeId: UUID,
            thenPlay: Boolean = false,
        ): String? {
            val owner = serverRepository.currentUser ?: return context.getString(R.string.recipe_fail_signed_out)
            if (!building.compareAndSet(false, true)) {
                Timber.w("Recipe rebuild ignored: a build is running")
                return context.getString(R.string.recipe_fail_busy)
            }
            scope.launch {
                try {
                    _state.value = execute(recipeId, thenPlay, owner)
                } finally {
                    building.set(false)
                }
            }
            return null
        }

        /**
         * Builds every saved recipe of the signed-in user, one after the other, in the application scope. Reports each
         * build through [state] as [RecipeBuildState.Running] and ends with [RecipeBuildState.AllDone]. A recipe whose
         * playlist this app is playing is skipped, not waited for. Ignored while another build runs.
         *
         * @return null when the run was started, or a sentence saying why it was not
         */
        fun rebuildAll(): String? = rebuildMany(null)

        /**
         * [rebuildAll] limited to the recipes [only] accepts (all when null). The debug intent uses it so a test can
         * build its own recipes without touching the others; the app calls [rebuildAll].
         */
        internal fun rebuildMany(only: ((PlaylistRecipe) -> Boolean)?): String? {
            val owner = serverRepository.currentUser ?: return context.getString(R.string.recipe_fail_signed_out)
            if (!building.compareAndSet(false, true)) {
                Timber.w("Rebuild all ignored: a build is running")
                return context.getString(R.string.recipe_fail_busy)
            }
            scope.launch {
                try {
                    executeAll(only, owner)
                } finally {
                    building.set(false)
                }
            }
            return null
        }

        /** One build after the other through [execute]; a failed or refused one is listed as skipped */
        private suspend fun executeAll(only: ((PlaylistRecipe) -> Boolean)?, owner: JellyfinUser) {
            val end =
                try {
                    ensureOwner(owner)
                    val recipes = load().filter { only == null || only(it) }
                    Timber.i("Rebuild all: %s smart playlists", recipes.size)
                    RecipeBuildAll.run(recipes) { index, recipe ->
                        execute(recipe.id, thenPlay = false, owner = owner, position = index + 1 to recipes.size)
                    }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.e(ex, "Rebuild all crashed")
                    RecipeBuildState.AllDone(emptyList(), listOf(context.getString(R.string.recipe_all_title) to context.getString(R.string.recipe_fail_refresh)))
                }
            Timber.i("Rebuild all done: %s built, %s skipped", end.built.size, end.skipped.size)
            _state.value = end
        }

        /**
         * The season numbers of a show that have episodes on the server, ascending (0 = specials), for the season
         * choice of a [RecipeSource.Show]. Empty when the show cannot be read.
         */
        suspend fun seasonNumbers(seriesId: UUID): List<Int> {
            val user = serverRepository.currentUser ?: return emptyList()
            return try {
                seasonsWithEpisodes(user.id, seriesId)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "Recipe: seasons of %s could not be read", seriesId)
                emptyList()
            }
        }

        /**
         * Seasons of the show that are real folders on the server (not virtual) and hold something (ChildCount > 0),
         * with their number. Checked on the test server: for all 220 shows this equals the seasons of the real
         * episodes; without the ChildCount field one show listed an empty season folder.
         */
        private suspend fun seasonsWithEpisodes(
            userId: UUID,
            seriesId: UUID,
        ): List<Int> {
            val seasons =
                api.itemsApi
                    .getItems(
                        GetItemsRequest(
                            userId = userId,
                            parentId = seriesId,
                            includeItemTypes = listOf(BaseItemKind.SEASON),
                            excludeLocationTypes = listOf(LocationType.VIRTUAL),
                            fields = listOf(ItemFields.CHILD_COUNT),
                            enableImages = false,
                            enableUserData = false,
                            enableTotalRecordCount = false,
                        ),
                    ).content.items
            return seasons
                .filter { (it.childCount ?: 1) > 0 }
                .mapNotNull { it.indexNumber }
                .distinct()
                .sorted()
        }

        /** Back to [RecipeBuildState.Idle] after a finished or failed build (or a "rebuild all" run) was shown */
        fun clearState() {
            val current = _state.value
            if (current is RecipeBuildState.Done || current is RecipeBuildState.Failed || current is RecipeBuildState.AllDone) {
                _state.value = RecipeBuildState.Idle
            }
        }

        /** A sentence saying what is wrong with [recipe], or null if it can be saved */
        fun validate(recipe: PlaylistRecipe): String? = RecipeRules.problem(recipe)

        /**
         * Builds one recipe's playlist, reporting each step through [state] as [RecipeBuildState.Running].
         *
         * @param position this build's place in a "rebuild all" run (number, total), shown in each step
         * @return the end state ([RecipeBuildState.Done] or [RecipeBuildState.Failed]); the caller publishes it
         */
        private suspend fun execute(
            recipeId: UUID,
            thenPlay: Boolean,
            owner: JellyfinUser,
            position: Pair<Int, Int>? = null,
        ): RecipeBuildState {
            var name = ""
            fun step(text: String) {
                val shown = position?.let { (number, total) -> context.getString(R.string.recipe_step_all, number, total, text) } ?: text
                _state.value = RecipeBuildState.Running(recipeId, name, shown)
            }

            fun fail(
                message: String,
                playlistId: UUID? = null,
            ): RecipeBuildState {
                Timber.w("Recipe build failed: %s: %s", recipeId, message)
                return RecipeBuildState.Failed(recipeId, name, message, playlistId)
            }
            try {
                step(context.getString(R.string.recipe_step_playback))
                ensureOwner(owner)
                val user = owner
                val all = try {
                    load()
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    return fail(context.getString(R.string.recipe_fail_refresh))
                }
                val recipe = all.firstOrNull { it.id == recipeId } ?: return fail(context.getString(R.string.recipe_fail_unknown))
                name = recipe.name
                Timber.i("Recipe build started: %s, %s sources, mode %s", recipeId, recipe.sources.size, recipe.order.mode)
                step(context.getString(R.string.recipe_step_playback))
                recipe.playlistId?.let { playlistId ->
                    when (isPlayingFrom(playlistId)) {
                        true -> return fail(context.getString(R.string.recipe_fail_playing, name))
                        null -> return fail(context.getString(R.string.recipe_fail_playing_unknown, name))
                        false -> Unit
                    }
                }
                var reading = name
                val resolution =
                    try {
                        RecipeCatalog(SdkRecipeItemSource(api, user.id, complete = recipe.allMatching)).resolve(recipe) { index, source ->
                            reading = source.label
                            step(context.getString(R.string.recipe_step_source, index + 1, recipe.sources.size, source.label))
                        }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.w(ex, "Recipe %s: reading items failed", recipeId)
                        if (ex is RecipeLengthProblem) return fail(lengthMessage(ex))
                        if (ex is InvalidStatusException && ex.status in listOf(400, 403, 404)) {
                            return fail(context.getString(R.string.recipe_source_unavailable, reading))
                        }
                        return fail(context.getString(R.string.recipe_fail_read, describe(ex), name))
                    }
                val usedElsewhere =
                    if (RecipeFillerSharing.otherPlaylists(recipe, all).isEmpty()) {
                        emptySet<UUID>()
                    } else {
                        step(context.getString(R.string.recipe_step_other_playlists))
                        RecipeFillerSharing.usedElsewhere(recipe, all, SdkRecipePlaylistGateway(api, user.id))
                    }
                step(context.getString(R.string.recipe_step_order, resolution.main.size))
                val result =
                    RecipeOrderEngine.build(
                        recipe,
                        resolution.main,
                        resolution.fillers,
                        Random(System.nanoTime()),
                        usedElsewhere,
                    )
                Timber.i(
                    "Recipe %s: %s found, %s matched, %s main, %s fillers (pool %s), " +
                        "%s items in other smart playlists, fillers shared %s, fillers with a file name %s of %s",
                    recipeId,
                    resolution.main.size,
                    result.matched,
                    result.main.size,
                    result.fillers,
                    result.fillerPool,
                    usedElsewhere.size,
                    result.fillersShared,
                    resolution.fillers.count { it.fileName != null },
                    resolution.fillers.size,
                )
                if (result.main.isEmpty()) return fail(context.getString(R.string.recipe_fail_nothing, name))
                ensureOwner(user)
                val journal = LocalWriteJournal(context, user.serverId, user.id, recipe.id)
                val gateway = SdkRecipePlaylistGateway(api, user.id) { ensureOwner(user) }
                val writer = RecipePlaylistWriter(gateway, journal) {
                    ensureOwner(user)
                    if (list().singleOrNull { it.id == recipeId } != recipe) throw PlaylistConflict("Recipe changed")
                    recipe.playlistId?.let { if (isPlayingFrom(it) != false) throw PlaylistConflict("Playback changed") }
                    ensureOwner(user)
                }
                val outcome =
                    try {
                        writer.write(recipe.playlistId, recipe.name, result.entries.map { it.id }) { writeStep ->
                            step(
                                when (writeStep) {
                                    RecipeWriteStep.Replacing -> context.getString(R.string.recipe_step_replacing)
                                    RecipeWriteStep.Creating -> context.getString(R.string.recipe_step_creating)
                                    RecipeWriteStep.Checking -> context.getString(R.string.recipe_step_checking)
                                },
                            )
                        }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.w(ex, "Recipe %s: writing the playlist failed", recipeId)
                        return fail(context.getString(R.string.recipe_fail_write, name, describe(ex)))
                    }
                val playlistId = outcome.playlistId
                if (outcome.created) Timber.i("Recipe %s: created playlist %s", recipeId, playlistId)
                ensureOwner(user)
                if (outcome is RecipeWriteOutcome.Mismatch) {
                    return fail(
                        context.getString(R.string.recipe_fail_mismatch, name, outcome.found, outcome.expected, outcome.samePrefix),
                        playlistId,
                    )
                }
                playlistBookmarkService.clearFor(user.id, user.serverId, playlistId)
                step(context.getString(R.string.recipe_step_saving))
                try {
                    updateStore(user) { prefs ->
                        val saved = RecipeStoreLayout.decodeAll(prefs).singleOrNull { it.id == recipeId }
                        if (saved != recipe) throw PlaylistConflict("Recipe changed during build")
                        RecipeStoreLayout.put(prefs, recipe.copy(playlistId = playlistId, lastBuiltAt = System.currentTimeMillis()))
                    }
                    journal.finish()
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.w(ex, "Recipe %s: saving after the build failed", recipeId)
                    return fail(context.getString(R.string.recipe_fail_save_after_build, name, describe(ex)))
                }
                Timber.i("Recipe build done: %s -> playlist %s, %s main, %s fillers", recipeId, playlistId, result.main.size, result.fillers)
                return RecipeBuildState.Done(recipeId, name, playlistId, result.main.size, result.fillers, thenPlay)
            } catch (ex: RecipeLengthProblem) {
                return fail(lengthMessage(ex))
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.e(ex, "Recipe build crashed: %s", recipeId)
                return fail(context.getString(R.string.recipe_error_other, ex.javaClass.simpleName))
            }
        }

        /** Only positive queue/playlist identities count; two lists can contain the same episode. */
        private suspend fun isPlayingFrom(playlistId: UUID): Boolean? {
            if (PlayerExtrasHub.current.value?.activePlaylist == playlistId) return true
            return try {
                val sessions = api.sessionApi.getSessions().content
                sessions.any { session ->
                    session.nowPlayingItem != null && PlaylistGuard.matches(
                        playlistId, session.playlistItemId, session.nowPlayingQueue.orEmpty().map { it.playlistItemId },
                    )
                } || PlayerExtrasHub.current.value?.activePlaylist == playlistId
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                null
            }
        }

        private fun warnings(
            recipe: PlaylistRecipe,
            resolution: RecipeResolution,
            result: RecipeOrderResult,
        ): List<String> =
            buildList {
                recipe.sources.forEachIndexed { index, source ->
                    if (resolution.perSource.getOrElse(index) { 0 } == 0) {
                        add(context.getString(R.string.recipe_warning_source_empty, source.label))
                    }
                }
                when (recipe.order.mode) {
                    RecipeOrderMode.BLOCKS -> {
                        val used = RecipeOrderEngine.blockSources(recipe.order)
                        recipe.sources.forEachIndexed { index, source ->
                            if (index !in used && resolution.perSource.getOrElse(index) { 0 } > 0) {
                                add(context.getString(R.string.recipe_warning_source_unused, source.label))
                            }
                        }
                    }

                    RecipeOrderMode.ANCHOR -> {
                        val anchor = recipe.order.anchorSource
                        val source = anchor?.let { recipe.sources.getOrNull(it) }
                        if (source != null && resolution.main.none { it.sourceIndex == anchor }) {
                            add(context.getString(R.string.recipe_warning_anchor_empty, source.label))
                        }
                    }

                    else -> Unit
                }
                recipe.filler?.let { filler ->
                    if (result.fillerPool == 0) {
                        add(context.getString(R.string.recipe_warning_filler_empty))
                    } else if (result.fillerPool < filler.perGap) {
                        add(context.getString(R.string.recipe_warning_filler_short, result.fillerPool, filler.perGap))
                    }
                    if (result.fillers > result.fillerPool) add(context.getString(R.string.recipe_filler_repeat))
                    if (result.fillersShared) add(context.getString(R.string.recipe_warning_filler_shared))
                    if (filler.excludeWords.any { it.isNotBlank() } &&
                        resolution.fillers.isNotEmpty() &&
                        resolution.fillers.none { it.fileName != null }
                    ) {
                        add(context.getString(R.string.recipe_warning_words_names_only))
                    }
                }
            }

        /**
         * Collections that hold something this user can see, with "N items" as detail. The server's ChildCount (with
         * the user id) gives the visible members in the same request; only a collection without it is counted
         * separately, 4 at a time.
         */
        private suspend fun collectionOptions(
            userId: UUID,
            search: String?,
        ): List<RecipeOption> {
            val collections =
                listItems(userId, BaseItemKind.BOX_SET, search, listOf(ItemFields.CHILD_COUNT))
                    .map { RecipeCollectionInfo(it.id, it.name.orEmpty(), it.childCount) }
            return RecipeCollections.options(
                collections,
                detail = { n -> context.resources.getQuantityString(R.plurals.recipe_option_items, n, n) },
            ) { id ->
                api.itemsApi
                    .getItems(
                        GetItemsRequest(
                            userId = userId,
                            parentId = id,
                            limit = 0,
                            enableImages = false,
                            enableUserData = false,
                            enableTotalRecordCount = true,
                        ),
                    ).content.totalRecordCount
            }
        }

        private suspend fun listItems(
            userId: UUID,
            type: BaseItemKind,
            search: String?,
            fields: List<ItemFields> = emptyList(),
        ): List<BaseItemDto> {
            val out = ArrayList<BaseItemDto>()
            while (out.size < MAX_OPTIONS) {
                val page =
                    api.itemsApi
                        .getItems(
                            GetItemsRequest(
                                userId = userId,
                                recursive = true,
                                includeItemTypes = listOf(type),
                                searchTerm = search,
                                fields = fields,
                                sortBy = listOf(ItemSortBy.SORT_NAME),
                                sortOrder = listOf(SortOrder.ASCENDING),
                                enableImages = false,
                                enableUserData = false,
                                startIndex = out.size,
                                limit = PAGE_SIZE,
                                enableTotalRecordCount = true,
                            ),
                        ).content
                out.addAll(page.items)
                if (page.items.isEmpty() || out.size >= page.totalRecordCount) break
            }
            return out
        }

        /** The user's movie and/or show libraries with their kind */
        private suspend fun libraries(
            userId: UUID,
            mediaKind: RecipeMediaKind,
        ): List<Pair<BaseItemDto, CollectionType>> =
            api.userViewsApi
                .getUserViews(userId = userId)
                .content.items
                .mapNotNull { view ->
                    when (view.collectionType) {
                        CollectionType.MOVIES -> if (mediaKind != RecipeMediaKind.SHOWS) view to CollectionType.MOVIES else null
                        CollectionType.TVSHOWS -> if (mediaKind != RecipeMediaKind.MOVIES) view to CollectionType.TVSHOWS else null
                        else -> null
                    }
                }

        private fun typeName(type: CollectionType): String =
            context.getString(if (type == CollectionType.MOVIES) R.string.recipe_option_movies else R.string.recipe_option_shows)

        private fun itemKind(type: CollectionType): BaseItemKind = if (type == CollectionType.MOVIES) BaseItemKind.MOVIE else BaseItemKind.SERIES

        /** Genres, tags or ratings from `/Items/Filters` per library (the server lists nothing without a library) */
        private suspend fun filterOptions(
            userId: UUID,
            mediaKind: RecipeMediaKind,
            search: String?,
            pick: (org.jellyfin.sdk.model.api.QueryFiltersLegacy) -> List<String>,
        ): List<RecipeOption> {
            val names = sortedSetOf(String.CASE_INSENSITIVE_ORDER)
            libraries(userId, mediaKind).forEach { (library, type) ->
                val filters = api.filterApi.getQueryFiltersLegacy(userId, library.id, listOf(itemKind(type)), null).content
                names.addAll(pick(filters).filter { it.isNotBlank() })
            }
            return names.filter { search == null || it.contains(search, ignoreCase = true) }.map { RecipeOption(null, it) }
        }

        private suspend fun studioOptions(
            userId: UUID,
            mediaKind: RecipeMediaKind,
            search: String?,
        ): List<RecipeOption> {
            val names = sortedSetOf(String.CASE_INSENSITIVE_ORDER)
            libraries(userId, mediaKind).forEach { (library, type) ->
                val studios =
                    api.studiosApi
                        .getStudios(
                            GetStudiosRequest(
                                userId = userId,
                                parentId = library.id,
                                includeItemTypes = listOf(itemKind(type)),
                                searchTerm = search,
                                enableImages = false,
                                limit = MAX_OPTIONS,
                            ),
                        ).content.items
                names.addAll(studios.mapNotNull { it.name?.takeIf { name -> name.isNotBlank() } })
            }
            return names.map { RecipeOption(null, it) }
        }

        private suspend fun peopleOptions(
            userId: UUID,
            search: String?,
        ): List<RecipeOption> =
            api.personsApi
                .getPersons(
                    GetPersonsRequest(
                        userId = userId,
                        searchTerm = search,
                        enableImages = false,
                        limit = MAX_PEOPLE,
                    ),
                ).content.items
                .map { RecipeOption(it.id, it.name.orEmpty()) }
                .sortedBy { it.name.lowercase() }

        /** Never turn a failed refresh into an empty or stale recipe set. */
        private suspend fun load(): List<PlaylistRecipe> {
            val user = serverRepository.currentUser ?: error("Nobody is signed in")
            ensureOwner(user)
            val prefs = readPrefs(user.id).customPrefs
            ensureOwner(user)
            return RecipeStoreLayout.decodeAll(prefs).sortedBy { it.name.lowercase() }
        }

        private suspend fun readPrefs(userId: UUID) =
            api.displayPreferencesApi
                .getDisplayPreferences(
                    displayPreferencesId = RecipeStoreLayout.PREFERENCES_ID,
                    userId = userId,
                    client = RecipeStoreLayout.CLIENT,
                ).content

        private suspend fun updateStore(user: JellyfinUser, change: (Map<String, String?>) -> Map<String, String?>) {
            storeMutex.withLock {
                ensureOwner(user)
                val current = readPrefs(user.id)
                val prefs = change(current.customPrefs)
                ensureOwner(user)
                api.displayPreferencesApi.updateDisplayPreferences(
                    displayPreferencesId = RecipeStoreLayout.PREFERENCES_ID,
                    userId = user.id,
                    client = RecipeStoreLayout.CLIENT,
                    data = current.copy(customPrefs = prefs),
                )
                ensureOwner(user)
                val after = readPrefs(user.id).customPrefs
                ensureOwner(user)
                check(after.filterKeys { it.startsWith(RecipeStoreLayout.KEY_PREFIX) } ==
                    prefs.filterKeys { it.startsWith(RecipeStoreLayout.KEY_PREFIX) }) { "Recipe update did not verify" }
            }
        }

        // Jukefin 2026-12-23: the same checks apply to preview, individual and batch rebuilds.
        private fun lengthMessage(ex: RecipeLengthProblem): String =
            when (ex) {
                is RecipeTooLarge -> context.getString(R.string.recipe_length_overflow, ex.count)
                is IncompleteRotation -> context.getString(R.string.recipe_length_blocks)
                is IncompleteRecipeSource -> context.getString(R.string.recipe_length_source)
            }

        /** A short reason for a failure, without addresses or tokens */
        private fun describe(ex: Exception): String =
            when (ex) {
                is PlaylistConflict -> context.getString(R.string.recipe_target_changed)
                is InvalidStatusException -> context.getString(R.string.recipe_error_status, ex.status)
                is IOException -> context.getString(R.string.recipe_error_network)
                else -> {
                    val cause = ex.cause
                    if (cause is IOException) {
                        context.getString(R.string.recipe_error_network)
                    } else {
                        context.getString(R.string.recipe_error_other, ex.javaClass.simpleName)
                    }
                }
            }

        companion object {
            private const val PAGE_SIZE = 500
            private const val MAX_OPTIONS = 5_000
            private const val MAX_PEOPLE = 300
            private const val MAX_SUGGEST_ENTRIES = 20_000
            private const val PREVIEW_SEED = 1L
        }
    }
