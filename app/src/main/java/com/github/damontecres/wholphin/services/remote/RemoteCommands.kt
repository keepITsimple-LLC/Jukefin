// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.remote

import android.view.KeyEvent
import com.github.damontecres.wholphin.data.model.TrackIndex
import org.jellyfin.sdk.model.api.GeneralCommandType
import org.jellyfin.sdk.model.api.PlayCommand
import java.util.UUID

/**
 * What the app does for one server "general command" (`POST /Sessions/{id}/Command`)
 */
sealed interface RemoteAction {
    /** DisplayMessage: a dialog for [timeoutMs] (null = default); SendString: [dialog] false = a toast */
    data class ShowMessage(
        val text: String,
        val title: String? = null,
        val timeoutMs: Long? = null,
        val dialog: Boolean = false,
    ) : RemoteAction

    /** Server audio stream index */
    data class SetAudio(
        val index: Int,
    ) : RemoteAction

    /** Subtitle index in the app's terms: a server stream index, or [TrackIndex.DISABLED] for off */
    data class SetSubtitle(
        val index: Int,
    ) : RemoteAction

    data object GoHome : RemoteAction

    data object Back : RemoteAction

    /** A D-pad key press inside the app's own window */
    data class Key(
        val keyCode: Int,
    ) : RemoteAction

    data class Ignore(
        val reason: String,
    ) : RemoteAction
}

/**
 * What the app does for one server Play command (`POST /Sessions/{id}/Playing`)
 */
sealed interface RemotePlayPlan {
    /** Play a whole server playlist through the playlist queue; [startIndex] is the playlist entry index */
    data class PlaylistQueue(
        val playlistId: UUID,
        val startIndex: Int,
        val positionMs: Long,
        val streams: RemoteStreams,
    ) : RemotePlayPlan

    /** Play the given items as a queue, starting with [ids] at [startIndex] */
    data class Items(
        val ids: List<UUID>,
        val startIndex: Int,
        val positionMs: Long,
        val streams: RemoteStreams,
    ) : RemotePlayPlan

    /** Add items to the queue of the running player, right after the current item or at the end */
    data class Enqueue(
        val ids: List<UUID>,
        val next: Boolean,
    ) : RemotePlayPlan

    data class Ignore(
        val reason: String,
    ) : RemotePlayPlan
}

/** Optional stream choices of a Play command */
data class RemoteStreams(
    val audioIndex: Int? = null,
    val subtitleIndex: Int? = null,
    val mediaSourceId: String? = null,
) {
    val isEmpty: Boolean get() = audioIndex == null && subtitleIndex == null && mediaSourceId.isNullOrBlank()
}

/**
 * Pure mapping of server session commands to app actions. No Android or network access, so it is unit tested.
 */
object RemoteCommands {
    /** Every general command the app really implements; reported to the server as session capabilities */
    val SUPPORTED_COMMANDS: List<GeneralCommandType> =
        listOf(
            GeneralCommandType.DISPLAY_MESSAGE,
            GeneralCommandType.SEND_STRING,
            GeneralCommandType.SET_AUDIO_STREAM_INDEX,
            GeneralCommandType.SET_SUBTITLE_STREAM_INDEX,
            GeneralCommandType.GO_HOME,
            GeneralCommandType.BACK,
            GeneralCommandType.MOVE_UP,
            GeneralCommandType.MOVE_DOWN,
            GeneralCommandType.MOVE_LEFT,
            GeneralCommandType.MOVE_RIGHT,
            GeneralCommandType.SELECT,
        )

    /** The server uses -1 for "subtitles off" */
    const val SERVER_SUBTITLE_OFF = -1

