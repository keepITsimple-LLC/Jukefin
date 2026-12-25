// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.main.dune

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.tv.material3.CarouselDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Glow
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.ui.components.FilledStarColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale

/*
 * Featured carousel of the DUNE home screen.
 *
 * Ported from DUNE (Sam42a/DUNE, GPL-2.0)
 * app/src/main/java/org/jellyfin/androidtv/ui/home/carousel/FeaturedCarousel.kt
 * (FeaturedCarousel, Android12CompatibleCarousel, CarouselIndicator, CarouselItemForeground,
 * CarouselItemBackground, WatchNowButton). Changes: Coil AsyncImage instead of DUNE's View-based
 * image, one focusable tv-material Surface for the whole card (the "Watch Now" button is drawn but
 * not separately focusable), no snowfall effect.
 */

/**
 * The carousel card. The whole card takes focus:
 * - left / right change the slide and hold auto-advance for [DuneHomeStyle.MANUAL_HOLD_MS]
 * - center / enter call [onClick] with the shown item
 * - up / down are not consumed, so normal focus search moves out of the card
 *
 * Slides advance every [DuneHomeStyle.AUTO_ADVANCE_MS] while the card is not focused, the page
 * is resumed and [paused] is false (the in-app screensaver covers the page).
 */
@Composable
fun DuneFeaturedCarousel(
    items: List<DuneCarouselItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onClick: (DuneCarouselItem) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() },
    paused: Boolean = false,
) {
    if (items.isEmpty()) return
    val currentIndex = activeIndex.coerceIn(0, items.lastIndex)
    val itemCount = items.size

    var focused by remember { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(false) }
    var holdUntil by remember { mutableLongStateOf(0L) }
    val latestIndex by rememberUpdatedState(currentIndex)
    val latestOnActiveIndexChange by rememberUpdatedState(onActiveIndexChange)

    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }

    LaunchedEffect(itemCount, focused, resumed, paused, holdUntil) {
        if (itemCount > 1 && !focused && resumed && !paused) {
            val wait = holdUntil - SystemClock.uptimeMillis()
            if (wait > 0) delay(wait)
            while (isActive) {
                delay(DuneHomeStyle.AUTO_ADVANCE_MS)
                latestOnActiveIndexChange((latestIndex + 1) % itemCount)
            }
        }
    }

    val shape = RoundedCornerShape(DuneHomeStyle.carouselCornerRadius)
    val borderAlpha =
        if (focused) DuneHomeStyle.BORDER_ALPHA_FOCUSED else DuneHomeStyle.BORDER_ALPHA_UNFOCUSED
    val item = items[currentIndex]
    Surface(
        onClick = { onClick(items[latestIndex]) },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = Color.White,
                focusedContainerColor = Color.Transparent,
                focusedContentColor = Color.White,
                pressedContainerColor = Color.Transparent,
                pressedContentColor = Color.White,
            ),
        scale = ClickableSurfaceDefaults.scale(scale = 1f, focusedScale = 1f, pressedScale = 1f),
        glow = ClickableSurfaceDefaults.glow(Glow.None, Glow.None, Glow.None),
        modifier =
            modifier
                .fillMaxWidth()
                .height(DuneHomeStyle.carouselHeight)
                .border(
                    width = DuneHomeStyle.carouselBorderWidth,
                    color = Color.White.copy(alpha = borderAlpha),
                    shape = shape,
                ).onFocusChanged { focused = it.hasFocus }
                .onPreviewKeyEvent { event ->
                    val isLeft = event.key == Key.DirectionLeft
                    // Left on the first slide is not handled here; the header keeps focus on the card
                    if (itemCount > 1 &&
                        (event.key == Key.DirectionRight || (isLeft && latestIndex > 0))
                    ) {
                        // A held key changes one slide only, not one per key repeat
                        if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                            holdUntil = SystemClock.uptimeMillis() + DuneHomeStyle.MANUAL_HOLD_MS
                            val newIndex =
                                if (isLeft) {
                                    latestIndex - 1
                                } else {
                                    (latestIndex + 1) % itemCount
                                }
                            latestOnActiveIndexChange(newIndex)
                        }
                        true
                    } else {
                        false
                    }
                }.focusRequester(focusRequester),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            DuneCarouselBackground(
                backdropUrl = item.backdropUrl,
                fadingColor = MaterialTheme.colorScheme.background,
                modifier = Modifier.fillMaxSize(),
            )
            DuneCarouselForeground(
                item = item,
                modifier = Modifier.fillMaxSize(),
            )
            DuneCarouselIndicator(
                itemCount = itemCount,
                activeItemIndex = currentIndex,
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

/**
 * Empty frame with the unfocused border, shown while the carousel query runs so the rows do not
 * jump when it arrives
 */
@Composable
fun DuneCarouselPlaceholder(modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(DuneHomeStyle.carouselCornerRadius)
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(DuneHomeStyle.carouselHeight)
                .border(
                    width = DuneHomeStyle.carouselBorderWidth,
                    color = Color.White.copy(alpha = DuneHomeStyle.BORDER_ALPHA_UNFOCUSED),
                    shape = shape,
                ),
    )
}

