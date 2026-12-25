// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.recipes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.services.recipes.RecipeBuildState
import com.github.damontecres.wholphin.ui.components.BasicDialog
import com.github.damontecres.wholphin.ui.components.TextButton
import com.github.damontecres.wholphin.ui.tryRequestFocus

/** Keep actions and counts outside the scrolling results. Errors first; never retry a successful list. */
@Composable
fun RecipeAllDoneDialog(
    result: RecipeBuildState.AllDone,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val close = remember { FocusRequester() }
    BasicDialog(onDismissRequest = onDismiss, properties = DialogProperties(), elevation = 3.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.widthIn(max = 560.dp).padding(16.dp)) {
            Text(stringResource(R.string.recipe_all_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.recipe_all_counts, result.built.size, result.skipped.size))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(stringRes = R.string.recipe_all_close, onClick = onDismiss, modifier = Modifier.focusRequester(close))
                if (result.skipped.isNotEmpty()) {
                    TextButton(stringRes = R.string.recipe_retry_failed, onClick = onRetry)
                }
            }
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 308.dp)) {
                items(result.skipped) { (name, reason) ->
                    ListItem(selected = false, onClick = {},
                        headlineContent = { Text(stringResource(R.string.recipe_all_skipped) + ": " + name) },
                        supportingContent = { Text(reason) })
                }
                items(result.built) { name ->
                    ListItem(selected = false, onClick = {},
                        headlineContent = { Text(stringResource(R.string.recipe_all_built) + ": " + name) })
                }
            }
        }
    }
    LaunchedEffect(Unit) { close.tryRequestFocus() }
}
