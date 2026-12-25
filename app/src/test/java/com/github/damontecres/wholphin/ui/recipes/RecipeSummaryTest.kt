// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.recipes

import com.github.damontecres.wholphin.services.recipes.PlaylistRecipe
import com.github.damontecres.wholphin.services.recipes.RecipeBlock
import com.github.damontecres.wholphin.services.recipes.RecipeFiller
import com.github.damontecres.wholphin.services.recipes.RecipeFilters
import com.github.damontecres.wholphin.services.recipes.RecipeMediaKind
import com.github.damontecres.wholphin.services.recipes.RecipeOrder
import com.github.damontecres.wholphin.services.recipes.RecipeOrderMode
import com.github.damontecres.wholphin.services.recipes.RecipeSource
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

class RecipeSummaryTest {
    /** Plain English, as the string resources say it */
    private val words =
        object : RecipeWords {
            override fun sources(
                kind: RecipeSourceKind,
                count: Int,
            ): String {
                val (one, many) =
                    when (kind) {
                        RecipeSourceKind.SHOW -> "show" to "shows"
                        RecipeSourceKind.COLLECTION -> "collection" to "collections"
                        RecipeSourceKind.GENRE -> "genre" to "genres"
                        RecipeSourceKind.TAG -> "tag" to "tags"
                        RecipeSourceKind.STUDIO -> "studio or network" to "studios or networks"
                        RecipeSourceKind.PERSON -> "person" to "people"
                        RecipeSourceKind.LIBRARY -> "library" to "libraries"
                    }
                return "$count ${if (count == 1) one else many}"
            }

            override fun noSources() = "no sources yet"

            override fun unwatched() = "unwatched"

            override fun favorites() = "favourites"

            override fun order(mode: RecipeOrderMode) =
                when (mode) {
                    RecipeOrderMode.SHUFFLE -> "shuffle"
                    RecipeOrderMode.EVEN_ROTATION -> "even rotation"
                    RecipeOrderMode.BLOCKS -> "blocks"
                    RecipeOrderMode.ANCHOR -> "anchor"
                }

            override fun opening() = "with an opening"

            override fun backToBack(count: Int) = if (count == 1) "1 show back to back" else "$count shows back to back"

            override fun fillers(perGap: Int) = if (perGap == 1) "1 filler per gap" else "$perGap fillers per gap"
        }

    private fun show(n: Int) = RecipeSource.Show(UUID.nameUUIDFromBytes("s$n".toByteArray()), "Show $n")

    @Test
    fun `three shows unwatched even rotation with fillers`() {
        val recipe =
            PlaylistRecipe(
                id = UUID.randomUUID(),
                name = "x",
                sources = listOf(show(1), show(2), show(3)),
                order = RecipeOrder(mode = RecipeOrderMode.EVEN_ROTATION),
                filler = RecipeFiller(source = RecipeSource.Tag("bump"), perGap = 3),
            )
        assertEquals("3 shows, unwatched, even rotation, 3 fillers per gap", RecipeSummary.describe(recipe, words))
    }

    @Test
    fun `mixed sources in the editor's kind order`() {
        val recipe =
            PlaylistRecipe(
                id = UUID.randomUUID(),
                name = "x",
                sources =
                    listOf(
                        RecipeSource.Genre("Drama", RecipeMediaKind.MOVIES),
                        show(1),
                        RecipeSource.Library(UUID.randomUUID(), "Lib"),
                        RecipeSource.Genre("Comedy"),
                    ),
                filters = RecipeFilters(unwatchedOnly = false, favoritesOnly = true),
                order = RecipeOrder(mode = RecipeOrderMode.SHUFFLE),
            )
        assertEquals("1 show, 2 genres, 1 library, favourites, shuffle", RecipeSummary.describe(recipe, words))
    }

    @Test
    fun `blocks with an opening`() {
        val recipe =
            PlaylistRecipe(
                id = UUID.randomUUID(),
                name = "x",
                sources = listOf(show(1), show(2)),
                order =
                    RecipeOrder(
                        mode = RecipeOrderMode.BLOCKS,
                        blocks = listOf(RecipeBlock(0, 1), RecipeBlock(1, 1)),
                        leadBlocks = listOf(RecipeBlock(0, 2), RecipeBlock(1, 2)),
                    ),
                filler = RecipeFiller(source = RecipeSource.Tag("bump"), perGap = 2),
            )
        assertEquals("2 shows, unwatched, blocks, with an opening, 2 fillers per gap", RecipeSummary.describe(recipe, words))
        // Lead blocks left over from Blocks are not mentioned in another mode
        val shuffled = recipe.copy(order = recipe.order.copy(mode = RecipeOrderMode.SHUFFLE))
        assertEquals("2 shows, unwatched, shuffle, 2 fillers per gap", RecipeSummary.describe(shuffled, words))
    }

    @Test
    fun `empty recipe`() {
        val recipe = PlaylistRecipe(id = UUID.randomUUID(), name = "")
        assertEquals("no sources yet, unwatched, shuffle", RecipeSummary.describe(recipe, words))
    }

    @Test
    fun `one filler per gap`() {
        val recipe =
            PlaylistRecipe(
                id = UUID.randomUUID(),
                name = "x",
                sources = listOf(show(1)),
                order = RecipeOrder(mode = RecipeOrderMode.ANCHOR, anchorSource = 0),
                filler = RecipeFiller(source = RecipeSource.Tag("bump"), perGap = 1),
            )
        assertEquals("1 show, unwatched, anchor, 1 filler per gap", RecipeSummary.describe(recipe, words))
    }

    @Test
    fun `back-to-back shows are mentioned when they apply`() {
        val recipe =
            PlaylistRecipe(
                id = UUID.randomUUID(),
                name = "x",
                sources = listOf(show(1).copy(allowBackToBack = true), show(2), show(3).copy(allowBackToBack = true)),
                order = RecipeOrder(mode = RecipeOrderMode.ANCHOR, anchorSource = 1),
                filler = RecipeFiller(source = RecipeSource.Tag("bump"), perGap = 2),
            )
        assertEquals(
            "3 shows, unwatched, anchor, 2 shows back to back, 2 fillers per gap",
            RecipeSummary.describe(recipe, words),
        )
        // Back to back means something only while shows are kept apart
        val loose = recipe.copy(filters = RecipeFilters(unwatchedOnly = false), order = recipe.order.copy(noBackToBack = false))
        assertEquals("3 shows, anchor, 2 fillers per gap", RecipeSummary.describe(loose, words))
        // One show, another order
        val even =
            recipe.copy(
                sources = listOf(show(1).copy(allowBackToBack = true), show(2)),
                order = RecipeOrder(mode = RecipeOrderMode.EVEN_ROTATION),
                filler = null,
            )
        assertEquals("2 shows, unwatched, even rotation, 1 show back to back", RecipeSummary.describe(even, words))
    }

    @Test
    fun `source kinds and media kinds`() {
        assertEquals(RecipeSourceKind.STUDIO, RecipeSource.Studio("Net").sourceKind)
        assertEquals(RecipeMediaKind.SHOWS, RecipeSource.Tag("t", RecipeMediaKind.SHOWS).mediaKind)
        assertEquals(null, show(1).mediaKind)
        assertEquals(RecipeSource.Studio("Net", RecipeMediaKind.MOVIES), RecipeSource.Studio("Net").withMediaKind(RecipeMediaKind.MOVIES))
        assertEquals(show(1), show(1).withMediaKind(RecipeMediaKind.MOVIES))
    }
}
