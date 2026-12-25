// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.components

import androidx.compose.runtime.compositionLocalOf
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.recipes.RecipeMenuActions

/**
 * The smart playlist entries of a playlist's context menu. Provided only by the Playlists library grid (as a
 * [RecipeMenuActions]); when null, context menus do not offer them.
 */
val LocalPlaylistRebuildAction = compositionLocalOf<((BaseItem) -> Unit)?> { null }

/**
 * Adds the smart playlist entries for [item] (Edit recipe, Rebuild playlist, Rebuild and play, Make smart playlist,
 * Rebuild all smart playlists) when [onRebuild] is the grid's [RecipeMenuActions]
 */
fun MutableList<DialogItem>.addRebuildPlaylistEntry(
    item: BaseItem,
    onRebuild: ((BaseItem) -> Unit)?,
) {
    // Fork (smart playlists): the entries are built in ui/recipes
    if (onRebuild is RecipeMenuActions) onRebuild.addEntries(this, item)
}
