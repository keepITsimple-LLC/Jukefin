// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.main.dune

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text

/**
 * One button of the row under the carousel
 *
 * @param key stable key of the button
 * @param label text of the button
 * @param showPlayIcon draw a play icon before the text (the resume playlist button)
 */
@Immutable
data class DunePillEntry(
    val key: String,
    val label: String,
    val showPlayIcon: Boolean = false,
)

/**
 * One text button per library, as DUNE shows its libraries under the carousel
 * (DUNE HomeFragmentViewsRow.kt ButtonViewPresenter, the default "extra small" media folder style),
 * optionally led by the resume playlist button in the same style with a play icon.
 *
 * Unfocused buttons are transparent; the focused one is filled with [DuneHomeStyle.pillFocusedColor].
 */
@Composable
fun DuneLibraryPills(
    entries: List<DunePillEntry>,
    focusRequesters: List<FocusRequester>,
    onClick: (DunePillEntry) -> Unit,
    onFocusIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val shape = RoundedCornerShape(DuneHomeStyle.pillCornerRadius)
    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(DuneHomeStyle.pillSpacing),
        contentPadding = PaddingValues(horizontal = DuneHomeStyle.pillRowStartPadding),
        modifier = modifier.fillMaxWidth(),
    ) {
        itemsIndexed(entries, key = { _, entry -> entry.key }) { index, entry ->
            Surface(
                onClick = { onClick(entry) },
                shape = ClickableSurfaceDefaults.shape(shape),
                colors =
                    ClickableSurfaceDefaults.colors(
                        containerColor = Color.Transparent,
                        contentColor = DuneHomeStyle.pillTextColor,
                        focusedContainerColor = DuneHomeStyle.pillFocusedColor,
                        focusedContentColor = DuneHomeStyle.pillTextColor,
                        pressedContainerColor = DuneHomeStyle.pillFocusedColor,
                        pressedContentColor = DuneHomeStyle.pillTextColor,
                    ),
                scale = ClickableSurfaceDefaults.scale(scale = 1f, focusedScale = 1f, pressedScale = 1f),
                glow = ClickableSurfaceDefaults.glow(Glow.None, Glow.None, Glow.None),
                modifier =
                    Modifier
                        .onFocusChanged { if (it.isFocused) onFocusIndex(index) }
                        .let { mod ->
                            focusRequesters.getOrNull(index)?.let { mod.focusRequester(it) } ?: mod
                        },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier.padding(
                            horizontal = DuneHomeStyle.pillPaddingHorizontal,
                            vertical = DuneHomeStyle.pillPaddingVertical,
                        ),
                ) {
                    if (entry.showPlayIcon) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            tint = DuneHomeStyle.pillTextColor,
                            modifier = Modifier.size(DuneHomeStyle.resumeIconSize),
                        )
                        Spacer(Modifier.width(DuneHomeStyle.resumeIconSpacing))
                    }
                    Text(
                        text = entry.label,
                        style =
                            MaterialTheme.typography.titleMedium.copy(
                                fontSize = DuneHomeStyle.pillFontSize,
                                fontWeight = FontWeight.Bold,
                            ),
                        color = DuneHomeStyle.pillTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
