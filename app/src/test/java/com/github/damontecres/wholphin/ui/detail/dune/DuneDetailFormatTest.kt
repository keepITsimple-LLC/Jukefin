// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.detail.dune

import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.VideoRangeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DuneDetailFormatTest {
    @Test
    fun `resolution label classes`() {
        assertEquals("4K", DuneDetailFormat.resolutionLabel(3840, 2160))
        assertEquals("4K", DuneDetailFormat.resolutionLabel(3840, 1600))
        assertEquals("4K", DuneDetailFormat.resolutionLabel(7680, 4320))
        assertEquals("FHD", DuneDetailFormat.resolutionLabel(1920, 1080))
        assertEquals("FHD", DuneDetailFormat.resolutionLabel(1920, 800))
        assertEquals("FHD", DuneDetailFormat.resolutionLabel(1440, 1080))
        assertEquals("FHD", DuneDetailFormat.resolutionLabel(1796, 1080))
        assertEquals("FHD", DuneDetailFormat.resolutionLabel(2560, 1440))
        assertEquals("HD", DuneDetailFormat.resolutionLabel(1280, 720))
        assertEquals("HD", DuneDetailFormat.resolutionLabel(1280, 688))
        assertEquals("HD", DuneDetailFormat.resolutionLabel(960, 720))
        assertEquals("SD", DuneDetailFormat.resolutionLabel(720, 574))
        assertEquals("SD", DuneDetailFormat.resolutionLabel(640, 480))
        assertEquals("SD", DuneDetailFormat.resolutionLabel(480, 360))
    }

    @Test
    fun `resolution label unknown`() {
        assertNull(DuneDetailFormat.resolutionLabel(null, 1080))
        assertNull(DuneDetailFormat.resolutionLabel(1920, null))
        assertNull(DuneDetailFormat.resolutionLabel(0, 0))
        assertNull(DuneDetailFormat.resolutionLabel(-1, 720))
    }

    @Test
    fun `codec and layout names`() {
        assertEquals("H.264", DuneDetailFormat.videoCodec("h264"))
        assertEquals("H.265", DuneDetailFormat.videoCodec("hevc"))
        assertEquals("AV1", DuneDetailFormat.videoCodec("av1"))
        assertNull(DuneDetailFormat.videoCodec(null))
        assertEquals("E-AC3", DuneDetailFormat.audioCodec("eac3"))
        assertEquals("AAC", DuneDetailFormat.audioCodec("aac"))
        assertEquals("5.1", DuneDetailFormat.audioLayout("5.1", 6))
        assertEquals("5.1", DuneDetailFormat.audioLayout("5.1(side)", 6))
        assertEquals("STEREO", DuneDetailFormat.audioLayout("stereo", 2))
        assertEquals("STEREO", DuneDetailFormat.audioLayout(null, 2))
        assertEquals("MONO", DuneDetailFormat.audioLayout(null, 1))
        assertEquals("7.1", DuneDetailFormat.audioLayout(null, 8))
        assertNull(DuneDetailFormat.audioLayout(null, null))
        assertEquals("EN", DuneDetailFormat.language("eng"))
        assertNull(DuneDetailFormat.language("und"))
        assertNull(DuneDetailFormat.language(null))
    }

    @Test
    fun `video range`() {
        assertEquals("SDR", DuneDetailFormat.videoRange(VideoRangeType.SDR, null))
        assertEquals("HDR10", DuneDetailFormat.videoRange(VideoRangeType.HDR10, null))
        assertEquals("DV", DuneDetailFormat.videoRange(VideoRangeType.DOVI_WITH_HDR10, null))
        assertEquals("DV", DuneDetailFormat.videoRange(VideoRangeType.HDR10, "DV Profile 8.1"))
        assertNull(DuneDetailFormat.videoRange(VideoRangeType.UNKNOWN, null))
        assertNull(DuneDetailFormat.videoRange(null, null))
    }

    @Test
    fun `media label`() {
        val video =
            stream(MediaStreamType.VIDEO).copy(
                width = 1920,
                height = 1080,
                codec = "h264",
                videoRangeType = VideoRangeType.SDR,
            )
        val audio = stream(MediaStreamType.AUDIO).copy(codec = "aac", language = "jpn", channels = 2)
        assertEquals("FHD  |  H.264  |  SDR  |  AAC  |  JP  |  STEREO", DuneDetailFormat.mediaLabel(video, audio))
        assertEquals("FHD  |  H.264  |  SDR", DuneDetailFormat.mediaLabel(video, null))
        assertNull(DuneDetailFormat.mediaLabel(null, null))
    }

    @Test
    fun `info line`() {
        assertEquals(
            "Directed by • Tim Burton  |  Runs • 1h 32m  |  Ends • 5:33 AM",
            DuneDetailFormat.infoLine(
                listOf(
                    "Directed by" to "Tim Burton",
                    "Runs" to "1h 32m",
                    "Ends" to "5:33 AM",
                ),
            ),
        )
        assertEquals(
            "Runs • 24m",
            DuneDetailFormat.infoLine(listOf("Directed by" to null, "Runs" to "24m", "Ends" to " ")),
        )
        assertNull(DuneDetailFormat.infoLine(listOf("Directed by" to null)))
        assertNull(DuneDetailFormat.infoLine(emptyList()))
    }

    @Test
    fun `genres names and episode marker`() {
        assertEquals("Comedy  •  Adventure  •  Family", DuneDetailFormat.genres(listOf("Comedy", "Adventure", "Family")))
        assertNull(DuneDetailFormat.genres(emptyList()))
        assertNull(DuneDetailFormat.genres(null))
        assertEquals("A, B", DuneDetailFormat.names(listOf("A", null, "B", "A", " ")))
        assertNull(DuneDetailFormat.names(listOf(null)))
        assertEquals("S1:E9", DuneDetailFormat.seasonEpisode(1, 9))
        assertNull(DuneDetailFormat.seasonEpisode(null, 9))
    }

    private fun stream(type: MediaStreamType) =
        MediaStream(
            type = type,
            isDefault = false,
            isForced = false,
            isHearingImpaired = false,
            isInterlaced = false,
            index = 0,
            isExternal = false,
            isTextSubtitleStream = false,
            supportsExternalStream = false,
        )
}
