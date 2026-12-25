// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.recipes

import com.github.damontecres.wholphin.services.recipes.*
import java.util.UUID

enum class PickerPurpose { SOURCES, REPLACE_SOURCE, FILLER, RATINGS, FILLER_TAGS }

/**
 * An open picker of [RecipeOption]s
 *
 * @param selected names of the chosen options (names, since name-based options have no id)
 */
data class RecipePickerState(
    val purpose: PickerPurpose,
    val kind: RecipeOptionKind,
    val mediaKind: RecipeMediaKind,
    val searchable: Boolean,
    val multiSelect: Boolean,
    val replaceIndex: Int? = null,
    val search: String = "",
    val loading: Boolean = true,
    val options: List<RecipeOption> = emptyList(),
    val selected: Set<String> = emptySet(),
    val remaining: Int = Int.MAX_VALUE,
    val selectedOptions: Map<String, RecipeOption> = emptyMap(),
    val notice: String? = null,
) {
    private fun key(option: RecipeOption): String =
        if (purpose == PickerPurpose.SOURCES) option.id?.toString() ?: option.name else option.name

    fun checked(option: RecipeOption) = key(option) in selected

    fun toggled(option: RecipeOption, full: String): RecipePickerState {
        val k = key(option)
        return when {
            k in selected -> copy(selected = selected - k, selectedOptions = selectedOptions - k, notice = null)
            selected.size >= remaining -> copy(notice = full)
            else -> copy(selected = selected + k, selectedOptions = selectedOptions + (k to option), notice = null)
        }
    }
}

/** Conversions cannot implicitly claim or overwrite the original list. */
fun PlaylistRecipe.asSmartCopy(copyName: String): PlaylistRecipe =
    copy(id = UUID.randomUUID(), name = copyName, playlistId = null, lastBuiltAt = null)
