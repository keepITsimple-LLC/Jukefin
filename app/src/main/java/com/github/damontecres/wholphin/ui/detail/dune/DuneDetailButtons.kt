// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.detail.dune

import androidx.annotation.StringRes
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.Trailer
import com.github.damontecres.wholphin.ui.FontAwesome
import com.github.damontecres.wholphin.ui.components.Button
import com.github.damontecres.wholphin.ui.components.ConfirmDeleteDialog
import com.github.damontecres.wholphin.ui.components.DeleteButton
import com.github.damontecres.wholphin.ui.components.DialogParams
import com.github.damontecres.wholphin.ui.components.DialogPopup
import com.github.damontecres.wholphin.ui.components.ExpandableFaButton
import com.github.damontecres.wholphin.ui.components.ExpandablePlayButton
import com.github.damontecres.wholphin.ui.components.ExpandablePlayButtons
import com.github.damontecres.wholphin.ui.components.TrailerButton
import com.github.damontecres.wholphin.ui.components.TrailerDialog
import com.github.damontecres.wholphin.ui.components.chooseVersionParams
import com.github.damontecres.wholphin.ui.data.ChooseVersionParams
import com.github.damontecres.wholphin.ui.ifElse
import com.github.damontecres.wholphin.ui.theme.isDuneTheme
import com.github.damontecres.wholphin.ui.tryRequestFocus
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import kotlin.time.Duration

/**
 * Values of DUNE's detail page action buttons.
 *
 * Source: DUNE (Sam42a/DUNE, GPL-2.0) ui/shared/buttons/DetailButton.kt and the 12 dp margin in
 * MyDetailsOverviewRowPresenter.bindButtons.
 */
object DuneButtonStyle {
    val shape = RoundedCornerShape(14.dp)
    val horizontalPadding = 8.dp
    val verticalPadding = 9.dp
    val contentHeight = 16.dp
    val iconSize = 14.dp
    val labelSize = 11.sp
    val iconTextGap = 4.dp
    val spacing = 12.dp
    val container = Color.White.copy(alpha = 0.12f)
    val content = Color.White.copy(alpha = 0.85f)
    val focusedContainer = Color.White
    val focusedContent = Color.Black
    val favoriteActive = Color(0xFFFF0000).copy(alpha = 0.4f)
    val watchedActive = Color(0xFF00FF00).copy(alpha = 0.2f)
}

/**
 * A DUNE pill button: icon and label side by side, translucent white, white with black content
 * when focused. [activeColor] replaces the container color when the action is "on" (favourite set,
 * watched).
 */
@Composable
fun DunePillButton(
    label: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color? = null,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val container = activeColor ?: DuneButtonStyle.container
    val content = if (activeColor != null) Color.White else DuneButtonStyle.content
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
        shape = ClickableSurfaceDefaults.shape(shape = DuneButtonStyle.shape),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = container,
                contentColor = content,
                focusedContainerColor = DuneButtonStyle.focusedContainer,
                focusedContentColor = DuneButtonStyle.focusedContent,
                pressedContainerColor = DuneButtonStyle.focusedContainer,
                pressedContentColor = DuneButtonStyle.focusedContent,
                disabledContainerColor = DuneButtonStyle.container.copy(alpha = 0.06f),
                disabledContentColor = DuneButtonStyle.content.copy(alpha = 0.4f),
            ),
        contentPadding =
            PaddingValues(
                horizontal = DuneButtonStyle.horizontalPadding,
                vertical = DuneButtonStyle.verticalPadding,
            ),
        contentHeight = DuneButtonStyle.contentHeight,
        interactionSource = interactionSource,
    ) {
        icon.invoke()
        Spacer(Modifier.width(DuneButtonStyle.iconTextGap))
        Text(
            text = label,
            fontSize = DuneButtonStyle.labelSize,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            color = LocalContentColor.current,
        )
    }
}

