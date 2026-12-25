// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.recipes

import android.content.res.Resources
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.services.recipes.PlaylistRecipe
import com.github.damontecres.wholphin.services.recipes.RecipeMediaKind
import com.github.damontecres.wholphin.services.recipes.RecipeOptionKind
import com.github.damontecres.wholphin.services.recipes.RecipeOrderMode
import com.github.damontecres.wholphin.services.recipes.RecipeSource

/** The kinds of [RecipeSource], in the order the editor offers them */
enum class RecipeSourceKind(
    val optionKind: RecipeOptionKind,
    /** Whether the picker offers a movies / shows / both choice first */
    val hasMediaKind: Boolean,
    /** Whether the picker has a search field (long lists) */
    val searchable: Boolean,
    /** Whether several entries can be picked at once */
    val multiSelect: Boolean,
) {
    SHOW(RecipeOptionKind.SHOWS, false, true, true),
    COLLECTION(RecipeOptionKind.COLLECTIONS, false, false, false),
    GENRE(RecipeOptionKind.GENRES, true, false, true),
    TAG(RecipeOptionKind.TAGS, true, false, true),
    STUDIO(RecipeOptionKind.STUDIOS, true, false, false),
    PERSON(RecipeOptionKind.PEOPLE, false, true, false),
    LIBRARY(RecipeOptionKind.LIBRARIES, false, false, false),
}

val RecipeSource.sourceKind: RecipeSourceKind
    get() =
        when (this) {
            is RecipeSource.Show -> RecipeSourceKind.SHOW
            is RecipeSource.Collection -> RecipeSourceKind.COLLECTION
            is RecipeSource.Genre -> RecipeSourceKind.GENRE
            is RecipeSource.Tag -> RecipeSourceKind.TAG
            is RecipeSource.Studio -> RecipeSourceKind.STUDIO
            is RecipeSource.Person -> RecipeSourceKind.PERSON
            is RecipeSource.Library -> RecipeSourceKind.LIBRARY
        }

/** Movies / shows / both of a genre, tag or studio source; null for the other kinds */
val RecipeSource.mediaKind: RecipeMediaKind?
    get() =
        when (this) {
            is RecipeSource.Genre -> kind
            is RecipeSource.Tag -> kind
            is RecipeSource.Studio -> kind
            else -> null
        }

/** The same source with another movies / shows / both choice (unchanged for kinds without one) */
fun RecipeSource.withMediaKind(mediaKind: RecipeMediaKind): RecipeSource =
    when (this) {
        is RecipeSource.Genre -> copy(kind = mediaKind)
        is RecipeSource.Tag -> copy(kind = mediaKind)
        is RecipeSource.Studio -> copy(kind = mediaKind)
        else -> this
    }

/** The words [RecipeSummary] puts together; from string resources in the app, plain English in tests */
interface RecipeWords {
    fun sources(
        kind: RecipeSourceKind,
        count: Int,
    ): String

    fun noSources(): String

    fun unwatched(): String

    fun favorites(): String

    fun order(mode: RecipeOrderMode): String

    /** Said after the order when Blocks has opening blocks */
    fun opening(): String

    /** [count] shows may play back to back while the others are kept apart */
    fun backToBack(count: Int): String

    fun fillers(perGap: Int): String
}

/** One line that describes a recipe, for example "3 shows, unwatched, even rotation, 3 fillers per gap" */
object RecipeSummary {
    fun describe(
        recipe: PlaylistRecipe,
        words: RecipeWords,
    ): String {
        val parts = mutableListOf<String>()
        val counts = recipe.sources.groupingBy { it.sourceKind }.eachCount()
        if (counts.isEmpty()) {
            parts += words.noSources()
        } else {
            RecipeSourceKind.entries.forEach { kind -> counts[kind]?.let { parts += words.sources(kind, it) } }
        }
        if (recipe.filters.unwatchedOnly) parts += words.unwatched()
        if (recipe.filters.favoritesOnly) parts += words.favorites()
        parts += words.order(recipe.order.mode)
        if (recipe.order.mode == RecipeOrderMode.BLOCKS && recipe.order.leadBlocks.isNotEmpty()) parts += words.opening()
        RecipeEdits.backToBackShows(recipe).takeIf { it > 0 }?.let { parts += words.backToBack(it) }
        recipe.filler?.let { parts += words.fillers(it.perGap) }
        return parts.joinToString(", ")
    }
}

