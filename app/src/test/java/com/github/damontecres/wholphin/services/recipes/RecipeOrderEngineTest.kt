// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID
import kotlin.random.Random

class RecipeOrderEngineTest {
    private val minute = RecipeOrderEngine.TICKS_PER_MINUTE

    private fun item(
        group: String,
        n: Int,
        source: Int = 0,
        season: Int = 1,
        played: Boolean = false,
        minutes: Long = 22,
        name: String = "$group $season x $n",
        tags: List<String> = emptyList(),
        inGroup: String = "series:$group",
    ) = RecipeCandidate(
        id = UUID.nameUUIDFromBytes("$group/$season/$n/$source/$name".toByteArray()),
        group = inGroup,
        sourceIndex = source,
        season = season,
        episode = n,
        played = played,
        runtimeTicks = minutes * minute,
        name = name,
        tags = tags,
    )

    private fun show(
        group: String,
        count: Int,
        source: Int = 0,
        played: Boolean = false,
    ) = (1..count).map { item(group, it, source, played = played) }

    private fun recipe(
        sources: Int = 1,
        order: RecipeOrder = RecipeOrder(),
        maxItems: Int = 150,
        filler: RecipeFiller? = null,
        filters: RecipeFilters = RecipeFilters(),
        watchedAfterUnwatched: Boolean = false,
    ) = PlaylistRecipe(
        id = UUID(0, 1),
        name = "test",
        sources = List(sources) { RecipeSource.Genre("g$it") },
        order = order,
        maxItems = maxItems,
        filler = filler,
        filters = filters,
        watchedAfterUnwatched = watchedAfterUnwatched,
    )

    private fun repeats(list: List<RecipeCandidate>) = list.zipWithNext().count { (a, b) -> a.group == b.group }

    private fun groups(list: List<RecipeCandidate>) = list.map { it.group.removePrefix("series:") }

    private fun build(
        recipe: PlaylistRecipe,
        main: List<RecipeCandidate>,
        fillers: List<RecipeCandidate> = emptyList(),
        seed: Int = 1,
    ) = RecipeOrderEngine.build(recipe, main, fillers, Random(seed))

    // --- Shuffle

    @Test
    fun `shuffle uses every item once when under the length`() {
        val items = show("A", 10) + show("B", 5) + show("C", 3)
        val result = build(recipe(order = RecipeOrder(noBackToBack = false)), items)
        assertEquals(18, result.main.size)
        assertEquals(items.map { it.id }.toSet(), result.main.map { it.id }.toSet())
        assertEquals(18, result.matched)
        assertEquals(result.main, result.entries)
    }

    @Test
    fun `shuffle cut to the length keeps every show`() {
        val items = show("A", 30) + show("B", 30) + show("C", 2)
        repeat(30) { seed ->
            val result = build(recipe(maxItems = 5, order = RecipeOrder(noBackToBack = false)), items, seed = seed)
            assertEquals(5, result.main.size)
            assertEquals(5, result.main.map { it.id }.distinct().size)
            assertEquals("seed $seed", setOf("A", "B", "C"), groups(result.main).toSet())
            assertEquals(62, result.matched)
        }
    }

    @Test
    fun `shuffle without back to back has no neighbours of one show`() {
        val items = show("A", 10) + show("B", 10) + show("C", 10)
        repeat(50) { seed ->
            val result = build(recipe(), items, seed = seed)
            assertEquals(30, result.main.size)
            assertEquals("seed $seed", 0, repeats(result.main))
        }
    }

    @Test
    fun `spread keeps the unavoidable repeats to the minimum`() {
        val items = show("A", 10) + show("B", 3)
        val result = build(recipe(), items)
        assertEquals(13, result.main.size)
        assertEquals(6, RecipeOrderEngine.unavoidableRepeats(items))
        assertEquals(6, repeats(result.main))
    }

    @Test
    fun `spread is never worse than the minimum on random data`() {
        repeat(200) { seed ->
            val random = Random(seed)
            val items = (0 until random.nextInt(1, 6)).flatMap { g -> show("G$g", random.nextInt(1, 12)) }.shuffled(random)
            val spread = RecipeOrderEngine.spread(items, Random(seed))
            assertEquals(items.map { it.id }.toSet(), spread.map { it.id }.toSet())
            assertEquals(items.size, spread.size)
            assertEquals("seed $seed", RecipeOrderEngine.unavoidableRepeats(items), repeats(spread))
        }
    }

