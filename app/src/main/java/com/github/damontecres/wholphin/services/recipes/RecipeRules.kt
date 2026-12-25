// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

/** Checks that need no server (pure, unit tested) */
object RecipeRules {
    /** A sentence saying what is wrong with [recipe], or null */
    fun problem(recipe: PlaylistRecipe): String? =
        when {
            recipe.name.isBlank() -> "Give the playlist a name."
            recipe.sources.isEmpty() -> "Add at least one source."
            recipe.sources.size > PlaylistRecipe.MAX_SOURCES -> "At most ${PlaylistRecipe.MAX_SOURCES} sources."
            recipe.maxItems !in 1..PlaylistRecipe.MAX_MAX_ITEMS -> "The length must be between 1 and ${PlaylistRecipe.MAX_MAX_ITEMS}."
            recipe.filler?.let { it.perGap !in 1..PlaylistRecipe.MAX_FILLERS_PER_GAP } == true ->
                "Fillers per gap must be between 1 and ${PlaylistRecipe.MAX_FILLERS_PER_GAP}."
            (recipe.filters.yearFrom ?: Int.MIN_VALUE) > (recipe.filters.yearTo ?: Int.MAX_VALUE) ->
                "The first year is after the last year."
            (recipe.filters.minRuntimeMinutes ?: 0) > (recipe.filters.maxRuntimeMinutes ?: Int.MAX_VALUE) ->
                "Minimum runtime cannot exceed maximum runtime."
            recipe.order.mode == RecipeOrderMode.BLOCKS && recipe.order.blocks.isEmpty() -> "Add at least one block."
            recipe.order.mode == RecipeOrderMode.BLOCKS &&
                (recipe.order.blocks + recipe.order.leadBlocks).any { it.sourceIndex !in recipe.sources.indices || it.count < 1 } ->
                "A block names a source that is not in the list."
            recipe.order.mode == RecipeOrderMode.ANCHOR && recipe.order.anchorSource !in recipe.sources.indices -> "Choose the anchor source."
            recipe.order.mode == RecipeOrderMode.ANCHOR && recipe.order.anchorRun < 1 -> "The anchor run must be at least 1."
            else -> null
        }
}
