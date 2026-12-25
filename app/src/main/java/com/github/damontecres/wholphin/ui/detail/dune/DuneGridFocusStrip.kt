// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.detail.dune

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.components.rememberQuickDetailsContentMap
import com.github.damontecres.wholphin.ui.formatDuration
import com.github.damontecres.wholphin.ui.roundMinutes
import com.github.damontecres.wholphin.ui.theme.isDuneTheme
import org.jellyfin.sdk.model.extensions.ticks
import java.util.Locale
import kotlin.time.Duration

/**
 * DUNE library grid header for the focused item (DUNE, Sam42a/DUNE, GPL-2.0:
 * res/layout/horizontal_grid_browse.xml): title 18 sp medium, then runtime, year, star rating and
 * Rotten Tomatoes rating at 15 sp, on a #1A000000 strip.
 */
object DuneGridStripStyle {
    val background = Color(0x1A000000)
    val height = 32.dp
    val titleSize = 18.sp
    val infoSize = 15.sp
}

/**
 * Shows the DUNE focused-item strip above a library grid. Draws nothing unless the DUNE theme is
 * active. The strip keeps its height when no item is focused, so the grid does not jump.
 */
@Composable
fun DuneGridFocusStrip(
    focusedItem: BaseItem?,
    modifier: Modifier = Modifier,
) {
    if (!isDuneTheme()) return
    val resources = LocalResources.current
    val infoStyle = TextStyle(fontSize = DuneGridStripStyle.infoSize, color = Color.White.copy(alpha = 0.85f))
    val inlineContent = rememberQuickDetailsContentMap(infoStyle)
    val info =
        remember(focusedItem) {
            val dto = focusedItem?.data
            buildAnnotatedString {
                if (dto == null) return@buildAnnotatedString
                val runtime =
                    dto.runTimeTicks
                        ?.ticks
                        ?.roundMinutes
                        ?.takeIf { it > Duration.ZERO }
                        ?.let { resources.formatDuration(it) }
                val parts = listOfNotNull(runtime, dto.productionYear?.toString())
                parts.forEach {
                    append("  •  ")
                    append(it)
                }
                dto.communityRating?.let {
                    append("  •  ")
                    appendInlineContent(id = "star")
                    append(" ")
                    append(String.format(Locale.getDefault(), "%.1f", it))
                }
                dto.criticRating?.let {
                    append("  •  ")
                    appendInlineContent(id = if (it >= 60f) "fresh" else "rotten")
                    append(" ${it.toInt()}%")
                }
            }
        }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .height(DuneGridStripStyle.height)
                .background(DuneGridStripStyle.background)
                .padding(horizontal = 8.dp),
    ) {
        if (focusedItem != null) {
            Text(
                text = focusedItem.name ?: "",
                fontSize = DuneGridStripStyle.titleSize,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(
                text = info,
                style = infoStyle,
                inlineContent = inlineContent,
                maxLines = 1,
            )
        }
    }
}
