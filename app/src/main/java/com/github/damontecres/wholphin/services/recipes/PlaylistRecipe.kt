// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
@file:UseSerializers(UUIDSerializer::class)

package com.github.damontecres.wholphin.services.recipes

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import org.jellyfin.sdk.model.serializer.UUIDSerializer
import java.util.UUID

/*
 * Smart playlists (fork addition, round 3): a recipe says what goes into a Jellyfin playlist and in which order.
 * The app builds the playlist itself with the signed-in user's own account, on any Jellyfin server.
 *
 * This file is the contract between the engine (services/recipes) and the editor screens (ui/recipes).
 * Changing a name or a field here needs both sides changed.
 */

/** Whether a source that can hold both gives movies, shows (their episodes), or both */
@Serializable
enum class RecipeMediaKind { MOVIES, SHOWS, BOTH }

/**
 * Where a recipe takes its main items from. A recipe has one or more sources; an item found by several sources
 * is used once.
 *
 * Episodes are grouped by their show and movies by the source that found them; the order modes work on these
 * groups (see [RecipeOrder]).
 */
@Serializable
sealed interface RecipeSource {
    /** Text shown for the source in the editor (the show's or collection's name, the genre, ...) */
    val label: String

    /**
     * The episodes of one show. [seasons] empty = all seasons; season 0 (specials) only with [includeSpecials].
     *
     * @param allowBackToBack this show's episodes may follow each other directly even when
     * [RecipeOrder.noBackToBack] is on (the other shows are still kept apart)
     */
    @Serializable
    @SerialName("show")
    data class Show(
        val seriesId: UUID,
        override val label: String,
        val seasons: List<Int> = emptyList(),
        val includeSpecials: Boolean = false,
        val allowBackToBack: Boolean = false,
    ) : RecipeSource

    /** Everything in one Jellyfin collection (box set): its movies, and the episodes of its shows */
    @Serializable
    @SerialName("collection")
    data class Collection(
        val collectionId: UUID,
        override val label: String,
    ) : RecipeSource

    /** Movies and/or shows of a genre. Episodes carry no genre on the server, so shows are matched, then expanded */
    @Serializable
    @SerialName("genre")
    data class Genre(
        val genre: String,
        val kind: RecipeMediaKind = RecipeMediaKind.BOTH,
        override val label: String = genre,
    ) : RecipeSource

    /** Movies and/or shows that carry a tag */
    @Serializable
    @SerialName("tag")
    data class Tag(
        val tag: String,
        val kind: RecipeMediaKind = RecipeMediaKind.BOTH,
        override val label: String = tag,
    ) : RecipeSource

    /** Movies of a studio and/or shows of a network (Jellyfin stores a show's network as its studio) */
    @Serializable
    @SerialName("studio")
    data class Studio(
        val studio: String,
        val kind: RecipeMediaKind = RecipeMediaKind.BOTH,
        override val label: String = studio,
    ) : RecipeSource

    /** Movies with a person (actor, director, writer) */
    @Serializable
    @SerialName("person")
    data class Person(
        val personId: UUID,
        override val label: String,
    ) : RecipeSource

    /** A whole movie or show library */
    @Serializable
    @SerialName("library")
    data class Library(
        val libraryId: UUID,
        override val label: String,
    ) : RecipeSource
}

/**
 * Conditions every main item must meet. Only filters the server really applies are here (checked against
 * Jellyfin 12.4: critic rating and premiere-date ranges do not filter reliably, so years are used instead).
 *
 * @param unwatchedOnly leave out what the user has watched
 * @param yearFrom first production year, inclusive (movies: the movie's year; episodes: the show's year)
 * @param yearTo last production year, inclusive
 * @param officialRatings allowed parental ratings ("PG-13", "TV-MA"); empty = any
 * @param minCommunityRating lowest community rating (0 to 10)
 * @param favoritesOnly only the user's favourites
 * @param minRuntimeMinutes shortest item, checked in the app
 * @param maxRuntimeMinutes longest item, checked in the app
 */
@Serializable
data class RecipeFilters(
    val unwatchedOnly: Boolean = true,
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val officialRatings: List<String> = emptyList(),
    val minCommunityRating: Double? = null,
    val favoritesOnly: Boolean = false,
    val minRuntimeMinutes: Int? = null,
    val maxRuntimeMinutes: Int? = null,
)

@Serializable
enum class RecipeOrderMode {
    /** Random order */
    SHUFFLE,

    /** Take the same number of items from every group where possible, then shuffle */
    EVEN_ROTATION,

    /** Repeat a fixed cycle of blocks: [RecipeOrder.blocks], for example 2 from source 0, then 2 from source 1 */
    BLOCKS,

    /** Runs of [RecipeOrder.anchorRun] items from the anchor source, with one item of another group between runs */
    ANCHOR,
}

/** [count] items in a row from the source at [sourceIndex] in [PlaylistRecipe.sources] */
@Serializable
data class RecipeBlock(
    val sourceIndex: Int,
    val count: Int,
)

/**
 * The order of the main items.
 *
 * @param blocks the cycle for [RecipeOrderMode.BLOCKS]
 * @param leadBlocks blocks played once at the start for [RecipeOrderMode.BLOCKS], before the cycle begins (for example
 * 2 and 2 as an opening, then a cycle of 1 and 1); empty = start with the cycle
 * @param anchorSource index of the anchor source for [RecipeOrderMode.ANCHOR]
 * @param anchorRun items per anchor run
 * @param noBackToBack avoid two items of the same group in a row where the mode allows it
 * @param episodesInOrder keep each show's episodes in season and episode order instead of random
 */
