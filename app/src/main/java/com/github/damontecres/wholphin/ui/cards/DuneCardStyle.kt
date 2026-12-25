// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.cards

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardBorder
import androidx.tv.material3.CardColors
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.CardGlow
import androidx.tv.material3.CardScale
import androidx.tv.material3.CardShape
import androidx.tv.material3.MaterialTheme
import com.github.damontecres.wholphin.ui.theme.colors.DuneColors
import com.github.damontecres.wholphin.ui.theme.isDuneTheme

/**
 * Card values for the DUNE theme.
 *
 * Source: DUNE (Sam42a/DUNE, GPL-2.0) LegacyImageCardView.java, res/drawable/card_focused_border.xml,
 * res/values/dimens.xml, res/values/styles.xml and CardPresenter.java.
 */
object DuneCardStyle {
    /** Cards do not zoom on focus (LegacyImageCardView focusScale = 1.0) */
    const val FOCUSED_SCALE = 1f

    /** Library grid cards zoom to 108 % (leanback ZOOM_FACTOR_LARGE overridden in dimens.xml) */
    const val GRID_FOCUSED_SCALE = 1.08f

    /** Square corners (card_corner_radius = -1dp, so no rounding) */
    val shape: Shape = RectangleShape

    /** Width of the black stroke, drawn first (card_focused_border.xml, first layer) */
    val focusOutlineWidth = 3.dp

    /** Color of the black stroke (card_focused_border.xml, first layer) */
    val focusOutlineColor = Color.Black

    /** Width of the focus color stroke, drawn on top of the black stroke (second layer) */
    val focusRingWidth = 2.dp

    /**
     * Distance of the focus color stroke from the card edge.
     *
     * In DUNE both layers of card_focused_border.xml start at the edge of the image, so the focus
     * color covers the outer 2 dp of the 3 dp black stroke and 1 dp of black stays visible inside
     * it. Set this to [focusOutlineWidth] to draw the focus color fully inside the black stroke.
     */
    val focusRingInset = 0.dp

    /** Person cards are portrait 7:9 (CardPresenter.java, ImageHelper.ASPECT_RATIO_7_9) */
    const val PERSON_ASPECT_RATIO = 7f / 9f

    /** Row header text size (styles.xml Widget.Jellyfin.Row.Header) */
    val rowTitleFontSize = 16.sp
    val rowTitleLineHeight = 20.sp

    /** Space between a row title and its cards, in addition to the row's 8 dp content padding */
    val rowTitleSpacing = 0.dp
}

/**
 * A tv-material3 [Card] that uses the DUNE card style when the DUNE theme is active: no zoom,
 * square corners, transparent container and the DUNE focus border.
 *
 * With any other theme all arguments are passed to [Card] unchanged.
 */
@Composable
fun ThemedCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    shape: CardShape = CardDefaults.shape(),
    colors: CardColors = CardDefaults.colors(),
    scale: CardScale = CardDefaults.scale(),
    border: CardBorder = CardDefaults.border(),
    glow: CardGlow = CardDefaults.glow(),
    interactionSource: MutableInteractionSource? = null,
    duneFocusedScale: Float = DuneCardStyle.FOCUSED_SCALE,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (isDuneTheme()) {
        var focused by remember { mutableStateOf(false) }
        val ringColor = MaterialTheme.colorScheme.border
        Card(
            onClick = onClick,
            modifier =
                modifier
                    .onFocusChanged { focused = it.isFocused }
                    .then(
                        if (duneFocusedScale != 1f) {
                            // Scale here (not via the Card scale) so the focus border zooms with the image
                            Modifier.graphicsLayer {
                                val s = if (focused) duneFocusedScale else 1f
                                scaleX = s
                                scaleY = s
                            }
                        } else {
                            Modifier
                        },
                    ).drawWithContent {
                        drawContent()
                        if (focused) drawDuneFocusBorder(ringColor)
                    },
            onLongClick = onLongClick,
            shape = CardDefaults.shape(DuneCardStyle.shape),
            // The caller's container colours are kept ("View more" box, banner fallback background)
            colors = colors,
            scale =
                CardDefaults.scale(
                    scale = 1f,
                    focusedScale = DuneCardStyle.FOCUSED_SCALE,
                    pressedScale = DuneCardStyle.FOCUSED_SCALE,
                ),
            border =
                CardDefaults.border(
                    border = Border.None,
                    focusedBorder = Border.None,
                    pressedBorder = Border.None,
                ),
            glow = glow,
            interactionSource = interactionSource,
            content = content,
        )
    } else {
        Card(
            onClick = onClick,
            modifier = modifier,
            onLongClick = onLongClick,
            shape = shape,
            colors = colors,
            scale = scale,
            border = border,
            glow = glow,
            interactionSource = interactionSource,
            content = content,
        )
    }
}

/**
 * Draws the DUNE focus border inside the bounds, over the content, like DUNE's image foreground:
 * a black stroke, then the focus color stroke on top of it.
 */
private fun DrawScope.drawDuneFocusBorder(ringColor: Color) {
    drawInsideStroke(DuneCardStyle.focusOutlineColor, DuneCardStyle.focusOutlineWidth.toPx(), 0f)
    drawInsideStroke(ringColor, DuneCardStyle.focusRingWidth.toPx(), DuneCardStyle.focusRingInset.toPx())
}

/**
 * Draws a rectangular stroke of [width] whose outer edge is [inset] px inside the bounds
 */
private fun DrawScope.drawInsideStroke(
    color: Color,
    width: Float,
    inset: Float,
) {
    val offset = inset + width / 2f
    drawRect(
        color = color,
        topLeft = Offset(offset, offset),
        size = Size(size.width - 2f * offset, size.height - 2f * offset),
        style = Stroke(width = width),
    )
}

/**
 * Shape of the person image: circle by default, square with the DUNE theme
 */
@Composable
@ReadOnlyComposable
fun personImageShape(): Shape = if (isDuneTheme()) DuneCardStyle.shape else CircleShape

/**
 * Aspect ratio of the person image: [default] or 7:9 portrait with the DUNE theme
 */
@Composable
@ReadOnlyComposable
fun personImageAspectRatio(default: Float): Float = if (isDuneTheme()) DuneCardStyle.PERSON_ASPECT_RATIO else default

/**
 * Row title text style: [default] or 16 sp with the DUNE theme
 */
@Composable
@ReadOnlyComposable
fun rowTitleStyle(default: TextStyle): TextStyle =
    if (isDuneTheme()) {
        default.copy(
            fontSize = DuneCardStyle.rowTitleFontSize,
            lineHeight = DuneCardStyle.rowTitleLineHeight,
        )
    } else {
        default
    }

/**
 * Space between a row title and its cards: [default] or [DuneCardStyle.rowTitleSpacing] with the DUNE theme
 */
@Composable
@ReadOnlyComposable
fun rowTitleSpacing(default: Dp): Dp = if (isDuneTheme()) DuneCardStyle.rowTitleSpacing else default

/**
 * Background of count badges on cards: [default] or the DUNE card color (as used for DUNE's
 * watched / unwatched count circle) with the DUNE theme
 */
@Composable
@ReadOnlyComposable
fun badgeBackground(default: Color): Color = if (isDuneTheme()) DuneColors.card else default
