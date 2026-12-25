// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import java.util.UUID

object PlaylistGuard {
    /** A paused player also has a current item. Match playlist identity, never a shared episode. */
    fun matches(playlist: UUID, current: String?, queue: List<String?>): Boolean {
        val prefix = playlist.toString().replace("-", "")
        fun hit(key: String?) = key?.substringBefore(':')?.replace("-", "").equals(prefix, ignoreCase = true)
        return hit(current) || queue.any(::hit)
    }
}
