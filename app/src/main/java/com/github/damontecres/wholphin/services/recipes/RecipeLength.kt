// Jukefin, 2026-12-23. GPL-2.0. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

/** Shared by the recipe engine, write verification and the video playback queue. */
internal const val PLAYLIST_ENTRY_LIMIT = 20_000

internal sealed class RecipeLengthProblem : IllegalStateException()
internal class RecipeTooLarge(val count: Long) : RecipeLengthProblem()
internal class IncompleteRotation : RecipeLengthProblem()
internal class IncompleteRecipeSource : RecipeLengthProblem()

/** A short pool can reduce the number of fillers per gap. Check the actual size before allocating. */
internal fun checkRecipeSize(main: Int, perGap: Int = 0, pool: Int = 0) {
    val gaps = (main - 1).coerceAtLeast(0).toLong()
    val total = main + gaps * perGap.coerceIn(0, pool)
    if (total > PLAYLIST_ENTRY_LIMIT) throw RecipeTooLarge(total)
}

internal const val RECIPE_PAGE_SIZE = 500

/** Servers may honor a smaller page size. An incomplete read must not replace a complete playlist. */
internal suspend fun <T : Any> readRecipePages(complete: Boolean, read: suspend (Int) -> Pair<Int, List<T?>>): List<T> {
    val out = ArrayList<T>()
    var expected: Int? = null
    // Jellyfin offsets count raw rows, including unsupported media types skipped by fixed recipes.
    var offset = 0
    while (offset < PLAYLIST_ENTRY_LIMIT) {
        val (total, page) = read(offset)
        if (complete) {
            if (total !in 0..PLAYLIST_ENTRY_LIMIT || (expected != null && total != expected) ||
                page.size > total - offset || (page.isEmpty() && offset < total) || page.any { it == null }
            ) throw IncompleteRecipeSource()
            expected = total
        }
        page.filterNotNullTo(out)
        offset += page.size
        if (offset >= total || page.isEmpty()) break
    }
    return out
}
