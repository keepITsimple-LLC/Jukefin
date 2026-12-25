// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.recipes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.services.recipes.PlaylistRecipe
import com.github.damontecres.wholphin.services.recipes.RecipeMediaKind
import com.github.damontecres.wholphin.services.recipes.RecipeOptionKind
import com.github.damontecres.wholphin.services.recipes.RecipeOrderMode
import com.github.damontecres.wholphin.services.recipes.RecipeSource
import com.github.damontecres.wholphin.ui.components.BasicDialog
import com.github.damontecres.wholphin.ui.components.ConfirmDialog
import com.github.damontecres.wholphin.ui.components.TextButton
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.preferences.ClickPreference
import com.github.damontecres.wholphin.ui.preferences.SwitchPreference
import com.github.damontecres.wholphin.ui.tryRequestFocus
import kotlinx.coroutines.delay

/** The dialogs the editor opens from its rows */
private sealed interface EditorDialog {
    data object Name : EditorDialog

    data object Length : EditorDialog

    data object FixedLength : EditorDialog

    data class SourceType(
        val purpose: PickerPurpose,
    ) : EditorDialog

    data class MediaKindChoice(
        val kind: RecipeSourceKind,
        val purpose: PickerPurpose,
    ) : EditorDialog

    data class SourceMenu(
        val index: Int,
    ) : EditorDialog

    data class SourceMediaKind(
        val index: Int,
    ) : EditorDialog

    data class Seasons(
        val index: Int,
    ) : EditorDialog

    data object YearFrom : EditorDialog

    data object YearTo : EditorDialog

    data object MinRating : EditorDialog

    data object MinRuntime : EditorDialog

    data object MaxRuntime : EditorDialog

    data object OrderMode : EditorDialog

    data class BlockMenu(
        val index: Int,
        val lead: Boolean = false,
    ) : EditorDialog

    data class BlockSource(
        val index: Int,
        val lead: Boolean = false,
    ) : EditorDialog

    data class BlockCount(
        val index: Int,
        val lead: Boolean = false,
    ) : EditorDialog

    data object AnchorSource : EditorDialog

    data object AnchorRun : EditorDialog

    data object FillerMenu : EditorDialog

    data object FillerPerGap : EditorDialog

    data object FillerNames : EditorDialog

    data object FillerWords : EditorDialog

    data object ConfirmDiscard : EditorDialog

    data object ConfirmDelete : EditorDialog
}

private val RATING_CHOICES = listOf(null, 5.0, 6.0, 6.5, 7.0, 7.5, 8.0, 8.5, 9.0)
private val RUNTIME_CHOICES = listOf(null, 5, 10, 15, 20, 30, 45, 60, 90, 120, 150, 180)
private val COUNT_CHOICES = (1..10).toList()

/**
 * Smart playlists: the recipe editor, a full page of settings-style rows (D-pad: Up/Down between rows, OK opens a
 * row's dialog, Back closes a dialog and returns to its row; Back on the page asks first when there are unsaved
 * changes).
 */
