// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.main.dune

import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.data.model.HomeRowViewOptions
import com.github.damontecres.wholphin.services.HomePageSettingsSource
import com.github.damontecres.wholphin.ui.AspectRatio
import com.github.damontecres.wholphin.ui.util.StringStringProvider
import com.github.damontecres.wholphin.util.HomeRowLoadingState
import org.junit.Assert
import org.junit.Test
import java.util.UUID

class DuneHomeRowsTest {
    private val title = StringStringProvider("row")
    private val libraryId = UUID.randomUUID()

    private fun success(config: HomeRowConfig) =
        HomeRowLoadingState.Success(
            title = title,
            items = emptyList(),
            viewOptions = config.viewOptions,
            rowType = config,
        )

    private fun List<HomeRowLoadingState>.options(index: Int) = (this[index] as HomeRowLoadingState.Success).viewOptions

    @Test
    fun defaultRowsGetDuneSizes() {
        val rows =
            listOf(
                success(HomeRowConfig.ContinueWatchingCombined()),
                success(HomeRowConfig.NextUp()),
                success(HomeRowConfig.RecentlyAdded(libraryId)),
                success(HomeRowConfig.Genres(libraryId)),
                success(
                    HomeRowConfig.RecentlyAdded(
                        libraryId,
                        HomeRowViewOptions(aspectRatio = AspectRatio.SQUARE),
                    ),
                ),
                HomeRowLoadingState.Pending(title),
            )
        val result = DuneHomeRows.apply(rows, HomePageSettingsSource.DEFAULT)
        Assert.assertEquals(DuneHomeRows.landscape, result.options(0))
        Assert.assertEquals(DuneHomeRows.landscape, result.options(1))
        Assert.assertEquals(DuneHomeRows.poster, result.options(2))
        // Genre rows and rows with non-default options keep their options
        Assert.assertEquals(HomeRowViewOptions.genreDefault, result.options(3))
        Assert.assertEquals(HomeRowViewOptions(aspectRatio = AspectRatio.SQUARE), result.options(4))
        Assert.assertSame(rows[5], result[5])
    }

    @Test
    fun webConfigRowsGetDuneSizes() {
        val rows = listOf(success(HomeRowConfig.ContinueWatching()))
        val result = DuneHomeRows.apply(rows, HomePageSettingsSource.WEB_CONFIG)
        Assert.assertEquals(DuneHomeRows.landscape, result.options(0))
    }

    @Test
    fun savedSettingsAreNotChanged() {
        val rows =
            listOf(
                success(HomeRowConfig.ContinueWatchingCombined()),
                success(HomeRowConfig.RecentlyAdded(libraryId)),
            )
        listOf(
            HomePageSettingsSource.LOCAL,
            HomePageSettingsSource.SERVER_PROFILE,
            HomePageSettingsSource.PLUGIN,
        ).forEach { source ->
            Assert.assertSame(rows, DuneHomeRows.apply(rows, source))
        }
    }

    @Test
    fun cardSizes() {
        Assert.assertEquals(110, DuneHomeRows.landscape.heightDp)
        Assert.assertEquals(AspectRatio.WIDE, DuneHomeRows.landscape.aspectRatio)
        Assert.assertEquals(140, DuneHomeRows.poster.heightDp)
        Assert.assertEquals(AspectRatio.TALL, DuneHomeRows.poster.aspectRatio)
        Assert.assertEquals(8, DuneHomeRows.poster.spacing)
    }

    @Test
    fun runtimeText() {
        val minute = 600_000_000L
        Assert.assertEquals("2h 5m", formatDuneRuntime(125 * minute))
        Assert.assertEquals("1h 0m", formatDuneRuntime(60 * minute))
        Assert.assertEquals("45m", formatDuneRuntime(45 * minute))
        Assert.assertEquals("", formatDuneRuntime(minute / 2))
        Assert.assertEquals("", formatDuneRuntime(null))
    }
}