/**
 * Backdrop on the right, covered by a horizontal gradient: solid [fadingColor] up to 42 % of the
 * width, transparent from 49 % (DUNE CarouselItemBackground)
 */
@Composable
private fun DuneCarouselBackground(
    backdropUrl: String?,
    fadingColor: Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Box(modifier = modifier) {
        if (backdropUrl != null) {
            val request =
                remember(backdropUrl) {
                    ImageRequest
                        .Builder(context)
                        .data(backdropUrl)
                        .crossfade(DuneHomeStyle.BACKDROP_CROSSFADE_MS)
                        .build()
                }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .width(DuneHomeStyle.backdropWidth)
                        .fillMaxHeight(),
            )
        }
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0f to fadingColor,
                            DuneHomeStyle.FADE_SOLID_END to fadingColor,
                            DuneHomeStyle.FADE_TRANSPARENT_START to Color.Transparent,
                            1f to Color.Transparent,
                        ),
                    ),
        )
    }
}

private val duneTextShadow =
    Shadow(
        color = Color.Black.copy(alpha = 0.7f),
        offset = Offset(x = 2f, y = 4f),
        blurRadius = 4f,
    )

/**
 * Logo (or title), metadata line, description and the "Watch Now" button (DUNE CarouselItemForeground)
 */
@Composable
private fun DuneCarouselForeground(
    item: DuneCarouselItem,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        var logoFailed by remember(item.logoUrl) { mutableStateOf(false) }
        if (item.logoUrl != null && !logoFailed) {
            AsyncImage(
                model = item.logoUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
                onError = { logoFailed = true },
                modifier =
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(
                            start = DuneHomeStyle.logoPaddingStart,
                            top = DuneHomeStyle.logoPaddingTop,
                        ).size(DuneHomeStyle.logoWidth, DuneHomeStyle.logoHeight),
            )
        } else {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(
                            start = DuneHomeStyle.titlePaddingStart,
                            top = DuneHomeStyle.titlePaddingTop,
                        ),
            ) {
                Text(
                    text = item.title,
                    style =
                        MaterialTheme.typography.labelLarge.copy(
                            fontSize = DuneHomeStyle.titleFontSize,
                            fontWeight = FontWeight.Bold,
                            lineHeight = DuneHomeStyle.titleLineHeight,
                            shadow = duneTextShadow,
                        ),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(DuneHomeStyle.TEXT_WIDTH_FRACTION),
                )
            }
        }

        Column(
            verticalArrangement = Arrangement.Top,
            horizontalAlignment = Alignment.Start,
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(
                        start = DuneHomeStyle.infoPaddingStart,
                        top = DuneHomeStyle.infoPaddingTop,
                        bottom = DuneHomeStyle.infoPaddingBottom,
                    ),
        ) {
            DuneCarouselInfoLine(item)
            if (item.description.isNotBlank()) {
                Text(
                    text = item.description,
                    style =
                        MaterialTheme.typography.titleMedium.copy(
                            fontSize = DuneHomeStyle.descriptionFontSize,
                            shadow = duneTextShadow,
                        ),
                    color = Color.White.copy(alpha = DuneHomeStyle.DESCRIPTION_ALPHA),
                    maxLines = DuneHomeStyle.DESCRIPTION_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .padding(top = DuneHomeStyle.descriptionPaddingTop)
                            .fillMaxWidth(DuneHomeStyle.TEXT_WIDTH_FRACTION),
                )
            }
        }

        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(
                        start = DuneHomeStyle.watchNowPaddingStart,
                        bottom = DuneHomeStyle.watchNowPaddingBottom,
                    ),
        ) {
            DuneWatchNowPill()
        }
    }
}

/**
 * "year  •  runtime • (star) 7.8 • (tomato) NN% • rating", 16 sp white at 80 %
 * (DUNE CarouselItemForeground)
 */
