// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.nav.dune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Measurements of the DUNE top navigation row.
 *
 * Values come from DUNE (Sam42a/DUNE, GPL-2.0)
 * app/src/main/java/org/jellyfin/androidtv/ui/shared/toolbar/HomeToolbar.kt
 * and app/src/main/res/layout/fragment_home.xml (carousel top margin 53 dp).
 */
object DuneNavStyle {
    // Row
    val rowTopPadding = 14.dp
    val buttonSpacing = 7.5.dp

    // Unfocused button: transparent circle with the icon
    val buttonSize = 32.dp
    val iconSize = 19.dp
    val brightIconColor = Color.White
    val dimIconColor = Color.White.copy(alpha = 0.7f)

    // Focused button: light pill with a black icon and a label
    val focusedHeight = 28.dp
    val focusedMinWidth = 100.dp
    val favoritesFocusedMinWidth = 110.dp
    val focusedCornerRadius = 12.5.dp
    val searchFocusedCornerRadius = 20.dp
    val focusedHorizontalPadding = 12.dp
    val focusedIconSize = 16.dp
    val labelSpacing = 4.dp
    val labelFontSize = 14.sp
    val focusedContainerColor = Color.White.copy(alpha = 0.85f)
    val focusedContentColor = Color.Black

    // Avatar: 32 dp circle with a 26 dp picture, white 85 % circle when focused
    val avatarImageSize = 26.dp

    /** The home content (carousel, buttons, rows) spans the width minus this on each side */
    val homeHorizontalPadding = 15.dp

    /** Insets of the other pages, which used to sit right of the 64 dp drawer rail */
    val pageStartPadding = 24.dp
    val pageEndPadding = 16.dp
}
