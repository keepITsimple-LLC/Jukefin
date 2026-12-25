// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID
import kotlin.random.Random

/** Round 3b: opening blocks, unwatched-only fillers, Blocks suggestions */
class RecipeRound3bTest {
    private val minute = RecipeOrderEngine.TICKS_PER_MINUTE

    private fun show(
        group: String,
        count: Int,
        source: Int,
    ) = (1..count).map {
        RecipeCandidate(
            id = UUID.nameUUIDFromBytes("$group/$it/$source".toByteArray()),
            group = "series:$group",
            sourceIndex = source,
            season = 1,
            episode = it,
            runtimeTicks = 22 * minute,
            name = "$group $it",
        )
    }

    private fun fillers(
        count: Int,
        played: Int,
    ) = (1..count).map {
        RecipeCandidate(
            id = UUID.nameUUIDFromBytes("filler/$it".toByteArray()),
            group = "source:-1",
            sourceIndex = -1,
            played = it <= played,
            runtimeTicks = minute,
            name = "bump $it",
        )
    }

    private fun blocks(
        lead: List<RecipeBlock>,
        cycle: List<RecipeBlock>,
        maxItems: Int,
        filler: RecipeFiller? = null,
    ) = PlaylistRecipe(
        id = UUID(0, 1),
        name = "t",
        sources = listOf(RecipeSource.Genre("a"), RecipeSource.Genre("b"), RecipeSource.Genre("c")),
        order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks = cycle, leadBlocks = lead),
        maxItems = maxItems,
        filler = filler,
    )

    private fun pattern(list: List<RecipeCandidate>) = list.joinToString("") { it.group.removePrefix("series:") }

    private val leadTwoTwo = listOf(RecipeBlock(0, 2), RecipeBlock(1, 2))
    private val oneOne = listOf(RecipeBlock(0, 1), RecipeBlock(1, 1))

    @Test
    fun `opening 2 and 2, then a cycle of 1 and 1`() {
        val items = show("A", 20, 0) + show("B", 20, 1)
        repeat(5) { seed ->
            val result = RecipeOrderEngine.build(blocks(leadTwoTwo, oneOne, 12), items, emptyList(), Random(seed))
            assertEquals("AABBABABABAB", pattern(result.main))
        }
        assertNull(RecipeRules.problem(blocks(leadTwoTwo, oneOne, 12)))
    }

    @Test
    fun `episodes in order run through the opening into the cycle`() {
        val items = show("A", 20, 0) + show("B", 20, 1)
        val recipe = blocks(leadTwoTwo, oneOne, 12).let { it.copy(order = it.order.copy(episodesInOrder = true)) }
        val main = RecipeOrderEngine.build(recipe, items, emptyList(), Random(3)).main
        assertEquals((1..6).toList(), main.filter { it.group == "series:A" }.map { it.episode })
        assertEquals((1..6).toList(), main.filter { it.group == "series:B" }.map { it.episode })
    }

    @Test
    fun `a source that runs out in the opening is skipped, as in the cycle`() {
        val items = show("A", 1, 0) + show("B", 20, 1)
        val result = RecipeOrderEngine.build(blocks(leadTwoTwo, oneOne, 8), items, emptyList(), Random(1))
        assertEquals("ABBBBBBB", pattern(result.main))
    }

    @Test
    fun `the length can end inside the opening`() {
        val items = show("A", 20, 0) + show("B", 20, 1)
        assertEquals("AAB", pattern(RecipeOrderEngine.build(blocks(leadTwoTwo, oneOne, 3), items, emptyList(), Random(1)).main))
    }

    @Test
    fun `a source named only in the opening is played once and counts as used`() {
        val items = show("A", 20, 0) + show("B", 20, 1) + show("C", 20, 2)
        val lead = listOf(RecipeBlock(2, 3))
        val result = RecipeOrderEngine.build(blocks(lead, oneOne, 9), items, emptyList(), Random(1))
        assertEquals("CCCABABAB", pattern(result.main))
        assertEquals(setOf(0, 1, 2), RecipeOrderEngine.blockSources(blocks(lead, oneOne, 9).order))
    }

    @Test
    fun `no opening keeps the plain cycle`() {
        val items = show("A", 20, 0) + show("B", 20, 1)
        assertEquals("AABBAABB", pattern(RecipeOrderEngine.build(blocks(emptyList(), leadTwoTwo, 8), items, emptyList(), Random(1)).main))
    }

    @Test
    fun `lead blocks round trip and bad lead blocks are refused`() {
        val recipe = blocks(leadTwoTwo, oneOne, 12)
        assertEquals(recipe, RecipeStoreLayout.decodeJson(RecipeStoreLayout.encodeJson(recipe)))
        assertTrue(RecipeRules.problem(blocks(listOf(RecipeBlock(5, 1)), oneOne, 12)) != null)
        assertTrue(RecipeRules.problem(blocks(listOf(RecipeBlock(0, 0)), oneOne, 12)) != null)
        val old = """{"id":"${UUID(0, 1)}","name":"old","sources":[{"type":"genre","genre":"a"}],"order":{"mode":"BLOCKS","blocks":[{"sourceIndex":0,"count":1}]},"filler":{"source":{"type":"tag","tag":"b"}}}"""
        val read = RecipeStoreLayout.decodeJson(old)
        assertEquals(emptyList<RecipeBlock>(), read.order.leadBlocks)
        assertEquals(false, read.filler!!.unwatchedOnly)
    }

    // --- unwatched-only fillers

    private fun fillerRecipe(
        perGap: Int,
        unwatchedOnly: Boolean,
    ) = PlaylistRecipe(
        id = UUID(0, 1),
        name = "t",
        sources = listOf(RecipeSource.Genre("a")),
        filler = RecipeFiller(RecipeSource.Genre("f"), perGap = perGap, unwatchedOnly = unwatchedOnly),
    )

    private fun usedFillers(result: RecipeOrderResult) = result.entries.filter { it.sourceIndex == -1 }

    @Test
    fun `enough unwatched fillers, no watched filler is used`() {
        val main = show("A", 11, 0)
        val pool = fillers(40, played = 15)
        repeat(10) { seed ->
            val result = RecipeOrderEngine.build(fillerRecipe(3, true), main, pool, Random(seed))
            assertEquals(30, result.fillers)
            assertEquals(25, result.fillerPool)
            assertTrue(usedFillers(result).none { it.played })
            assertEquals(25, usedFillers(result).take(25).map { it.id }.distinct().size)
        }
    }

    @Test
    fun `fewer unwatched fillers than one gap, the watched ones are used again`() {
        val main = show("A", 5, 0)
        val result = RecipeOrderEngine.build(fillerRecipe(3, true), main, fillers(10, played = 8), Random(1))
        assertEquals(10, result.fillerPool)
        assertEquals(12, result.fillers)
        assertTrue(usedFillers(result).any { it.played })
    }

    @Test
    fun `no unwatched fillers, the whole pool is used`() {
        val main = show("A", 5, 0)
        val result = RecipeOrderEngine.build(fillerRecipe(2, true), main, fillers(6, played = 6), Random(1))
        assertEquals(6, result.fillerPool)
        assertEquals(8, result.fillers)
    }

    @Test
    fun `without the switch watched fillers are used`() {
        val main = show("A", 11, 0)
        val result = RecipeOrderEngine.build(fillerRecipe(3, false), main, fillers(40, played = 15), Random(1))
        assertEquals(40, result.fillerPool)
        assertTrue(usedFillers(result).any { it.played })
    }

    // --- suggestions

    private val a = UUID(1, 1)
    private val b = UUID(1, 2)

    private fun entries(seq: String) =
        seq.map { RecipeSuggestEntry(if (it == 'A') a else b, "Show $it", 22 * minute) }

    @Test
    fun `an opening then alternation of two shows is suggested as Blocks with lead blocks`() {
        val recipe = RecipeSuggest.fromEntries(UUID(9, 9), UUID(8, 8), "Two", entries("AABBABABABABAB"))!!
        assertEquals(listOf(a, b), recipe.sources.map { (it as RecipeSource.Show).seriesId })
        assertEquals(RecipeOrderMode.BLOCKS, recipe.order.mode)
        assertEquals(leadTwoTwo, recipe.order.leadBlocks)
        assertEquals(oneOne, recipe.order.blocks)
        assertNull(RecipeRules.problem(recipe))
    }

    @Test
    fun `the old script's order with a tail where one show ran out is recognised`() {
        val recipe = RecipeSuggest.fromEntries(UUID(9, 9), UUID(8, 8), "Two", entries("BBAABABABAAAAA"))!!
        assertEquals(listOf(b, a), recipe.sources.map { (it as RecipeSource.Show).seriesId })
        assertEquals(leadTwoTwo, recipe.order.leadBlocks)
    }

    @Test
    fun `a repeating cycle of two shows is suggested as Blocks without lead blocks`() {
        val recipe = RecipeSuggest.fromEntries(UUID(9, 9), UUID(8, 8), "Two", entries("AABBBAABBBAAB"))!!
        assertEquals(RecipeOrderMode.BLOCKS, recipe.order.mode)
        assertEquals(emptyList<RecipeBlock>(), recipe.order.leadBlocks)
        assertEquals(listOf(RecipeBlock(0, 2), RecipeBlock(1, 3)), recipe.order.blocks)
    }

    @Test
    fun `two shows without a rhythm stay an even rotation`() {
        val recipe = RecipeSuggest.fromEntries(UUID(9, 9), UUID(8, 8), "Two", entries("ABBABAABBBAB"))!!
        assertEquals(RecipeOrderMode.EVEN_ROTATION, recipe.order.mode)
    }

    @Test
    fun `lead blocks with fillers between are still recognised`() {
        val bump = RecipeSuggestEntry(UUID(1, 3), "Bumps", minute / 2)
        val seq = entries("AABBABABABAB")
        val withBumps = seq.flatMapIndexed { i, e -> if (i < seq.size - 1) listOf(e, bump, bump) else listOf(e) }
        val recipe = RecipeSuggest.fromEntries(UUID(9, 9), UUID(8, 8), "Two", withBumps)!!
        assertEquals(leadTwoTwo, recipe.order.leadBlocks)
        assertEquals(2, recipe.filler!!.perGap)
        assertEquals(12, recipe.maxItems)
    }
}
