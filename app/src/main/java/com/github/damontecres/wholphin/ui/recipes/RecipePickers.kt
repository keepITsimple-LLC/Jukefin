// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.recipes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.services.recipes.RecipeOption
import com.github.damontecres.wholphin.services.recipes.RecipeOptionKind
import com.github.damontecres.wholphin.ui.FontAwesome
import com.github.damontecres.wholphin.ui.components.BasicDialog
import com.github.damontecres.wholphin.ui.components.DialogItem
import com.github.damontecres.wholphin.ui.components.DialogPopup
import com.github.damontecres.wholphin.ui.components.EditTextBox
import com.github.damontecres.wholphin.ui.components.TextButton
import com.github.damontecres.wholphin.ui.preferences.StringInput
import com.github.damontecres.wholphin.ui.preferences.StringInputDialog
import com.github.damontecres.wholphin.ui.tryRequestFocus
import kotlinx.coroutines.delay

/**
 * A list of choices in the app's standard dialog; OK takes one and closes it, Back closes it. [current] is shown
 * as selected.
 */
@Composable
fun <T> RecipeChoiceDialog(
    title: String,
    choices: List<T>,
    current: T?,
    label: @Composable (T) -> String,
    onChoose: (T) -> Unit,
    onDismiss: () -> Unit,
    supporting: (@Composable (T) -> String?)? = null,
) {
    val items =
        choices.map { choice ->
            val supportingContent: (@Composable () -> Unit)? =
                if (supporting == null) {
                    null
                } else {
                    { supporting(choice)?.let { Text(text = it) } }
                }
            DialogItem(
                headlineContent = { Text(text = label(choice)) },
                supportingContent = supportingContent,
                selected = choice == current,
                onClick = { onChoose(choice) },
            )
        }
    DialogPopup(
        showDialog = true,
        title = title,
        dialogItems = items,
        onDismissRequest = onDismiss,
        dismissOnClick = true,
        waitToLoad = false,
        elevation = 3.dp,
    )
}

/** Entries of a menu: a label, an optional one-line explanation under it, and what OK does */
data class RecipeMenuEntry(
    val label: String,
    val supporting: String? = null,
    val onClick: () -> Unit,
)

/** A small menu in the app's standard dialog; choosing an entry closes the menu first */
@Composable
fun RecipeMenuDialog(
    title: String,
    entries: List<RecipeMenuEntry>,
    onDismiss: () -> Unit,
) {
    val supporting: (@Composable (RecipeMenuEntry) -> String?)? =
        if (entries.any { it.supporting != null }) {
            { entry -> entry.supporting }
        } else {
            null
        }
    RecipeChoiceDialog(
        title = title,
        choices = entries,
        current = null,
        label = { it.label },
        onChoose = { it.onClick() },
        onDismiss = onDismiss,
        supporting = supporting,
    )
}

/** The app's text entry dialog for one line of text (the same as the settings use) */
@Composable
fun RecipeTextDialog(
    title: String,
    value: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    numbers: Boolean = false,
) {
    StringInputDialog(
        input =
            StringInput(
                title = title,
                value = value,
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = if (numbers) KeyboardType.Number else KeyboardType.Text,
                        imeAction = ImeAction.Done,
                    ),
                onSubmit = onSave,
            ),
        onSave = onSave,
        onDismissRequest = onDismiss,
    )
}

/**
 * Lists the options of [picker]: a search field for long lists, multi-select with a check mark where several can
 * be taken, and a sentence when there is nothing to list. Back (or Cancel) closes it without a change.
 */