@Composable
private fun DuneVectorIcon(
    icon: ImageVector,
    mirror: Boolean = false,
) = Icon(
    imageVector = icon,
    contentDescription = null,
    tint = LocalContentColor.current,
    modifier =
        Modifier
            .size(DuneButtonStyle.iconSize)
            .ifElse(mirror, Modifier.graphicsLayer { scaleX = -1f }),
)

@Composable
private fun DuneFaIcon(
    @StringRes iconStringRes: Int,
    color: Color = Color.Unspecified,
) = Text(
    text = stringResource(iconStringRes),
    fontFamily = FontAwesome,
    fontSize = 11.sp,
    textAlign = TextAlign.Center,
    color = if (color == Color.Unspecified) LocalContentColor.current else color,
    modifier = Modifier.width(DuneButtonStyle.iconSize),
)

/**
 * The detail page's row of play/action buttons: DUNE pills with the DUNE theme, otherwise the stock
 * [ExpandablePlayButtons] with the same arguments.
 */
@Composable
fun DetailPlayButtons(
    title: String,
    resumePosition: Duration,
    watched: Boolean,
    favorite: Boolean,
    canDelete: Boolean,
    trailers: List<Trailer>?,
    playOnClick: (position: Duration) -> Unit,
    watchOnClick: () -> Unit,
    favoriteOnClick: () -> Unit,
    moreOnClick: () -> Unit,
    trailerOnClick: (Trailer) -> Unit,
    onConfirmDelete: () -> Unit,
    chooseVersionParams: ChooseVersionParams?,
    buttonOnFocusChanged: (FocusState) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!isDuneTheme()) {
        ExpandablePlayButtons(
            title = title,
            resumePosition = resumePosition,
            watched = watched,
            favorite = favorite,
            canDelete = canDelete,
            trailers = trailers,
            playOnClick = playOnClick,
            watchOnClick = watchOnClick,
            favoriteOnClick = favoriteOnClick,
            moreOnClick = moreOnClick,
            trailerOnClick = trailerOnClick,
            onConfirmDelete = onConfirmDelete,
            chooseVersionParams = chooseVersionParams,
            buttonOnFocusChanged = buttonOnFocusChanged,
            modifier = modifier,
        )
        return
    }
    val resources = LocalResources.current
    val firstFocus = remember { FocusRequester() }
    val restartInteractionSource = remember { MutableInteractionSource() }
    val restartButtonFocused by restartInteractionSource.collectIsFocusedAsState()
    LaunchedEffect(resumePosition) {
        // Move focus back to Play if the focused Restart button is about to disappear
        if (restartButtonFocused && resumePosition == Duration.ZERO) {
            firstFocus.tryRequestFocus()
        }
    }
    var chooseVersion by remember { mutableStateOf<DialogParams?>(null) }
    var showTrailers by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }

    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(DuneButtonStyle.spacing),
        contentPadding = PaddingValues(8.dp),
        modifier =
            modifier
                .focusGroup()
                .focusRestorer(firstFocus),
    ) {
        item("play") {
            DunePillButton(
                label = stringResource(if (resumePosition > Duration.ZERO) R.string.resume else R.string.play),
                icon = { DuneVectorIcon(Icons.Default.PlayArrow) },
                onClick = { playOnClick.invoke(resumePosition) },
                modifier =
                    Modifier
                        .onFocusChanged(buttonOnFocusChanged)
                        .focusRequester(firstFocus),
            )
        }
        if (resumePosition > Duration.ZERO) {
            item("restart") {
                DunePillButton(
                    label = stringResource(R.string.restart),
                    icon = { DuneVectorIcon(Icons.Default.Refresh, mirror = true) },
                    onClick = { playOnClick.invoke(Duration.ZERO) },
                    interactionSource = restartInteractionSource,
                    modifier = Modifier.onFocusChanged(buttonOnFocusChanged),
                )
            }
        }
        if (chooseVersionParams != null && chooseVersionParams.mediaSources.size > 1) {
            item("version") {
                DunePillButton(
                    label = stringResource(R.string.version),
                    icon = { DuneFaIcon(R.string.fa_file_video) },
                    onClick = {
                        chooseVersion =
                            chooseVersionParams(
                                resources,
                                chooseVersionParams.mediaSources,
                                chooseVersionParams.chosenStreams
                                    ?.source
                                    ?.id
                                    ?.toUUIDOrNull(),
                            ) { idx ->
                                chooseVersionParams.onChooseVersion.invoke(chooseVersionParams.mediaSources[idx])
                            }
                    },
                    modifier = Modifier.onFocusChanged(buttonOnFocusChanged),
                )
            }
        }
        item("watched") {
            DuneWatchedButton(watched, watchOnClick, Modifier.onFocusChanged(buttonOnFocusChanged))
        }
        item("favorite") {
            DuneFavoriteButton(favorite, favoriteOnClick, Modifier.onFocusChanged(buttonOnFocusChanged))
        }
        if (trailers != null) {
            item("trailers") {
                DunePillButton(
                    label = stringResource(trailerLabel(trailers)),
                    icon = { DuneFaIcon(R.string.fa_film) },
                    enabled = trailers.isNotEmpty(),
                    onClick = {
                        if (trailers.size == 1) trailerOnClick.invoke(trailers.first()) else showTrailers = true
                    },
                    modifier = Modifier.onFocusChanged(buttonOnFocusChanged),
                )
            }
        }
        if (canDelete) {
            item("delete") {
                DunePillButton(
                    label = stringResource(R.string.delete),
                    icon = { DuneVectorIcon(Icons.Default.Delete) },
                    onClick = { showDelete = true },
                    modifier = Modifier.onFocusChanged(buttonOnFocusChanged),
                )
            }
        }
        item("more") {
            DunePillButton(
                label = stringResource(R.string.more),
                icon = { DuneVectorIcon(Icons.Default.MoreVert) },
                onClick = moreOnClick,
                modifier = Modifier.onFocusChanged(buttonOnFocusChanged),
            )
        }
    }
    chooseVersion?.let { params ->
        DialogPopup(
            showDialog = true,
            title = params.title,
            dialogItems = params.items,
            onDismissRequest = { chooseVersion = null },
            dismissOnClick = true,
            waitToLoad = params.fromLongClick,
        )
    }
    if (showTrailers && trailers != null) {
        TrailerDialog(
            onDismissRequest = { showTrailers = false },
            trailers = trailers,
            onClick = trailerOnClick,
        )
    }
    if (showDelete) {
        ConfirmDeleteDialog(
            itemTitle = title,
            onCancel = { showDelete = false },
            onConfirm = {
                onConfirmDelete.invoke()
                showDelete = false
            },
        )
    }
}

