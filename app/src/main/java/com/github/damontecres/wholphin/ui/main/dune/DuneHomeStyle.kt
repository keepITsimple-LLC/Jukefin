// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.main.dune

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.damontecres.wholphin.ui.theme.colors.DuneColors

/**
 * Measurements of the DUNE home screen (featured carousel and library buttons).
 *
 * Values come from DUNE (Sam42a/DUNE, GPL-2.0):
 * - app/src/main/java/org/jellyfin/androidtv/ui/home/carousel/FeaturedCarousel.kt
 * - app/src/main/res/layout/fragment_home.xml (carousel height)
 * - app/src/main/java/org/jellyfin/androidtv/ui/home/HomeFragmentViewsRow.kt (library buttons, px values
 *   converted at the xhdpi density of a 1080p TV, 1 dp = 2 px)
 * - app/src/main/res/values/theme_mutedpurple.xml (button colors)
 */
object DuneHomeStyle {
    // Carousel frame
    val carouselHeight = 259.dp
    val carouselCornerRadius = 12.dp
    val carouselBorderWidth = 2.dp
    const val BORDER_ALPHA_FOCUSED = 1f
    const val BORDER_ALPHA_UNFOCUSED = 0.1f

    /** Space above the carousel, below the DUNE top navigation row (53 dp - 14 dp - 32 dp) */
    val carouselTopPadding = 7.dp

    // Backdrop inside the carousel (CarouselItemBackground)
    val backdropWidth = 600.dp
    const val FADE_SOLID_END = 0.42f
    const val FADE_TRANSPARENT_START = 0.49f
    const val BACKDROP_CROSSFADE_MS = 100

    // Logo or title (CarouselItemForeground)
    val logoWidth = 214.dp
    val logoHeight = 98.dp
    val logoPaddingStart = 24.dp
    val logoPaddingTop = 16.dp
    val titlePaddingStart = 24.dp
    val titlePaddingTop = 48.dp
    val titleFontSize = 28.sp
    val titleLineHeight = 32.sp
    const val TEXT_WIDTH_FRACTION = 0.465f

    // Metadata line and description
    val infoPaddingStart = 28.dp
    val infoPaddingTop = 110.dp
    val infoPaddingBottom = 50.dp
    val infoRowPaddingTop = 8.dp
    val infoFontSize = 16.sp
    const val INFO_ALPHA = 0.8f
    val starIconSize = 18.dp
    val tomatoIconSize = 16.dp
    val ratingIconSpacing = 4.dp
    val descriptionFontSize = 14.sp
    const val DESCRIPTION_ALPHA = 0.9f
    const val DESCRIPTION_MAX_LINES = 2
    val descriptionPaddingTop = 8.dp

    // "Watch Now" button (WatchNowButton)
    val watchNowPaddingStart = 19.dp
    val watchNowPaddingBottom = 12.dp
    val watchNowPaddingTop = 15.dp
    val watchNowCornerRadius = 14.dp
    const val WATCH_NOW_CONTAINER_ALPHA = 0.8f
    const val WATCH_NOW_SCALE = 0.85f
    val watchNowMinWidth = 58.dp
    val watchNowMinHeight = 40.dp
    val watchNowContentPaddingStart = 0.9.dp
    val watchNowContentPaddingEnd = 15.3.dp
    val watchNowIconSize = 22.5.dp
    val watchNowIconSpacing = 3.6.dp
    val watchNowFontSize = 13.8.sp

    // Page dots (CarouselIndicator)
    val indicatorOuterPadding = 16.dp
    val indicatorInnerPadding = 8.dp
    const val INDICATOR_BACKGROUND_ALPHA = 0.1f

    // Timing
    const val AUTO_ADVANCE_MS = 8000L
    const val MANUAL_HOLD_MS = 5000L

    // Library buttons (ButtonViewPresenter: padding 25 x 15 px, corner radius 16 px, 14 sp bold,
    // start margin 2 % of the screen width)
    val pillFontSize = 14.sp
    val pillPaddingHorizontal = 12.5.dp
    val pillPaddingVertical = 7.5.dp
    val pillCornerRadius = 8.dp
    val pillSpacing = 19.dp
    val pillRowStartPadding = 8.dp
    val pillFocusedColor = DuneColors.buttonHighlight
    val pillTextColor = DuneColors.textPrimary

    // Play icon of the resume playlist button (the size of the Watch Now icon at its 0.85 scale)
    val resumeIconSize = 19.dp
    val resumeIconSpacing = 4.dp

    // Gaps between the header parts and the rows
    val carouselToPillsSpacing = 12.dp
    val pillsToRowsSpacing = 8.dp
}
