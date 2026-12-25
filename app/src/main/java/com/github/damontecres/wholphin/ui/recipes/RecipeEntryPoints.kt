// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.recipes

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.CollectionFolderFilter
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.services.recipes.PlaylistRecipe
import com.github.damontecres.wholphin.services.recipes.RecipeBuildState
import com.github.damontecres.wholphin.ui.FontAwesome
import com.github.damontecres.wholphin.ui.components.Button
import com.github.damontecres.wholphin.ui.components.CircularProgress
import com.github.damontecres.wholphin.ui.components.CollectionFolderViewModel
import com.github.damontecres.wholphin.ui.components.DialogItem
import com.github.damontecres.wholphin.ui.components.ExpandableFaButton
import com.github.damontecres.wholphin.ui.components.LocalPlaylistRebuildAction
import com.github.damontecres.wholphin.ui.components.ViewOptions
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.ui.toServerString
import com.github.damontecres.wholphin.util.WholphinDispatchers
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.api.BaseItemKind
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

/**
 * Smart playlists on the Playlists grid and the playlist page: which playlists have a recipe, opening the editor,
 * starting a build, and the build's progress and result.
 */
@HiltViewModel
class RecipeEntryViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val backend: RecipeUiBackend,
        val navigationManager: NavigationManager,
    ) : ViewModel() {
        val state: StateFlow<RecipeBuildState> get() = backend.state

        private val _recipes = MutableStateFlow<Map<UUID, PlaylistRecipe>>(emptyMap())

        /** Recipes by the id of the playlist they write */
        val recipes: StateFlow<Map<UUID, PlaylistRecipe>> = _recipes

        private val _unbuilt = MutableStateFlow<List<PlaylistRecipe>>(emptyList())

        /** Saved recipes that were never built (no playlist yet); reachable from "New smart playlist" */
        val unbuilt: StateFlow<List<PlaylistRecipe>> = _unbuilt

        private val _loaded = MutableStateFlow(false)

        /** Whether [recipes] was read at least once (the playlist page waits for it before offering a button) */
        val loaded: StateFlow<Boolean> = _loaded

        /** Reads all recipes (the Playlists grid) */
        fun refreshAll() {
            viewModelScope.launch(WholphinDispatchers.IO) {
                try {
                    val all = backend.list()
                    _recipes.value = all.mapNotNull { recipe -> recipe.playlistId?.let { it to recipe } }.toMap()
                    _unbuilt.value = all.filter { it.playlistId == null }
                    _loaded.value = true
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    _loaded.value = false
                    showToast(context, context.getString(R.string.recipe_fail_refresh))
                }
            }
        }

        /** Reads the recipe of one playlist (the playlist page) */
        fun refreshOne(playlistId: UUID) {
            viewModelScope.launch(WholphinDispatchers.IO) {
                try {
                    val recipe = backend.forPlaylist(playlistId)
                    _recipes.update { if (recipe != null) it + (playlistId to recipe) else it - playlistId }
                    _loaded.value = true
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    _loaded.value = false
                    showToast(context, context.getString(R.string.recipe_fail_refresh))
                }
            }
        }

        fun newRecipe() = navigationManager.navigateTo(Destination.RecipeEditor())

        fun edit(recipe: PlaylistRecipe) = navigationManager.navigateTo(Destination.RecipeEditor(recipeId = recipe.id))

        fun make(
            playlistId: UUID,
            playlistName: String?,
        ) = navigationManager.navigateTo(Destination.RecipeEditor(playlistId = playlistId, playlistName = playlistName))

        fun rebuild(
            recipe: PlaylistRecipe,
            thenPlay: Boolean,
        ) {
            Timber.i("Recipe build requested: %s, play=%s", recipe.id, thenPlay)
            backend.rebuild(recipe.id, thenPlay)?.let { reason ->
                viewModelScope.launch { showToast(context, reason) }
            }
        }

        fun clearState() = backend.clearState()

        fun retry(ids: Set<UUID>) {
            clearState()
            backend.retry(ids)?.let { reason -> viewModelScope.launch { showToast(context, reason) } }
        }

        /** "Rebuild all smart playlists": every saved recipe, one after the other */
        fun rebuildAll() {
            Timber.i("Rebuild of all smart playlists requested")
            backend.rebuildAll()?.let { reason ->
                viewModelScope.launch { showToast(context, reason) }
            }
        }

        /** "Rebuild and play": the built playlist from its first entry, unless something is playing */
        fun play(
            playlistId: UUID,
            name: String,
        ) {
            val top = navigationManager.backStack.lastOrNull()
            if (top is Destination.Playback || top is Destination.PlaybackList) {
                viewModelScope.launch { showToast(context, context.getString(R.string.recipe_play_skipped, name)) }
            } else {
                Timber.i("Playing the built playlist %s", playlistId)
                navigationManager.navigateTo(Destination.PlaybackList(itemId = playlistId, startIndex = 0))
            }
        }
    }

