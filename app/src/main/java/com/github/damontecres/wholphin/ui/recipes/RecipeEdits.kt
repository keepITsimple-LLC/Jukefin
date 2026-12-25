// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.recipes

import com.github.damontecres.wholphin.services.recipes.PlaylistRecipe
import com.github.damontecres.wholphin.services.recipes.RecipeBlock
import com.github.damontecres.wholphin.services.recipes.RecipeOrder
import com.github.damontecres.wholphin.services.recipes.RecipeOrderMode
import com.github.damontecres.wholphin.services.recipes.RecipeSource

/**
 * Smart playlists (fork addition): the editor's changes to a recipe, as pure functions.
 *
 * [RecipeOrder.blocks] and [RecipeOrder.anchorSource] name sources by their index, so every change to the source
 * list keeps those indices pointing at the same sources, and removing a source leaves an order that still names
 * only sources in the list.
 */
object RecipeEdits {
    /** Items per block when a block is added or made up */
    const val DEFAULT_BLOCK_COUNT = 2

    /** Most items per block the editor offers */
    const val MAX_BLOCK_COUNT = 20

    /** Longest anchor run the editor offers */
    const val MAX_ANCHOR_RUN = 10

    /** Whether [a] and [b] select the same items (the label does not count) */
    fun sameSource(
        a: RecipeSource,
        b: RecipeSource,
    ): Boolean =
        when (a) {
            is RecipeSource.Show -> b is RecipeSource.Show && a.seriesId == b.seriesId
            is RecipeSource.Collection -> b is RecipeSource.Collection && a.collectionId == b.collectionId
            is RecipeSource.Genre -> b is RecipeSource.Genre && a.genre.equals(b.genre, true) && a.kind == b.kind
            is RecipeSource.Tag -> b is RecipeSource.Tag && a.tag.equals(b.tag, true) && a.kind == b.kind
            is RecipeSource.Studio -> b is RecipeSource.Studio && a.studio.equals(b.studio, true) && a.kind == b.kind
            is RecipeSource.Person -> b is RecipeSource.Person && a.personId == b.personId
            is RecipeSource.Library -> b is RecipeSource.Library && a.libraryId == b.libraryId
        }

    /**
     * Appends [added] after the existing sources, leaving out sources already in the list, up to
     * [PlaylistRecipe.MAX_SOURCES]
     */
    fun addSources(
        recipe: PlaylistRecipe,
        added: List<RecipeSource>,
    ): PlaylistRecipe {
        val sources = recipe.sources.toMutableList()
        added.forEach { candidate ->
            if (sources.none { sameSource(it, candidate) }) {
                if (sources.size >= PlaylistRecipe.MAX_SOURCES) return recipe
                sources.add(candidate)
            }
        }
        if (sources.size == recipe.sources.size) return recipe
        return withSources(recipe, sources)
    }

    /** Puts [source] in place of the source at [index] (same position, so the order still names it) */
    fun replaceSource(
        recipe: PlaylistRecipe,
        index: Int,
        source: RecipeSource,
    ): PlaylistRecipe {
        if (index !in recipe.sources.indices) return recipe
        val sources = recipe.sources.toMutableList()
        sources[index] = source
        return recipe.copy(sources = sources)
    }