@Composable
fun RecipeEditorPage(
    destination: Destination.RecipeEditor,
    modifier: Modifier = Modifier,
    viewModel: RecipeEditorViewModel =
        hiltViewModel<RecipeEditorViewModel, RecipeEditorViewModel.Factory>(
            creationCallback = { it.create(destination) },
        ),
) {
    val state by viewModel.state.collectAsState()
    val picker by viewModel.picker.collectAsState()
    var dialog by remember { mutableStateOf<EditorDialog?>(null) }
    // The row that opened the current dialog gets the focus back when it closes
    var returnKey by rememberSaveable { mutableStateOf<String?>(null) }
    val requesters = remember { HashMap<String, FocusRequester>() }
    val requester: (String) -> FocusRequester = { key -> requesters.getOrPut(key) { FocusRequester() } }
    val listState = rememberLazyListState()
    val recipe = state.recipe

    // Remembers the row to return to; [next] null when the row opens a picker instead of a dialog
    fun open(
        key: String,
        next: EditorDialog?,
    ) {
        returnKey = key
        if (next != null) dialog = next
    }

    BackHandler(enabled = state.dirty && dialog == null && picker == null) {
        dialog = EditorDialog.ConfirmDiscard
    }

    LaunchedEffect(state.loading) {
        if (!state.loading) {
            val key = returnKey ?: KEY_NAME
            repeat(FOCUS_TRIES) {
                if (requester(key).tryRequestFocus()) return@LaunchedEffect
                delay(FOCUS_RETRY_MS)
            }
        }
    }
    val nothingOpen = dialog == null && picker == null
    LaunchedEffect(nothingOpen) {
        if (nothingOpen && !state.loading) {
            returnKey?.let { key ->
                repeat(FOCUS_TRIES) {
                    if (requester(key).tryRequestFocus()) return@LaunchedEffect
                    delay(FOCUS_RETRY_MS)
                }
                // The row is gone (for example a removed source): the list's own add row instead
                requester(fallbackKey(key)).tryRequestFocus()
            }
        }
    }

    val context = LocalContext.current
    val words = remember(context) { ResourceRecipeWords(context.resources) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
    ) {
        Text(
            text =
                stringResource(
                    if (state.saved != null) R.string.recipe_editor_title_edit else R.string.recipe_editor_title_new,
                ),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
        )
        if (state.readFailed) {
            Text(text = stringResource(R.string.recipe_fail_refresh))
            return@Column
        }
        if (state.smartCopy) Text(text = stringResource(R.string.recipe_copy_hint), textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 36.dp))
        state.targetName?.let { Text(text = stringResource(R.string.recipe_target_name, it)) }
        if (state.loading) {
            Text(
                text = stringResource(R.string.recipe_loading),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        Text(
            text = RecipeSummary.describe(recipe, words),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Text(
            text = countLine(state),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
        state.problem?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(16.dp),
            modifier =
                Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth(),
        ) {
            group(R.string.recipe_group_playlist)
            item(key = KEY_NAME) {
                ClickPreference(
                    title = stringResource(R.string.recipe_name),
                    summary = recipe.name.ifBlank { stringResource(R.string.recipe_name_missing) },
                    onClick = { open(KEY_NAME, EditorDialog.Name) },
                    modifier = Modifier.focusRequester(requester(KEY_NAME)),
                )
            }
            item(key = KEY_LENGTH) {
                ClickPreference(
                    title = stringResource(R.string.recipe_length),
                    summary = if (recipe.allMatching) allLabel(recipe) else stringResource(R.string.recipe_length_value, recipe.maxItems),
                    onClick = { open(KEY_LENGTH, EditorDialog.Length) },
                    modifier = Modifier.focusRequester(requester(KEY_LENGTH)),
                )
            }

            sourceRows(state, requester) { key, next -> open(key, next) }
            filterRows(recipe, viewModel, requester) { key, next -> open(key, next) }
            orderRows(recipe, viewModel, requester) { key, next -> open(key, next) }
            fillerRows(recipe, viewModel, requester) { key, next -> open(key, next) }

            group(R.string.recipe_group_actions)
            item(key = KEY_SAVE) {
                ClickPreference(
                    title = stringResource(R.string.recipe_save),
                    onClick = {
                        returnKey = KEY_SAVE
                        if (!state.busy) viewModel.save(build = false)
                    },
                    modifier = Modifier.focusRequester(requester(KEY_SAVE)),
                )
            }
            item(key = KEY_SAVE_BUILD) {
                ClickPreference(
                    title = stringResource(R.string.recipe_save_build),
                    onClick = {
                        returnKey = KEY_SAVE_BUILD
                        if (!state.busy) viewModel.save(build = true)
                    },
                    modifier = Modifier.focusRequester(requester(KEY_SAVE_BUILD)),
                )
            }
            if (state.saved != null) {
                item(key = KEY_DELETE) {
                    ClickPreference(
                        title = stringResource(R.string.recipe_delete),
                        onClick = { if (!state.busy) open(KEY_DELETE, EditorDialog.ConfirmDelete) },
                        modifier = Modifier.focusRequester(requester(KEY_DELETE)),
                    )
                }
            }
        }
    }

    picker?.let { current ->
        RecipeOptionsPickerDialog(
            title = pickerTitle(current.kind, current.purpose),
            picker = current,
            onSearch = viewModel::searchPicker,
            onPick = viewModel::pickOption,
            onConfirm = viewModel::confirmPicker,
            onDismiss = viewModel::closePicker,
        )
    }
    dialog?.let { current ->
        EditorDialogs(
            dialog = current,
            recipe = recipe,
            viewModel = viewModel,
            onOpen = { dialog = it },
            onClose = { dialog = null },
        )
    }
}

private fun LazyListScope.group(title: Int) {
    item(key = "group_$title") {
        Text(
            text = stringResource(title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 4.dp),
        )
    }
}

private fun LazyListScope.sourceRows(
    state: RecipeEditorState,
    requester: (String) -> FocusRequester,
    open: (String, EditorDialog?) -> Unit,
) {
    val recipe = state.recipe
    group(R.string.recipe_group_sources)
    recipe.sources.forEachIndexed { index, source ->
        val key = "$KEY_SOURCE$index"
        item(key = key) {
            val matches = state.preview?.perSource?.getOrNull(index)
            ClickPreference(
                title = source.label,
                summary = sourceSummary(source, matches, backToBack = recipe.order.noBackToBack),
                onClick = { open(key, EditorDialog.SourceMenu(index)) },
                modifier = Modifier.focusRequester(requester(key)),
            )
        }
    }
    if (recipe.sources.size < PlaylistRecipe.MAX_SOURCES) {
        item(key = KEY_ADD_SOURCE) {
            ClickPreference(
                title = stringResource(R.string.recipe_add_source),
                summary = stringResource(R.string.recipe_add_source_summary),
                onClick = { open(KEY_ADD_SOURCE, EditorDialog.SourceType(PickerPurpose.SOURCES)) },
                modifier = Modifier.focusRequester(requester(KEY_ADD_SOURCE)),
            )
        }
    }
}

private fun LazyListScope.filterRows(
    recipe: PlaylistRecipe,
    viewModel: RecipeEditorViewModel,
    requester: (String) -> FocusRequester,
    open: (String, EditorDialog?) -> Unit,
) {
    val filters = recipe.filters
    group(R.string.recipe_group_filters)
    item(key = "unwatched") {
        SwitchPreference(
            title = stringResource(R.string.recipe_unwatched_only),
            value = filters.unwatchedOnly,
            onClick = { viewModel.editFilters { it.copy(unwatchedOnly = !it.unwatchedOnly) } },
        )
    }
    if (!filters.unwatchedOnly) {
        item(key = "watched_after") {
            SwitchPreference(
                title = stringResource(R.string.recipe_watched_after),
                value = recipe.watchedAfterUnwatched,
                onClick = { viewModel.edit { it.copy(watchedAfterUnwatched = !it.watchedAfterUnwatched) } },
            )
        }
    }
    item(key = "year_from") {
        ClickPreference(
            title = stringResource(R.string.recipe_year_from),
            summary = filters.yearFrom?.toString() ?: stringResource(R.string.recipe_any),
            onClick = { open("year_from", EditorDialog.YearFrom) },
            modifier = Modifier.focusRequester(requester("year_from")),
        )
    }
    item(key = "year_to") {
        ClickPreference(
            title = stringResource(R.string.recipe_year_to),
            summary = filters.yearTo?.toString() ?: stringResource(R.string.recipe_any),
            onClick = { open("year_to", EditorDialog.YearTo) },
            modifier = Modifier.focusRequester(requester("year_to")),
        )
    }
    item(key = "ratings") {
        ClickPreference(
            title = stringResource(R.string.recipe_ratings),
            summary = filters.officialRatings.joinToString(", ").ifBlank { stringResource(R.string.recipe_any) },
            onClick = {
                open("ratings", null)
                viewModel.openPicker(PickerPurpose.RATINGS, RecipeOptionKind.OFFICIAL_RATINGS)
            },
            modifier = Modifier.focusRequester(requester("ratings")),
        )
    }
    item(key = "min_rating") {
        ClickPreference(
            title = stringResource(R.string.recipe_min_rating),
            summary = filters.minCommunityRating?.toString() ?: stringResource(R.string.recipe_any),
            onClick = { open("min_rating", EditorDialog.MinRating) },
            modifier = Modifier.focusRequester(requester("min_rating")),
        )
    }
    item(key = "favorites") {
        SwitchPreference(
            title = stringResource(R.string.recipe_favorites_only),
            value = filters.favoritesOnly,
            onClick = { viewModel.editFilters { it.copy(favoritesOnly = !it.favoritesOnly) } },
        )
    }
    item(key = "min_runtime") {
        ClickPreference(
            title = stringResource(R.string.recipe_min_runtime),
            summary = minutesText(filters.minRuntimeMinutes),
            onClick = { open("min_runtime", EditorDialog.MinRuntime) },
            modifier = Modifier.focusRequester(requester("min_runtime")),
        )
    }
    item(key = "max_runtime") {
        ClickPreference(
            title = stringResource(R.string.recipe_max_runtime),
            summary = minutesText(filters.maxRuntimeMinutes),
            onClick = { open("max_runtime", EditorDialog.MaxRuntime) },
            modifier = Modifier.focusRequester(requester("max_runtime")),
        )
    }
}

private fun LazyListScope.orderRows(
    recipe: PlaylistRecipe,
    viewModel: RecipeEditorViewModel,
    requester: (String) -> FocusRequester,
    open: (String, EditorDialog?) -> Unit,
) {
    val order = recipe.order
    group(R.string.recipe_group_order)
    item(key = "order_mode") {
        ClickPreference(
            title = stringResource(R.string.recipe_order) + ": " + stringResource(orderNameRes(order.mode)),
            summary = stringResource(orderExplanationRes(order.mode)),
            onClick = { open("order_mode", EditorDialog.OrderMode) },
            modifier = Modifier.focusRequester(requester("order_mode")),
        )
    }
    when (order.mode) {
        RecipeOrderMode.BLOCKS -> {
            // Opening blocks, played once before the cycle
            order.leadBlocks.forEachIndexed { index, block ->
                val key = "$KEY_LEAD$index"
                item(key = key) {
                    ClickPreference(
                        title = stringResource(R.string.recipe_lead_title, index + 1),
                        summary =
                            stringResource(
                                R.string.recipe_block_value,
                                block.count,
                                recipe.sources.getOrNull(block.sourceIndex)?.label ?: "?",
                            ),
                        onClick = { open(key, EditorDialog.BlockMenu(index, lead = true)) },
                        modifier = Modifier.focusRequester(requester(key)),
                    )
                }
            }
            if (recipe.sources.isNotEmpty()) {
                item(key = KEY_ADD_LEAD) {
                    ClickPreference(
                        title = stringResource(R.string.recipe_add_lead),
                        summary = stringResource(R.string.recipe_lead_explain),
                        onClick = { viewModel.edit { RecipeEdits.addLeadBlock(it) } },
                        modifier = Modifier.focusRequester(requester(KEY_ADD_LEAD)),
                    )
                }
            }
            order.blocks.forEachIndexed { index, block ->
                val key = "$KEY_BLOCK$index"
                item(key = key) {
                    ClickPreference(
                        title = stringResource(R.string.recipe_block_title, index + 1),
                        summary =
                            stringResource(
                                R.string.recipe_block_value,
                                block.count,
                                recipe.sources.getOrNull(block.sourceIndex)?.label ?: "?",
                            ),
                        onClick = { open(key, EditorDialog.BlockMenu(index)) },
                        modifier = Modifier.focusRequester(requester(key)),
                    )
                }
            }
            if (recipe.sources.isNotEmpty()) {
                item(key = KEY_ADD_BLOCK) {
                    ClickPreference(
                        title = stringResource(R.string.recipe_add_block),
                        onClick = {
                            viewModel.edit { RecipeEdits.addBlock(it) }
                        },
                        modifier = Modifier.focusRequester(requester(KEY_ADD_BLOCK)),
                    )
                }
            }
        }

        RecipeOrderMode.ANCHOR -> {
            item(key = "anchor_source") {
                ClickPreference(
                    title = stringResource(R.string.recipe_anchor_source),
                    summary = order.anchorSource?.let { recipe.sources.getOrNull(it)?.label } ?: stringResource(R.string.recipe_none),
                    onClick = { open("anchor_source", EditorDialog.AnchorSource) },
                    modifier = Modifier.focusRequester(requester("anchor_source")),
                )
            }
            item(key = "anchor_run") {
                ClickPreference(
                    title = stringResource(R.string.recipe_anchor_run),
                    summary = stringResource(R.string.recipe_anchor_run_value, order.anchorRun),
                    onClick = { open("anchor_run", EditorDialog.AnchorRun) },
                    modifier = Modifier.focusRequester(requester("anchor_run")),
                )
            }
        }

        RecipeOrderMode.SHUFFLE, RecipeOrderMode.EVEN_ROTATION -> {}
    }
    item(key = "no_back_to_back") {
        SwitchPreference(
            title = stringResource(R.string.recipe_no_back_to_back),
            value = order.noBackToBack,
            onClick = { viewModel.editOrder { it.copy(noBackToBack = !it.noBackToBack) } },
        )
    }
    item(key = "episodes_in_order") {
        SwitchPreference(
            title = stringResource(R.string.recipe_episodes_in_order),
            value = order.episodesInOrder,
            onClick = { viewModel.editOrder { it.copy(episodesInOrder = !it.episodesInOrder) } },
        )
    }
}

private fun LazyListScope.fillerRows(
    recipe: PlaylistRecipe,
    viewModel: RecipeEditorViewModel,
    requester: (String) -> FocusRequester,
    open: (String, EditorDialog?) -> Unit,
) {
    val filler = recipe.filler
    group(R.string.recipe_group_filler)
    item(key = KEY_FILLER) {
        ClickPreference(
            title = stringResource(R.string.recipe_filler),
            summary = filler?.let { sourceSummary(it.source, null, withLabel = true) } ?: stringResource(R.string.recipe_none),
            onClick = {
                open(KEY_FILLER, if (filler == null) EditorDialog.SourceType(PickerPurpose.FILLER) else EditorDialog.FillerMenu)
            },
            modifier = Modifier.focusRequester(requester(KEY_FILLER)),
        )
    }
    if (filler != null) {
        item(key = "filler_unwatched") {
            SwitchPreference(
                title = stringResource(R.string.recipe_filler_unwatched),
                summary = stringResource(R.string.recipe_filler_prefer_hint),
                value = filler.unwatchedOnly,
                onClick = { viewModel.editFiller { it.copy(unwatchedOnly = !it.unwatchedOnly) } },
            )
        }
        item(key = "filler_per_gap") {
            ClickPreference(
                title = stringResource(R.string.recipe_filler_per_gap),
                summary = filler.perGap.toString(),
                onClick = { open("filler_per_gap", EditorDialog.FillerPerGap) },
                modifier = Modifier.focusRequester(requester("filler_per_gap")),
            )
        }
        item(key = "filler_names") {
            ClickPreference(
                title = stringResource(R.string.recipe_filler_names),
                summary = filler.excludeNameContains.joinToString(", ").ifBlank { stringResource(R.string.recipe_none) },
                onClick = { open("filler_names", EditorDialog.FillerNames) },
                modifier = Modifier.focusRequester(requester("filler_names")),
            )
        }
        item(key = "filler_tags") {
            ClickPreference(
                title = stringResource(R.string.recipe_filler_tags),
                summary = filler.excludeTags.joinToString(", ").ifBlank { stringResource(R.string.recipe_none) },
                onClick = {
                    open("filler_tags", null)
                    viewModel.openPicker(PickerPurpose.FILLER_TAGS, RecipeOptionKind.TAGS)
                },
                modifier = Modifier.focusRequester(requester("filler_tags")),
            )
        }
        item(key = KEY_FILLER_WORDS) {
            ClickPreference(
                title =
                    stringResource(R.string.recipe_filler_words) + ": " +
                        filler.excludeWords.joinToString(", ").ifBlank { stringResource(R.string.recipe_none) },
                summary = stringResource(R.string.recipe_filler_words_explain),
                onClick = { open(KEY_FILLER_WORDS, EditorDialog.FillerWords) },
                modifier = Modifier.focusRequester(requester(KEY_FILLER_WORDS)),
            )
        }
        item(key = "filler_unique") {
            SwitchPreference(
                title = stringResource(R.string.recipe_filler_unique),
                value = filler.uniqueAcrossPlaylists,
                summary = stringResource(R.string.recipe_filler_unique_explain),
                onClick = { viewModel.edit { RecipeEdits.setFillerUnique(it, it.filler?.uniqueAcrossPlaylists != true) } },
            )
        }
    }
}

@Composable
private fun EditorDialogs(
    dialog: EditorDialog,
    recipe: PlaylistRecipe,
    viewModel: RecipeEditorViewModel,
    onOpen: (EditorDialog) -> Unit,
    onClose: () -> Unit,
) {
    val any = stringResource(R.string.recipe_any)
    when (dialog) {
        EditorDialog.Name -> {
            RecipeTextDialog(
                title = stringResource(R.string.recipe_name),
                value = recipe.name,
                onSave = { name ->
                    viewModel.edit { it.copy(name = name.trim()) }
                    onClose()
                },
                onDismiss = onClose,
            )
        }

        EditorDialog.Length -> {
            // Jukefin 2026-12-23. Opening or cancelling the number dialog never changes the mode.
            RecipeChoiceDialog(
                title = stringResource(R.string.recipe_length),
                choices = listOf(false, true),
                current = recipe.allMatching,
                label = { all -> if (all) allLabel(recipe) else stringResource(R.string.recipe_length_fixed) },
                supporting = { all ->
                    if (all) stringResource(R.string.recipe_length_all_hint) else stringResource(R.string.recipe_length_value, recipe.maxItems)
                },
                onChoose = { all ->
                    if (all) {
                        viewModel.edit { it.copy(allMatching = true) }
                        onClose()
                    } else {
                        onOpen(EditorDialog.FixedLength)
                    }
                },
                onDismiss = onClose,
            )
        }

        EditorDialog.FixedLength -> {
            // Any number from 1 to the maximum, typed (a list of steps could not give 12 or 37)
            RecipeTextDialog(
                title = stringResource(R.string.recipe_length_hint, PlaylistRecipe.MAX_MAX_ITEMS),
                value = recipe.maxItems.toString(),
                numbers = true,
                onSave = { text ->
                    text.trim().toIntOrNull()?.let { value ->
                        viewModel.edit { it.copy(maxItems = value.coerceIn(1, PlaylistRecipe.MAX_MAX_ITEMS), allMatching = false) }
                    }
                    onClose()
                },
                onDismiss = onClose,
            )
        }

        is EditorDialog.SourceType -> {
            RecipeChoiceDialog(
                title =
                    stringResource(
                        if (dialog.purpose == PickerPurpose.FILLER) R.string.recipe_choose_filler_type else R.string.recipe_choose_source_type,
                    ),
                choices = RecipeSourceKind.entries,
                current = null,
                label = { stringResource(sourceKindRes(it)) },
                onChoose = { kind ->
                    if (kind.hasMediaKind) {
                        onOpen(EditorDialog.MediaKindChoice(kind, dialog.purpose))
                    } else {
                        viewModel.openPicker(dialog.purpose, kind.optionKind)
                    }
                },
                onDismiss = onClose,
            )
        }

        is EditorDialog.MediaKindChoice -> {
            RecipeChoiceDialog(
                title = stringResource(R.string.recipe_choose_media_kind),
                choices = RecipeMediaKind.entries,
                current = null,
                label = { stringResource(mediaKindRes(it)) },
                onChoose = { mediaKind -> viewModel.openPicker(dialog.purpose, dialog.kind.optionKind, mediaKind) },
                onDismiss = onClose,
            )
        }

        is EditorDialog.SourceMenu -> {
            val source = recipe.sources.getOrNull(dialog.index)
            if (source == null) {
                LaunchedEffect(Unit) { onClose() }
                return
            }
            val index = dialog.index
            val entries = mutableListOf<RecipeMenuEntry>()
            entries +=
                RecipeMenuEntry(stringResource(R.string.recipe_source_change)) {
                    val kind = source.sourceKind
                    viewModel.openPicker(PickerPurpose.REPLACE_SOURCE, kind.optionKind, source.mediaKind ?: RecipeMediaKind.BOTH, index)
                }
            if (source.mediaKind != null) {
                entries += RecipeMenuEntry(stringResource(R.string.recipe_source_media_kind)) { onOpen(EditorDialog.SourceMediaKind(index)) }
            }
            if (source is RecipeSource.Show) {
                entries += RecipeMenuEntry(stringResource(R.string.recipe_source_seasons)) { onOpen(EditorDialog.Seasons(index)) }
                entries +=
                    RecipeMenuEntry(
                        stringResource(if (source.includeSpecials) R.string.recipe_source_specials_off else R.string.recipe_source_specials_on),
                    ) {
                        viewModel.edit { RecipeEdits.replaceSource(it, index, source.copy(includeSpecials = !source.includeSpecials, seasons = source.seasons.filterNot { season -> season == 0 })) }
                    }
                // Only meaningful while the order keeps sources apart
                if (recipe.order.noBackToBack) {
                    entries +=
                        RecipeMenuEntry(
                            label =
                                stringResource(R.string.recipe_source_back_to_back) + ": " +
                                    stringResource(if (source.allowBackToBack) R.string.recipe_on else R.string.recipe_off),
                            supporting = stringResource(R.string.recipe_source_back_to_back_explain),
                        ) {
                            viewModel.edit { RecipeEdits.setAllowBackToBack(it, index, !source.allowBackToBack) }
                        }
                }
            }
            if (index > 0) {
                entries += RecipeMenuEntry(stringResource(R.string.recipe_move_up)) { viewModel.edit { RecipeEdits.moveSource(it, index, index - 1) } }
            }
            if (index < recipe.sources.lastIndex) {
                entries +=
                    RecipeMenuEntry(stringResource(R.string.recipe_move_down)) { viewModel.edit { RecipeEdits.moveSource(it, index, index + 1) } }
            }
            entries += RecipeMenuEntry(stringResource(R.string.recipe_remove)) { viewModel.edit { RecipeEdits.removeSource(it, index) } }
            RecipeMenuDialog(title = source.label, entries = entries, onDismiss = onClose)
        }

        is EditorDialog.SourceMediaKind -> {
            val source = recipe.sources.getOrNull(dialog.index)
            RecipeChoiceDialog(
                title = stringResource(R.string.recipe_choose_media_kind),
                choices = RecipeMediaKind.entries,
                current = source?.mediaKind,
                label = { stringResource(mediaKindRes(it)) },
                onChoose = { mediaKind ->
                    if (source != null) viewModel.edit { RecipeEdits.replaceSource(it, dialog.index, source.withMediaKind(mediaKind)) }
                },
                onDismiss = onClose,
            )
        }

        is EditorDialog.Seasons -> {
            val source = recipe.sources.getOrNull(dialog.index) as? RecipeSource.Show
            // The show's seasons from the server as a multi-select; typed numbers when the list is empty
            val seasons by viewModel.seasons.collectAsState()
            LaunchedEffect(source?.seriesId) { source?.let { viewModel.loadSeasons(it.seriesId) } }
            val choices = source?.let { seasons[it.seriesId] }
            if (source != null && choices == null) {
                RecipeChoiceDialog(
                    title = stringResource(R.string.recipe_loading),
                    choices = emptyList<Int>(),
                    current = null,
                    label = { it.toString() },
                    onChoose = {},
                    onDismiss = onClose,
                )
                return
            }
            if (source != null && !choices.isNullOrEmpty()) {
                RecipeSeasonsDialog(
                    seasons = choices,
                    selected = RecipeEdits.selectedSeasons(source),
                    onDone = { selected ->
                        viewModel.edit { RecipeEdits.replaceSource(it, dialog.index, RecipeEdits.withSelectedSeasons(source, selected)) }
                        onClose()
                    },
                    onDismiss = onClose,
                )
                return
            }
            RecipeTextDialog(
                title = stringResource(R.string.recipe_source_seasons_hint),
                value = source?.seasons?.joinToString(", ") ?: "",
                onSave = { text ->
                    if (source != null) {
                        viewModel.edit { RecipeEdits.replaceSource(it, dialog.index, source.copy(seasons = RecipeEdits.parseSeasons(text))) }
                    }
                    onClose()
                },
                onDismiss = onClose,
            )
        }

        EditorDialog.YearFrom, EditorDialog.YearTo -> {
            val from = dialog == EditorDialog.YearFrom
            RecipeTextDialog(
                title = stringResource(R.string.recipe_year_hint),
                value = (if (from) recipe.filters.yearFrom else recipe.filters.yearTo)?.toString() ?: "",
                numbers = true,
                onSave = { text ->
                    val year = text.trim().toIntOrNull()?.takeIf { it in YEAR_RANGE }
                    viewModel.editFilters { if (from) it.copy(yearFrom = year) else it.copy(yearTo = year) }
                    onClose()
                },
                onDismiss = onClose,
            )
        }

        EditorDialog.MinRating -> {
            RecipeChoiceDialog(
                title = stringResource(R.string.recipe_min_rating),
                choices = RATING_CHOICES,
                current = recipe.filters.minCommunityRating,
                label = { it?.toString() ?: any },
                onChoose = { value -> viewModel.editFilters { it.copy(minCommunityRating = value) } },
                onDismiss = onClose,
            )
        }

        EditorDialog.MinRuntime, EditorDialog.MaxRuntime -> {
            val min = dialog == EditorDialog.MinRuntime
            RecipeChoiceDialog(
                title = stringResource(if (min) R.string.recipe_min_runtime else R.string.recipe_max_runtime),
                choices = RUNTIME_CHOICES,
                current = if (min) recipe.filters.minRuntimeMinutes else recipe.filters.maxRuntimeMinutes,
                label = { minutesText(it) },
                onChoose = { value ->
                    viewModel.editFilters { if (min) it.copy(minRuntimeMinutes = value) else it.copy(maxRuntimeMinutes = value) }
                },
                onDismiss = onClose,
            )
        }

        EditorDialog.OrderMode -> {
            RecipeChoiceDialog(
                title = stringResource(R.string.recipe_order),
                choices = RecipeOrderMode.entries,
                current = recipe.order.mode,
                label = { stringResource(orderNameRes(it)) },
                supporting = { stringResource(orderExplanationRes(it)) },
                onChoose = { mode -> viewModel.edit { RecipeEdits.setMode(it, mode) } },
                onDismiss = onClose,
            )
        }

        is EditorDialog.BlockMenu -> {
            val lead = dialog.lead
            val list = if (lead) recipe.order.leadBlocks else recipe.order.blocks
            val block = list.getOrNull(dialog.index)
            if (block == null) {
                LaunchedEffect(Unit) { onClose() }
                return
            }
            val index = dialog.index
            val entries = mutableListOf<RecipeMenuEntry>()
            entries +=
                RecipeMenuEntry(
                    stringResource(R.string.recipe_block_source) + ": " + (recipe.sources.getOrNull(block.sourceIndex)?.label ?: "?"),
                ) { onOpen(EditorDialog.BlockSource(index, lead)) }
            entries +=
                RecipeMenuEntry(stringResource(R.string.recipe_block_count) + ": " + block.count) { onOpen(EditorDialog.BlockCount(index, lead)) }
            val move: (PlaylistRecipe, Int, Int) -> PlaylistRecipe = if (lead) RecipeEdits::moveLeadBlock else RecipeEdits::moveBlock
            if (index > 0) {
                entries += RecipeMenuEntry(stringResource(R.string.recipe_move_up)) { viewModel.edit { move(it, index, index - 1) } }
            }
            if (index < list.lastIndex) {
                entries += RecipeMenuEntry(stringResource(R.string.recipe_move_down)) { viewModel.edit { move(it, index, index + 1) } }
            }
            entries +=
                RecipeMenuEntry(stringResource(R.string.recipe_remove)) {
                    viewModel.edit { if (lead) RecipeEdits.removeLeadBlock(it, index) else RecipeEdits.removeBlock(it, index) }
                }
            RecipeMenuDialog(
                title = stringResource(if (lead) R.string.recipe_lead_title else R.string.recipe_block_title, index + 1),
                entries = entries,
                onDismiss = onClose,
            )
        }

        is EditorDialog.BlockSource -> {
            RecipeChoiceDialog(
                title = stringResource(R.string.recipe_block_source),
                choices = recipe.sources.indices.toList(),
                current = (if (dialog.lead) recipe.order.leadBlocks else recipe.order.blocks).getOrNull(dialog.index)?.sourceIndex,
                label = { recipe.sources[it].label },
                onChoose = { sourceIndex ->
                    viewModel.edit {
                        if (dialog.lead) {
                            RecipeEdits.setLeadBlockSource(it, dialog.index, sourceIndex)
                        } else {
                            RecipeEdits.setBlockSource(it, dialog.index, sourceIndex)
                        }
                    }
                },
                onDismiss = onClose,
            )
        }

        is EditorDialog.BlockCount -> {
            RecipeChoiceDialog(
                title = stringResource(R.string.recipe_block_count),
                choices = COUNT_CHOICES,
                current = (if (dialog.lead) recipe.order.leadBlocks else recipe.order.blocks).getOrNull(dialog.index)?.count,
                label = { it.toString() },
                onChoose = { count ->
                    viewModel.edit {
                        if (dialog.lead) RecipeEdits.setLeadBlockCount(it, dialog.index, count) else RecipeEdits.setBlockCount(it, dialog.index, count)
                    }
                },
                onDismiss = onClose,
            )
        }

        EditorDialog.AnchorSource -> {
            RecipeChoiceDialog(
                title = stringResource(R.string.recipe_anchor_source),
                choices = recipe.sources.indices.toList(),
                current = recipe.order.anchorSource,
                label = { recipe.sources[it].label },
                onChoose = { sourceIndex -> viewModel.edit { RecipeEdits.setAnchorSource(it, sourceIndex) } },
                onDismiss = onClose,
            )
        }

        EditorDialog.AnchorRun -> {
            RecipeChoiceDialog(
                title = stringResource(R.string.recipe_anchor_run),
                choices = COUNT_CHOICES,
                current = recipe.order.anchorRun,
                label = { it.toString() },
                onChoose = { run -> viewModel.edit { RecipeEdits.setAnchorRun(it, run) } },
                onDismiss = onClose,
            )
        }

        EditorDialog.FillerMenu -> {
            RecipeMenuDialog(
                title = stringResource(R.string.recipe_filler),
                entries =
                    listOf(
                        RecipeMenuEntry(stringResource(R.string.recipe_filler_change)) {
                            onOpen(EditorDialog.SourceType(PickerPurpose.FILLER))
                        },
                        RecipeMenuEntry(stringResource(R.string.recipe_filler_remove)) {
                            viewModel.edit { it.copy(filler = null) }
                        },
                    ),
                onDismiss = onClose,
            )
        }

        EditorDialog.FillerPerGap -> {
            RecipeChoiceDialog(
                title = stringResource(R.string.recipe_filler_per_gap),
                choices = (1..PlaylistRecipe.MAX_FILLERS_PER_GAP).toList(),
                current = recipe.filler?.perGap,
                label = { it.toString() },
                onChoose = { value -> viewModel.editFiller { it.copy(perGap = value) } },
                onDismiss = onClose,
            )
        }

        EditorDialog.FillerNames -> {
            RecipeTextDialog(
                title = stringResource(R.string.recipe_filler_names_hint),
                value = recipe.filler?.excludeNameContains?.joinToString(", ") ?: "",
                onSave = { text ->
                    viewModel.editFiller { it.copy(excludeNameContains = RecipeEdits.parseList(text)) }
                    onClose()
                },
                onDismiss = onClose,
            )
        }

        EditorDialog.FillerWords -> {
            RecipeTextDialog(
                title = stringResource(R.string.recipe_filler_names_hint),
                value = recipe.filler?.excludeWords?.joinToString(", ") ?: "",
                onSave = { text ->
                    viewModel.edit { RecipeEdits.setFillerExcludeWords(it, text) }
                    onClose()
                },
                onDismiss = onClose,
            )
        }

        EditorDialog.ConfirmDiscard -> {
            ConfirmDialog(
                title = stringResource(R.string.recipe_discard_title),
                body = stringResource(R.string.recipe_discard_body),
                onCancel = onClose,
                onConfirm = {
                    onClose()
                    viewModel.leave()
                },
                elevation = 3.dp,
                confirmStringRes = R.string.recipe_discard,
            )
        }

        EditorDialog.ConfirmDelete -> {
            DeleteRecipeDialog(
                recipe = viewModel.state.value.let { state ->
                    (state.saved ?: recipe).copy(name = state.targetName ?: state.saved?.name ?: recipe.name)
                },
                onDelete = { withPlaylist ->
                    onClose()
                    viewModel.delete(withPlaylist)
                },
                onDismiss = onClose,
            )
        }
    }
}

/** Asks before deleting; offers to remove the playlist too when the recipe has one */
@Composable
private fun DeleteRecipeDialog(
    recipe: PlaylistRecipe,
    onDelete: (deletePlaylist: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val first = remember { FocusRequester() }
    BasicDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(),
        elevation = 3.dp,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                Modifier
                    .widthIn(max = 520.dp)
                    .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.recipe_delete_title, recipe.name),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.recipe_delete_body),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            TextButton(
                stringRes = R.string.cancel,
                onClick = onDismiss,
                modifier = Modifier.focusRequester(first),
            )
            TextButton(
                stringRes = R.string.recipe_delete_only,
                onClick = { onDelete(false) },
            )
            if (recipe.playlistId != null) {
                TextButton(
                    stringRes = R.string.recipe_delete_with_playlist,
                    onClick = { onDelete(true) },
                )
            }
        }
    }
    LaunchedEffect(Unit) {
        repeat(FOCUS_TRIES) {
            if (first.tryRequestFocus()) return@LaunchedEffect
            delay(FOCUS_RETRY_MS)
        }
    }
}

