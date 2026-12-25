// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/** Catalog rules on fake server data (collections cannot be checked on the test server: it has none) */
class RecipeCatalogTest {
    private data class FakeItem(
        val item: RecipeItem,
        val parents: Set<UUID> = emptySet(),
        val ancestors: Set<UUID> = emptySet(),
        val genres: List<String> = emptyList(),
        val tags: List<String> = emptyList(),
        val studios: List<String> = emptyList(),
        val people: List<UUID> = emptyList(),
        val year: Int? = null,
        val rating: String? = null,
        val community: Double? = null,
        val favorite: Boolean = false,
    )

    /** Applies a query the way the server does (measured filters only) */
    private class FakeServer(
        val items: List<FakeItem>,
    ) : RecipeItemSource {
        val queries = mutableListOf<RecipeItemQuery>()

        override suspend fun items(query: RecipeItemQuery): List<RecipeItem> {
            queries.add(query)
            return items
                .filter { f ->
                    f.item.type in query.types &&
                        (query.parentId == null || query.parentId in (if (query.recursive) f.ancestors + f.parents else f.parents)) &&
                        (query.ids.isEmpty() || f.item.id in query.ids) &&
                        (query.genres.isEmpty() || f.genres.any { it in query.genres }) &&
                        (query.tags.isEmpty() || f.tags.any { it in query.tags }) &&
                        (query.studios.isEmpty() || f.studios.any { it in query.studios }) &&
                        (query.personIds.isEmpty() || f.people.any { it in query.personIds }) &&
                        (query.years.isEmpty() || f.year in query.years) &&
                        (query.officialRatings.isEmpty() || f.rating in query.officialRatings) &&
                        query.minCommunityRating.let { min -> min == null || (f.community ?: 0.0) >= min } &&
                        (!query.favoritesOnly || f.favorite) &&
                        (!query.unplayedOnly || !f.item.played)
                }.map { f -> if (query.withTags) f.item.copy(tags = f.tags) else f.item.copy(tags = emptyList()) }
        }
    }

    private val moviesLib = UUID(100, 1)
    private val showsLib = UUID(100, 2)
    private val boxSet = UUID(100, 3)
    private val actor = UUID(100, 4)
    private val minute = RecipeOrderEngine.TICKS_PER_MINUTE

    private fun movie(
        n: Int,
        year: Int = 2000,
        rating: String = "PG",
        community: Double = 7.0,
        genres: List<String> = listOf("Comedy"),
        tags: List<String> = emptyList(),
        played: Boolean = false,
        inBoxSet: Boolean = false,
        people: List<UUID> = emptyList(),
        runtime: Long? = 90 * minute,
    ) = FakeItem(
        RecipeItem(UUID(1, n.toLong()), RecipeItemType.MOVIE, "Movie $n", played = played, runtimeTicks = runtime),
        parents = setOf(moviesLib) + (if (inBoxSet) setOf(boxSet) else emptySet()),
        genres = genres,
        tags = tags,
        year = year,
        rating = rating,
        community = community,
        people = people,
    )

    private fun series(
        n: Int,
        genres: List<String> = listOf("Comedy"),
        year: Int = 2005,
        rating: String = "TV-14",
        studios: List<String> = emptyList(),
        inBoxSet: Boolean = false,
        favorite: Boolean = false,
    ) = FakeItem(
        RecipeItem(UUID(2, n.toLong()), RecipeItemType.SERIES, "Series $n"),
        parents = setOf(showsLib) + (if (inBoxSet) setOf(boxSet) else emptySet()),
        genres = genres,
        year = year,
        rating = rating,
        studios = studios,
        favorite = favorite,
    )

    private fun episodes(
        series: Int,
        seasons: Map<Int, Int> = mapOf(1 to 3),
        played: Set<Int> = emptySet(),
        noRuntime: Set<Int> = emptySet(),
        tags: List<String> = emptyList(),
    ): List<FakeItem> {
        val seriesId = UUID(2, series.toLong())
        var k = 0
        return seasons.flatMap { (season, count) ->
            (1..count).map { e ->
                k++
                FakeItem(
                    RecipeItem(
                        UUID(3, series * 1000L + season * 100L + e),
                        RecipeItemType.EPISODE,
                        "S${season}E$e",
                        seriesId = seriesId,
                        season = season,
                        episode = e,
                        played = k in played,
                        runtimeTicks = if (k in noRuntime) null else 22 * minute,
                    ),
                    parents = setOf(seriesId),
                    ancestors = setOf(seriesId, showsLib),
                    tags = tags,
                )
            }
        }
    }

