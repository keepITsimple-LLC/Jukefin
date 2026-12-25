// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.detail.dune.DuneDetailFormat
import com.github.damontecres.wholphin.ui.theme.isDuneTheme
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStreamType

/**
 * Resolution badge values (DUNE, Sam42a/DUNE, GPL-2.0: view_card_legacy_image.xml resolution
 * indicator at the top start of the poster, bold 7 sp text on a dark box).
 */
object DuneBadgeStyle {
    val background = Color.Black.copy(alpha = 0.8f)
    val textColor = Color.White
    val shape = RoundedCornerShape(2.dp)
    val textStyle = TextStyle(fontSize = 8.sp, lineHeight = 9.sp, fontWeight = FontWeight.Bold)
    val outerPadding = 4.dp

    /** With DUNE the favourite heart sits at the bottom end, above the resume bar */
    val favoritePadding = PaddingValues(start = 4.dp, top = 4.dp, end = 4.dp, bottom = 8.dp)
}

/**
 * The resolution label (4K / FHD / HD / SD) to show on a movie or episode card, or null.
 *
 * Only with the DUNE theme, and only when the item already carries its video size (the
 * `Width` / `Height` item fields, requested by the row and grid queries); no extra request is made.
 */
@Composable
fun duneResolutionBadge(item: BaseItem?): String? {
    if (item == null || !isDuneTheme()) return null
    return remember(item.id, item.data.width, item.data.height) {
        if (item.type == BaseItemKind.MOVIE || item.type == BaseItemKind.EPISODE) {
            // Item-level size (Width / Height fields), else the first video stream if the query
            // already returned media sources (detail queries do)
            DuneDetailFormat.resolutionLabel(item.data.width, item.data.height)
                ?: item.data.mediaSources
                    ?.firstOrNull()
                    ?.mediaStreams
                    ?.firstOrNull { it.type == MediaStreamType.VIDEO }
                    ?.let { DuneDetailFormat.resolutionLabel(it.width, it.height) }
        } else {
            null
        }
    }
}

/** DUNE resolution badge: small bold label on a dark box */
@Composable
fun DuneResolutionBadge(
    label: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .padding(DuneBadgeStyle.outerPadding)
                .background(DuneBadgeStyle.background, DuneBadgeStyle.shape)
                .padding(horizontal = 3.dp, vertical = 1.dp),
    ) {
        Text(
            text = label,
            style = DuneBadgeStyle.textStyle,
            color = DuneBadgeStyle.textColor,
            maxLines = 1,
        )
    }
}
