// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import android.content.Intent
import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.WholphinApplication
import com.github.damontecres.wholphin.services.IntentResult
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import timber.log.Timber
import kotlin.time.Duration.Companion.minutes

/**
 * DEBUG BUILDS ONLY: checks the recipe engine on an emulator without the editor screens (fork addition, round 3).
 *
 *     adb shell am start -n <package>/com.github.damontecres.wholphin.MainActivity \
 *         -a llc.keepitsimple.jukefin.RECIPE_DEBUG --es rebuild <recipe id>
 *
 * Extras (or `jukefin://recipe?...` query parameters): `rebuild=<recipe id>` builds the recipe's playlist,
 * `preview=<recipe id>` logs what it would produce, `list=1` logs the stored recipes, `options=<RecipeOptionKind>`
 * (with optional `search`) logs what that picker lists, `suggest=<playlist id>` logs the recipe suggested for a
 * playlist (not saved), `seasons=<series id>` logs a show's season numbers, `delete=<recipe id>` deletes a recipe (with `deletePlaylist=true` also its playlist),
 * `rebuildAll=1` builds every recipe one after the other like "Rebuild all smart playlists" (round 4; with
 * `namePrefix=<text>` only the recipes whose name starts with that text). Results go to logcat with the
 * prefix "Recipe debug:". In a release build [handle] returns null at once and nothing happens.
 */
object RecipeDebugIntents {
    const val ACTION = "llc.keepitsimple.jukefin.RECIPE_DEBUG"
    const val SHORT_ACTION = "recipe"

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface RecipeDebugEntryPoint {
        fun playlistRecipeService(): PlaylistRecipeService
    }

    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.IO) }

    /** @return [IntentResult.NoOp] if it was a recipe debug intent in a debug build, else null */
    fun handle(intent: Intent): IntentResult? {
        if (!BuildConfig.DEBUG) return null
        val action = intent.action ?: intent.data?.host
        if (action != ACTION && action != SHORT_ACTION) return null
        val service =
            EntryPointAccessors
                .fromApplication(WholphinApplication.instance, RecipeDebugEntryPoint::class.java)
                .playlistRecipeService()
        val rebuild = intent.param("rebuild")
        val preview = intent.param("preview")
        val list = intent.param("list")
        val options = intent.param("options")?.let { name -> RecipeOptionKind.entries.firstOrNull { it.name.equals(name, true) } }
        val search = intent.param("search")
        val suggest = intent.param("suggest")
        val seasons = intent.param("seasons")
        val delete = intent.param("delete")
        val deletePlaylist = intent.param("deletePlaylist")?.equals("true", ignoreCase = true) == true
        val rebuildAll = intent.param("rebuildAll")
        val namePrefix = intent.param("namePrefix")?.takeIf { it.isNotEmpty() }
        scope.launch {
            try {
                if (list != null) {
                    service.list().forEach { recipe ->
                        Timber.i(
                            "Recipe debug: recipe %s '%s' playlist=%s sources=%s mode=%s lastBuiltAt=%s",
                            recipe.id,
                            recipe.name,
                            recipe.playlistId,
                            recipe.sources.size,
                            recipe.order.mode,
                            recipe.lastBuiltAt,
                        )
                    }
                }
                options?.let { kind ->
                    val found = service.options(kind, search = search)
                    Timber.i("Recipe debug: options %s: %s entries", kind, found.size)
                    found.forEach { Timber.i("Recipe debug: option %s: %s | %s | %s", kind, it.id, it.name, it.detail) }
                    Timber.i("Recipe debug: options %s end", kind)
                }
                preview?.toUUIDOrNull()?.let { id ->
                    val recipe = service.get(id)
                    if (recipe == null) {
                        Timber.i("Recipe debug: preview: unknown recipe %s", id)
                    } else {
                        Timber.i("Recipe debug: preview %s: %s", id, service.preview(recipe))
                    }
                }
                seasons?.toUUIDOrNull()?.let { id ->
                    Timber.i("Recipe debug: seasons %s: %s", id, service.seasonNumbers(id))
                }
                suggest?.toUUIDOrNull()?.let { id ->
                    val recipe = service.suggestFromPlaylist(id)
                    Timber.i("Recipe debug: suggest %s: %s", id, recipe?.let { RecipeStoreLayout.encodeJson(it) })
                }
                delete?.toUUIDOrNull()?.let { id ->
                    Timber.i("Recipe debug: delete %s deletePlaylist=%s: %s", id, deletePlaylist, service.delete(id, deletePlaylist) ?: "done")
                }
                rebuild?.toUUIDOrNull()?.let { id ->
                    service.clearState()
                    service.list()
                    val notStarted = service.rebuild(id)
                    Timber.i("Recipe debug: rebuild %s started=%s %s", id, notStarted == null, notStarted.orEmpty())
                    if (notStarted == null) {
                        val end =
                            withTimeoutOrNull(10.minutes) {
                                service.state.first { it is RecipeBuildState.Done || it is RecipeBuildState.Failed }
                            }
                        Timber.i("Recipe debug: rebuild %s result: %s", id, end ?: "still running after 10 minutes")
                    }
                }
                if (rebuildAll != null) {
                    service.clearState()
                    val notStarted =
                        service.rebuildMany(namePrefix?.let { prefix -> { recipe: PlaylistRecipe -> recipe.name.startsWith(prefix) } })
                    Timber.i("Recipe debug: rebuildAll prefix=%s started=%s %s", namePrefix, notStarted == null, notStarted.orEmpty())
                    if (notStarted == null) {
                        val end = withTimeoutOrNull(30.minutes) { service.state.first { it is RecipeBuildState.AllDone } }
                        if (end is RecipeBuildState.AllDone) {
                            Timber.i("Recipe debug: rebuildAll result: built %s skipped %s", end.built.size, end.skipped.size)
                            end.built.forEach { Timber.i("Recipe debug: rebuildAll built: %s", it) }
                            end.skipped.forEach { (name, why) -> Timber.i("Recipe debug: rebuildAll skipped: %s: %s", name, why) }
                        } else {
                            Timber.i("Recipe debug: rebuildAll result: still running after 30 minutes")
                        }
                    }
                }
            } catch (ex: Exception) {
                Timber.e(ex, "Recipe debug: failed")
            }
        }
        return IntentResult.NoOp
    }

    @Suppress("DEPRECATION")
    private fun Intent.param(key: String): String? = extras?.get(key)?.toString() ?: data?.getQueryParameter(key)
}
