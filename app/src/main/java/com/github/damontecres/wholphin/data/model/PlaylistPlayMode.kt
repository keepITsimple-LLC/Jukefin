// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.data.model

import kotlinx.serialization.Serializable

/**
 * How a queue is built from a Jellyfin server playlist
 */
@Serializable
enum class PlaylistPlayMode(
    val intentValue: String,
) {
    /**
     * Play the playlist as listed, honouring the given sort, filter, start index and shuffle flag
     */
    NORMAL("normal"),

    /**
     * Continue from the entry last started from this playlist on this device (or the newest played entry),
     * in server order, to the end of the playlist
     */
    RESUME("resume"),

    /**
     * Every entry not marked played, in server order
     */
    UNWATCHED("unwatched"),

    /**
     * Every entry not marked played, in a random order
     */
    SHUFFLE_UNWATCHED("shuffle_unwatched"),
    ;

    companion object {
        /**
         * Parse an intent value such as `resume` or `shuffle_unwatched`, case-insensitive. Returns null if unknown.
         */
        fun fromIntentValue(value: String?): PlaylistPlayMode? {
            val normalized = value?.trim()?.lowercase()?.replace('-', '_') ?: return null
            return entries.firstOrNull { it.intentValue == normalized }
        }
    }
}