/**
 * The Playlists grid's context menu entries for playlists: a playlist with a recipe gets "Edit recipe", "Rebuild
 * playlist" and "Rebuild and play" (built in the app); a playlist without one gets "Make smart playlist". Every
 * playlist also gets "Rebuild all smart playlists" when [onRebuildAll] is set (the user has at least one recipe).
 * Hooked into the context menu through [com.github.damontecres.wholphin.ui.components.LocalPlaylistRebuildAction].
 */
class RecipeMenuActions(
    private val recipes: Map<UUID, PlaylistRecipe>,
    private val onEdit: (PlaylistRecipe) -> Unit,
    private val onMake: ((UUID, String?) -> Unit)?,
    private val onRebuild: (PlaylistRecipe, Boolean) -> Unit,
    private val onRebuildAll: (() -> Unit)?,
) : (BaseItem) -> Unit {
    /** Rebuilds the playlist of [item] when it has a recipe; does nothing otherwise */
    override fun invoke(item: BaseItem) {
        recipes[item.id]?.let { onRebuild(it, false) }
    }

    fun addEntries(
        list: MutableList<DialogItem>,
        item: BaseItem,
    ) {
        if (item.type != BaseItemKind.PLAYLIST) return
        val recipe = recipes[item.id]
        if (recipe == null) {
            val make = onMake ?: return
            list.add(
                DialogItem(text = R.string.recipe_make, iconStringRes = R.string.recipe_fa_wand, dismissOnClick = true) {
                    make(item.id, item.name)
                },
            )
        } else {
            list.add(
                DialogItem(text = R.string.recipe_edit, iconStringRes = R.string.recipe_fa_pen, dismissOnClick = true) {
                    onEdit(recipe)
                },
            )
            list.add(
                DialogItem(text = R.string.rebuild_playlist, iconStringRes = R.string.fa_arrows_rotate, dismissOnClick = true) {
                    onRebuild(recipe, false)
                },
            )
            list.add(
                DialogItem(text = R.string.rebuild_and_play, iconStringRes = R.string.fa_repeat, dismissOnClick = true) {
                    onRebuild(recipe, true)
                },
            )
        }
        onRebuildAll?.let { rebuildAll ->
            list.add(
                DialogItem(text = R.string.recipe_rebuild_all, iconStringRes = R.string.fa_arrows_rotate, dismissOnClick = true) {
                    rebuildAll()
                },
            )
        }
    }
}

/**
 * Wraps the Playlists grid: a "New smart playlist" button above it, recipe entries in its context menu, and the
 * progress and result of recipe builds ("Rebuild all smart playlists" included). Reloads the grid after a build.
 *
 * The grid's [CollectionFolderViewModel] is looked up with the same key and creation arguments that
 * [com.github.damontecres.wholphin.ui.components.CollectionFolderView] uses by default, so both get the same
 * instance. Keep these in sync with the [content]'s CollectionFolderView call.
 */
