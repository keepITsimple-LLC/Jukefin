// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.remote

import android.view.KeyEvent
import com.github.damontecres.wholphin.data.model.TrackIndex
import org.jellyfin.sdk.model.api.GeneralCommandType
import org.jellyfin.sdk.model.api.PlayCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class RemoteCommandsTest {
    private val ids = List(5) { UUID.randomUUID() }

    @Test
    fun displayMessageIsADialogWithTimeout() {
        val action =
            RemoteCommands.parse(
                GeneralCommandType.DISPLAY_MESSAGE,
                mapOf("Header" to "Hi", "Text" to "there", "TimeoutMs" to "10000"),
            )
        assertEquals(RemoteAction.ShowMessage("there", "Hi", 10_000L, dialog = true), action)
        assertEquals(
            RemoteAction.ShowMessage("Hi", null, null, dialog = true),
            RemoteCommands.parse(GeneralCommandType.DISPLAY_MESSAGE, mapOf("Header" to "Hi", "TimeoutMs" to "x")),
        )
    }

    @Test
    fun sendStringUsesString() {
        val action = RemoteCommands.parse(GeneralCommandType.SEND_STRING, mapOf("String" to "abc"))
        assertEquals(RemoteAction.ShowMessage("abc"), action)
    }

    @Test
    fun emptyMessageIsIgnored() {
        val action = RemoteCommands.parse(GeneralCommandType.DISPLAY_MESSAGE, mapOf("Text" to " "))
        assertTrue(action is RemoteAction.Ignore)
    }

    @Test
    fun audioIndex() {
        assertEquals(RemoteAction.SetAudio(2), RemoteCommands.parse(GeneralCommandType.SET_AUDIO_STREAM_INDEX, mapOf("Index" to "2")))
        assertTrue(RemoteCommands.parse(GeneralCommandType.SET_AUDIO_STREAM_INDEX, mapOf("Index" to "x")) is RemoteAction.Ignore)
        assertTrue(RemoteCommands.parse(GeneralCommandType.SET_AUDIO_STREAM_INDEX, emptyMap()) is RemoteAction.Ignore)
    }

    @Test
    fun subtitleIndexMinusOneIsOff() {
        assertEquals(
            RemoteAction.SetSubtitle(TrackIndex.DISABLED),
            RemoteCommands.parse(GeneralCommandType.SET_SUBTITLE_STREAM_INDEX, mapOf("Index" to "-1")),
        )
        assertEquals(
            RemoteAction.SetSubtitle(3),
            RemoteCommands.parse(GeneralCommandType.SET_SUBTITLE_STREAM_INDEX, mapOf("index" to " 3 ")),
        )
        assertEquals(TrackIndex.DISABLED, RemoteCommands.subtitleIndex(-1))
        assertEquals(4, RemoteCommands.subtitleIndex(4))
        assertNull(RemoteCommands.subtitleIndex(null))
    }

    @Test
    fun navigationAndKeys() {
        assertEquals(RemoteAction.GoHome, RemoteCommands.parse(GeneralCommandType.GO_HOME, emptyMap()))
        assertEquals(RemoteAction.Back, RemoteCommands.parse(GeneralCommandType.BACK, emptyMap()))
        assertEquals(RemoteAction.Key(KeyEvent.KEYCODE_DPAD_UP), RemoteCommands.parse(GeneralCommandType.MOVE_UP, emptyMap()))
        assertEquals(RemoteAction.Key(KeyEvent.KEYCODE_DPAD_DOWN), RemoteCommands.parse(GeneralCommandType.MOVE_DOWN, emptyMap()))
        assertEquals(RemoteAction.Key(KeyEvent.KEYCODE_DPAD_LEFT), RemoteCommands.parse(GeneralCommandType.MOVE_LEFT, emptyMap()))
        assertEquals(RemoteAction.Key(KeyEvent.KEYCODE_DPAD_RIGHT), RemoteCommands.parse(GeneralCommandType.MOVE_RIGHT, emptyMap()))
        assertEquals(RemoteAction.Key(KeyEvent.KEYCODE_DPAD_CENTER), RemoteCommands.parse(GeneralCommandType.SELECT, emptyMap()))
    }

    @Test
    fun unsupportedCommandsAreIgnoredAndNotAdvertised() {
        assertTrue(RemoteCommands.parse(GeneralCommandType.SET_VOLUME, mapOf("Volume" to "5")) is RemoteAction.Ignore)
        assertTrue(RemoteCommands.parse(null, emptyMap()) is RemoteAction.Ignore)
        assertTrue(GeneralCommandType.SET_VOLUME !in RemoteCommands.SUPPORTED_COMMANDS)
        // Every advertised command is handled
        RemoteCommands.SUPPORTED_COMMANDS.forEach { name ->
            val action = RemoteCommands.parse(name, mapOf("Index" to "1", "Text" to "t"))
            assertTrue("$name", action !is RemoteAction.Ignore)
        }
    }

    @Test
    fun playNowItems() {
        val plan = RemoteCommands.planPlay(PlayCommand.PLAY_NOW, ids, 2, 600_000_000L, RemoteStreams(), null, false)
        assertEquals(RemotePlayPlan.Items(ids, 2, 60_000L, RemoteStreams()), plan)
    }

    @Test
    fun playNowPlaylistKeepsEntryIndex() {
        val playlist = UUID.randomUUID()
        val streams = RemoteStreams(audioIndex = 1)
        val plan = RemoteCommands.planPlay(PlayCommand.PLAY_NOW, ids, 450, null, streams, playlist, true)
        assertEquals(RemotePlayPlan.PlaylistQueue(playlist, 450, 0L, streams), plan)
    }

    @Test
    fun playNowStartIndexPastEndIsIgnored() {
        val plan = RemoteCommands.planPlay(PlayCommand.PLAY_NOW, ids, 5, null, RemoteStreams(), null, false)
        assertTrue(plan is RemotePlayPlan.Ignore)
    }

    @Test
    fun playNowNegativeValuesAreClamped() {
        val plan = RemoteCommands.planPlay(PlayCommand.PLAY_NOW, ids, -3, -5L, RemoteStreams(), null, false)
        assertEquals(RemotePlayPlan.Items(ids, 0, 0L, RemoteStreams()), plan)
    }

    @Test
    fun playNextAndLastEnqueueWhenPlaying() {
        assertEquals(
            RemotePlayPlan.Enqueue(ids, next = true),
            RemoteCommands.planPlay(PlayCommand.PLAY_NEXT, ids, null, null, RemoteStreams(), null, true),
        )
        assertEquals(
            RemotePlayPlan.Enqueue(ids, next = false),
            RemoteCommands.planPlay(PlayCommand.PLAY_LAST, ids, null, null, RemoteStreams(), null, true),
        )
    }

    @Test
    fun playNextWithoutPlayerPlaysNow() {
        val plan = RemoteCommands.planPlay(PlayCommand.PLAY_LAST, ids, null, null, RemoteStreams(), null, false)
        assertEquals(RemotePlayPlan.Items(ids, 0, 0L, RemoteStreams()), plan)
    }

    @Test
    fun noItems() {
        assertTrue(RemoteCommands.planPlay(PlayCommand.PLAY_NOW, emptyList(), null, null, RemoteStreams(), null, false) is RemotePlayPlan.Ignore)
    }

    @Test
    fun enqueueNextAndLast() {
        val queue = listOf("a", "b", "c")
        assertEquals(listOf("a", "b", "x", "y", "c"), RemoteCommands.enqueue(queue, 1, listOf("x", "y"), next = true))
        assertEquals(listOf("a", "b", "c", "x"), RemoteCommands.enqueue(queue, 1, listOf("x"), next = false))
        assertEquals(listOf("a", "b", "c", "x"), RemoteCommands.enqueue(queue, 2, listOf("x"), next = true))
        assertEquals(listOf("x"), RemoteCommands.enqueue(emptyList(), 0, listOf("x"), next = true))
    }

    @Test
    fun streamsEmpty() {
        assertTrue(RemoteStreams().isEmpty)
        assertTrue(RemoteStreams(mediaSourceId = "").isEmpty)
        assertTrue(!RemoteStreams(subtitleIndex = TrackIndex.DISABLED).isEmpty)
    }

    @Test
    fun playlistMatcherFindsSameEntriesInAnyOrder() {
        val playlist = UUID.randomUUID()
        val other = UUID.randomUUID()
        val candidates = mapOf(other to ids.take(4), playlist to ids.reversed())
        assertEquals(playlist, PlaylistMatcher.match(ids, candidates))
    }

    @Test
    fun playlistMatcherNeedsExactEntries() {
        val playlist = UUID.randomUUID()
        assertNull(PlaylistMatcher.match(ids, mapOf(playlist to ids.take(4) + UUID.randomUUID())))
        assertNull(PlaylistMatcher.match(ids.take(1), mapOf(playlist to ids.take(1))))
        assertNull(PlaylistMatcher.match(ids, emptyMap()))
    }
}
