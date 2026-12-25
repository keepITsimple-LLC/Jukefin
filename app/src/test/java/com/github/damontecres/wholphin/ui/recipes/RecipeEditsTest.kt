// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.recipes

import com.github.damontecres.wholphin.services.recipes.PlaylistRecipe
import com.github.damontecres.wholphin.services.recipes.RecipeBlock
import com.github.damontecres.wholphin.services.recipes.RecipeFiller
import com.github.damontecres.wholphin.services.recipes.RecipeMediaKind
import com.github.damontecres.wholphin.services.recipes.RecipeOption
import com.github.damontecres.wholphin.services.recipes.RecipeOptionKind
import com.github.damontecres.wholphin.services.recipes.RecipeOrder
import com.github.damontecres.wholphin.services.recipes.RecipeOrderMode
import com.github.damontecres.wholphin.services.recipes.RecipeRules
import com.github.damontecres.wholphin.services.recipes.RecipeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class RecipeEditsTest {
    private fun show(name: String) = RecipeSource.Show(seriesId = UUID.nameUUIDFromBytes(name.toByteArray()), label = name)

    private val a = show("A")
    private val b = show("B")
    private val c = show("C")
    private val d = show("D")

    private fun recipe(
        sources: List<RecipeSource> = listOf(a, b, c),
        order: RecipeOrder = RecipeOrder(),
    ) = PlaylistRecipe(id = UUID.randomUUID(), name = "Test", sources = sources, order = order)

    private fun blocks(vararg pairs: Pair<Int, Int>) = pairs.map { RecipeBlock(it.first, it.second) }

    private fun assertValid(recipe: PlaylistRecipe) = assertNull(RecipeRules.problem(recipe))

    @Test
    fun `add sources appends and skips duplicates`() {
        val start = recipe(sources = listOf(a))
        val result = RecipeEdits.addSources(start, listOf(b, a.copy(label = "A again"), b, c))
        assertEquals(listOf(a, b, c), result.sources)
    }

    @Test
    fun `add sources stops at the maximum`() {
        val many = (1..PlaylistRecipe.MAX_SOURCES).map { show("S$it") }
        val start = recipe(sources = many)
        assertSame(start, RecipeEdits.addSources(start, listOf(show("one more"))))
    }

    @Test
    fun `same source compares names case-insensitively and needs the same kind`() {
        assertTrue(RecipeEdits.sameSource(RecipeSource.Genre("Comedy"), RecipeSource.Genre("comedy")))
        assertTrue(!RecipeEdits.sameSource(RecipeSource.Genre("Comedy", RecipeMediaKind.MOVIES), RecipeSource.Genre("Comedy")))
        assertTrue(!RecipeEdits.sameSource(RecipeSource.Genre("Comedy"), RecipeSource.Tag("Comedy")))
    }

    @Test
    fun `removing a source drops its blocks and shifts later indices`() {
        val start = recipe(sources = listOf(a, b, c), order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks(0 to 2, 1 to 3, 2 to 1, 1 to 1)))
        val result = RecipeEdits.removeSource(start, 1)
        assertEquals(listOf(a, c), result.sources)
        assertEquals(blocks(0 to 2, 1 to 1), result.order.blocks)
        assertValid(result)
    }

    @Test
    fun `removing the only source of every block leaves one block per remaining source`() {
        val start = recipe(sources = listOf(a, b, c), order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks(1 to 4)))
        val result = RecipeEdits.removeSource(start, 1)
        assertEquals(blocks(0 to RecipeEdits.DEFAULT_BLOCK_COUNT, 1 to RecipeEdits.DEFAULT_BLOCK_COUNT), result.order.blocks)
        assertValid(result)
    }

    @Test
    fun `removing the anchor makes the first remaining source the anchor`() {
        val start = recipe(order = RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 1, anchorRun = 2))
        val result = RecipeEdits.removeSource(start, 1)
        assertEquals(0, result.order.anchorSource)
        assertValid(result)
    }

    @Test
    fun `removing a source before the anchor keeps pointing at the anchor`() {
        val start = recipe(order = RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 2))
        val result = RecipeEdits.removeSource(start, 0)
        assertEquals(1, result.order.anchorSource)
        assertEquals(c, result.sources[result.order.anchorSource!!])
        assertValid(result)
    }

    @Test
    fun `removing a source after the anchor leaves the anchor alone`() {
        val start = recipe(order = RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 0))
        val result = RecipeEdits.removeSource(start, 2)
        assertEquals(0, result.order.anchorSource)
        assertValid(result)
    }

    @Test
    fun `removing the last source leaves no dangling index`() {
        val start = recipe(sources = listOf(a), order = RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 0, blocks = blocks(0 to 2)))
        val result = RecipeEdits.removeSource(start, 0)
        assertTrue(result.sources.isEmpty())
        assertNull(result.order.anchorSource)
        assertTrue(result.order.blocks.isEmpty())
        assertEquals("Add at least one source.", RecipeRules.problem(result))
    }

    @Test
    fun `removing an index out of range changes nothing`() {
        val start = recipe()
        assertSame(start, RecipeEdits.removeSource(start, 5))
        assertSame(start, RecipeEdits.removeSource(start, -1))
    }

    @Test
    fun `moving a source keeps blocks and anchor on their sources`() {
        val start =
            recipe(
                sources = listOf(a, b, c, d),
                order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks(0 to 1, 1 to 2, 3 to 3), anchorSource = 3),
            )
        val result = RecipeEdits.moveSource(start, 3, 0)
        assertEquals(listOf(d, a, b, c), result.sources)
        // Each block still names the same show
        start.order.blocks.zip(result.order.blocks).forEach { (before, after) ->
            assertEquals(start.sources[before.sourceIndex], result.sources[after.sourceIndex])
            assertEquals(before.count, after.count)
        }
        assertEquals(d, result.sources[result.order.anchorSource!!])
        assertValid(result)
    }

    @Test
    fun `moved index covers every position`() {
        val list = listOf("a", "b", "c", "d", "e")
        for (from in list.indices) {
            for (to in list.indices) {
                val moved = list.toMutableList().apply { add(to, removeAt(from)) }
                list.indices.forEach { i ->
                    assertEquals("from=$from to=$to i=$i", list[i], moved[RecipeEdits.movedIndex(i, from, to)])
                }
            }
        }
    }

    @Test
    fun `switching to blocks without blocks makes one per source`() {
        val result = RecipeEdits.setMode(recipe(), RecipeOrderMode.BLOCKS)
        assertEquals(RecipeOrderMode.BLOCKS, result.order.mode)
        assertEquals(3, result.order.blocks.size)
        assertValid(result)
    }

    @Test
    fun `switching to anchor without an anchor takes the first source`() {
        val result = RecipeEdits.setMode(recipe(), RecipeOrderMode.ANCHOR)
        assertEquals(0, result.order.anchorSource)
        assertValid(result)
    }

    @Test
    fun `blocks chosen before any source get their defaults when sources come`() {
        val empty = RecipeEdits.setMode(recipe(sources = emptyList()), RecipeOrderMode.BLOCKS)
        assertTrue(empty.order.blocks.isEmpty())
        val result = RecipeEdits.addSources(empty, listOf(a, b))
        assertEquals(blocks(0 to 2, 1 to 2), result.order.blocks)
        assertValid(result)
    }

    @Test
    fun `two shows in blocks of two`() {
        var r = RecipeEdits.addSources(recipe(sources = emptyList()), listOf(a, b))
        r = RecipeEdits.setMode(r, RecipeOrderMode.BLOCKS)
        assertEquals(blocks(0 to 2, 1 to 2), r.order.blocks)
    }

    @Test
    fun `add, edit, move and remove blocks`() {
        var r = RecipeEdits.setMode(recipe(sources = listOf(a, b)), RecipeOrderMode.BLOCKS)
        r = RecipeEdits.addBlock(r)
        assertEquals(3, r.order.blocks.size)
        r = RecipeEdits.setBlockSource(r, 2, 1)
        r = RecipeEdits.setBlockCount(r, 2, 5)
        assertEquals(RecipeBlock(1, 5), r.order.blocks[2])
        r = RecipeEdits.moveBlock(r, 2, 0)
        assertEquals(RecipeBlock(1, 5), r.order.blocks[0])
        r = RecipeEdits.removeBlock(r, 0)
        assertEquals(blocks(0 to 2, 1 to 2), r.order.blocks)
        // Out of range: unchanged
        assertSame(r, RecipeEdits.setBlockSource(r, 0, 9))
        assertSame(r, RecipeEdits.removeBlock(r, 9))
        assertEquals(RecipeEdits.MAX_BLOCK_COUNT, RecipeEdits.setBlockCount(r, 0, 999).order.blocks[0].count)
        assertEquals(1, RecipeEdits.setBlockCount(r, 0, 0).order.blocks[0].count)
        assertValid(r)
    }

    @Test
    fun `replacing a source keeps its position`() {
        val start = recipe(order = RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 1))
        val result = RecipeEdits.replaceSource(start, 1, d)
        assertEquals(listOf(a, d, c), result.sources)
        assertEquals(1, result.order.anchorSource)
    }

    @Test
    fun `anchor run stays in range`() {
        assertEquals(1, RecipeEdits.setAnchorRun(recipe(), 0).order.anchorRun)
        assertEquals(RecipeEdits.MAX_ANCHOR_RUN, RecipeEdits.setAnchorRun(recipe(), 99).order.anchorRun)
    }

    @Test
    fun `seasons and lists are parsed leniently`() {
        assertEquals(listOf(1, 2, 5), RecipeEdits.parseSeasons(" 5, 1;2 x 2"))
        assertEquals(emptyList<Int>(), RecipeEdits.parseSeasons(""))
        assertEquals(listOf("promo", "trailer"), RecipeEdits.parseList("promo, , trailer,promo"))
    }

    @Test
    fun `removing a source drops its opening blocks and shifts later ones`() {
        val start =
            recipe(
                sources = listOf(a, b, c),
                order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks = blocks(0 to 1, 2 to 1), leadBlocks = blocks(0 to 2, 1 to 2, 2 to 3)),
            )
        val result = RecipeEdits.removeSource(start, 1)
        assertEquals(blocks(0 to 2, 1 to 3), result.order.leadBlocks)
        assertEquals(blocks(0 to 1, 1 to 1), result.order.blocks)
        assertValid(result)
    }

    @Test
    fun `removing the only source of the cycle keeps the opening and makes a cycle`() {
        val start =
            recipe(
                sources = listOf(a, b),
                order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks = blocks(1 to 1), leadBlocks = blocks(0 to 2, 1 to 2)),
            )
        val result = RecipeEdits.removeSource(start, 1)
        assertEquals(blocks(0 to 2), result.order.leadBlocks)
        assertEquals(blocks(0 to RecipeEdits.DEFAULT_BLOCK_COUNT), result.order.blocks)
        assertValid(result)
    }

    @Test
    fun `moving a source keeps opening blocks on their sources`() {
        val start =
            recipe(
                sources = listOf(a, b, c),
                order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks = blocks(0 to 1, 1 to 1), leadBlocks = blocks(0 to 2, 1 to 2, 2 to 1)),
            )
        val result = RecipeEdits.moveSource(start, 0, 2)
        assertEquals(listOf(b, c, a), result.sources)
        start.order.leadBlocks.zip(result.order.leadBlocks).forEach { (before, after) ->
            assertEquals(start.sources[before.sourceIndex], result.sources[after.sourceIndex])
        }
        assertValid(result)
    }

    @Test
    fun `two shows with an opening of 2 and 2, then 1 and 1`() {
        var r = RecipeEdits.setMode(recipe(sources = listOf(a, b)), RecipeOrderMode.BLOCKS)
        r = RecipeEdits.setBlockCount(r, 0, 1)
        r = RecipeEdits.setBlockCount(r, 1, 1)
        r = RecipeEdits.addLeadBlock(r)
        r = RecipeEdits.addLeadBlock(r)
        assertEquals(blocks(0 to 2, 1 to 2), r.order.leadBlocks)
        assertEquals(blocks(0 to 1, 1 to 1), r.order.blocks)
        assertValid(r)
    }

    @Test
    fun `edit, move and remove opening blocks`() {
        var r = RecipeEdits.setMode(recipe(sources = listOf(a, b, c)), RecipeOrderMode.BLOCKS)
        r = RecipeEdits.addLeadBlock(r)
        r = RecipeEdits.addLeadBlock(r)
        r = RecipeEdits.setLeadBlockSource(r, 1, 2)
        r = RecipeEdits.setLeadBlockCount(r, 1, 4)
        assertEquals(blocks(0 to 2, 2 to 4), r.order.leadBlocks)
        r = RecipeEdits.moveLeadBlock(r, 1, 0)
        assertEquals(blocks(2 to 4, 0 to 2), r.order.leadBlocks)
        assertSame(r, RecipeEdits.setLeadBlockSource(r, 0, 7))
        assertEquals(RecipeEdits.MAX_BLOCK_COUNT, RecipeEdits.setLeadBlockCount(r, 0, 99).order.leadBlocks[0].count)
        r = RecipeEdits.removeLeadBlock(r, 0)
        assertEquals(blocks(0 to 2), r.order.leadBlocks)
        assertSame(r, RecipeEdits.removeLeadBlock(r, 5))
        assertValid(r)
        // The cycle is untouched by opening edits
        assertEquals(3, r.order.blocks.size)
    }

    @Test
    fun `season choice maps to seasons and specials`() {
        val show = RecipeSource.Show(UUID.randomUUID(), "S")
        assertEquals(emptySet<Int>(), RecipeEdits.selectedSeasons(show))
        val two = RecipeEdits.withSelectedSeasons(show, setOf(2, 1))
        assertEquals(listOf(1, 2), two.seasons)
        assertTrue(!two.includeSpecials)
        val withSpecials = RecipeEdits.withSelectedSeasons(show, setOf(0, 3))
        assertEquals(listOf(0, 3), withSpecials.seasons)
        assertTrue(withSpecials.includeSpecials)
        assertEquals(setOf(0, 3), RecipeEdits.selectedSeasons(withSpecials))
        // Nothing ticked: all seasons, the specials switch stays
        val all = RecipeEdits.withSelectedSeasons(withSpecials, emptySet())
        assertTrue(all.seasons.isEmpty())
        assertTrue(all.includeSpecials)
        assertEquals(emptySet<Int>(), RecipeEdits.selectedSeasons(all))
    }

    @Test
    fun `options become sources`() {
        val id = UUID.randomUUID()
        assertEquals(
            RecipeSource.Show(id, "Show"),
            RecipeEditorViewModel.toSource(RecipeOptionKind.SHOWS, RecipeMediaKind.BOTH, RecipeOption(id, "Show")),
        )
        assertNull(RecipeEditorViewModel.toSource(RecipeOptionKind.SHOWS, RecipeMediaKind.BOTH, RecipeOption(null, "No id")))
        assertEquals(
            RecipeSource.Genre("Drama", RecipeMediaKind.MOVIES),
            RecipeEditorViewModel.toSource(RecipeOptionKind.GENRES, RecipeMediaKind.MOVIES, RecipeOption(null, "Drama")),
        )
        assertEquals(
            RecipeSource.Collection(id, "Box"),
            RecipeEditorViewModel.toSource(RecipeOptionKind.COLLECTIONS, RecipeMediaKind.BOTH, RecipeOption(id, "Box")),
        )
        assertNull(RecipeEditorViewModel.toSource(RecipeOptionKind.OFFICIAL_RATINGS, RecipeMediaKind.BOTH, RecipeOption(null, "PG")))
    }

    @Test
    fun `back to back is set on shows only and keeps the recipe valid`() {
        val genre = RecipeSource.Genre("Drama")
        val start = recipe(sources = listOf(a, genre, b), order = RecipeOrder(RecipeOrderMode.EVEN_ROTATION))
        val on = RecipeEdits.setAllowBackToBack(start, 0, true)
        assertTrue((on.sources[0] as RecipeSource.Show).allowBackToBack)
        assertEquals(start.sources.drop(1), on.sources.drop(1))
        assertEquals(start.order, on.order)
        assertValid(on)
        assertEquals(1, RecipeEdits.backToBackShows(on))
        // Already set, not a show, out of range: unchanged
        assertSame(on, RecipeEdits.setAllowBackToBack(on, 0, true))
        assertSame(on, RecipeEdits.setAllowBackToBack(on, 1, true))
        assertSame(on, RecipeEdits.setAllowBackToBack(on, 7, true))
        // Without "never two in a row" every source may repeat, so none is counted
        assertEquals(0, RecipeEdits.backToBackShows(on.copy(order = on.order.copy(noBackToBack = false))))
        assertEquals(start.sources, RecipeEdits.setAllowBackToBack(on, 0, false).sources)
    }

    @Test
    fun `removing a back-to-back show that is the anchor keeps the order valid`() {
        val start =
            RecipeEdits.setAllowBackToBack(
                recipe(order = RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 1, anchorRun = 3)),
                1,
                true,
            )
        val result = RecipeEdits.removeSource(start, 1)
        assertEquals(listOf(a, c), result.sources)
        assertEquals(0, result.order.anchorSource)
        assertEquals(3, result.order.anchorRun)
        assertEquals(0, RecipeEdits.backToBackShows(result))
        assertValid(result)
    }

    @Test
    fun `removing or moving other sources keeps the back-to-back show and its blocks`() {
        val start =
            RecipeEdits.setAllowBackToBack(
                recipe(order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks(0 to 1, 2 to 2))),
                2,
                true,
            )
        val removed = RecipeEdits.removeSource(start, 0)
        assertEquals(listOf(b, c.copy(allowBackToBack = true)), removed.sources)
        assertEquals(blocks(1 to 2), removed.order.blocks)
        assertEquals(1, RecipeEdits.backToBackShows(removed))
        assertValid(removed)
        val moved = RecipeEdits.moveSource(start, 2, 0)
        assertEquals(listOf(c.copy(allowBackToBack = true), a, b), moved.sources)
        assertEquals(blocks(1 to 1, 0 to 2), moved.order.blocks)
        assertValid(moved)
    }

    @Test
    fun `the new filler settings keep a valid recipe`() {
        val start =
            recipe(order = RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 0))
                .copy(filler = RecipeFiller(source = RecipeSource.Tag("bump"), excludeNameContains = listOf("Teaser")))
        val words = RecipeEdits.setFillerExcludeWords(start, " Promo, , Ad Break,Promo ")
        assertEquals(listOf("Promo", "Ad Break"), words.filler?.excludeWords)
        assertEquals(listOf("Teaser"), words.filler?.excludeNameContains)
        assertEquals(start.order, words.order)
        assertValid(words)
        assertEquals(emptyList<String>(), RecipeEdits.setFillerExcludeWords(words, "").filler?.excludeWords)

        // Unique across smart playlists is on unless switched off
        assertTrue(words.filler!!.uniqueAcrossPlaylists)
        val shared = RecipeEdits.setFillerUnique(words, false)
        assertTrue(!shared.filler!!.uniqueAcrossPlaylists)
        assertEquals(words.filler!!.excludeWords, shared.filler!!.excludeWords)
        assertValid(shared)

        // Without a filler there is nothing to change
        val noFiller = start.copy(filler = null)
        assertSame(noFiller, RecipeEdits.setFillerExcludeWords(noFiller, "x"))
        assertSame(noFiller, RecipeEdits.setFillerUnique(noFiller, false))
    }
}