    private fun recipe(
        vararg sources: RecipeSource,
        filters: RecipeFilters = RecipeFilters(),
        filler: RecipeFiller? = null,
    ) = PlaylistRecipe(id = UUID(0, 1), name = "t", sources = sources.toList(), filters = filters, filler = filler)

    private val server =
        FakeServer(
            listOf(
                movie(1, year = 1995, rating = "R", community = 8.0),
                movie(2, year = 1999, rating = "PG-13", community = 6.0, tags = listOf("action")),
                movie(3, year = 2010, rating = "PG", community = 9.0, genres = listOf("Drama"), tags = listOf("action"), inBoxSet = true),
                movie(4, played = true, inBoxSet = true),
                movie(5, runtime = null),
                movie(6, people = listOf(actor), genres = listOf("Action")),
                series(1, studios = listOf("Net A")),
                series(2, genres = listOf("Drama"), year = 1990, inBoxSet = true, favorite = true),
            ) +
                episodes(1, seasons = mapOf(0 to 2, 1 to 3, 2 to 2), played = setOf(3), noRuntime = setOf(4)) +
                episodes(2, seasons = mapOf(1 to 4), tags = listOf("bump")),
        )

    private val catalog = RecipeCatalog(server)

    private fun ids(list: List<RecipeCandidate>) = list.map { it.id }.toSet()

    private fun ep(
        series: Int,
        season: Int,
        e: Int,
    ) = UUID(3, series * 1000L + season * 100L + e)

    @Test
    fun `a show gives its unwatched episodes, no specials, nothing without a runtime`() =
        runTest {
            val result = catalog.resolve(recipe(RecipeSource.Show(UUID(2, 1), "Series 1")))
            // season 0: k 1-2, season 1: k 3-5 (3 played, 4 no runtime), season 2: k 6-7
            assertEquals(setOf(ep(1, 1, 3), ep(1, 2, 1), ep(1, 2, 2)), ids(result.main))
            assertEquals(listOf(3), result.perSource)
            assertTrue(result.main.all { it.group == "series:${UUID(2, 1)}" && it.sourceIndex == 0 })
        }

    @Test
    fun `chosen seasons and specials`() =
        runTest {
            val r1 = catalog.resolve(recipe(RecipeSource.Show(UUID(2, 1), "S", seasons = listOf(2))))
            assertEquals(setOf(ep(1, 2, 1), ep(1, 2, 2)), ids(r1.main))
            val r2 = catalog.resolve(recipe(RecipeSource.Show(UUID(2, 1), "S", seasons = listOf(2), includeSpecials = true)))
            assertEquals(setOf(ep(1, 0, 1), ep(1, 0, 2), ep(1, 2, 1), ep(1, 2, 2)), ids(r2.main))
        }

    @Test
    fun `watched episodes are kept when the unwatched filter is off`() =
        runTest {
            val result = catalog.resolve(recipe(RecipeSource.Show(UUID(2, 1), "S"), filters = RecipeFilters(unwatchedOnly = false)))
            assertEquals(4, result.main.size)
            assertTrue(result.main.any { it.played })
        }

    @Test
    fun `a genre of shows matches the shows, then takes their episodes`() =
        runTest {
            val result = catalog.resolve(recipe(RecipeSource.Genre("Drama", RecipeMediaKind.SHOWS)))
            assertEquals((1..4).map { ep(2, 1, it) }.toSet(), ids(result.main))
            val both = catalog.resolve(recipe(RecipeSource.Genre("Drama", RecipeMediaKind.BOTH)))
            assertEquals((1..4).map { ep(2, 1, it) }.toSet() + UUID(1, 3), ids(both.main))
        }

    @Test
    fun `movies by genre with a year range and a rating filter`() =
        runTest {
            val filters = RecipeFilters(yearFrom = 1990, yearTo = 1999, officialRatings = listOf("R", "PG-13"))
            val result = catalog.resolve(recipe(RecipeSource.Genre("Comedy", RecipeMediaKind.MOVIES), filters = filters))
            assertEquals(setOf(UUID(1, 1), UUID(1, 2)), ids(result.main))
            val rated = catalog.resolve(recipe(RecipeSource.Genre("Comedy", RecipeMediaKind.MOVIES), filters = filters.copy(minCommunityRating = 7.5)))
            assertEquals(setOf(UUID(1, 1)), ids(rated.main))
            assertTrue(result.main.all { it.group == "source:0" })
        }

    @Test
    fun `movies by tag and by person, played and unplayable movies left out`() =
        runTest {
            assertEquals(setOf(UUID(1, 2), UUID(1, 3)), ids(catalog.resolve(recipe(RecipeSource.Tag("action", RecipeMediaKind.MOVIES))).main))
            assertEquals(setOf(UUID(1, 6)), ids(catalog.resolve(recipe(RecipeSource.Person(actor, "Actor"))).main))
            val comedy = ids(catalog.resolve(recipe(RecipeSource.Genre("Comedy", RecipeMediaKind.MOVIES))).main)
            assertTrue(UUID(1, 4) !in comedy && UUID(1, 5) !in comedy)
        }

