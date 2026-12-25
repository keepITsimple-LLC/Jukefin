// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.detail.dune

import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.VideoRangeType

/**
 * Pure text formatting for the DUNE detail page and the DUNE resolution badge.
 *
 * Mappings follow DUNE (Sam42a/DUNE, GPL-2.0) `MediaLabelFormatter` in
 * ui/presentation/MyDetailsOverviewRowPresenter.kt and the merged info line of the same presenter.
 */
object DuneDetailFormat {
    /** Separator between the parts of the merged info line ("Directed by • X  |  Runs • Y") */
    const val INFO_SEPARATOR = "  |  "

    /** Separator between a label and its value in the merged info line */
    const val LABEL_SEPARATOR = " • "

    /** Separator between genres */
    const val GENRE_SEPARATOR = "  •  "

    /** Separator between the parts of the media label ("FHD  |  H.264  |  SDR") */
    const val MEDIA_SEPARATOR = "  |  "

    /**
     * Short resolution label for a video of [width] x [height] pixels: 4K, FHD, HD or SD.
     *
     * Returns null when the size is unknown (null or not positive), so no badge is shown.
     * Width is checked as well as height so letterboxed (1920 x 800) or pillarboxed (1440 x 1080)
     * videos get the label of their resolution class. 8K and QHD are folded into 4K and FHD.
     */
    fun resolutionLabel(
        width: Int?,
        height: Int?,
    ): String? {
        if (width == null || height == null || width <= 0 || height <= 0) return null
        return when {
            width >= 3800 || height >= 2000 -> "4K"
            width >= 1800 || height >= 1000 -> "FHD"
            width >= 1280 || height >= 720 -> "HD"
            else -> "SD"
        }
    }

    fun videoCodec(codec: String?): String? =
        when (val c = codec?.uppercase()) {
            null, "" -> null
            "H264", "AVC" -> "H.264"
            "HEVC", "H265" -> "H.265"
            else -> c
        }

    fun audioCodec(codec: String?): String? =
        when (val c = codec?.uppercase()) {
            null, "" -> null
            "EAC3" -> "E-AC3"
            "TRUEHD" -> "TRUEHD"
            else -> c
        }

    fun videoRange(
        rangeType: VideoRangeType?,
        doViTitle: String?,
    ): String? {
        if (!doViTitle.isNullOrBlank()) return "DV"
        return when (rangeType) {
            VideoRangeType.DOVI,
            VideoRangeType.DOVI_WITH_HDR10,
            VideoRangeType.DOVI_WITH_HLG,
            VideoRangeType.DOVI_WITH_SDR,
            -> "DV"

            VideoRangeType.HDR10 -> "HDR10"
            VideoRangeType.HDR10_PLUS -> "HDR10+"
            VideoRangeType.HLG -> "HLG"
            VideoRangeType.SDR -> "SDR"
            else -> null
        }
    }

    fun audioLayout(
        channelLayout: String?,
        channels: Int?,
    ): String? {
        if (!channelLayout.isNullOrBlank()) {
            return channelLayout.uppercase().replace("_", " ").replace("(SIDE)", "").trim()
        }
        return when (channels) {
            null, 0 -> null
            1 -> "MONO"
            2 -> "STEREO"
            6 -> "5.1"
            8 -> "7.1"
            else -> "${channels}CH"
        }
    }

    /** Two-letter upper-case language code ("eng" -> "EN"), or null */
    fun language(language: String?): String? =
        language
            ?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
            ?.take(2)
            ?.uppercase()

    /**
     * The bold media line of the DUNE detail page: "FHD  |  H.264  |  SDR  |  AAC  |  EN  |  5.1".
     * Empty parts are skipped; returns null if nothing is known.
     */
    fun mediaLabel(
        video: MediaStream?,
        audio: MediaStream?,
    ): String? {
        val parts =
            listOfNotNull(
                video?.let { resolutionLabel(it.width, it.height) },
                video?.let { videoCodec(it.codec) },
                video?.let { videoRange(it.videoRangeType, it.videoDoViTitle) },
                audio?.let { audioCodec(it.codec) },
                audio?.let { language(it.language) },
                audio?.let { audioLayout(it.channelLayout, it.channels) },
            )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(MEDIA_SEPARATOR)
    }

    /**
     * DUNE's merged info line: each non-blank pair as "label • value", joined with "  |  ".
     * Returns null if no pair has both a label and a value.
     */
    fun infoLine(parts: List<Pair<String?, String?>>): String? =
        parts
            .filter { !it.first.isNullOrBlank() && !it.second.isNullOrBlank() }
            .joinToString(INFO_SEPARATOR) { "${it.first}$LABEL_SEPARATOR${it.second}" }
            .takeIf { it.isNotEmpty() }

    /** Genres joined with DUNE's spaced bullet, or null when there are none */
    fun genres(genres: List<String>?): String? =
        genres
            ?.filter { it.isNotBlank() }
            ?.takeIf { it.isNotEmpty() }
            ?.joinToString(GENRE_SEPARATOR)

    /** Names of a person list joined with ", ", or null when empty */
    fun names(names: List<String?>?): String? =
        names
            ?.filterNotNull()
            ?.filter { it.isNotBlank() }
            ?.distinct()
            ?.takeIf { it.isNotEmpty() }
            ?.joinToString(", ")

    /**
     * Episode marker as DUNE shows it in the media line: "S1:E9". Null if either number is missing.
     */
    fun seasonEpisode(
        season: Int?,
        episode: Int?,
    ): String? = if (season != null && episode != null) "S$season:E$episode" else null
}
