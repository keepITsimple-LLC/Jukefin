// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.nav.dune

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.ui.FontAwesome
import com.github.damontecres.wholphin.ui.setup.UserIconCardImage
import com.github.damontecres.wholphin.ui.tryRequestFocus

/*
 * Top navigation row of the DUNE look.
 *
 * Ported from DUNE (Sam42a/DUNE, GPL-2.0)
 * app/src/main/java/org/jellyfin/androidtv/ui/shared/toolbar/HomeToolbar.kt
 * Changes: tv-material Surface buttons (one focus target each), the labels come from Wholphin's
 * translated strings, entries follow Wholphin's drawer (now playing, discover) instead of DUNE's
 * live TV button. The random button is DUNE's (a dice; it opens a random movie).
 */

/** Red of DUNE's focused heart (res/drawable/ic_heart_red.xml) */
private val FocusedHeartColor = Color(0xFFCC3333)

private sealed interface DuneNavIcon {
    data class Drawable(
        @param:DrawableRes val res: Int,
    ) : DuneNavIcon

    data class Vector(
        val vector: ImageVector,
    ) : DuneNavIcon

    data class Glyph(
        @param:StringRes val res: Int,
    ) : DuneNavIcon
}

private data class DuneNavButtonSpec(
    @param:StringRes val label: Int,
    val icon: DuneNavIcon,
    val iconColor: Color,
    val focusedIconColor: Color = DuneNavStyle.focusedContentColor,
    val focusedMinWidth: Dp = DuneNavStyle.focusedMinWidth,
    val focusedCornerRadius: Dp = DuneNavStyle.focusedCornerRadius,
)

private fun DuneNavEntry.spec(): DuneNavButtonSpec =
    when (this) {
        DuneNavEntry.USER -> {
            // Drawn by DuneNavAvatar; only the label is used
            DuneNavButtonSpec(R.string.dune_nav_switch_user, DuneNavIcon.Drawable(R.drawable.dune_nav_home), DuneNavStyle.brightIconColor)
        }

        DuneNavEntry.SEARCH -> {
            DuneNavButtonSpec(
                label = R.string.search,
                icon = DuneNavIcon.Drawable(R.drawable.dune_nav_search),
                iconColor = DuneNavStyle.brightIconColor,
                focusedCornerRadius = DuneNavStyle.searchFocusedCornerRadius,
            )
        }

        DuneNavEntry.HOME -> {
            DuneNavButtonSpec(R.string.home, DuneNavIcon.Drawable(R.drawable.dune_nav_home), DuneNavStyle.brightIconColor)
        }

        DuneNavEntry.NOW_PLAYING -> {
            DuneNavButtonSpec(R.string.now_playing, DuneNavIcon.Vector(Icons.Default.PlayArrow), DuneNavStyle.dimIconColor)
        }

        DuneNavEntry.DISCOVER -> {
            DuneNavButtonSpec(R.string.discover, DuneNavIcon.Glyph(R.string.fa_magnifying_glass_plus), DuneNavStyle.dimIconColor)
        }

        DuneNavEntry.RANDOM -> {
            DuneNavButtonSpec(R.string.dune_nav_random, DuneNavIcon.Glyph(R.string.fa_dice), DuneNavStyle.dimIconColor)
        }

        DuneNavEntry.SETTINGS -> {
            DuneNavButtonSpec(R.string.settings, DuneNavIcon.Drawable(R.drawable.dune_nav_settings), DuneNavStyle.dimIconColor)
        }

        DuneNavEntry.FAVORITES -> {
            DuneNavButtonSpec(
                label = R.string.favorites,
                icon = DuneNavIcon.Drawable(R.drawable.dune_nav_favorites),
                iconColor = DuneNavStyle.dimIconColor,
                focusedIconColor = FocusedHeartColor,
                focusedMinWidth = DuneNavStyle.favoritesFocusedMinWidth,
            )
        }
    }

/**
 * The row of round icon buttons at the top centre of the DUNE home page.
 *
 * Focus:
 * - entering from below (Up) lands on the button that had focus last, Home at first
 * - left on the first button, right on the last one and up are blocked, so focus stays in the row
 * - down first asks [onDownKey] (which returns focus to where it was before Back moved it here);
 *   if that returns false, normal focus search moves down
 *
 * @param homeFocusRequester attached to the Home button
 */
