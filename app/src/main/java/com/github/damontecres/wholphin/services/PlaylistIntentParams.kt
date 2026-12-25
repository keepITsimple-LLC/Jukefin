// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.data.model.PlaylistPlayMode
import com.github.damontecres.wholphin.ui.nav.Destination
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import java.util.UUID

/**
 * Intent parameters for playing a server playlist. See Intents.md.
 */
object PlaylistIntentParams {
    const val START_INDEX = "startIndex"
    const val START_ITEM_ID = "startItemId"
    const val MODE = "mode"

    /**
     * Build the playback destination for a server playlist.
     *
     * @param mode the raw `mode` parameter; null means [PlaylistPlayMode.NORMAL]
     * @return the destination, or null if [mode] is not a known value
     */
    fun toDestination(
        playlistId: UUID,
        positionMs: Long?,
        shuffle: Boolean,
        mode: String?,
        startIndex: Int?,
        startItemId: String?,
    ): Destination.PlaybackList? {
        val playMode =
            if (mode.isNullOrBlank()) {
                PlaylistPlayMode.NORMAL
            } else {
                PlaylistPlayMode.fromIntentValue(mode) ?: return null
            }
        return Destination.PlaybackList(
            itemId = playlistId,
            startIndex = startIndex?.coerceAtLeast(0),
            shuffle = shuffle,
            mode = playMode,
            startItemId = startItemId?.toUUIDOrNull(),
            startPositionMs = positionMs?.coerceAtLeast(0) ?: 0L,
        )
    }

    /**
     * Parse a boolean intent parameter given as text: true/false, 1/0, yes/no (case-insensitive)
     */
    fun parseBoolean(value: String?): Boolean? =
        when (value?.trim()?.lowercase()) {
            "true", "1", "yes" -> true
            "false", "0", "no" -> false
            else -> null
        }
}
