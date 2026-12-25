// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services

import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.ui.playback.extras.AudioClockFault
import com.github.damontecres.wholphin.ui.playback.extras.PlayerExtrasHub
import com.github.damontecres.wholphin.ui.playback.extras.PlayerExtrasLogic
import timber.log.Timber
import androidx.media3.common.util.Log as Media3Log

/**
 * Intent to arm "Stop after this item" or set the sleep timer of the playback that is running, without menus
 * (fork addition, stream "player"). See Intents.md.
 */
@OptIn(UnstableApi::class)
object PlayerExtrasIntents {
    const val ACTION = "llc.keepitsimple.jukefin.PLAYER_EXTRAS"
    const val SHORT_ACTION = "player"

    /** true, false or toggle */
    const val STOP_AFTER = "stopAfter"

    /** Minutes, 0 = off */
    const val SLEEP_MINUTES = "sleepMinutes"

    /** Debug builds only: writes the audio clock fault of a Sony TV into Media3's log, to test the recovery */
    const val SIMULATE_AUDIO_FAULT = "simulateAudioFault"

    /**
     * Applies the intent if it is a player extras intent.
     *
     * @return [IntentResult.NoOp] if it was one (the app keeps showing what it shows), or null for other intents
     */
    fun handle(intent: Intent): IntentResult? {
        com.github.damontecres.wholphin.services.recipes.RecipeDebugIntents.handle(intent)?.let { return it } // round 3 engine, debug builds only
        val action = intent.action ?: intent.data?.host
        if (action != ACTION && action != SHORT_ACTION) return null
        val session = PlayerExtrasHub.current.value
        if (session == null) {
            Timber.w("Player extras intent ignored: nothing is playing")
            return IntentResult.NoOp
        }
        intent.param(STOP_AFTER)?.let { value ->
            val armed = PlayerExtrasLogic.parseStopAfter(value, session.stopAfterArmed)
            if (armed != null) {
                session.setStopAfter(armed)
            } else {
                Timber.w("Player extras intent: invalid %s=%s", STOP_AFTER, value)
            }
        }
        intent.param(SLEEP_MINUTES)?.let { value ->
            val minutes = PlayerExtrasLogic.parseSleepMinutes(value)
            if (minutes != null) {
                session.setSleepTimer(minutes)
            } else {
                Timber.w("Player extras intent: invalid %s=%s", SLEEP_MINUTES, value)
            }
        }
        if (BuildConfig.DEBUG && intent.param(SIMULATE_AUDIO_FAULT) != null) {
            Timber.i("Player extras intent: simulating an audio clock fault")
            Media3Log.w(AudioClockFault.TAG, AudioClockFault.PREFIX + "433408, 19876301609, 19876301371, 89487516165, 748032")
        }
        return IntentResult.NoOp
    }

    /** A string, boolean, int or long extra, or a URI query parameter, as a string */
    @Suppress("DEPRECATION")
    private fun Intent.param(key: String): String? = extras?.get(key)?.toString() ?: data?.getQueryParameter(key)
}
