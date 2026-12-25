// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

/**
 * "Rebuild all smart playlists" (fork addition, round 4): builds the recipes one after the other and collects the
 * result. Pure over [build], which is the service's single build (it never throws; a refused or failed build comes
 * back as [RecipeBuildState.Failed] with its sentence).
 */
object RecipeBuildAll {
    suspend fun run(
        recipes: List<PlaylistRecipe>,
        build: suspend (index: Int, recipe: PlaylistRecipe) -> RecipeBuildState,
    ): RecipeBuildState.AllDone {
        val built = ArrayList<String>(recipes.size)
        val skipped = ArrayList<Pair<String, String>>()
        val retryIds = mutableSetOf<java.util.UUID>()
        recipes.forEachIndexed { index, recipe ->
            val end = build(index, recipe)
            if (end !is RecipeBuildState.Done) retryIds.add(recipe.id)
            when (end) {
                is RecipeBuildState.Done -> built.add(recipe.name)
                is RecipeBuildState.Failed -> skipped.add(recipe.name to end.message)
                else -> skipped.add(recipe.name to "")
            }
        }
        return RecipeBuildState.AllDone(built, skipped, retryIds)
    }
}