@StringRes
private fun trailerLabel(trailers: List<Trailer>): Int =
    when {
        trailers.isEmpty() -> R.string.no_trailers
        trailers.size == 1 -> R.string.play_trailer
        else -> R.string.trailers_title
    }

@Composable
private fun DuneWatchedButton(
    watched: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) = DunePillButton(
    label = stringResource(if (watched) R.string.mark_unwatched else R.string.mark_watched),
    icon = { DuneFaIcon(if (watched) R.string.fa_eye else R.string.fa_eye_slash) },
    activeColor = if (watched) DuneButtonStyle.watchedActive else null,
    onClick = onClick,
    modifier = modifier,
)

@Composable
private fun DuneFavoriteButton(
    favorite: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) = DunePillButton(
    label = stringResource(if (favorite) R.string.remove_favorite else R.string.add_favorite),
    icon = { DuneFaIcon(R.string.fa_heart) },
    activeColor = if (favorite) DuneButtonStyle.favoriteActive else null,
    onClick = onClick,
    modifier = modifier,
)

/**
 * Single play-type button for pages that lay out their own button row (series page): a DUNE pill
 * with the DUNE theme, otherwise the stock [ExpandablePlayButton].
 */
@Composable
fun DetailPlayButton(
    @StringRes title: Int,
    resume: Duration,
    icon: ImageVector,
    onClick: (position: Duration) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (isDuneTheme()) {
        DunePillButton(
            label = stringResource(title),
            icon = { DuneVectorIcon(icon) },
            onClick = { onClick.invoke(resume) },
            modifier = modifier,
        )
    } else {
        ExpandablePlayButton(
            title = title,
            resume = resume,
            icon = icon,
            onClick = onClick,
            modifier = modifier,
        )
    }
}