@Composable
fun DuneTopNav(
    entries: List<DuneNavEntry>,
    user: JellyfinUser,
    userImageUrl: String?,
    onClick: (DuneNavEntry) -> Unit,
    homeFocusRequester: FocusRequester,
    onDownKey: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val requesters =
        remember(entries, homeFocusRequester) {
            entries.associateWith { if (it == DuneNavEntry.HOME) homeFocusRequester else FocusRequester() }
        }
    var lastFocused by rememberSaveable { mutableStateOf(DuneNavEntry.HOME) }
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        // Centre the row of unfocused buttons; a focused button grows to the right, as in DUNE
        val rowWidth = DuneNavStyle.buttonSize * entries.size + DuneNavStyle.buttonSpacing * (entries.size - 1)
        val start = ((maxWidth - rowWidth) / 2).coerceAtLeast(0.dp)
        Row(
            horizontalArrangement = Arrangement.spacedBy(DuneNavStyle.buttonSpacing),
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .padding(start = start, top = DuneNavStyle.rowTopPadding)
                    .height(DuneNavStyle.buttonSize)
                    .onPreviewKeyEvent { event ->
                        if (event.key == Key.DirectionDown && event.type == KeyEventType.KeyDown) {
                            onDownKey()
                        } else {
                            false
                        }
                    }.focusProperties {
                        onEnter = {
                            if (requestedFocusDirection == FocusDirection.Up) {
                                (requesters[lastFocused] ?: homeFocusRequester).tryRequestFocus("dune_nav_enter")
                            }
                        }
                        onExit = {
                            if (requestedFocusDirection == FocusDirection.Left ||
                                requestedFocusDirection == FocusDirection.Right ||
                                requestedFocusDirection == FocusDirection.Up
                            ) {
                                cancelFocusChange()
                            }
                        }
                    }.focusGroup(),
        ) {
            entries.forEach { entry ->
                val buttonModifier =
                    Modifier
                        .focusRequester(requesters.getValue(entry))
                        .onFocusChanged { if (it.isFocused) lastFocused = entry }
                if (entry == DuneNavEntry.USER) {
                    DuneNavAvatar(
                        user = user,
                        imageUrl = userImageUrl,
                        onClick = { onClick(entry) },
                        modifier = buttonModifier,
                    )
                } else {
                    DuneNavButton(
                        spec = entry.spec(),
                        onClick = { onClick(entry) },
                        modifier = buttonModifier,
                    )
                }
            }
        }
    }
}

@Composable
private fun DuneNavButton(
    spec: DuneNavButtonSpec,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val label = stringResource(spec.label)
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape =
            ClickableSurfaceDefaults.shape(
                shape = CircleShape,
                focusedShape = RoundedCornerShape(spec.focusedCornerRadius),
                pressedShape = RoundedCornerShape(spec.focusedCornerRadius),
            ),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = spec.iconColor,
                focusedContainerColor = DuneNavStyle.focusedContainerColor,
                focusedContentColor = DuneNavStyle.focusedContentColor,
                pressedContainerColor = DuneNavStyle.focusedContainerColor,
                pressedContentColor = DuneNavStyle.focusedContentColor,
            ),
        scale = ClickableSurfaceDefaults.scale(scale = 1f, focusedScale = 1f, pressedScale = 1f),
        glow = ClickableSurfaceDefaults.glow(Glow.None, Glow.None, Glow.None),
        modifier =
            modifier
                .semantics { contentDescription = label }
                .then(
                    if (focused) {
                        Modifier
                            .height(DuneNavStyle.focusedHeight)
                            .widthIn(min = spec.focusedMinWidth)
                    } else {
                        Modifier.size(DuneNavStyle.buttonSize)
                    },
                ),
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .align(Alignment.Center)
                    .fillMaxHeight()
                    .padding(horizontal = if (focused) DuneNavStyle.focusedHorizontalPadding else 0.dp),
        ) {
            DuneNavIconContent(
                icon = spec.icon,
                tint = if (focused) spec.focusedIconColor else spec.iconColor,
                size = if (focused) DuneNavStyle.focusedIconSize else DuneNavStyle.iconSize,
            )
            if (focused) {
                Spacer(Modifier.width(DuneNavStyle.labelSpacing))
                Text(
                    text = label,
                    color = DuneNavStyle.focusedContentColor,
                    fontSize = DuneNavStyle.labelFontSize,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun DuneNavIconContent(
    icon: DuneNavIcon,
    tint: Color,
    size: Dp,
) {
    when (icon) {
        is DuneNavIcon.Drawable -> {
            Icon(
                painter = painterResource(icon.res),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(size),
            )
        }

        is DuneNavIcon.Vector -> {
            Icon(
                imageVector = icon.vector,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(size),
            )
        }

        is DuneNavIcon.Glyph -> {
            val fontSize = with(LocalDensity.current) { (size * GLYPH_SCALE).toSp() }
            Text(
                text = stringResource(icon.res),
                fontFamily = FontAwesome,
                fontSize = fontSize,
                textAlign = TextAlign.Center,
                color = tint,
                maxLines = 1,
            )
        }
    }
}

/** Font Awesome glyphs fill more of their box than the vector icons */
private const val GLYPH_SCALE = 0.8f

/**
 * The user avatar button: a 32 dp circle with the user's picture (or initial), filled white 85 %
 * when focused. Opens the user list to switch users.
 */
@Composable
private fun DuneNavAvatar(
    user: JellyfinUser,
    imageUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(R.string.dune_nav_switch_user)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = DuneNavStyle.brightIconColor,
                focusedContainerColor = DuneNavStyle.focusedContainerColor,
                focusedContentColor = DuneNavStyle.focusedContentColor,
                pressedContainerColor = DuneNavStyle.focusedContainerColor,
                pressedContentColor = DuneNavStyle.focusedContentColor,
            ),
        scale = ClickableSurfaceDefaults.scale(scale = 1f, focusedScale = 1f, pressedScale = 1f),
        glow = ClickableSurfaceDefaults.glow(Glow.None, Glow.None, Glow.None),
        modifier =
            modifier
                .size(DuneNavStyle.buttonSize)
                .semantics { contentDescription = label },
    ) {
        UserIconCardImage(
            id = user.id,
            name = user.name,
            imageUrl = imageUrl,
            modifier =
                Modifier
                    .align(Alignment.Center)
                    .size(DuneNavStyle.avatarImageSize)
                    .clip(CircleShape),
        )
    }
}
