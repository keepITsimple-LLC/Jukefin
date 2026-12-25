// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.recipes

import com.github.damontecres.wholphin.services.recipes.PlaylistRecipe
import com.github.damontecres.wholphin.services.recipes.PlaylistRecipeService
import com.github.damontecres.wholphin.services.recipes.RecipeBuildState
import com.github.damontecres.wholphin.services.recipes.RecipeMediaKind
import com.github.damontecres.wholphin.services.recipes.RecipeOption
import com.github.damontecres.wholphin.services.recipes.RecipeOptionKind
import com.github.damontecres.wholphin.services.recipes.RecipePreview
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the smart playlist screens call: a thin pass-through to [PlaylistRecipeService]
 */
@Singleton
class RecipeUiBackend
    @Inject
    constructor(
        private val service: PlaylistRecipeService,
    ) {
        val state: StateFlow<RecipeBuildState> get() = service.state

        suspend fun list(): List<PlaylistRecipe> = service.list()

        suspend fun get(recipeId: UUID): PlaylistRecipe? = service.get(recipeId)

        suspend fun forPlaylist(playlistId: UUID): PlaylistRecipe? = service.forPlaylist(playlistId)

        fun ownerKey() = service.ownerKey()

        suspend fun targetName(id: UUID) = service.targetName(id)

        suspend fun save(recipe: PlaylistRecipe, expected: PlaylistRecipe?): String? = service.save(recipe, expected)

        suspend fun delete(
            recipeId: UUID,
            deletePlaylist: Boolean,
            confirmedName: String?,
        ): String? = service.delete(recipeId, deletePlaylist, confirmedName)

        suspend fun options(
            kind: RecipeOptionKind,
            mediaKind: RecipeMediaKind,
            search: String?,
        ): List<RecipeOption> = service.options(kind, mediaKind, search)

        suspend fun preview(recipe: PlaylistRecipe): RecipePreview = service.preview(recipe)

        suspend fun seasonNumbers(seriesId: UUID): List<Int> = service.seasonNumbers(seriesId)

        suspend fun suggestFromPlaylist(playlistId: UUID): PlaylistRecipe? = service.suggestFromPlaylist(playlistId)

        /** @return null when the build was started, or a sentence saying why it was not */
        fun rebuild(
            recipeId: UUID,
            thenPlay: Boolean,
        ): String? = service.rebuild(recipeId, thenPlay)

        fun clearState() = service.clearState()

        /** @return null when the run was started, or a sentence saying why it was not */
        fun rebuildAll(): String? = service.rebuildAll()

        fun retry(ids: Set<UUID>): String? = if (ids.isEmpty()) service.rebuildAll() else service.rebuildMany { it.id in ids }

        fun validate(recipe: PlaylistRecipe): String? = service.validate(recipe)
    }
