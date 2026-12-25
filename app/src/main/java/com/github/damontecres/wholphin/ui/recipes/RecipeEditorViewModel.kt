// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.recipes

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.services.recipes.PlaylistRecipe
import com.github.damontecres.wholphin.services.recipes.RecipeFiller
import com.github.damontecres.wholphin.services.recipes.RecipeFilters
import com.github.damontecres.wholphin.services.recipes.RecipeMediaKind
import com.github.damontecres.wholphin.services.recipes.RecipeOption
import com.github.damontecres.wholphin.services.recipes.RecipeOptionKind
import com.github.damontecres.wholphin.services.recipes.RecipeOrder
import com.github.damontecres.wholphin.services.recipes.RecipePreview
import com.github.damontecres.wholphin.services.recipes.RecipeSource
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.util.WholphinDispatchers
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.UUID

/**
 * @param recipe the recipe as edited so far
 * @param saved the stored recipe, null for a recipe that was never saved
 * @param preview the latest count for [recipe], null before the first count or without sources
 * @param problem the last sentence from validate or save, shown instead of saving
 */
data class RecipeEditorState(
    val loading: Boolean = true,
    val recipe: PlaylistRecipe = PlaylistRecipe(id = UUID.randomUUID(), name = ""),
    val initial: PlaylistRecipe = recipe,
    val saved: PlaylistRecipe? = null,
    val preview: RecipePreview? = null,
    val counting: Boolean = false,
    val problem: String? = null,
    val busy: Boolean = false,
    val targetName: String? = null,
    val smartCopy: Boolean = false,
    val readFailed: Boolean = false,
) {
    /** Changed since it was opened or last saved */
    val dirty: Boolean get() = !loading && recipe != initial
}