    /**
     * Removes the source at [index]. Blocks of that source are dropped and later indices move down by one. If that
     * leaves the Blocks mode without a block, every remaining source gets one block. If it was the anchor, the
     * first remaining source becomes the anchor.
     */
    fun removeSource(
        recipe: PlaylistRecipe,
        index: Int,
    ): PlaylistRecipe {
        if (index !in recipe.sources.indices) return recipe
        val sources = recipe.sources.toMutableList().apply { removeAt(index) }
        val shift: (Int) -> Int? = { i ->
            when {
                i == index -> null
                i > index -> i - 1
                else -> i
            }
        }
        val order = recipe.order
        var blocks = order.blocks.mapNotNull { block -> shift(block.sourceIndex)?.let { block.copy(sourceIndex = it) } }
        val leadBlocks = order.leadBlocks.mapNotNull { block -> shift(block.sourceIndex)?.let { block.copy(sourceIndex = it) } }
        if (order.mode == RecipeOrderMode.BLOCKS && blocks.isEmpty() && sources.isNotEmpty()) {
            blocks = defaultBlocks(sources.size)
        }
        val anchor =
            order.anchorSource?.let(shift)
                ?: if (order.mode == RecipeOrderMode.ANCHOR && sources.isNotEmpty()) 0 else null
        return recipe.copy(
            sources = sources,
            order = order.copy(blocks = blocks, leadBlocks = leadBlocks, anchorSource = anchor?.takeIf { it in sources.indices }),
        )
    }

    /** Moves the source at [from] to position [to]; blocks and the anchor follow their source */
    fun moveSource(
        recipe: PlaylistRecipe,
        from: Int,
        to: Int,
    ): PlaylistRecipe {
        val sources = recipe.sources
        if (from !in sources.indices || to !in sources.indices || from == to) return recipe
        val moved = sources.toMutableList().apply { add(to, removeAt(from)) }
        val remap: (Int) -> Int = { i -> movedIndex(i, from, to) }
        val order = recipe.order
        return recipe.copy(
            sources = moved,
            order =
                order.copy(
                    blocks = order.blocks.map { it.copy(sourceIndex = remap(it.sourceIndex)) },
                    leadBlocks = order.leadBlocks.map { it.copy(sourceIndex = remap(it.sourceIndex)) },
                    anchorSource = order.anchorSource?.let(remap),
                ),
        )
    }

    /** Where the element at [index] ends up when the element at [from] is moved to [to] */
    internal fun movedIndex(
        index: Int,
        from: Int,
        to: Int,
    ): Int {
        if (index == from) return to
        var i = index
        if (i > from) i--
        if (i >= to) i++
        return i
    }

    /**
     * Changes the order mode. Blocks without any block get one block per source; Anchor without an anchor takes
     * the first source.
     */
    fun setMode(
        recipe: PlaylistRecipe,
        mode: RecipeOrderMode,
    ): PlaylistRecipe {
        val order = recipe.order
        val blocks =
            if (mode == RecipeOrderMode.BLOCKS && order.blocks.isEmpty() && recipe.sources.isNotEmpty()) {
                defaultBlocks(recipe.sources.size)
            } else {
                order.blocks
            }
        val anchor =
            if (mode == RecipeOrderMode.ANCHOR && order.anchorSource !in recipe.sources.indices) {
                if (recipe.sources.isNotEmpty()) 0 else null
            } else {
                order.anchorSource
            }
        return recipe.copy(order = order.copy(mode = mode, blocks = blocks, anchorSource = anchor))
    }

    /** Adds a block for the first source that has none yet (or the first source), [DEFAULT_BLOCK_COUNT] items */
    fun addBlock(recipe: PlaylistRecipe): PlaylistRecipe {
        if (recipe.sources.isEmpty()) return recipe
        val used = recipe.order.blocks.map { it.sourceIndex }.toSet()
        val source = recipe.sources.indices.firstOrNull { it !in used } ?: 0
        return withBlocks(recipe, recipe.order.blocks + RecipeBlock(source, DEFAULT_BLOCK_COUNT))
    }

    fun removeBlock(
        recipe: PlaylistRecipe,
        index: Int,
    ): PlaylistRecipe {
        if (index !in recipe.order.blocks.indices) return recipe
        return withBlocks(recipe, recipe.order.blocks.toMutableList().apply { removeAt(index) })
    }

