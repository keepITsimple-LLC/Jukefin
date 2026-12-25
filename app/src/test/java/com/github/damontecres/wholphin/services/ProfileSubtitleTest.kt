// Jukefin: subtitle profile handling, 2026-12-22. See CHANGES.md.
package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.data.SeriesTrackChoiceDao
import com.github.damontecres.wholphin.data.model.ActivationFlag
import com.github.damontecres.wholphin.data.model.JellyfinUserPreferences
import com.github.damontecres.wholphin.data.model.SeriesTrackChoice
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.UserPreferences
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.SubtitlePlaybackMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileSubtitleTest {
    private val config = mockServerRepo("eng", SubtitlePlaybackMode.ALWAYS, "eng").currentUserDto!!
    private val prefs = UserPreferences(AppPreferences.getDefaultInstance(), JellyfinUserPreferences())

    @Test
    fun alwaysAfterSilentBumperUsesUpdatedServerProfile() = runBlocking {
        val server = mockServerRepo("eng", SubtitlePlaybackMode.NONE, null)
        coEvery { server.updateUserDto() } coAnswers { every { server.currentUserDto } returns config }
        val service = StreamChoiceService(server, mockk<SeriesTrackChoiceDao>())
        val source = mockk<MediaSourceInfo>()
        val sound = audio(1, "eng")
        every { source.mediaStreams } returns listOf(sound)
        val item = mockk<BaseItemDto>(relaxed = true)
        val bumper = service.chooseSubtitleStream(item, source, sound, null, emptyList(), prefs)
        assertEquals(null, bumper?.stream?.index)
        every { source.mediaStreams } returns listOf(sound, subtitle(0, "eng", external = true))
        val next = service.chooseSubtitleStream(item, source, sound, null, emptyList(), prefs)
        assertEquals(0, next?.stream?.index)
    }

    @Test
    fun doNotRememberIgnoresDisabledSeriesSelection() {
        val server = mockServerRepo("eng", SubtitlePlaybackMode.ALWAYS, "eng")
        every { server.currentUserDto } returns config.copy(configuration = config.configuration!!.copy(rememberSubtitleSelections = false))
        val choice = mockk<SeriesTrackChoice>()
        every { choice.activation } returns ActivationFlag.DISABLED
        every { choice.parentType } returns com.github.damontecres.wholphin.data.model.TrackChoiceParentType.SERIES
        val service = StreamChoiceService(server, mockk<SeriesTrackChoiceDao>())
        val result = service.chooseSubtitleStream("eng", listOf(subtitle(0, "eng", external = true)), null, listOf(choice), prefs)
        assertEquals(0, result.stream?.index)
    }
}