    /**
     * Map a general command. Argument names follow the server and jellyfin-web: Index, Header, Text, String.
     */
    fun parse(
        name: GeneralCommandType?,
        arguments: Map<String, String?>,
    ): RemoteAction {
        val args = arguments.mapKeys { it.key.lowercase() }
        return when (name) {
            GeneralCommandType.DISPLAY_MESSAGE -> {
                val header = args["header"]?.takeIf { it.isNotBlank() }
                val text = args["text"]?.takeIf { it.isNotBlank() }
                val timeout = args["timeoutms"]?.trim()?.toLongOrNull()?.takeIf { it > 0 }
                when {
                    text != null -> RemoteAction.ShowMessage(text, header, timeout, dialog = true)
                    header != null -> RemoteAction.ShowMessage(header, null, timeout, dialog = true)
                    else -> RemoteAction.Ignore("empty message")
                }
            }

            GeneralCommandType.SEND_STRING -> {
                val text = (args["string"] ?: args["text"])?.takeIf { it.isNotBlank() }
                if (text == null) RemoteAction.Ignore("empty message") else RemoteAction.ShowMessage(text)
            }

            GeneralCommandType.SET_AUDIO_STREAM_INDEX -> {
                val index = args["index"]?.trim()?.toIntOrNull()
                if (index == null || index < 0) RemoteAction.Ignore("bad audio index") else RemoteAction.SetAudio(index)
            }

            GeneralCommandType.SET_SUBTITLE_STREAM_INDEX -> {
                val index = args["index"]?.trim()?.toIntOrNull()
                when {
                    index == null -> RemoteAction.Ignore("bad subtitle index")
                    index < 0 -> RemoteAction.SetSubtitle(TrackIndex.DISABLED)
                    else -> RemoteAction.SetSubtitle(index)
                }
            }

            GeneralCommandType.GO_HOME -> RemoteAction.GoHome

            GeneralCommandType.BACK -> RemoteAction.Back

            GeneralCommandType.MOVE_UP -> RemoteAction.Key(KeyEvent.KEYCODE_DPAD_UP)

            GeneralCommandType.MOVE_DOWN -> RemoteAction.Key(KeyEvent.KEYCODE_DPAD_DOWN)

            GeneralCommandType.MOVE_LEFT -> RemoteAction.Key(KeyEvent.KEYCODE_DPAD_LEFT)

            GeneralCommandType.MOVE_RIGHT -> RemoteAction.Key(KeyEvent.KEYCODE_DPAD_RIGHT)

            GeneralCommandType.SELECT -> RemoteAction.Key(KeyEvent.KEYCODE_DPAD_CENTER)

            else -> RemoteAction.Ignore("unsupported command $name")
        }
    }

    /** Server subtitle index (-1 = off) to the app's index */
    fun subtitleIndex(serverIndex: Int?): Int? =
        when {
            serverIndex == null -> null
            serverIndex < 0 -> TrackIndex.DISABLED
            else -> serverIndex
        }

    /**
     * Map a Play command.
     *
     * @param ids the item ids as the server sent them (the server expands folders and playlists into their items)
     * @param playlistId set when [ids] is a server playlist: either the single id is a playlist, or the ids are exactly
     * the entries of one of the user's playlists (see [PlaylistMatcher])
     * @param playerActive whether the video player is running (PlayNext / PlayLast then extend its queue)
     */
    fun planPlay(
        command: PlayCommand?,
        ids: List<UUID>,
        startIndex: Int?,
        startPositionTicks: Long?,
        streams: RemoteStreams,
        playlistId: UUID?,
        playerActive: Boolean,
    ): RemotePlayPlan {
        if (ids.isEmpty() && playlistId == null) return RemotePlayPlan.Ignore("no items")
        val positionMs = (startPositionTicks ?: 0L).coerceAtLeast(0L) / TICKS_PER_MS
        val start = (startIndex ?: 0).coerceAtLeast(0)
        return when (command) {
            PlayCommand.PLAY_NEXT,
            PlayCommand.PLAY_LAST,
            -> {
                if (playerActive && ids.isNotEmpty()) {
                    RemotePlayPlan.Enqueue(ids, next = command == PlayCommand.PLAY_NEXT)
                } else {
                    planNow(ids, start, positionMs, streams, playlistId)
                }
            }

            // The server turns PlayShuffle and PlayInstantMix into PlayNow before sending
            PlayCommand.PLAY_NOW, null -> planNow(ids, start, positionMs, streams, playlistId)

            else -> RemotePlayPlan.Ignore("unsupported play command $command")
        }
    }

    private fun planNow(
        ids: List<UUID>,
        start: Int,
        positionMs: Long,
        streams: RemoteStreams,
        playlistId: UUID?,
    ): RemotePlayPlan =
        if (playlistId != null) {
            RemotePlayPlan.PlaylistQueue(playlistId, start, positionMs, streams)
        } else if (start >= ids.size) {
            RemotePlayPlan.Ignore("startIndex $start past the end of ${ids.size} items")
        } else {
            RemotePlayPlan.Items(ids, start, positionMs, streams)
        }

    /** Insert [newItems] into [current] after [currentIndex] ([next]) or at the end */
    fun <T> enqueue(
        current: List<T>,
        currentIndex: Int,
        newItems: List<T>,
        next: Boolean,
    ): List<T> =
        if (next) {
            val at = (currentIndex + 1).coerceIn(0, current.size)
            current.subList(0, at) + newItems + current.subList(at, current.size)
        } else {
            current + newItems
        }

    private const val TICKS_PER_MS = 10_000L
}
