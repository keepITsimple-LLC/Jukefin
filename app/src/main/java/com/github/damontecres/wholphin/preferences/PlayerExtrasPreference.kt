// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.preferences

import com.github.damontecres.wholphin.R

/**
 * Settings of the fork's player additions (stream "player")
 */
object PlayerExtrasPreference {
    /**
     * Force a new video decoder between queue items of different resolution or codec (ExoPlayer only).
     * Stored inverted in `keep_video_decoder_on_resolution_change` so that the proto default means on.
     */
    val ResetDecoderOnResolutionChange =
        AppSwitchPreference<AppPreferences>(
            title = R.string.player_reset_decoder,
            defaultValue = true,
            getter = { !it.playbackPreferences.keepVideoDecoderOnResolutionChange },
            setter = { prefs, value ->
                prefs.updatePlaybackPreferences { keepVideoDecoderOnResolutionChange = !value }
            },
            summary = R.string.player_reset_decoder_summary,
        )

    /**
     * Re-open the audio at the position that was heard when the audio track's clock breaks (ExoPlayer only).
     * Stored inverted in `keep_audio_output_on_clock_fault` so that the proto default means on.
     */
    val FixAudioSyncAfterSeek =
        AppSwitchPreference<AppPreferences>(
            title = R.string.player_fix_audio_sync,
            defaultValue = true,
            getter = { !it.playbackPreferences.keepAudioOutputOnClockFault },
            setter = { prefs, value ->
                prefs.updatePlaybackPreferences { keepAudioOutputOnClockFault = !value }
            },
            summary = R.string.player_fix_audio_sync_summary,
        )
}
