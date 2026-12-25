// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.detail

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.github.damontecres.wholphin.data.model.CollectionFolderFilter
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.ui.components.CollectionFolderView
import com.github.damontecres.wholphin.ui.components.ViewOptionsSquare
import com.github.damontecres.wholphin.ui.data.PlaylistSortOptions
import com.github.damontecres.wholphin.ui.preferences.PreferencesViewModel
import com.github.damontecres.wholphin.ui.recipes.RecipeGridHost
import java.util.UUID

@Composable
fun CollectionFolderPlaylist(
    preferences: UserPreferences,
    itemId: UUID,
    recursive: Boolean,
    modifier: Modifier = Modifier,
    filter: CollectionFolderFilter = CollectionFolderFilter(),
    preferencesViewModel: PreferencesViewModel = hiltViewModel(),
) {
    var showHeader by rememberSaveable { mutableStateOf(true) }
    // Fork (smart playlists): "New smart playlist", recipe menu entries, build progress and reload (ui/recipes)
    RecipeGridHost(itemId, recursive, filter, ViewOptionsSquare, modifier) {
        CollectionFolderView(
            preferences = preferences,
            onClickItem = { _, item -> preferencesViewModel.navigationManager.navigateTo(item.destination()) },
            itemId = itemId,
            initialFilter = filter,
            showTitle = showHeader,
            recursive = recursive,
            sortOptions = PlaylistSortOptions,
            modifier = Modifier.fillMaxSize(),
            positionCallback = { columns, position ->
                showHeader = position < columns
            },
            defaultViewOptions = ViewOptionsSquare,
            playEnabled = false,
        )
    }
}