    @Test
    fun `a collection gives its movies and the episodes of its shows`() =
        runTest {
            val result = catalog.resolve(recipe(RecipeSource.Collection(boxSet, "Box")))
            assertEquals(setOf(UUID(1, 3)) + (1..4).map { ep(2, 1, it) }, ids(result.main))
            assertTrue(server.queries.any { it.parentId == boxSet && !it.recursive })
            val filtered = catalog.resolve(recipe(RecipeSource.Collection(boxSet, "Box"), filters = RecipeFilters(yearFrom = 2000)))
            assertEquals(setOf(UUID(1, 3)), ids(filtered.main))
            val watched = catalog.resolve(recipe(RecipeSource.Collection(boxSet, "Box"), filters = RecipeFilters(unwatchedOnly = false)))
            assertTrue(UUID(1, 4) in ids(watched.main))
        }

    @Test
    fun `show-level filters apply to a show source and to a studio of shows`() =
        runTest {
            val fav = RecipeFilters(favoritesOnly = true)
            assertEquals(0, catalog.resolve(recipe(RecipeSource.Show(UUID(2, 1), "S"), filters = fav)).main.size)
            assertEquals(4, catalog.resolve(recipe(RecipeSource.Show(UUID(2, 2), "S"), filters = fav)).main.size)
            assertEquals(3, catalog.resolve(recipe(RecipeSource.Studio("Net A", RecipeMediaKind.SHOWS))).main.size)
        }

    @Test
    fun `a library gives movies and episodes, with show filters`() =
        runTest {
            val movies = catalog.resolve(recipe(RecipeSource.Library(moviesLib, "Movies")))
            assertEquals(setOf(UUID(1, 1), UUID(1, 2), UUID(1, 3), UUID(1, 6)), ids(movies.main))
            val shows = catalog.resolve(recipe(RecipeSource.Library(showsLib, "Shows")))
            assertEquals(7, shows.main.size)
            val old = catalog.resolve(recipe(RecipeSource.Library(showsLib, "Shows"), filters = RecipeFilters(yearTo = 1995)))
            assertEquals((1..4).map { ep(2, 1, it) }.toSet(), ids(old.main))
        }

    @Test
    fun `an item found twice is used once, by the first source, and counts for both`() =
        runTest {
            val result =
                catalog.resolve(recipe(RecipeSource.Show(UUID(2, 2), "S2"), RecipeSource.Genre("Drama", RecipeMediaKind.BOTH)))
            assertEquals(listOf(4, 5), result.perSource)
            assertEquals(5, result.main.size)
            assertTrue(result.main.filter { it.group == "series:${UUID(2, 2)}" }.all { it.sourceIndex == 0 })
            assertEquals("source:1", result.main.single { it.id == UUID(1, 3) }.group)
        }

    @Test
    fun `a source that finds nothing counts zero`() =
        runTest {
            val result = catalog.resolve(recipe(RecipeSource.Genre("Western"), RecipeSource.Show(UUID(2, 2), "S2")))
            assertEquals(listOf(0, 4), result.perSource)
        }

    @Test
    fun `fillers take every season, ignore the filters and carry tags`() =
        runTest {
            val filler = RecipeFiller(RecipeSource.Show(UUID(2, 1), "Bumps"))
            val filters = RecipeFilters(yearFrom = 2020, favoritesOnly = true)
            val result = catalog.resolve(recipe(RecipeSource.Show(UUID(2, 2), "S2"), filters = filters, filler = filler))
            // all 7 episodes of series 1 except the one without a runtime, played included
            assertEquals(6, result.fillers.size)
            assertTrue(result.fillers.all { it.sourceIndex == RecipeCatalog.FILLER_SOURCE })
            val tagged = catalog.resolve(recipe(RecipeSource.Show(UUID(2, 1), "S1"), filler = RecipeFiller(RecipeSource.Show(UUID(2, 2), "B"))))
            assertTrue(tagged.fillers.all { it.tags == listOf("bump") })
        }

    @Test
    fun `years of a range`() {
        assertEquals(listOf(1990, 1991, 1992), RecipeCatalog.years(RecipeFilters(yearFrom = 1990, yearTo = 1992)))
        assertEquals(emptyList<Int>(), RecipeCatalog.years(RecipeFilters()))
        assertEquals(2100, RecipeCatalog.years(RecipeFilters(yearFrom = 2000)).last())
    }
}
