// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.components

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.ui.util.LocalClock

/**
 * Clock text style of the DUNE theme.
 *
 * Source: DUNE (Sam42a/DUNE, GPL-2.0) res/layout/clock_user_view.xml (16sp, bold, all caps,
 * sans-serif-thin) and ShadowedClock.kt (white text with a blurred black outline).
 */
object DuneClockStyle {
    val fontSize = 16.sp

    /**
     * DUNE combines the sans-serif-thin family (weight 100) with textStyle bold. Android adds 300
     * to the weight for bold, which gives about 400, so the normal weight is used here.
     */
    val fontWeight = FontWeight.Normal

    val color = Color.White

    /** Approximates ShadowedClock's blurred black outline */
    val shadow = Shadow(color = Color.Black, offset = Offset.Zero, blurRadius = 4f)
}

/**
 * DUNE theme version of [TimeDisplay]: same position, DUNE text style
 */
@Composable
fun BoxScope.DuneTimeDisplay(modifier: Modifier = Modifier) {
    val timeString by LocalClock.current.timeString
    Text(
        text = timeString.uppercase(),
        style =
            MaterialTheme.typography.bodyLarge.copy(
                fontSize = DuneClockStyle.fontSize,
                fontWeight = DuneClockStyle.fontWeight,
                color = DuneClockStyle.color,
                shadow = DuneClockStyle.shadow,
            ),
        modifier =
            modifier
                .align(Alignment.TopEnd)
                .padding(vertical = 16.dp, horizontal = 24.dp),
    )
}
