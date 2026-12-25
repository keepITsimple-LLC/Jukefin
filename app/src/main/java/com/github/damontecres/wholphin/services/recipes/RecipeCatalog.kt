// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.UUID

/** The kinds of server items the catalog reads */
enum class RecipeItemType { MOVIE, SERIES, EPISODE, VIDEO }

/** One server item as the catalog needs it (read with the signed-in user's rights; no images) */
data class RecipeItem(
    val id: UUID,
    val type: RecipeItemType,
    val name: String,
    val seriesId: UUID? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val played: Boolean = false,
    val runtimeTicks: Long? = null,
    val tags: List<String> = emptyList(),
    val path: String? = null,
)

/**
 * One item query, translated to `/Items` by [SdkRecipeItemSource]. Only filters the server was measured to apply are
 * here. Empty lists mean "no condition". Virtual (missing) items are never returned.
 *
 * @param parentId library, collection or show; with [recursive] everything below it
 * @param genres any of these (OR)
 * @param officialRatings any of these (OR)
 * @param years any of these
 * @param unplayedOnly only items the user has not watched
 * @param withTags fill [RecipeItem.tags] (fillers need them for the exclusions)
 * @param withPath fill [RecipeItem.path] when the server gives it to this user (fillers: whole-word exclusions)
 */
data class RecipeItemQuery(
    val types: Set<RecipeItemType>,
    val parentId: UUID? = null,
    val recursive: Boolean = true,
    val ids: List<UUID> = emptyList(),
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val studios: List<String> = emptyList(),
    val personIds: List<UUID> = emptyList(),
    val years: List<Int> = emptyList(),
    val officialRatings: List<String> = emptyList(),
    val minCommunityRating: Double? = null,
    val favoritesOnly: Boolean = false,
    val unplayedOnly: Boolean = false,
    val withTags: Boolean = false,
    val withPath: Boolean = false,
)

/** Reads items from the server (or from fake data in tests) */
fun interface RecipeItemSource {
    suspend fun items(query: RecipeItemQuery): List<RecipeItem>
}

/**
 * Candidates of a recipe.
 *
 * @param main main items, each once (the first source that found an item keeps it)
 * @param perSource items each source found after the filters (an item found twice counts for both sources)
 * @param fillers filler candidates (no main filters applied)
 */
data class RecipeResolution(
    val main: List<RecipeCandidate>,
    val perSource: List<Int>,
    val fillers: List<RecipeCandidate>,
)

/**
 * Resolves a recipe's sources to candidates with server-side filters, expanding shows to their real episodes.
 *
 * Filter rules: movies are filtered by their own year, ratings, community rating and favourite flag; episodes by
 * their show's (episodes carry no genre and inherit the rest from the show), and the unwatched filter applies to the
 * episodes themselves. Items without a runtime are left out (the server cannot play them; a playlist stops at them).
 * Season 0 (specials) only when the show source asks for it; fillers ignore every main filter and take all seasons.
 */