/** [RecipeWords] from the app's string resources */
class ResourceRecipeWords(
    private val resources: Resources,
) : RecipeWords {
    override fun sources(
        kind: RecipeSourceKind,
        count: Int,
    ): String {
        val id =
            when (kind) {
                RecipeSourceKind.SHOW -> R.plurals.recipe_summary_shows
                RecipeSourceKind.COLLECTION -> R.plurals.recipe_summary_collections
                RecipeSourceKind.GENRE -> R.plurals.recipe_summary_genres
                RecipeSourceKind.TAG -> R.plurals.recipe_summary_tags
                RecipeSourceKind.STUDIO -> R.plurals.recipe_summary_studios
                RecipeSourceKind.PERSON -> R.plurals.recipe_summary_people
                RecipeSourceKind.LIBRARY -> R.plurals.recipe_summary_libraries
            }
        return resources.getQuantityString(id, count, count)
    }

    override fun noSources(): String = resources.getString(R.string.recipe_summary_no_sources)

    override fun unwatched(): String = resources.getString(R.string.recipe_summary_unwatched)

    override fun favorites(): String = resources.getString(R.string.recipe_summary_favorites)

    override fun order(mode: RecipeOrderMode): String = resources.getString(orderNameRes(mode)).lowercase()

    override fun opening(): String = resources.getString(R.string.recipe_summary_opening)

    override fun backToBack(count: Int): String = resources.getQuantityString(R.plurals.recipe_summary_back_to_back, count, count)

    override fun fillers(perGap: Int): String = resources.getQuantityString(R.plurals.recipe_summary_fillers, perGap, perGap)
}

fun orderNameRes(mode: RecipeOrderMode): Int =
    when (mode) {
        RecipeOrderMode.SHUFFLE -> R.string.recipe_order_shuffle
        RecipeOrderMode.EVEN_ROTATION -> R.string.recipe_order_even
        RecipeOrderMode.BLOCKS -> R.string.recipe_order_blocks
        RecipeOrderMode.ANCHOR -> R.string.recipe_order_anchor
    }

fun orderExplanationRes(mode: RecipeOrderMode): Int =
    when (mode) {
        RecipeOrderMode.SHUFFLE -> R.string.recipe_order_shuffle_explain
        RecipeOrderMode.EVEN_ROTATION -> R.string.recipe_order_even_explain
        RecipeOrderMode.BLOCKS -> R.string.recipe_order_blocks_explain
        RecipeOrderMode.ANCHOR -> R.string.recipe_order_anchor_explain
    }

fun sourceKindRes(kind: RecipeSourceKind): Int =
    when (kind) {
        RecipeSourceKind.SHOW -> R.string.recipe_kind_show
        RecipeSourceKind.COLLECTION -> R.string.recipe_kind_collection
        RecipeSourceKind.GENRE -> R.string.recipe_kind_genre
        RecipeSourceKind.TAG -> R.string.recipe_kind_tag
        RecipeSourceKind.STUDIO -> R.string.recipe_kind_studio
        RecipeSourceKind.PERSON -> R.string.recipe_kind_person
        RecipeSourceKind.LIBRARY -> R.string.recipe_kind_library
    }

fun mediaKindRes(kind: RecipeMediaKind): Int =
    when (kind) {
        RecipeMediaKind.MOVIES -> R.string.recipe_media_movies
        RecipeMediaKind.SHOWS -> R.string.recipe_media_shows
        RecipeMediaKind.BOTH -> R.string.recipe_media_both
    }

/** The sentence a picker shows when it has nothing to list */
fun emptyOptionsRes(kind: RecipeOptionKind): Int =
    when (kind) {
        RecipeOptionKind.SHOWS -> R.string.recipe_empty_shows
        RecipeOptionKind.COLLECTIONS -> R.string.recipe_empty_collections
        RecipeOptionKind.GENRES -> R.string.recipe_empty_genres
        RecipeOptionKind.TAGS -> R.string.recipe_empty_tags
        RecipeOptionKind.STUDIOS -> R.string.recipe_empty_studios
        RecipeOptionKind.PEOPLE -> R.string.recipe_empty_people
        RecipeOptionKind.LIBRARIES -> R.string.recipe_empty_libraries
        RecipeOptionKind.OFFICIAL_RATINGS -> R.string.recipe_empty_ratings
    }