@Composable
private fun DuneCarouselInfoLine(item: DuneCarouselItem) {
    val style =
        MaterialTheme.typography.titleMedium.copy(
            fontSize = DuneHomeStyle.infoFontSize,
            color = Color.White.copy(alpha = DuneHomeStyle.INFO_ALPHA),
        )
    val yearAndRuntime =
        remember(item.id) {
            listOfNotNull(
                item.productionYear?.toString(),
                formatDuneRuntime(item.runtimeTicks).takeIf { it.isNotEmpty() },
            ).joinToString("  •  ")
        }
    val community = item.communityRating?.takeIf { it > 0f }
    val critic = item.criticRating?.takeIf { it > 0f }
    val official = item.officialRating?.takeIf { it.isNotBlank() }
    Row(
        horizontalArrangement = Arrangement.spacedBy(1.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = DuneHomeStyle.infoRowPaddingTop),
    ) {
        var hasPrevious = false
        if (yearAndRuntime.isNotEmpty()) {
            Text(text = yearAndRuntime, style = style)
            hasPrevious = true
        }
        if (community != null) {
            if (hasPrevious) DuneSeparator(style)
            Row(
                horizontalArrangement = Arrangement.spacedBy(DuneHomeStyle.ratingIconSpacing),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = null,
                    tint = FilledStarColor,
                    modifier = Modifier.size(DuneHomeStyle.starIconSize),
                )
                Text(
                    text = String.format(Locale.getDefault(), "%.1f", community),
                    style = style,
                )
            }
            hasPrevious = true
        }
        if (critic != null) {
            if (hasPrevious) DuneSeparator(style)
            Row(
                horizontalArrangement = Arrangement.spacedBy(DuneHomeStyle.ratingIconSpacing),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter =
                        painterResource(
                            if (critic >= 60f) {
                                R.drawable.ic_rotten_tomatoes_fresh
                            } else {
                                R.drawable.ic_rotten_tomatoes_rotten
                            },
                        ),
                    contentDescription = null,
                    tint = Color.Unspecified,
                    modifier = Modifier.size(DuneHomeStyle.tomatoIconSize),
                )
                Text(
                    text = String.format(Locale.getDefault(), "%.0f%%", critic),
                    style = style,
                )
            }
            hasPrevious = true
        }
        if (official != null) {
            if (hasPrevious) DuneSeparator(style)
            Text(text = official, style = style.copy(fontWeight = FontWeight.Normal))
        }
    }
}

@Composable
private fun DuneSeparator(style: TextStyle) {
    Text(text = " • ", style = style)
}

/**
 * White pill with a play icon and "Watch Now" (DUNE WatchNowButton, drawn at its unfocused 0.85
 * scale). It is not focusable on its own: the whole card is the click target.
 */
@Composable
private fun DuneWatchNowPill(modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .padding(top = DuneHomeStyle.watchNowPaddingTop)
                .scale(DuneHomeStyle.WATCH_NOW_SCALE)
                .background(
                    color = Color.White.copy(alpha = DuneHomeStyle.WATCH_NOW_CONTAINER_ALPHA),
                    shape = RoundedCornerShape(DuneHomeStyle.watchNowCornerRadius),
                ).defaultMinSize(
                    minWidth = DuneHomeStyle.watchNowMinWidth,
                    minHeight = DuneHomeStyle.watchNowMinHeight,
                ).padding(
                    PaddingValues(
                        start = DuneHomeStyle.watchNowContentPaddingStart,
                        end = DuneHomeStyle.watchNowContentPaddingEnd,
                    ),
                ),
    ) {
        Icon(
            imageVector = Icons.Outlined.PlayArrow,
            contentDescription = null,
            tint = Color.Black,
            modifier = Modifier.size(DuneHomeStyle.watchNowIconSize),
        )
        Spacer(Modifier.size(DuneHomeStyle.watchNowIconSpacing))
        Text(
            text = stringResource(R.string.dune_watch_now),
            style =
                MaterialTheme.typography.titleMedium.copy(
                    fontSize = DuneHomeStyle.watchNowFontSize,
                    fontWeight = FontWeight.Medium,
                ),
            color = Color.Black,
        )
    }
}

/**
 * Page dots at the bottom end on a 10 % onSurface box (DUNE CarouselIndicator). DUNE draws the box
 * background before its clip, so the box is a plain rectangle.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DuneCarouselIndicator(
    itemCount: Int,
    activeItemIndex: Int,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .padding(DuneHomeStyle.indicatorOuterPadding)
                .background(
                    MaterialTheme.colorScheme.onSurface.copy(alpha = DuneHomeStyle.INDICATOR_BACKGROUND_ALPHA),
                ),
    ) {
        CarouselDefaults.IndicatorRow(
            itemCount = itemCount,
            activeItemIndex = activeItemIndex,
            modifier = Modifier.padding(DuneHomeStyle.indicatorInnerPadding),
        )
    }
}