@Serializable
data class RecipeOrder(
    val mode: RecipeOrderMode = RecipeOrderMode.SHUFFLE,
    val blocks: List<RecipeBlock> = emptyList(),
    val leadBlocks: List<RecipeBlock> = emptyList(),
    val anchorSource: Int? = null,
    val anchorRun: Int = 2,
    val noBackToBack: Boolean = true,
    val episodesInOrder: Boolean = false,
)

/**
 * Short items put between the main items (bumps, trailers, shorts). They do not count towards
 * [PlaylistRecipe.maxItems]; the recipe's unwatched filter is not applied to them, they have their own switch.
 *
 * @param perGap fillers between two main items
 * @param excludeNameContains leave out fillers whose name contains one of these (case-insensitive)
 * @param excludeTags leave out fillers that carry one of these tags
 * @param unwatchedOnly use only fillers the user has not watched; when fewer than one gap's worth are left, the watched
 * ones are used again
 * @param excludeWords leave out fillers whose name, or whose file name when the server returns one, contains one of
 * these as a whole word (case-insensitive): "Promo" drops "Station Promo 2" but keeps "Promotional Reel"
 * @param uniqueAcrossPlaylists skip fillers that already sit in this user's other smart playlists, unless that leaves
 * fewer than the build needs (then the shared ones are used too)
 */
@Serializable
data class RecipeFiller(
    val source: RecipeSource,
    val perGap: Int = 3,
    val excludeNameContains: List<String> = emptyList(),
    val excludeTags: List<String> = emptyList(),
    val unwatchedOnly: Boolean = false,
    val excludeWords: List<String> = emptyList(),
    val uniqueAcrossPlaylists: Boolean = true,
)

/**
 * One smart playlist.
 *
 * @param id the recipe's own id (stays the same for its whole life)
 * @param name the playlist's name on the server
 * @param playlistId the Jellyfin playlist this recipe writes, null until it was built once
 * @param maxItems most main items in the playlist (fillers come on top)
 * @param watchedAfterUnwatched with [RecipeFilters.unwatchedOnly] off: unwatched items first, then the watched ones
 * @param lastBuiltAt epoch milliseconds of the last successful build
 */
@Serializable
data class PlaylistRecipe(
    val id: UUID,
    val name: String,
    val playlistId: UUID? = null,
    val sources: List<RecipeSource> = emptyList(),
    val filters: RecipeFilters = RecipeFilters(),
    val order: RecipeOrder = RecipeOrder(),
    val filler: RecipeFiller? = null,
    val maxItems: Int = DEFAULT_MAX_ITEMS,
    val watchedAfterUnwatched: Boolean = false,
    val lastBuiltAt: Long? = null,
    val version: Int = 1,
    // Jukefin 2026-12-23: keep the last fixed count when switching back from all matches.
    val allMatching: Boolean = false,
) {
    companion object {
        const val DEFAULT_MAX_ITEMS = 150
        const val MAX_MAX_ITEMS = 500
        const val MAX_FILLERS_PER_GAP = 5
        const val MAX_SOURCES = 60
    }
}

/** What a picker in the editor lists */
enum class RecipeOptionKind { SHOWS, COLLECTIONS, GENRES, TAGS, STUDIOS, PEOPLE, LIBRARIES, OFFICIAL_RATINGS }

/**
 * One entry of a picker.
 *
 * @param id the item id for shows, collections, people and libraries; null for names (genres, tags, studios, ratings)
 * @param name the text to show, and the value for name-based options
 * @param detail a short second line ("220 shows", "1999"), or null
 */
data class RecipeOption(
    val id: UUID?,
    val name: String,
    val detail: String? = null,
)

/**
 * What a recipe would produce right now, without writing anything.
 *
 * @param mainItems main items after filters and [PlaylistRecipe.maxItems]
 * @param matched main items found before [PlaylistRecipe.maxItems] was applied
 * @param fillerPool fillers available (0 without a filler)
 * @param perSource [matched] per source, same order as [PlaylistRecipe.sources]
 * @param warnings plain sentences for the user ("Source 'Horror' found nothing")
 */
data class RecipePreview(
    val mainItems: Int,
    val matched: Int,
    val fillerPool: Int,
    val perSource: List<Int>,
    val warnings: List<String> = emptyList(),
    val totalEntries: Int? = null,
    val lengthProblem: String? = null,
)

/** Progress of the build started from this app; one build at a time */
sealed interface RecipeBuildState {
    data object Idle : RecipeBuildState

    /** @param step what is happening, as a sentence for the user */
    data class Running(
        val recipeId: UUID,
        val recipeName: String,
        val step: String,
    ) : RecipeBuildState

    /** @param thenPlay the caller asked to play the playlist once it is built */
    data class Done(
        val recipeId: UUID,
        val recipeName: String,
        val playlistId: UUID,
        val mainItems: Int,
        val fillers: Int,
        val thenPlay: Boolean,
    ) : RecipeBuildState

    /**
     * @param message a sentence for the user
     * @param playlistId the playlist that was written although the build failed (a read-back mismatch), or null
     */
    data class Failed(
        val recipeId: UUID,
        val recipeName: String,
        val message: String,
        val playlistId: UUID? = null,
    ) : RecipeBuildState

    /**
     * End of a "Rebuild all smart playlists" run (one build after the other; [Running] reports each one while it runs).
     *
     * @param built names of the playlists that were built
     * @param skipped name to a sentence saying why it was not built (playing here, nothing matched, failed)
     */
    data class AllDone(
        val built: List<String>,
        val skipped: List<Pair<String, String>>,
        val retryIds: Set<UUID> = emptySet(),
    ) : RecipeBuildState
}
