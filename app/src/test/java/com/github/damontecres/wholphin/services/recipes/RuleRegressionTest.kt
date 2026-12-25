// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import com.github.damontecres.wholphin.ui.recipes.RecipeEdits
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class RuleRegressionTest {
    private val id = UUID(0, 1)
    private val show = RecipeSource.Show(id, "Series")
    private val base = PlaylistRecipe(id, "List", sources = listOf(show))

    @Test fun badLengthDoesNotHideOtherRecipes() {
        val good = RecipeStoreLayout.encode(base)
        val bad = RecipeStoreLayout.key(UUID(0, 2)) to "parts:1:-1:0"
        assertEquals(listOf(base), RecipeStoreLayout.decodeAll(good + bad))
    }

    @Test fun offAlwaysExcludesSeasonZero() {
        val selected = RecipeEdits.withSelectedSeasons(show, setOf(0, 2)).copy(includeSpecials = false)
        assertFalse(RecipeCatalog.seasonAllowed(0, selected.seasons, selected.includeSpecials))
        assertTrue(RecipeCatalog.seasonAllowed(2, selected.seasons, selected.includeSpecials))
        assertFalse(0 in RecipeEdits.selectedSeasons(selected))
    }

    @Test fun invertedRuntimeCannotBeSaved() {
        assertNotNull(RecipeRules.problem(base.copy(filters = RecipeFilters(minRuntimeMinutes = 90, maxRuntimeMinutes = 30))))
        assertNull(RecipeRules.problem(base.copy(filters = RecipeFilters(minRuntimeMinutes = 30, maxRuntimeMinutes = 30))))
    }

    @Test fun overCapacityBatchIsNotPartiallyApplied() {
        val added = (2..61).map { RecipeSource.Show(UUID(0, it.toLong()), "S$it") }
        assertEquals(1, RecipeEdits.addSources(base, added).sources.size)
    }
}
