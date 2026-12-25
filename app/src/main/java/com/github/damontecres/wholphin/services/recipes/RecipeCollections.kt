// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.UUID

/**
 * A collection (box set) as the server lists it for the signed-in user.
 *
 * @param childCount members the user can see, from the server's ChildCount field (measured on Jellyfin 12.4 with a
 * userId: 0 for empty collections, 5 for one holding 4 movies and 1 show); null if the server did not send it
 */
data class RecipeCollectionInfo(
    val id: UUID,
    val name: String,
    val childCount: Int?,
)

/** The Collection picker's list (pure, unit tested) */
object RecipeCollections {
    /**
     * Collections that hold something the user can see, with the member count as detail. Collections without a
     * ChildCount are counted with [count], at most [parallel] requests at a time.
     */
    suspend fun options(
        collections: List<RecipeCollectionInfo>,
        detail: (Int) -> String,
        parallel: Int = 4,
        count: suspend (UUID) -> Int,
    ): List<RecipeOption> {
        val unknown = collections.filter { it.childCount == null }
        val counted = HashMap<UUID, Int>()
        unknown.chunked(parallel.coerceAtLeast(1)).forEach { chunk ->
            coroutineScope {
                chunk.map { c -> async { c.id to count(c.id) } }.awaitAll()
            }.forEach { (id, n) -> counted[id] = n }
        }
        return collections.mapNotNull { c ->
            val n = c.childCount ?: counted[c.id] ?: 0
            if (n > 0) RecipeOption(c.id, c.name, detail(n)) else null
        }
    }
}