/**
 * Single Font Awesome button: a DUNE pill with the DUNE theme, otherwise the stock
 * [ExpandableFaButton]. With DUNE, a specified [iconColor] (favourite set) is shown as DUNE's
 * "active" container color instead.
 */
@Composable
fun DetailFaButton(
    @StringRes title: Int,
    @StringRes iconStringRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconColor: Color = Color.Unspecified,
) {
    if (isDuneTheme()) {
        DunePillButton(
            label = stringResource(title),
            icon = { DuneFaIcon(iconStringRes) },
            activeColor = faActiveColor(iconStringRes, iconColor),
            onClick = onClick,
            modifier = modifier,
        )
    } else {
        ExpandableFaButton(
            title = title,
            iconStringRes = iconStringRes,
            onClick = onClick,
            iconColor = iconColor,
            modifier = modifier,
        )
    }
}

/**
 * DUNE "active" container for a Font Awesome button of the stock call sites: the open eye means
 * "watched", a coloured heart means "favourite".
 */
private fun faActiveColor(
    @StringRes iconStringRes: Int,
    iconColor: Color,
): Color? =
    when {
        iconStringRes == R.string.fa_eye -> DuneButtonStyle.watchedActive
        iconStringRes == R.string.fa_heart && iconColor != Color.Unspecified -> DuneButtonStyle.favoriteActive
        else -> null
    }

/** Trailer button: DUNE pill or the stock [TrailerButton] */
@Composable
fun DetailTrailerButton(
    trailers: List<Trailer>,
    trailerOnClick: (Trailer) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!isDuneTheme()) {
        TrailerButton(trailers = trailers, trailerOnClick = trailerOnClick, modifier = modifier)
        return
    }
    var showDialog by remember { mutableStateOf(false) }
    DunePillButton(
        label = stringResource(trailerLabel(trailers)),
        icon = { DuneFaIcon(R.string.fa_film) },
        enabled = trailers.isNotEmpty(),
        onClick = {
            if (trailers.size == 1) trailerOnClick.invoke(trailers.first()) else showDialog = true
        },
        modifier = modifier,
    )
    if (showDialog) {
        TrailerDialog(
            onDismissRequest = { showDialog = false },
            trailers = trailers,
            onClick = trailerOnClick,
        )
    }
}

/** Delete button: DUNE pill or the stock [DeleteButton], both with the confirmation dialog */
@Composable
fun DetailDeleteButton(
    onConfirmDelete: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
) {
    if (!isDuneTheme()) {
        DeleteButton(onConfirmDelete = onConfirmDelete, title = title, modifier = modifier)
        return
    }
    var showDialog by remember { mutableStateOf(false) }
    DunePillButton(
        label = stringResource(R.string.delete),
        icon = { DuneVectorIcon(Icons.Default.Delete) },
        onClick = { showDialog = true },
        modifier = modifier,
    )
    if (showDialog) {
        ConfirmDeleteDialog(
            itemTitle = title,
            onCancel = { showDialog = false },
            onConfirm = {
                onConfirmDelete.invoke()
                showDialog = false
            },
        )
    }
}
