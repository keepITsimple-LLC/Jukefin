// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import java.util.UUID

/** One entry of a server playlist */
data class RecipePlaylistEntry(
    val itemId: UUID,
    val entryId: String?,
)

/** The playlist calls a build needs (fake in tests) */
interface RecipePlaylistGateway {
    /** The playlist's entries in order, or null if there is no such playlist */
    suspend fun entries(playlistId: UUID): List<RecipePlaylistEntry>?

    suspend fun create(
        name: String,
        ids: List<UUID>,
    ): UUID

    suspend fun replace(playlistId: UUID, ids: List<UUID>)

    /** Resolve an uncertain create without ever adopting an unrelated playlist. */
    suspend fun named(name: String): List<UUID>

    /** Deletes the playlist; throws an error when the server refuses */
    suspend fun delete(playlistId: UUID)
}
