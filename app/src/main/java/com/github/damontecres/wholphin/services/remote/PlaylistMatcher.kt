// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.remote

import java.util.UUID

/**
 * Decides whether the ids of a Play command are the entries of a server playlist. The server expands a playlist
 * into its items (sorted by name) before it sends the command, so the playlist id itself never reaches the app.
 */
object PlaylistMatcher {
    /**
     * @param candidates playlist id to its entry ids, for the user's playlists with the same entry count
     * @return the playlist whose entries are exactly [ids] (in any order), or null
     */
    fun match(
        ids: List<UUID>,
        candidates: Map<UUID, List<UUID>>,
    ): UUID? {
        if (ids.size < 2) return null
        val wanted = ids.groupingBy { it }.eachCount()
        return candidates.entries
            .singleOrNull { (_, entries) -> entries.size == ids.size && entries.groupingBy { it }.eachCount() == wanted }
            ?.key
    }
}