    @Test
    fun `one show only gives all its episodes`() {
        val result = build(recipe(), show("A", 7))
        assertEquals(7, result.main.size)
        assertEquals(6, repeats(result.main))
    }

    // --- Even rotation

    @Test
    fun `even rotation takes the same number from every show`() {
        val items = show("A", 30) + show("B", 5) + show("C", 5)
        repeat(10) { seed ->
            val result = build(recipe(maxItems = 12, order = RecipeOrder(RecipeOrderMode.EVEN_ROTATION)), items, seed = seed)
            assertEquals(mapOf("A" to 4, "B" to 4, "C" to 4), groups(result.main).groupingBy { it }.eachCount())
            assertEquals("seed $seed", 0, repeats(result.main))
        }
    }

    @Test
    fun `even rotation gives the slots of a show that ran out to the others`() {
        val items = show("A", 30) + show("B", 5) + show("C", 5)
        val result = build(recipe(maxItems = 20, order = RecipeOrder(RecipeOrderMode.EVEN_ROTATION)), items)
        assertEquals(mapOf("A" to 10, "B" to 5, "C" to 5), groups(result.main).groupingBy { it }.eachCount())
        assertEquals(0, repeats(result.main))
    }

    @Test
    fun `episodes in order keep each show in season and episode order`() {
        val a = (1..6).map { item("A", it, season = 1) } + (1..4).map { item("A", it, season = 2) }
        val b = (1..8).map { item("B", it, season = 3) }
        for (mode in listOf(RecipeOrderMode.SHUFFLE, RecipeOrderMode.EVEN_ROTATION)) {
            repeat(10) { seed ->
                val result = build(recipe(order = RecipeOrder(mode, episodesInOrder = true)), (a + b).shuffled(Random(seed)), seed = seed)
                assertEquals(18, result.main.size)
                for (g in listOf("series:A", "series:B")) {
                    val seq = result.main.filter { it.group == g }.map { it.season!! * 100 + it.episode!! }
                    assertEquals("$mode seed $seed $g", seq.sorted(), seq)
                }
                assertEquals("$mode seed $seed", RecipeOrderEngine.unavoidableRepeats(a + b), repeats(result.main))
            }
        }
    }

    // --- Blocks