@Composable
private fun allLabel(recipe: PlaylistRecipe): String {
    val episodes = recipe.sources.all { it is RecipeSource.Show || it.mediaKind == RecipeMediaKind.SHOWS }
    return stringResource(if (episodes) R.string.recipe_length_all else R.string.recipe_length_all_media)
}

@Composable
private fun countLine(state: RecipeEditorState): String {
    val preview = state.preview
    return when {
        state.recipe.sources.isEmpty() -> stringResource(R.string.recipe_count_none)
        state.counting || preview == null -> stringResource(R.string.recipe_counting)
        preview.lengthProblem != null -> preview.lengthProblem
        else -> {
            val main = stringResource(R.string.recipe_count, preview.matched, preview.mainItems)
            val parts = mutableListOf(main)
            if (state.recipe.filler != null) {
                preview.totalEntries?.let { parts += stringResource(R.string.recipe_length_total, it) }
                parts += stringResource(R.string.recipe_count_fillers, preview.fillerPool)
            }
            parts += preview.warnings
            parts.joinToString(" · ")
        }
    }
}

@Composable
private fun sourceSummary(
    source: RecipeSource,
    matches: Int?,
    withLabel: Boolean = false,
    backToBack: Boolean = false,
): String {
    val parts = mutableListOf<String>()
    if (withLabel) parts += source.label
    parts += stringResource(sourceKindRes(source.sourceKind))
    source.mediaKind?.let { parts += stringResource(mediaKindRes(it)) }
    if (source is RecipeSource.Show) {
        parts +=
            if (source.seasons.isEmpty()) {
                stringResource(R.string.recipe_seasons_all)
            } else {
                stringResource(R.string.recipe_seasons_some, source.seasons.joinToString(", "))
            }
        if (source.includeSpecials) parts += stringResource(R.string.recipe_with_specials)
        if (backToBack && source.allowBackToBack) parts += stringResource(R.string.recipe_with_back_to_back)
    }
    matches?.let { parts += stringResource(R.string.recipe_source_matches, it) }
    return parts.joinToString(" · ")
}

@Composable
private fun minutesText(minutes: Int?): String =
    minutes?.let { stringResource(R.string.recipe_minutes, it) } ?: stringResource(R.string.recipe_any)

/** Where the focus goes when the row [key] no longer exists */
private fun fallbackKey(key: String): String =
    when {
        key.startsWith(KEY_SOURCE) -> KEY_ADD_SOURCE
        key.startsWith(KEY_BLOCK) -> KEY_ADD_BLOCK
        key.startsWith(KEY_LEAD) -> KEY_ADD_LEAD
        else -> KEY_NAME
    }

private const val KEY_NAME = "name"
private const val KEY_LENGTH = "length"
private const val KEY_SOURCE = "source_"
private const val KEY_ADD_SOURCE = "add_source"
private const val KEY_BLOCK = "block_"
private const val KEY_ADD_BLOCK = "add_block"
private const val KEY_LEAD = "lead_"
private const val KEY_ADD_LEAD = "add_lead"
private const val KEY_FILLER = "filler"
private const val KEY_FILLER_WORDS = "filler_words"
private const val KEY_SAVE = "save"
private const val KEY_SAVE_BUILD = "save_build"
private const val KEY_DELETE = "delete"
private val YEAR_RANGE = 1870..2200