@Composable
fun RecipeOptionsPickerDialog(
    title: String,
    picker: RecipePickerState,
    onSearch: (String) -> Unit,
    onPick: (RecipeOption) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    BasicDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        elevation = 3.dp,
    ) {
        val firstItemFocus = remember { FocusRequester() }
        val searchFocus = remember { FocusRequester() }
        val cancelFocus = remember { FocusRequester() }
        val confirmFocus = remember { FocusRequester() }
        var text by rememberSaveable { mutableStateOf(picker.search) }
        var initialFocusDone by remember { mutableStateOf(false) }
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier =
                Modifier
                    .width(560.dp)
                    .heightIn(max = 480.dp)
                    .padding(16.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (picker.multiSelect && picker.purpose == PickerPurpose.SOURCES) {
                Text(text = picker.notice ?: stringResource(R.string.recipe_selection_hint, picker.remaining - picker.selected.size))
            }
            if (picker.searchable) {
                // Like the app's search page: read-only until OK, so the D-pad can always leave the field
                var searchActive by remember { mutableStateOf(false) }
                val keyboardController = LocalSoftwareKeyboardController.current
                val focusManager = LocalFocusManager.current
                EditTextBox(
                    value = text,
                    onValueChange = { text = it },
                    readOnly = !searchActive,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions =
                        KeyboardActions(onSearch = {
                            onSearch(text)
                            keyboardController?.hide()
                        }),
                    placeholder = { Text(text = stringResource(R.string.recipe_picker_search)) },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .focusRequester(searchFocus)
                            .onFocusChanged { if (!it.isFocused) searchActive = false }
                            .onPreviewKeyEvent { event ->
                                when {
                                    event.type == KeyEventType.KeyUp && event.key in ACTIVATION_KEYS && !searchActive -> {
                                        searchActive = true
                                        keyboardController?.show()
                                        true
                                    }

                                    event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown -> {
                                        focusManager.moveFocus(FocusDirection.Down)
                                        true
                                    }

                                    else -> {
                                        false
                                    }
                                }
                            },
                )
                // Search once typing pauses
                LaunchedEffect(text) {
                    delay(SEARCH_PAUSE_MS)
                    onSearch(text)
                }
            }
            when {
                picker.loading -> {
                    Text(
                        text = stringResource(R.string.recipe_loading),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                picker.options.isEmpty() -> {
                    Text(
                        text =
                            if (picker.search.isNotBlank()) {
                                stringResource(R.string.recipe_picker_no_match, picker.search)
                            } else {
                                stringResource(emptyOptionsRes(picker.kind))
                            },
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                else -> {
                    LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                        itemsIndexed(picker.options, key = { index, option -> "$index:${option.id}:${option.name}" }) { index, option ->
                            val selected = picker.checked(option)
                            ListItem(
                                selected = selected,
                                onClick = { onPick(option) },
                                headlineContent = { Text(text = option.name) },
                                supportingContent = { option.detail?.let { Text(text = it) } },
                                trailingContent = {
                                    if (selected) Text(text = stringResource(R.string.fa_check), fontFamily = FontAwesome)
                                },
                                modifier = (if (index == 0) Modifier.focusRequester(firstItemFocus) else Modifier)
                                    .onPreviewKeyEvent { event ->
                                        picker.multiSelect && picker.selected.isNotEmpty() && event.type == KeyEventType.KeyDown &&
                                            event.key == Key.DirectionRight && confirmFocus.tryRequestFocus()
                                    },
                            )
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (picker.multiSelect) {
                    val count = picker.selected.size
                    val keepsNames = picker.purpose == PickerPurpose.RATINGS || picker.purpose == PickerPurpose.FILLER_TAGS
                    TextButton(
                        onClick = onConfirm,
                        modifier = Modifier.focusRequester(confirmFocus),
                        enabled = keepsNames || count > 0,
                    ) {
                        Text(
                            text =
                                if (keepsNames) {
                                    stringResource(R.string.recipe_picker_done)
                                } else {
                                    pluralStringResource(R.plurals.recipe_picker_add, count, count)
                                },
                        )
                    }
                }
                TextButton(
                    stringRes = R.string.cancel,
                    onClick = onDismiss,
                    modifier = Modifier.focusRequester(cancelFocus),
                )
            }
        }
        LaunchedEffect(picker.loading) {
            if (!picker.loading && !initialFocusDone) {
                initialFocusDone = true
                val target =
                    when {
                        picker.options.isNotEmpty() -> firstItemFocus
                        picker.searchable -> searchFocus
                        else -> cancelFocus
                    }
                repeat(FOCUS_TRIES) {
                    if (target.tryRequestFocus()) return@LaunchedEffect
                    delay(FOCUS_RETRY_MS)
                }
            }
        }
    }
}

/**
 * The seasons of a show to tick (0 = "Specials"); nothing ticked = all seasons. Done takes the choice, Back or
 * Cancel leave it unchanged.
 */
@Composable
fun RecipeSeasonsDialog(
    seasons: List<Int>,
    selected: Set<Int>,
    onDone: (Set<Int>) -> Unit,
    onDismiss: () -> Unit,
) {
    var ticked by remember { mutableStateOf(selected) }
    val firstFocus = remember { FocusRequester() }
    BasicDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        elevation = 3.dp,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier =
                Modifier
                    .width(480.dp)
                    .heightIn(max = 480.dp)
                    .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.recipe_source_seasons),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.recipe_seasons_explain),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                itemsIndexed(seasons, key = { _, season -> season }) { index, season ->
                    val on = season in ticked
                    ListItem(
                        selected = on,
                        onClick = { ticked = if (on) ticked - season else ticked + season },
                        headlineContent = {
                            Text(
                                text =
                                    if (season == 0) {
                                        stringResource(R.string.recipe_specials)
                                    } else {
                                        stringResource(R.string.recipe_season_number, season)
                                    },
                            )
                        },
                        trailingContent = {
                            if (on) Text(text = stringResource(R.string.fa_check), fontFamily = FontAwesome)
                        },
                        modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(stringRes = R.string.recipe_picker_done, onClick = { onDone(ticked) })
                TextButton(stringRes = R.string.cancel, onClick = onDismiss)
            }
        }
    }
    LaunchedEffect(Unit) {
        repeat(FOCUS_TRIES) {
            if (firstFocus.tryRequestFocus()) return@LaunchedEffect
            delay(FOCUS_RETRY_MS)
        }
    }
}

/** The title of the picker for [kind] */
@Composable
fun pickerTitle(
    kind: RecipeOptionKind,
    purpose: PickerPurpose,
): String =
    when (purpose) {
        PickerPurpose.RATINGS -> stringResource(R.string.recipe_ratings)
        PickerPurpose.FILLER_TAGS -> stringResource(R.string.recipe_filler_tags)
        PickerPurpose.FILLER -> stringResource(R.string.recipe_choose_filler_type)
        else ->
            RecipeSourceKind.entries
                .firstOrNull { it.optionKind == kind }
                ?.let { stringResource(sourceKindRes(it)) }
                ?: stringResource(R.string.recipe_choose_source_type)
    }

private const val SEARCH_PAUSE_MS = 700L
private val ACTIVATION_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)
internal const val FOCUS_TRIES = 8
internal const val FOCUS_RETRY_MS = 50L