@Composable
fun RecipeGridHost(
    itemId: UUID,
    recursive: Boolean,
    filter: CollectionFolderFilter,
    defaultViewOptions: ViewOptions,
    modifier: Modifier = Modifier,
    viewModel: RecipeEntryViewModel = hiltViewModel(),
    gridViewModel: CollectionFolderViewModel =
        hiltViewModel<CollectionFolderViewModel, CollectionFolderViewModel.Factory>(
            key = itemId.toServerString(),
        ) {
            it.create(
                itemId = itemId.toServerString(),
                initialSortAndDirection = null,
                recursive = recursive,
                collectionFilter = filter,
                useSeriesForPrimary = true,
                defaultViewOptions = defaultViewOptions,
            )
        },
    content: @Composable () -> Unit,
) {
    val recipes by viewModel.recipes.collectAsState()
    val unbuilt by viewModel.unbuilt.collectAsState()
    var showNewMenu by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.refreshAll() }
    val loaded by viewModel.loaded.collectAsState()
    val hasRecipes = recipes.isNotEmpty() || unbuilt.isNotEmpty()
    val actions =
        remember(recipes, hasRecipes, loaded) {
            RecipeMenuActions(
                recipes = recipes,
                onEdit = viewModel::edit,
                onMake = if (loaded) viewModel::make else null,
                onRebuild = viewModel::rebuild,
                onRebuildAll = if (hasRecipes) viewModel::rebuildAll else null,
            )
        }
    Box(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
            ) {
                NewSmartPlaylistButton(
                    onClick = { if (unbuilt.isEmpty()) viewModel.newRecipe() else showNewMenu = true },
                )
            }
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
            ) {
                CompositionLocalProvider(LocalPlaylistRebuildAction provides actions) {
                    content()
                }
            }
        }
        RecipeBuildOverlay(
            viewModel = viewModel,
            onDone = {
                viewModel.refreshAll()
                gridViewModel.state.value.let { gridViewModel.onSortChange(it.sortAndDirection, recursive, it.filter) }
            },
        )
    }
    if (showNewMenu) {
        // Recipes saved but never built have no playlist card yet: they are listed here
        RecipeMenuDialog(
            title = stringResource(R.string.recipe_smart_playlists),
            entries =
                listOf(RecipeMenuEntry(stringResource(R.string.recipe_new)) { viewModel.newRecipe() }) +
                    unbuilt.map { recipe ->
                        RecipeMenuEntry(stringResource(R.string.recipe_unbuilt, recipe.name)) { viewModel.edit(recipe) }
                    },
            onDismiss = { showNewMenu = false },
        )
    }
}

/** The visible "New smart playlist" action of the Playlists grid */
@Composable
fun NewSmartPlaylistButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(R.string.recipe_new)
    Button(
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = label },
    ) {
        Text(text = stringResource(R.string.recipe_fa_plus), fontFamily = FontAwesome)
        Text(text = label, modifier = Modifier.padding(start = 8.dp))
    }
}

/** What the playlist page needs for its smart playlist buttons */
class RecipePlaylistPage(
    val viewModel: RecipeEntryViewModel,
    val recipe: PlaylistRecipe?,
    val loaded: Boolean,
) {
    /** Rebuild with the recipe, or null when the playlist has none (the page then keeps its other actions) */
    val onRebuild: (() -> Unit)? = recipe?.let { r -> { viewModel.rebuild(r, false) } }

    val onRebuildAndPlay: (() -> Unit)? = recipe?.let { r -> { viewModel.rebuild(r, true) } }
}

