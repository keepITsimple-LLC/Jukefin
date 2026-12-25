// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.main.dune

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.data.model.HomeRowViewOptions
import com.github.damontecres.wholphin.services.HomePageSettingsSource
import com.github.damontecres.wholphin.ui.AspectRatio
import com.github.damontecres.wholphin.ui.components.ViewOptionImageType
import com.github.damontecres.wholphin.ui.theme.isDuneTheme
import com.github.damontecres.wholphin.util.HomeRowLoadingState

/**
 * Home row card sizes of the DUNE look.
 *
 * Values from DUNE (Sam42a/DUNE, GPL-2.0):
 * - Continue watching / next up: HomeFragmentHelper.kt, `setMainImageDimensions(200, 110)`,
 *   landscape thumb image, no text under the card
 * - Posters ("Recently added in ..."): HomeFragmentLatestRow.kt, `CardPresenter(false, 140)` with a
 *   static height of 140 dp, 2:3, no text (93 x 140 dp on the reference screenshot)
 * - 8 dp between cards (16 px on the 1080p reference screenshot)
 */
object DuneHomeRows {
    /** Landscape image-only cards about 196 x 110 dp (16:9 at 110 dp; DUNE's card is 200 x 110) */
    val landscape =
        HomeRowViewOptions(
            heightDp = 110,
            spacing = 8,
            imageType = ViewOptionImageType.THUMB,
            aspectRatio = AspectRatio.WIDE,
            useSeries = true,
            episodeImageType = ViewOptionImageType.THUMB,
            episodeAspectRatio = AspectRatio.WIDE,
        )

    /** Poster image-only cards about 93 x 140 dp */
    val poster =
        HomeRowViewOptions(
            heightDp = 140,
            spacing = 8,
        )

    /** The options Wholphin gives a poster row (and the watching rows) when nobody changed them */
    private val stockDefault = HomeRowViewOptions()

    /**
     * Whether [source] means "no saved per-user row settings": Wholphin's generated default rows,
     * or rows derived from the Jellyfin web client's home sections (which carry no card sizes).
     * Rows loaded from saved settings (local, server profile, server plugin) are never changed.
     */
    fun appliesTo(source: HomePageSettingsSource): Boolean =
        source == HomePageSettingsSource.DEFAULT ||
            source == HomePageSettingsSource.WEB_CONFIG ||
            source == HomePageSettingsSource.UNSET

    /**
     * DUNE card options for a row, or [current] unchanged if the row does not use Wholphin's stock
     * default options (the row was configured differently, e.g. a music or video library row)
     */
    fun viewOptionsFor(
        rowType: HomeRowConfig?,
        current: HomeRowViewOptions,
    ): HomeRowViewOptions {
        if (rowType == null || current != stockDefault) return current
        return when (rowType) {
            is HomeRowConfig.ContinueWatching,
            is HomeRowConfig.NextUp,
            is HomeRowConfig.ContinueWatchingCombined,
            -> landscape

            else -> poster
        }
    }

    /**
     * [rows] with DUNE card options, or [rows] itself when [source] is saved per-user settings
     */
    fun apply(
        rows: List<HomeRowLoadingState>,
        source: HomePageSettingsSource,
    ): List<HomeRowLoadingState> {
        if (!appliesTo(source)) return rows
        return rows.map { row ->
            if (row is HomeRowLoadingState.Success) {
                val options = viewOptionsFor(row.rowType, row.viewOptions)
                if (options != row.viewOptions) row.copy(viewOptions = options) else row
            } else {
                row
            }
        }
    }
}

/**
 * Hook for [com.github.damontecres.wholphin.ui.main.HomePage]: the home rows with DUNE card sizes
 * when the DUNE theme is active, otherwise [rows] unchanged
 */
@Composable
fun duneHomeRows(
    rows: List<HomeRowLoadingState>,
    source: HomePageSettingsSource,
): List<HomeRowLoadingState> {
    if (!isDuneTheme()) return rows
    return remember(rows, source) { DuneHomeRows.apply(rows, source) }
}