/** What a picker collects its choice for */
@OptIn(FlowPreview::class)
@HiltViewModel(assistedFactory = RecipeEditorViewModel.Factory::class)
class RecipeEditorViewModel
    @AssistedInject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val backend: RecipeUiBackend,
        val navigationManager: NavigationManager,
        @Assisted private val destination: Destination.RecipeEditor,
    ) : ViewModel() {
        @AssistedFactory
        interface Factory {
            fun create(destination: Destination.RecipeEditor): RecipeEditorViewModel
        }

        private val editorOwner = backend.ownerKey()
        private val _state = MutableStateFlow(RecipeEditorState())
        val state: StateFlow<RecipeEditorState> = _state

        private val _picker = MutableStateFlow<RecipePickerState?>(null)
        val picker: StateFlow<RecipePickerState?> = _picker
        private var pickerJob: Job? = null

        private val _seasons = MutableStateFlow<Map<UUID, List<Int>>>(emptyMap())

        /** Season numbers per show, once read (an empty list: the server gave none, the editor asks for typed numbers) */
        val seasons: StateFlow<Map<UUID, List<Int>>> = _seasons

        /** Reads the season numbers of [seriesId] once */
        fun loadSeasons(seriesId: UUID) {
            if (seriesId in _seasons.value) return
            viewModelScope.launch(WholphinDispatchers.IO) {
                val numbers =
                    try {
                        backend.seasonNumbers(seriesId)
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.e(ex, "Could not read the seasons of %s", seriesId)
                        emptyList()
                    }
                _seasons.update { it + (seriesId to numbers.distinct().sorted()) }
            }
        }

        init {
            viewModelScope.launch(WholphinDispatchers.IO) { load() }
            // Count again a moment after the last change (changes come from dialogs, not from single key presses)
            viewModelScope.launch(WholphinDispatchers.IO) {
                _state
                    .map { if (it.loading) null else it.recipe }
                    .filterNotNull()
                    .distinctUntilChanged()
                    .debounce(PREVIEW_DELAY_MS)
                    .collectLatest { recipe -> count(recipe) }
            }
        }

        private suspend fun load() {
            try {
                check(editorOwner != null && backend.ownerKey() == editorOwner)
                val loaded = destination.recipeId?.let { checkNotNull(backend.get(it)) }
                    ?: destination.playlistId?.let { backend.forPlaylist(it) }
                val copying = loaded == null && destination.playlistId != null
                val recipe = loaded ?: destination.playlistId?.let { sourceId ->
                    val suggestion = suggest(sourceId) ?: PlaylistRecipe(id = UUID.randomUUID(), name = destination.playlistName.orEmpty())
                    suggestion.asSmartCopy(context.getString(R.string.recipe_copy_name, suggestion.name))
                } ?: PlaylistRecipe(id = UUID.randomUUID(), name = "")
                val target = loaded?.playlistId?.let { backend.targetName(it) }
                check(backend.ownerKey() == editorOwner)
                val initial = loaded ?: PlaylistRecipe(id = recipe.id, name = "")
                _state.update { it.copy(loading = false, recipe = recipe, initial = initial, saved = loaded, targetName = target, smartCopy = copying) }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                _state.update { it.copy(loading = false, readFailed = true, problem = context.getString(R.string.recipe_fail_refresh)) }
            }
        }

        private suspend fun suggest(playlistId: UUID): PlaylistRecipe? =
            try {
                backend.suggestFromPlaylist(playlistId)?.let { suggestion ->
                    if (suggestion.name.isBlank() && destination.playlistName != null) {
                        suggestion.copy(name = destination.playlistName)
                    } else {
                        suggestion
                    }
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.e(ex, "Could not suggest a recipe for %s", playlistId)
                null
            }

        private suspend fun count(recipe: PlaylistRecipe) {
            if (recipe.sources.isEmpty()) {
                _state.update { it.copy(preview = null, counting = false) }
                return
            }
            _state.update { it.copy(counting = true) }
            val preview =
                try {
                    backend.preview(recipe)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.e(ex, "Recipe preview failed")
                    null
                }
            _state.update { if (it.recipe == recipe) it.copy(preview = preview, counting = false) else it }
        }

        /** Applies [change] to the recipe being edited */
        fun edit(change: (PlaylistRecipe) -> PlaylistRecipe) {
            _state.update { it.copy(recipe = change(it.recipe), problem = null) }
        }

        fun editFilters(change: (RecipeFilters) -> RecipeFilters) = edit { it.copy(filters = change(it.filters)) }

        fun editOrder(change: (RecipeOrder) -> RecipeOrder) = edit { it.copy(order = change(it.order)) }

        fun editFiller(change: (RecipeFiller) -> RecipeFiller) =
            edit { recipe -> recipe.filler?.let { recipe.copy(filler = change(it)) } ?: recipe }

        // Pickers

        fun openPicker(
            purpose: PickerPurpose,
            kind: RecipeOptionKind,
            mediaKind: RecipeMediaKind = RecipeMediaKind.BOTH,
            replaceIndex: Int? = null,
        ) {
            val sourceKind = RecipeSourceKind.entries.firstOrNull { it.optionKind == kind }
            val multiSelect =
                when (purpose) {
                    PickerPurpose.SOURCES -> sourceKind?.multiSelect ?: false
                    PickerPurpose.RATINGS, PickerPurpose.FILLER_TAGS -> true
                    PickerPurpose.FILLER, PickerPurpose.REPLACE_SOURCE -> false
                }
            val current = _state.value.recipe
            val selected =
                when (purpose) {
                    PickerPurpose.RATINGS -> current.filters.officialRatings.toSet()
                    PickerPurpose.FILLER_TAGS -> current.filler?.excludeTags?.toSet() ?: emptySet()
                    else -> emptySet()
                }
            _picker.value =
                RecipePickerState(
                    purpose = purpose,
                    kind = kind,
                    mediaKind = mediaKind,
                    searchable = sourceKind?.searchable ?: false,
                    multiSelect = multiSelect,
                    replaceIndex = replaceIndex,
                    selected = selected,
                    remaining = if (purpose == PickerPurpose.SOURCES) PlaylistRecipe.MAX_SOURCES - current.sources.size else Int.MAX_VALUE,
                )
            loadOptions(null)
        }

        /** Searches the open picker's list on the server; called when the search text was entered */
        fun searchPicker(text: String) {
            val picker = _picker.value ?: return
            if (picker.search == text) return
            _picker.value = picker.copy(search = text)
            loadOptions(text)
        }

        private fun loadOptions(search: String?) {
            val picker = _picker.value ?: return
            pickerJob?.cancel()
            _picker.value = picker.copy(loading = true)
            pickerJob =
                viewModelScope.launch(WholphinDispatchers.IO) {
                    if (search != null) delay(SEARCH_DELAY_MS)
                    val options =
                        try {
                            backend.options(picker.kind, picker.mediaKind, search?.takeIf { it.isNotBlank() })
                        } catch (ex: CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            Timber.e(ex, "Could not list %s", picker.kind)
                            emptyList()
                        }
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    _picker.update { it?.takeIf { state -> state.search == picker.search && state.kind == picker.kind }
                        ?.copy(loading = false, options = options) ?: it }
                }
        }

        /** OK on an option: toggles it in a multi-select picker, otherwise takes it and closes the picker */
        fun pickOption(option: RecipeOption) {
            val picker = _picker.value ?: return
            if (picker.multiSelect) {
                if (picker.purpose == PickerPurpose.SOURCES) {
                    val source = toSource(picker.kind, picker.mediaKind, option) ?: return
                    if (_state.value.recipe.sources.any { RecipeEdits.sameSource(it, source) }) {
                        _picker.value = picker.copy(notice = context.getString(R.string.recipe_already_selected))
                        return
                    }
                }
                _picker.value = picker.toggled(option, context.getString(R.string.recipe_selection_full))
            } else {
                commitPicker(listOf(option))
            }
        }

        /** Takes the multi-select picker's choice */
        fun confirmPicker() {
            val picker = _picker.value ?: return
            if (picker.purpose == PickerPurpose.RATINGS || picker.purpose == PickerPurpose.FILLER_TAGS) {
                commitPicker(emptyList())
            } else {
                commitPicker(picker.selectedOptions.values.toList())
            }
        }

        fun closePicker() {
            pickerJob?.cancel()
            _picker.value = null
        }

        private fun commitPicker(chosen: List<RecipeOption>) {
            val picker = _picker.value ?: return
            when (picker.purpose) {
                PickerPurpose.SOURCES -> {
                    val sources = chosen.mapNotNull { toSource(picker.kind, picker.mediaKind, it) }
                    edit { RecipeEdits.addSources(it, sources) }
                }

                PickerPurpose.REPLACE_SOURCE -> {
                    val source = chosen.firstOrNull()?.let { toSource(picker.kind, picker.mediaKind, it) }
                    val index = picker.replaceIndex
                    if (source != null && index != null) edit { RecipeEdits.replaceSource(it, index, source) }
                }

                PickerPurpose.FILLER -> {
                    val source = chosen.firstOrNull()?.let { toSource(picker.kind, picker.mediaKind, it) }
                    if (source != null) {
                        edit { recipe ->
                            recipe.copy(filler = recipe.filler?.copy(source = source) ?: RecipeFiller(source = source))
                        }
                    }
                }

                PickerPurpose.RATINGS -> {
                    editFilters { it.copy(officialRatings = picker.selected.sorted()) }
                }

                PickerPurpose.FILLER_TAGS -> {
                    editFiller { it.copy(excludeTags = picker.selected.sorted()) }
                }
            }
            closePicker()
        }

        // Actions

        /** Saves; with [build] then starts the build. Leaves the page when done */
        fun save(build: Boolean) {
            val recipe = _state.value.recipe.copy(name = _state.value.recipe.name.trim())
            backend.validate(recipe)?.let { problem ->
                _state.update { it.copy(problem = problem) }
                return
            }
            _state.update { it.copy(busy = true, problem = null) }
            viewModelScope.launch(WholphinDispatchers.IO) {
                val problem =
                    try {
                        check(editorOwner != null && backend.ownerKey() == editorOwner)
                        backend.save(recipe, _state.value.saved)
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.e(ex, "Saving recipe failed")
                        context.getString(R.string.recipe_save_failed)
                    }
                if (problem != null) {
                    _state.update { it.copy(busy = false, problem = problem) }
                    return@launch
                }
                Timber.i("Recipe saved: %s", recipe.id)
                _state.update { it.copy(busy = false, recipe = recipe, initial = recipe, saved = recipe) }
                val notStarted = if (build) backend.rebuild(recipe.id, thenPlay = false) else null
                if (notStarted != null) {
                    showToast(context, notStarted)
                } else {
                    showToast(context, context.getString(R.string.recipe_saved, recipe.name))
                }
                withContext(WholphinDispatchers.Main) { navigationManager.goBack() }
            }
        }

        /** Removes the saved recipe; with [deletePlaylist] its playlist too. Leaves the page when done */
        fun delete(deletePlaylist: Boolean) {
            val saved = _state.value.saved ?: return
            _state.update { it.copy(busy = true, problem = null) }
            viewModelScope.launch(WholphinDispatchers.IO) {
                val problem =
                    try {
                        check(editorOwner != null && backend.ownerKey() == editorOwner)
                        backend.delete(saved.id, deletePlaylist, _state.value.targetName)
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.e(ex, "Deleting recipe failed")
                        context.getString(R.string.recipe_delete_failed)
                    }
                if (problem != null) {
                    _state.update { it.copy(busy = false, problem = problem) }
                    return@launch
                }
                Timber.i("Recipe deleted: %s (playlist too: %s)", saved.id, deletePlaylist)
                showToast(context, context.getString(R.string.recipe_deleted, saved.name))
                withContext(WholphinDispatchers.Main) {
                    navigationManager.goBack()
                    // The removed playlist's own page would show nothing
                    val top = navigationManager.backStack.lastOrNull()
                    if (deletePlaylist && top is Destination.MediaItem && top.itemId == saved.playlistId) {
                        navigationManager.goBack()
                    }
                }
            }
        }

        fun leave() = navigationManager.goBack()

        companion object {
            private const val PREVIEW_DELAY_MS = 600L
            private const val SEARCH_DELAY_MS = 400L

            /** The source an option of [kind] stands for; null for an id-based option without an id */
            fun toSource(
                kind: RecipeOptionKind,
                mediaKind: RecipeMediaKind,
                option: RecipeOption,
            ): RecipeSource? =
                when (kind) {
                    RecipeOptionKind.SHOWS -> option.id?.let { RecipeSource.Show(seriesId = it, label = option.name) }
                    RecipeOptionKind.COLLECTIONS -> option.id?.let { RecipeSource.Collection(collectionId = it, label = option.name) }
                    RecipeOptionKind.GENRES -> RecipeSource.Genre(genre = option.name, kind = mediaKind)
                    RecipeOptionKind.TAGS -> RecipeSource.Tag(tag = option.name, kind = mediaKind)
                    RecipeOptionKind.STUDIOS -> RecipeSource.Studio(studio = option.name, kind = mediaKind)
                    RecipeOptionKind.PEOPLE -> option.id?.let { RecipeSource.Person(personId = it, label = option.name) }
                    RecipeOptionKind.LIBRARIES -> option.id?.let { RecipeSource.Library(libraryId = it, label = option.name) }
                    RecipeOptionKind.OFFICIAL_RATINGS -> null
                }
        }
    }