    @Test
    fun `blocks of two from two shows repeat the cycle`() {
        val items = show("A", 8, source = 0) + show("B", 8, source = 1)
        val order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks = listOf(RecipeBlock(0, 2), RecipeBlock(1, 2)))
        val result = build(recipe(sources = 2, order = order, maxItems = 12), items)
        assertEquals("AABBAABBAABB", groups(result.main).joinToString(""))
    }

    @Test
    fun `blocks skip a source that ran out`() {
        val items = show("A", 3, source = 0) + show("B", 8, source = 1)
        val order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks = listOf(RecipeBlock(0, 2), RecipeBlock(1, 2)))
        val result = build(recipe(sources = 2, order = order, maxItems = 20), items)
        assertEquals("AABBABBBBBB", groups(result.main).joinToString(""))
    }

    @Test
    fun `blocks rotate the shows of one source inside its turns`() {
        val items = show("X", 5, source = 0) + show("Y", 5, source = 0) + show("Z", 10, source = 1)
        val order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks = listOf(RecipeBlock(0, 2), RecipeBlock(1, 1)))
        repeat(10) { seed ->
            val g = groups(build(recipe(sources = 2, order = order, maxItems = 9), items, seed = seed).main)
            assertEquals(9, g.size)
            for (start in listOf(0, 3, 6)) {
                assertEquals("seed $seed", setOf("X", "Y"), setOf(g[start], g[start + 1]))
                assertEquals("Z", g[start + 2])
            }
        }
    }

    @Test
    fun `blocks with a source that found nothing use the others`() {
        val items = show("A", 4, source = 0)
        val order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks = listOf(RecipeBlock(0, 2), RecipeBlock(1, 2)))
        val result = build(recipe(sources = 2, order = order), items)
        assertEquals("AAAA", groups(result.main).joinToString(""))
    }

    @Test
    fun `blocks leave out sources no block names`() {
        val items = show("A", 4, source = 0) + show("B", 4, source = 1)
        val order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks = listOf(RecipeBlock(0, 1)))
        val result = build(recipe(sources = 2, order = order), items)
        assertEquals("AAAA", groups(result.main).joinToString(""))
    }

    // --- Anchor

    @Test
    fun `anchor runs of two with one other item between`() {
        val items = show("A", 20, source = 0) + show("B", 10, source = 1) + show("C", 10, source = 1)
        val order = RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 0, anchorRun = 2)
        repeat(10) { seed ->
            val g = groups(build(recipe(sources = 2, order = order, maxItems = 11), items, seed = seed).main)
            assertEquals(11, g.size)
            g.forEachIndexed { i, group ->
                if (i % 3 == 2) assertTrue("seed $seed $g", group != "A") else assertEquals("seed $seed $g", "A", group)
            }
        }
    }

    @Test
    fun `anchor that runs short keeps the rhythm while it lasts, then spreads the others`() {
        val items = show("A", 4, source = 0) + show("B", 10, source = 1) + show("C", 10, source = 1)
        val order = RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 0, anchorRun = 2)
        repeat(10) { seed ->
            val g = groups(build(recipe(sources = 2, order = order, maxItems = 11), items, seed = seed).main)
            assertEquals(11, g.size)
            assertEquals(listOf("A", "A"), g.subList(0, 2))
            assertTrue(g[2] != "A")
            assertEquals(listOf("A", "A"), g.subList(3, 5))
            assertTrue(g.drop(5).none { it == "A" })
            assertEquals("seed $seed $g", 0, g.drop(4).zipWithNext().count { (x, y) -> x == y })
        }
    }

    @Test
    fun `anchor that found nothing gives the others spread`() {
        val items = show("B", 5, source = 1) + show("C", 5, source = 1)
        val order = RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 0, anchorRun = 2)
        val result = build(recipe(sources = 2, order = order), items)
        assertEquals(10, result.main.size)
        assertEquals(0, repeats(result.main))
    }

    // --- Played state, runtime, length

    @Test
    fun `unwatched only leaves out played items`() {
        val items = show("A", 5) + show("B", 5, played = true)
        val result = build(recipe(), items)
        assertEquals(5, result.main.size)
        assertTrue(result.main.none { it.played })
        assertEquals(5, result.matched)
    }

    @Test
    fun `watched after unwatched puts the unwatched first`() {
        val items = show("A", 5) + show("B", 5, played = true) + show("C", 3, played = true)
        val result =
            build(recipe(filters = RecipeFilters(unwatchedOnly = false), watchedAfterUnwatched = true, maxItems = 9), items)
        assertEquals(9, result.main.size)
        assertTrue(result.main.take(5).none { it.played })
        assertTrue(result.main.drop(5).all { it.played })
    }

    @Test
    fun `runtime range is checked in the app`() {
        val items = listOf(item("A", 1, minutes = 5), item("A", 2, minutes = 10), item("A", 3, minutes = 30), item("A", 4, minutes = 31))
        val result = build(recipe(filters = RecipeFilters(minRuntimeMinutes = 10, maxRuntimeMinutes = 30)), items)
        assertEquals(setOf(2, 3), result.main.map { it.episode }.toSet())
    }

    @Test
    fun `fewer items than the length uses them all, and an item found twice is used once`() {
        val items = show("A", 3) + show("A", 3)
        val result = build(recipe(maxItems = 500), items)
        assertEquals(3, result.main.size)
    }

    @Test
    fun `nothing in gives nothing out`() {
        val result = build(recipe(filler = RecipeFiller(RecipeSource.Genre("f"))), emptyList(), show("F", 10))
        assertEquals(0, result.main.size)
        assertEquals(0, result.entries.size)
        assertEquals(0, result.fillers)
        val empty = RecipeOrderEngine.build(recipe(sources = 0), emptyList(), emptyList(), Random(1))
        assertEquals(0, empty.entries.size)
    }

    @Test
    fun `the length is capped at the maximum`() {
        val items = (0 until 12).flatMap { show("S$it", 50) }
        val result = build(recipe(maxItems = 10_000, order = RecipeOrder(RecipeOrderMode.EVEN_ROTATION)), items)
        assertEquals(PlaylistRecipe.MAX_MAX_ITEMS, result.main.size)
    }

    @Test
    fun `the same seed gives the same playlist and another seed another`() {
        val items = show("A", 20) + show("B", 20) + show("C", 20)
        val fillers = show("F", 40).map { it.copy(group = "source:-1", sourceIndex = -1) }
        val r = recipe(order = RecipeOrder(RecipeOrderMode.EVEN_ROTATION), filler = RecipeFiller(RecipeSource.Genre("f"), perGap = 2))
        assertEquals(build(r, items, fillers, 7).entries, build(r, items, fillers, 7).entries)
        assertNotEquals(build(r, items, fillers, 7).entries, build(r, items, fillers, 8).entries)
    }

    // --- Fillers

    private fun fillers(
        count: Int,
        prefix: String = "bump",
    ) = (1..count).map { item("F", it, source = -1, minutes = 1, name = "$prefix $it", inGroup = "source:-1") }

    private fun gapsOf(
        entries: List<RecipeCandidate>,
        main: List<RecipeCandidate>,
    ): List<List<RecipeCandidate>> {
        val mainIds = main.map { it.id }.toSet()
        val gaps = mutableListOf<MutableList<RecipeCandidate>>()
        entries.forEach { e ->
            if (e.id in mainIds) gaps.add(mutableListOf()) else gaps.last().add(e)
        }
        return gaps
    }

    @Test
    fun `fillers per gap between main items only, no repeats while the pool lasts`() {
        val main = show("A", 10)
        val result = build(recipe(filler = RecipeFiller(RecipeSource.Genre("f"), perGap = 3)), main, fillers(50))
        assertEquals(10, result.main.size)
        assertEquals(27, result.fillers)
        assertEquals(37, result.entries.size)
        assertEquals(50, result.fillerPool)
        assertTrue(result.entries.first().group == "series:A" && result.entries.last().group == "series:A")
        val gaps = gapsOf(result.entries, result.main)
        assertEquals(10, gaps.size)
        assertTrue(gaps.dropLast(1).all { it.size == 3 })
        assertTrue(gaps.last().isEmpty())
        val used = result.entries.filter { it.sourceIndex == -1 }
        assertEquals(27, used.map { it.id }.distinct().size)
    }

    @Test
    fun `a small filler pool is used up before any filler repeats`() {
        val main = show("A", 10)
        val result = build(recipe(filler = RecipeFiller(RecipeSource.Genre("f"), perGap = 3)), main, fillers(10))
        assertEquals(27, result.fillers)
        val used = result.entries.filter { it.sourceIndex == -1 }.map { it.id }
        assertEquals(10, used.take(10).distinct().size)
        assertEquals(10, used.subList(10, 20).distinct().size)
        gapsOf(result.entries, result.main).forEach { gap -> assertEquals(gap.size, gap.map { it.id }.distinct().size) }
    }

    @Test
    fun `a filler pool smaller than one gap gives each gap the whole pool`() {
        val main = show("A", 10)
        val result = build(recipe(filler = RecipeFiller(RecipeSource.Genre("f"), perGap = 3)), main, fillers(2))
        assertEquals(18, result.fillers)
        gapsOf(result.entries, result.main).dropLast(1).forEach { gap ->
            assertEquals(2, gap.size)
            assertEquals(2, gap.map { it.id }.distinct().size)
        }
    }

    @Test
    fun `filler exclusions by name and tag, and main items are never fillers`() {
        val main = show("A", 4)
        val pool =
            fillers(5) +
                fillers(3, prefix = "Promo bump") +
                listOf(item("F", 99, source = -1, name = "tagged", tags = listOf("PROMO"), inGroup = "source:-1")) +
                main.first()
        val filler = RecipeFiller(RecipeSource.Genre("f"), perGap = 1, excludeNameContains = listOf("promo"), excludeTags = listOf("Promo"))
        val result = build(recipe(filler = filler), main, pool)
        assertEquals(5, result.fillerPool)
        val used = result.entries.filter { it.sourceIndex == -1 }
        assertEquals(3, used.size)
        assertTrue(used.all { it.name.startsWith("bump") })
    }

    @Test
    fun `fillers ignore the unwatched filter`() {
        val main = show("A", 3)
        val pool = fillers(4).map { it.copy(played = true) }
        val result = build(recipe(filler = RecipeFiller(RecipeSource.Genre("f"), perGap = 2)), main, pool)
        assertEquals(4, result.fillers)
    }

    @Test
    fun `one main item gets no fillers`() {
        val result = build(recipe(filler = RecipeFiller(RecipeSource.Genre("f"), perGap = 2)), show("A", 1), fillers(5))
        assertEquals(1, result.entries.size)
        assertEquals(0, result.fillers)
    }
}
