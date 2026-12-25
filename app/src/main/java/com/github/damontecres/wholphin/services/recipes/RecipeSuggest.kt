// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import java.util.UUID

/** One playlist entry as [RecipeSuggest] reads it */
data class RecipeSuggestEntry(
    val seriesId: UUID?,
    val seriesName: String?,
    val runtimeTicks: Long?,
)

/**
 * A recipe that describes an existing playlist (pure, unit tested): one [RecipeSource.Show] per show found in it,
 * most episodes first. A show of short clips (median under [FILLER_MAX_MINUTES] minutes) that sits only between
 * the other entries, in most gaps, becomes the filler with its usual number per gap. Movies and other entries are
 * not described. Null when the playlist holds no episodes of a show besides the filler.
 */
object RecipeSuggest {
    const val FILLER_MAX_MINUTES = 5

    fun fromEntries(
        recipeId: UUID,
        playlistId: UUID,
        name: String,
        entries: List<RecipeSuggestEntry>,
    ): PlaylistRecipe? {
        val episodes = entries.filter { it.seriesId != null }
        if (episodes.isEmpty()) return null
        val filler = findFiller(entries)
        val main = episodes.filter { it.seriesId != filler?.first }
        if (main.isEmpty()) return null
        val counts = LinkedHashMap<UUID, Int>()
        val names = HashMap<UUID, String>()
        main.forEach {
            val id = it.seriesId!!
            counts[id] = (counts[id] ?: 0) + 1
            if (!it.seriesName.isNullOrBlank()) names[id] = it.seriesName
        }
        val allEpisodes = entries.all { it.seriesId != null }
        val pattern = if (counts.size == 2 && allEpisodes) blockPattern(main.map { it.seriesId!! }) else null
        val sources =
            (pattern?.first ?: counts.entries.sortedByDescending { it.value }.map { it.key })
                .take(PlaylistRecipe.MAX_SOURCES)
                .map { RecipeSource.Show(seriesId = it, label = names[it] ?: it.toString()) }
        val order =
            when {
                pattern != null -> pattern.second
                sources.size > 1 -> RecipeOrder(mode = RecipeOrderMode.EVEN_ROTATION, noBackToBack = true)
                else -> RecipeOrder(mode = RecipeOrderMode.SHUFFLE)
            }
        val mainCount = entries.size - (filler?.second ?: 0)
        return PlaylistRecipe(
            id = recipeId,
            name = name,
            playlistId = playlistId,
            sources = sources,
            order = order,
            filler =
                filler?.let { (seriesId, _, perGap) ->
                    RecipeFiller(
                        source = RecipeSource.Show(seriesId = seriesId, label = names[seriesId] ?: fillerName(entries, seriesId)),
                        perGap = perGap,
                    )
                },
            maxItems = mainCount.coerceIn(1, PlaylistRecipe.MAX_MAX_ITEMS),
        )
    }

    /**
     * Two shows in a fixed rhythm: either a repeating cycle (k of A, m of B, ...) or an opening (a of A, b of B)
     * followed by a different cycle (e.g. 2, 2, then 1, 1). A is the show of the first entry. The last run is ignored
     * (the length cut it, or the other show ran out). Returns the sources in order and the Blocks order, or null.
     */
    internal fun blockPattern(shows: List<UUID>): Pair<List<UUID>, RecipeOrder>? {
        if (shows.distinct().size != 2) return null
        val runs = ArrayList<Pair<UUID, Int>>()
        shows.forEach { show ->
            if (runs.isNotEmpty() && runs.last().first == show) {
                runs[runs.size - 1] = show to runs.last().second + 1
            } else {
                runs.add(show to 1)
            }
        }
        val a = runs[0].first
        val b = runs[1].first
        val body = runs.dropLast(1).map { it.second }
        val max = PlaylistRecipe.MAX_MAX_ITEMS

        fun cycleFrom(start: Int): Pair<Int, Int>? {
            val rest = body.drop(start)
            if (rest.size < 2) return null
            val k = rest[0]
            val m = rest[1]
            val fits = rest.withIndex().all { (i, n) -> n == if (i % 2 == 0) k else m }
            return if (fits && k <= max && m <= max) k to m else null
        }
        val sources = listOf(a, b)
        cycleFrom(0)?.takeIf { body.size >= 4 }?.let { (k, m) ->
            return sources to RecipeOrder(mode = RecipeOrderMode.BLOCKS, blocks = listOf(RecipeBlock(0, k), RecipeBlock(1, m)))
        }
        if (body.size >= 5) {
            cycleFrom(2)?.takeIf { it != (body[0] to body[1]) }?.let { (k, m) ->
                return sources to
                    RecipeOrder(
                        mode = RecipeOrderMode.BLOCKS,
                        leadBlocks = listOf(RecipeBlock(0, body[0]), RecipeBlock(1, body[1])),
                        blocks = listOf(RecipeBlock(0, k), RecipeBlock(1, m)),
                    )
            }
        }
        return null
    }

    private fun fillerName(
        entries: List<RecipeSuggestEntry>,
        seriesId: UUID,
    ): String = entries.firstOrNull { it.seriesId == seriesId && !it.seriesName.isNullOrBlank() }?.seriesName ?: seriesId.toString()

    /** (show, entries of it, per gap) of the filler show, or null */
    internal fun findFiller(entries: List<RecipeSuggestEntry>): Triple<UUID, Int, Int>? {
        val shows = entries.mapNotNull { it.seriesId }.distinct()
        return shows
            .mapNotNull { show -> fillerShape(entries, show)?.let { Triple(show, it.first, it.second) } }
            .maxByOrNull { it.second }
    }

    private fun fillerShape(
        entries: List<RecipeSuggestEntry>,
        show: UUID,
    ): Pair<Int, Int>? {
        val mine = entries.filter { it.seriesId == show }
        if (mine.size < 2) return null
        val runtimes = mine.map { it.runtimeTicks ?: 0L }.sorted()
        if (runtimes[runtimes.size / 2] >= FILLER_MAX_MINUTES * RecipeOrderEngine.TICKS_PER_MINUTE) return null
        val mainPositions = entries.indices.filter { entries[it].seriesId != show }
        if (mainPositions.size < 2) return null
        val first = mainPositions.first()
        val last = mainPositions.last()
        // Only between main entries, never before the first or after the last
        if (entries.indices.any { entries[it].seriesId == show && (it < first || it > last) }) return null
        val gaps = mainPositions.size - 1
        val filledGaps = mainPositions.zipWithNext().count { (a, b) -> b - a > 1 }
        if (filledGaps * 5 < gaps * 4) return null
        val perGap = Math.round(mine.size.toDouble() / gaps).toInt().coerceIn(1, PlaylistRecipe.MAX_FILLERS_PER_GAP)
        return mine.size to perGap
    }
}