class RecipeCatalog(
    private val source: RecipeItemSource,
    private val parallelShows: Int = 4,
) {
    suspend fun resolve(
        recipe: PlaylistRecipe,
        onSource: (index: Int, source: RecipeSource) -> Unit = { _, _ -> },
    ): RecipeResolution {
        val seen = HashSet<UUID>()
        val main = ArrayList<RecipeCandidate>()
        val perSource = ArrayList<Int>(recipe.sources.size)
        recipe.sources.forEachIndexed { index, recipeSource ->
            onSource(index, recipeSource)
            val found = candidates(index, recipeSource, recipe.filters, filler = false)
            perSource.add(found.size)
            found.forEach { if (seen.add(it.id)) main.add(it) }
        }
        val fillers =
            recipe.filler?.let { filler ->
                candidates(FILLER_SOURCE, filler.source, RecipeFilters(unwatchedOnly = false), filler = true)
            } ?: emptyList()
        return RecipeResolution(main, perSource, fillers)
    }

    /** The items one source finds, as candidates of source [index] */
    suspend fun candidates(
        index: Int,
        recipeSource: RecipeSource,
        filters: RecipeFilters,
        filler: Boolean,
    ): List<RecipeCandidate> {
        val items: List<RecipeItem> =
            when (recipeSource) {
                is RecipeSource.Show -> showEpisodes(recipeSource, filters, filler)

                is RecipeSource.Collection ->
                    movies(RecipeItemQuery(MOVIES, parentId = recipeSource.collectionId, recursive = false), filters, filler) +
                        expand(RecipeItemQuery(SERIES, parentId = recipeSource.collectionId, recursive = false), filters, filler) +
                        episodes(RecipeItemQuery(EPISODES, parentId = recipeSource.collectionId, recursive = false), filters, filler)

                is RecipeSource.Genre ->
                    byKind(recipeSource.kind, RecipeItemQuery(MOVIES, genres = listOf(recipeSource.genre)), filters, filler)

                is RecipeSource.Tag ->
                    byKind(recipeSource.kind, RecipeItemQuery(MOVIES, tags = listOf(recipeSource.tag)), filters, filler)

                is RecipeSource.Studio ->
                    byKind(recipeSource.kind, RecipeItemQuery(MOVIES, studios = listOf(recipeSource.studio)), filters, filler)

                is RecipeSource.Person ->
                    movies(RecipeItemQuery(MOVIES, personIds = listOf(recipeSource.personId)), filters, filler)

                is RecipeSource.Library ->
                    movies(RecipeItemQuery(MOVIES, parentId = recipeSource.libraryId), filters, filler) +
                        libraryEpisodes(recipeSource.libraryId, filters, filler)
            }
        return items
            .filter { (it.runtimeTicks ?: 0L) > 0L }
            .distinctBy { it.id }
            .map { it.toCandidate(index) }
    }

    private suspend fun byKind(
        kind: RecipeMediaKind,
        movieQuery: RecipeItemQuery,
        filters: RecipeFilters,
        filler: Boolean,
    ): List<RecipeItem> {
        val movies = if (kind != RecipeMediaKind.SHOWS) movies(movieQuery, filters, filler) else emptyList()
        val shows = if (kind != RecipeMediaKind.MOVIES) expand(movieQuery.copy(types = SERIES), filters, filler) else emptyList()
        return movies + shows
    }

    private fun RecipeItemQuery.withItemFilters(
        filters: RecipeFilters,
        filler: Boolean,
    ): RecipeItemQuery =
        if (filler) {
            copy(withTags = true, withPath = true)
        } else {
            copy(
                years = RecipeCatalog.years(filters),
                officialRatings = filters.officialRatings,
                minCommunityRating = filters.minCommunityRating,
                favoritesOnly = filters.favoritesOnly,
            )
        }

    private suspend fun movies(
        query: RecipeItemQuery,
        filters: RecipeFilters,
        filler: Boolean,
    ): List<RecipeItem> =
        source
            .items(query.withItemFilters(filters, filler).copy(unplayedOnly = !filler && filters.unwatchedOnly))
            .filter { it.type == RecipeItemType.MOVIE || it.type == RecipeItemType.VIDEO }

    /** Shows matched by [seriesQuery] (show-level filters), then their episodes */
    private suspend fun expand(
        seriesQuery: RecipeItemQuery,
        filters: RecipeFilters,
        filler: Boolean,
    ): List<RecipeItem> {
        val series =
            source
                .items(seriesQuery.withItemFilters(filters, filler))
                .filter { it.type == RecipeItemType.SERIES }
                .map { it.id }
                .distinct()
        return seriesEpisodes(series, filters, filler, seasons = emptyList(), includeSpecials = filler)
    }

    private suspend fun episodes(
        query: RecipeItemQuery,
        filters: RecipeFilters,
        filler: Boolean,
    ): List<RecipeItem> =
        source
            .items(query.copy(unplayedOnly = !filler && filters.unwatchedOnly, withTags = filler, withPath = filler))
            .filter { it.type == RecipeItemType.EPISODE && (filler || it.season != 0) }

    private suspend fun showEpisodes(
        show: RecipeSource.Show,
        filters: RecipeFilters,
        filler: Boolean,
    ): List<RecipeItem> {
        if (!filler && hasShowFilters(filters)) {
            val allowed =
                source
                    .items(RecipeItemQuery(SERIES, ids = listOf(show.seriesId)).withItemFilters(filters, filler))
                    .any { it.id == show.seriesId }
            if (!allowed) return emptyList()
        }
        return seriesEpisodes(
            listOf(show.seriesId),
            filters,
            filler,
            seasons = show.seasons,
            includeSpecials = show.includeSpecials || (filler && show.seasons.isEmpty()),
        )
    }

    /** All episodes of a library in one paged query, kept when their show passes the show-level filters */
    private suspend fun libraryEpisodes(
        libraryId: UUID,
        filters: RecipeFilters,
        filler: Boolean,
    ): List<RecipeItem> {
        val allowed: Set<UUID>? =
            if (!filler && hasShowFilters(filters)) {
                source
                    .items(RecipeItemQuery(SERIES, parentId = libraryId).withItemFilters(filters, filler))
                    .mapTo(HashSet()) { it.id }
            } else {
                null
            }
        return episodes(RecipeItemQuery(EPISODES, parentId = libraryId), filters, filler)
            .filter { allowed == null || it.seriesId in allowed }
    }

    private suspend fun seriesEpisodes(
        seriesIds: List<UUID>,
        filters: RecipeFilters,
        filler: Boolean,
        seasons: List<Int>,
        includeSpecials: Boolean,
    ): List<RecipeItem> =
        seriesIds.chunked(parallelShows.coerceAtLeast(1)).flatMap { chunk ->
            coroutineScope {
                chunk
                    .map { seriesId ->
                        async {
                            source
                                .items(
                                    RecipeItemQuery(
                                        EPISODES,
                                        parentId = seriesId,
                                        unplayedOnly = !filler && filters.unwatchedOnly,
                                        withTags = filler,
                                        withPath = filler,
                                    ),
                                ).filter { it.type == RecipeItemType.EPISODE && seasonAllowed(it.season, seasons, includeSpecials) }
                                .map { if (it.seriesId == null) it.copy(seriesId = seriesId) else it }
                        }
                    }.awaitAll()
                    .flatten()
            }
        }

    companion object {
        /** [RecipeCandidate.sourceIndex] of fillers */
        const val FILLER_SOURCE = -1

        private val MOVIES = setOf(RecipeItemType.MOVIE)
        private val SERIES = setOf(RecipeItemType.SERIES)
        private val EPISODES = setOf(RecipeItemType.EPISODE)

        /** The years of a year range (the server filters by a year list); empty = no condition */
        fun years(filters: RecipeFilters): List<Int> {
            val from = filters.yearFrom
            val to = filters.yearTo
            if (from == null && to == null) return emptyList()
            val first = from ?: 1880
            val last = to ?: 2100
            if (first > last) return emptyList()
            return (first..last).toList()
        }

        fun hasShowFilters(filters: RecipeFilters): Boolean =
            filters.yearFrom != null ||
                filters.yearTo != null ||
                filters.officialRatings.isNotEmpty() ||
                filters.minCommunityRating != null ||
                filters.favoritesOnly

        fun seasonAllowed(
            season: Int?,
            seasons: List<Int>,
            includeSpecials: Boolean,
        ): Boolean =
            when {
                season == 0 -> includeSpecials
                seasons.isNotEmpty() -> season in seasons
                else -> true
            }

        /** Episodes group by their show; everything else by the source that found it */
        fun groupOf(
            item: RecipeItem,
            sourceIndex: Int,
        ): String =
            if (item.type == RecipeItemType.EPISODE && item.seriesId != null) {
                showGroup(item.seriesId)
            } else {
                "source:$sourceIndex"
            }

        /** [RecipeCandidate.group] of a show's episodes */
        fun showGroup(seriesId: UUID): String = "series:$seriesId"

        /** The file name part of a server path (after the last slash or backslash), null when empty */
        fun fileNameOf(path: String?): String? =
            path
                ?.substringAfterLast('/')
                ?.substringAfterLast('\\')
                ?.takeIf { it.isNotBlank() }

        fun RecipeItem.toCandidate(sourceIndex: Int) =
            RecipeCandidate(
                id = id,
                group = groupOf(this, sourceIndex),
                sourceIndex = sourceIndex,
                season = season,
                episode = episode,
                played = played,
                runtimeTicks = runtimeTicks,
                name = name,
                tags = tags,
                fileName = fileNameOf(path),
            )
    }
}
