// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
@file:OptIn(ExperimentalCoilApi::class)

package com.github.damontecres.wholphin.ui.detail.dune

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import coil3.annotation.ExperimentalCoilApi
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.transitionFactory
import com.github.damontecres.wholphin.preferences.BackdropStyle
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.services.BackdropService
import com.github.damontecres.wholphin.ui.CrossFadeFactory
import com.github.damontecres.wholphin.ui.theme.isDuneTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

/**
 * Backdrop geometry of DUNE's detail screen.
 *
 * Source: DUNE (Sam42a/DUNE, GPL-2.0) ui/background/AppBackground.kt with the default
 * backdrop fading intensity 0.6.
 */
object DuneBackdropStyle {
    val imageWidth = 650.dp
    const val IMAGE_ASPECT_RATIO = 16f / 10f
    const val IMAGE_ALPHA = 0.95f

    /** Left edge: transparent to opaque over (1.7 - 0.6) x 62 dp */
    val leftFade = 68.dp

    /** Vertical: opaque at the top to transparent at (1.5 - 0.6) x 320 dp */
    val verticalFade = 288.dp

    /** Radial colour gradients: radius as a fraction of the page width */
    const val GRADIENT_RADIUS = 0.4f
    const val WASH_ALPHA = 0.4f
    const val PRIMARY_ALPHA = 0.4f
    const val SECONDARY_ALPHA = 0.4f
    const val TERTIARY_ALPHA = 0.35f
    const val COLOR_ANIMATION_MS = 700

    /** The page content stops 16 dp before the right screen edge; the backdrop reaches the edge */
    val endOverflow = 16.dp
}

/**
 * Gives the DUNE backdrop access to the app-wide [BackdropService], so the detail page reuses the
 * image URL and the colours that the service already extracted off the main thread.
 */
@HiltViewModel
class DuneBackdropViewModel
    @Inject
    constructor(
        val backdropService: BackdropService,
    ) : ViewModel()

/**
 * DUNE detail backdrop: covers the app-wide backdrop with the page background, then draws the
 * current backdrop image top-right (650 dp, 16:10, alpha 0.95) with DUNE's 68 dp left fade and
 * 288 dp vertical fade, plus DUNE's radial colour gradients when the dynamic-colour backdrop style
 * is selected. The colours come from [BackdropService]; no palette work happens here.
 *
 * Draws nothing unless the DUNE theme is active. Call it as the first child of the page's root Box.
 */
@Composable
fun BoxScope.DuneDetailBackdrop(preferences: UserPreferences) {
    if (!isDuneTheme()) return
    val viewModel: DuneBackdropViewModel = hiltViewModel()
    val backdrop by viewModel.backdropService.backdropFlow.collectAsStateWithLifecycle()
    val style = preferences.appPreferences.interfacePreferences.backdropStyle
    val background = MaterialTheme.colorScheme.background
    val dynamic =
        backdrop.hasColors &&
            (style == BackdropStyle.BACKDROP_DYNAMIC_COLOR || style == BackdropStyle.UNRECOGNIZED)
    val anim = tween<Color>(DuneBackdropStyle.COLOR_ANIMATION_MS, easing = LinearEasing)
    val primary by animateColorAsState(if (dynamic) backdrop.primaryColor.orClear() else Color.Transparent, anim)
    val secondary by animateColorAsState(if (dynamic) backdrop.secondaryColor.orClear() else Color.Transparent, anim)
    val tertiary by animateColorAsState(if (dynamic) backdrop.tertiaryColor.orClear() else Color.Transparent, anim)

    Box(
        modifier =
            Modifier
                .matchParentSize()
                .overflowEnd()
                .drawBehind {
                    drawRect(background)
                    val radius = size.width * DuneBackdropStyle.GRADIENT_RADIUS
                    drawRect(primary.scaleAlpha(DuneBackdropStyle.WASH_ALPHA))
                    drawRect(
                        Brush.radialGradient(
                            listOf(secondary.scaleAlpha(DuneBackdropStyle.SECONDARY_ALPHA), Color.Transparent),
                            center = Offset(0f, 0f),
                            radius = radius,
                        ),
                    )
                    drawRect(
                        Brush.radialGradient(
                            listOf(primary.scaleAlpha(DuneBackdropStyle.PRIMARY_ALPHA), Color.Transparent),
                            center = Offset(size.width, size.height),
                            radius = radius,
                        ),
                    )
                    drawRect(
                        Brush.radialGradient(
                            listOf(tertiary.scaleAlpha(DuneBackdropStyle.TERTIARY_ALPHA), Color.Transparent),
                            center = Offset(size.width, 0f),
                            radius = radius,
                        ),
                    )
                },
    ) {
        if (style != BackdropStyle.BACKDROP_NONE && backdrop.imageUrl != null) {
            AsyncImage(
                model =
                    ImageRequest
                        .Builder(LocalContext.current)
                        .data(backdrop.imageUrl)
                        .transitionFactory(CrossFadeFactory(600.milliseconds))
                        .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopEnd,
                alpha = DuneBackdropStyle.IMAGE_ALPHA,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .width(DuneBackdropStyle.imageWidth)
                        .aspectRatio(DuneBackdropStyle.IMAGE_ASPECT_RATIO)
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            val left = DuneBackdropStyle.leftFade.toPx()
                            drawRect(
                                brush =
                                    Brush.horizontalGradient(
                                        colors = listOf(Color.Transparent, Color.Black),
                                        startX = 0f,
                                        endX = left,
                                    ),
                                blendMode = BlendMode.DstIn,
                            )
                            drawRect(
                                brush =
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Black, Color.Transparent),
                                        startY = 0f,
                                        endY = DuneBackdropStyle.verticalFade.toPx(),
                                    ),
                                blendMode = BlendMode.DstIn,
                            )
                        },
            )
        }
    }
}

private fun Color.orClear(): Color = if (isSpecified) this else Color.Transparent

private fun Color.scaleAlpha(factor: Float): Color = copy(alpha = alpha * factor)

/**
 * Measures the content [DuneBackdropStyle.endOverflow] wider than the parent and places it at the
 * start, so it reaches the screen edge past the page's end padding (nothing clips page content).
 */
private fun Modifier.overflowEnd(): Modifier =
    layout { measurable, constraints ->
        val extra = DuneBackdropStyle.endOverflow.roundToPx()
        val width = constraints.maxWidth + extra
        val placeable =
            measurable.measure(
                constraints.copy(minWidth = width, maxWidth = width),
            )
        layout(constraints.maxWidth, placeable.height) {
            placeable.place(0, 0)
        }
    }
