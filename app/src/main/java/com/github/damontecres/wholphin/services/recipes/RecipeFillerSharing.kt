// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import kotlinx.coroutines.CancellationException
import timber.log.Timber
import java.util.UUID

/**
 * [RecipeFiller.uniqueAcrossPlaylists] (fork addition, round 4): which items already sit in the user's other smart
 * playlists, so a build can leave those fillers out (the engine decides whether the rest is enough, see
 * [RecipeOrderEngine.build]).
 */
object RecipeFillerSharing {
    /**
     * Playlists of the user's other recipes that have a filler: not [recipe] itself, not its playlist, built at least
     * once. Empty when [recipe] has no filler or does not ask for unique fillers.
     */
    fun otherPlaylists(
        recipe: PlaylistRecipe,
        all: List<PlaylistRecipe>,
    ): List<UUID> {
        if (recipe.filler?.uniqueAcrossPlaylists != true) return emptyList()
        return all
            .asSequence()
            .filter { it.id != recipe.id && it.filler != null }
            .mapNotNull { it.playlistId }
            .filter { it != recipe.playlistId }
            .distinct()
            .toList()
    }

    /**
     * Item ids in the [otherPlaylists]. A playlist that is gone or cannot be read is skipped with a log line; this
     * never fails a build.
     */
    suspend fun usedElsewhere(
        recipe: PlaylistRecipe,
        all: List<PlaylistRecipe>,
        gateway: RecipePlaylistGateway,
    ): Set<UUID> {
        val out = HashSet<UUID>()
        for (playlistId in otherPlaylists(recipe, all)) {
            try {
                val entries = gateway.entries(playlistId)
                if (entries == null) {
                    Timber.i("Recipe %s: other smart playlist %s is gone; skipped for unique fillers", recipe.id, playlistId)
                } else {
                    entries.mapTo(out) { it.itemId }
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "Recipe %s: other smart playlist %s could not be read; skipped for unique fillers", recipe.id, playlistId)
            }
        }
        return out
    }
}