/** The smart playlist state of the playlist [playlistId], read each time the page is shown */
@Composable
fun rememberRecipePlaylistPage(
    playlistId: UUID,
    viewModel: RecipeEntryViewModel = hiltViewModel(),
): RecipePlaylistPage {
    LaunchedEffect(playlistId) { viewModel.refreshOne(playlistId) }
    val recipes by viewModel.recipes.collectAsState()
    val loaded by viewModel.loaded.collectAsState()
    val recipe = recipes[playlistId]
    return remember(viewModel, recipe, loaded) { RecipePlaylistPage(viewModel, recipe, loaded) }
}

/** "Edit recipe" for a smart playlist, "Make smart playlist" for the others (once it is known which it is) */
@Composable
fun RecipePlaylistButtons(
    page: RecipePlaylistPage,
    playlistId: UUID,
    playlistName: String?,
) {
    val recipe = page.recipe
    if (recipe != null) {
        val label = stringResource(R.string.recipe_edit)
        ExpandableFaButton(
            title = R.string.recipe_edit,
            iconStringRes = R.string.recipe_fa_pen,
            onClick = { page.viewModel.edit(recipe) },
            modifier = Modifier.semantics { contentDescription = label },
        )
    } else if (page.loaded) {
        val label = stringResource(R.string.recipe_make)
        ExpandableFaButton(
            title = R.string.recipe_make,
            iconStringRes = R.string.recipe_fa_wand,
            onClick = { page.viewModel.make(playlistId, playlistName) },
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

/**
 * The progress of a recipe build at the bottom right (not focusable), then its result as a toast. When the build
 * is done the page reloads ([onDone]) and, for "Rebuild and play" started while this page showed, the playlist
 * plays from its first entry. The result is cleared once shown.
 */
@Composable
fun BoxScope.RecipeBuildOverlay(
    viewModel: RecipeEntryViewModel,
    onDone: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    var sawRunning by remember { mutableStateOf(false) }
    when (val s = state) {
        is RecipeBuildState.Running -> {
            LaunchedEffect(Unit) { sawRunning = true }
            RecipeBuildProgress(
                title = stringResource(R.string.recipe_building, s.recipeName),
                message = s.step,
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(24.dp),
            )
        }

        is RecipeBuildState.Done -> {
            LaunchedEffect(s) {
                Timber.i("Recipe build done: %s -> %s (%d + %d)", s.recipeId, s.playlistId, s.mainItems, s.fillers)
                showToast(context, context.getString(R.string.recipe_build_done, s.recipeName, s.mainItems, s.fillers))
                onDone()
                if (s.thenPlay && sawRunning) viewModel.play(s.playlistId, s.recipeName)
                sawRunning = false
                viewModel.clearState()
            }
        }

        is RecipeBuildState.Failed -> {
            LaunchedEffect(s) {
                Timber.w("Recipe build failed: %s: %s", s.recipeId, s.message)
                showToast(context, context.getString(R.string.recipe_build_failed, s.recipeName, s.message))
                sawRunning = false
                viewModel.clearState()
            }
        }

        is RecipeBuildState.AllDone -> {
            LaunchedEffect(s) {
                Timber.i("Rebuild all smart playlists done: %d built, %d skipped", s.built.size, s.skipped.size)
                sawRunning = false
            }
            // One result for the whole run; closing it reloads the page and clears the result
            RecipeAllDoneDialog(
                result = s,
                onRetry = { viewModel.retry(s.retryIds) },
                onDismiss = {
                    onDone()
                    viewModel.clearState()
                },
            )
        }

        RecipeBuildState.Idle -> {}
    }
}

/** Small, non-focusable progress box */
@Composable
fun RecipeBuildProgress(
    title: String,
    message: String?,
    modifier: Modifier = Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .widthIn(max = 440.dp)
                .background(
                    MaterialTheme.colorScheme.surface.copy(alpha = .92f),
                    shape = RoundedCornerShape(8.dp),
                ).padding(12.dp),
    ) {
        CircularProgress(Modifier.size(28.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = message?.takeIf { it.isNotBlank() } ?: stringResource(R.string.recipe_build_starting),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