    fun moveBlock(
        recipe: PlaylistRecipe,
        from: Int,
        to: Int,
    ): PlaylistRecipe {
        val blocks = recipe.order.blocks
        if (from !in blocks.indices || to !in blocks.indices || from == to) return recipe
        return withBlocks(recipe, blocks.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun setBlockSource(
        recipe: PlaylistRecipe,
        index: Int,
        sourceIndex: Int,
    ): PlaylistRecipe {
        val blocks = recipe.order.blocks
        if (index !in blocks.indices || sourceIndex !in recipe.sources.indices) return recipe
        return withBlocks(recipe, blocks.toMutableList().apply { this[index] = this[index].copy(sourceIndex = sourceIndex) })
    }

    fun setBlockCount(
        recipe: PlaylistRecipe,
        index: Int,
        count: Int,
    ): PlaylistRecipe {
        val blocks = recipe.order.blocks
        if (index !in blocks.indices) return recipe
        val value = count.coerceIn(1, MAX_BLOCK_COUNT)
        return withBlocks(recipe, blocks.toMutableList().apply { this[index] = this[index].copy(count = value) })
    }

    fun setAnchorSource(
        recipe: PlaylistRecipe,
        sourceIndex: Int,
    ): PlaylistRecipe {
        if (sourceIndex !in recipe.sources.indices) return recipe
        return recipe.copy(order = recipe.order.copy(anchorSource = sourceIndex))
    }

    fun setAnchorRun(
        recipe: PlaylistRecipe,
        run: Int,
    ): PlaylistRecipe = recipe.copy(order = recipe.order.copy(anchorRun = run.coerceIn(1, MAX_ANCHOR_RUN)))

    /**
     * The opening blocks of the Blocks mode ([RecipeOrder.leadBlocks], played once before the cycle): the same edits
     * as for the cycle. A new opening block takes the source after the last opening block's source.
     */
    fun addLeadBlock(recipe: PlaylistRecipe): PlaylistRecipe {
        if (recipe.sources.isEmpty()) return recipe
        val lead = recipe.order.leadBlocks
        val source = lead.lastOrNull()?.let { (it.sourceIndex + 1) % recipe.sources.size } ?: 0
        return withLeadBlocks(recipe, lead + RecipeBlock(source, DEFAULT_BLOCK_COUNT))
    }

    fun removeLeadBlock(
        recipe: PlaylistRecipe,
        index: Int,
    ): PlaylistRecipe {
        if (index !in recipe.order.leadBlocks.indices) return recipe
        return withLeadBlocks(recipe, recipe.order.leadBlocks.toMutableList().apply { removeAt(index) })
    }

    fun moveLeadBlock(
        recipe: PlaylistRecipe,
        from: Int,
        to: Int,
    ): PlaylistRecipe {
        val lead = recipe.order.leadBlocks
        if (from !in lead.indices || to !in lead.indices || from == to) return recipe
        return withLeadBlocks(recipe, lead.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun setLeadBlockSource(
        recipe: PlaylistRecipe,
        index: Int,
        sourceIndex: Int,
    ): PlaylistRecipe {
        val lead = recipe.order.leadBlocks
        if (index !in lead.indices || sourceIndex !in recipe.sources.indices) return recipe
        return withLeadBlocks(recipe, lead.toMutableList().apply { this[index] = this[index].copy(sourceIndex = sourceIndex) })
    }

    fun setLeadBlockCount(
        recipe: PlaylistRecipe,
        index: Int,
        count: Int,
    ): PlaylistRecipe {
        val lead = recipe.order.leadBlocks
        if (index !in lead.indices) return recipe
        val value = count.coerceIn(1, MAX_BLOCK_COUNT)
        return withLeadBlocks(recipe, lead.toMutableList().apply { this[index] = this[index].copy(count = value) })
    }

    /**
     * The seasons ticked in the season choice of [show]: its seasons, plus 0 (specials) when specials are on and
     * seasons are chosen. Empty = all seasons.
     */
    fun selectedSeasons(show: RecipeSource.Show): Set<Int> =
        if (show.seasons.isEmpty()) emptySet() else (show.seasons.toSet() - 0) + (if (show.includeSpecials) setOf(0) else emptySet())

    /**
     * [show] with the seasons ticked in the season choice. Nothing ticked = all seasons (the specials switch stays as
     * it was); otherwise exactly the ticked seasons, with specials on when 0 is ticked.
     */
    fun withSelectedSeasons(
        show: RecipeSource.Show,
        selected: Set<Int>,
    ): RecipeSource.Show =
        if (selected.isEmpty()) {
            show.copy(seasons = emptyList())
        } else {
            show.copy(seasons = selected.filter { it >= 0 }.sorted(), includeSpecials = 0 in selected)
        }

    /** One block of [DEFAULT_BLOCK_COUNT] items per source, in source order */
    fun defaultBlocks(sourceCount: Int): List<RecipeBlock> = (0 until sourceCount).map { RecipeBlock(it, DEFAULT_BLOCK_COUNT) }

    /**
     * Lets the show at [index] play back to back while [RecipeOrder.noBackToBack] keeps the other sources apart
     * ([RecipeSource.Show.allowBackToBack]). Other kinds of source are left as they are.
     */
    fun setAllowBackToBack(
        recipe: PlaylistRecipe,
        index: Int,
        allow: Boolean,
    ): PlaylistRecipe {
        val show = recipe.sources.getOrNull(index) as? RecipeSource.Show ?: return recipe
        if (show.allowBackToBack == allow) return recipe
        return replaceSource(recipe, index, show.copy(allowBackToBack = allow))
    }

    /** The filler's whole-word exclusions, typed as "a, b"; unchanged when the recipe has no filler */
    fun setFillerExcludeWords(
        recipe: PlaylistRecipe,
        text: String,
    ): PlaylistRecipe {
        val filler = recipe.filler ?: return recipe
        return recipe.copy(filler = filler.copy(excludeWords = parseList(text)))
    }

    /** Fillers unique across the user's smart playlists; unchanged when the recipe has no filler */
    fun setFillerUnique(
        recipe: PlaylistRecipe,
        on: Boolean,
    ): PlaylistRecipe {
        val filler = recipe.filler ?: return recipe
        return recipe.copy(filler = filler.copy(uniqueAcrossPlaylists = on))
    }

    /**
     * How many show sources may play back to back. Counted only while [RecipeOrder.noBackToBack] is on: without it
     * every source may follow itself and the setting means nothing.
     */
    fun backToBackShows(recipe: PlaylistRecipe): Int =
        if (!recipe.order.noBackToBack) 0 else recipe.sources.count { it is RecipeSource.Show && it.allowBackToBack }

    /** Season numbers typed as "1, 2, 5" (anything else is left out), sorted, without duplicates */
    fun parseSeasons(text: String): List<Int> =
        text
            .split(',', ' ', ';')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it >= 0 }
            .distinct()
            .sorted()

    /** Words typed as "a, b" for the filler exclusions, trimmed, without empty ones */
    fun parseList(text: String): List<String> =
        text
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    private fun withSources(
        recipe: PlaylistRecipe,
        sources: List<RecipeSource>,
    ): PlaylistRecipe {
        // A Blocks or Anchor order made while there were no sources gets its defaults now
        val order = recipe.order
        val blocks =
            if (order.mode == RecipeOrderMode.BLOCKS && order.blocks.isEmpty()) defaultBlocks(sources.size) else order.blocks
        val anchor = if (order.mode == RecipeOrderMode.ANCHOR && order.anchorSource == null && sources.isNotEmpty()) 0 else order.anchorSource
        return recipe.copy(sources = sources, order = order.copy(blocks = blocks, anchorSource = anchor))
    }

    private fun withLeadBlocks(
        recipe: PlaylistRecipe,
        leadBlocks: List<RecipeBlock>,
    ): PlaylistRecipe = recipe.copy(order = recipe.order.copy(leadBlocks = leadBlocks))

    private fun withBlocks(
        recipe: PlaylistRecipe,
        blocks: List<RecipeBlock>,
    ): PlaylistRecipe = recipe.copy(order = recipe.order.copy(blocks = blocks))
}
