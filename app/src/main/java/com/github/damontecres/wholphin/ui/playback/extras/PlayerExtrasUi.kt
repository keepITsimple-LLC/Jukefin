// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.playback.extras

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.ui.AppColors
import com.github.damontecres.wholphin.ui.playback.PlaybackDialogType
import com.github.damontecres.wholphin.ui.playback.overlay.BottomDialog
import com.github.damontecres.wholphin.ui.playback.overlay.BottomDialogItem
import kotlinx.coroutines.delay

/** How often the shown minutes left are refreshed */
private const val TICK_MS = 10_000L

/**
 * Minutes left on the sleep timer of [state], refreshed every few seconds while it runs, or null when it is off
 */
@Composable
private fun sleepMinutesLeft(
    session: PlayerExtrasSession,
    state: PlayerExtrasState,
): Int? {
    val endsAt = state.sleepEndsAtMs ?: return null
    val minutes by produceState(
        initialValue = PlayerExtrasLogic.minutesLeft(endsAt - session.now()),
        endsAt,
    ) {
        while (true) {
            value = PlayerExtrasLogic.minutesLeft(endsAt - session.now())
            delay(TICK_MS)
        }
    }
    return minutes
}

/**
 * The two entries added to the player's settings menu: "Stop after this item" and "Sleep timer"
 */
@Composable
fun playerExtrasSettingsItems(): List<BottomDialogItem<PlaybackDialogType>> {
    val session = PlayerExtrasHub.current.collectAsState().value ?: return emptyList()
    val state by session.state.collectAsState()
    val minutesLeft = sleepMinutesLeft(session, state)
    return listOf(
        BottomDialogItem(
            data = PlaybackDialogType.STOP_AFTER,
            headline = stringResource(R.string.player_stop_after),
            supporting = stringResource(if (state.stopAfterCurrent) R.string.player_extras_on else R.string.player_extras_off),
        ),
        BottomDialogItem(
            data = PlaybackDialogType.SLEEP_TIMER,
            headline = stringResource(R.string.player_sleep_timer),
            supporting =
                if (minutesLeft != null) {
                    stringResource(R.string.player_sleep_left, minutesLeft)
                } else {
                    stringResource(R.string.player_extras_off)
                },
        ),
    )
}

/**
 * Handles a choice of the settings menu that needs no dialog of its own.
 *
 * @return true if [type] was handled here
 */
fun handlePlayerExtrasChoice(type: PlaybackDialogType): Boolean =
    when (type) {
        PlaybackDialogType.STOP_AFTER -> {
            PlayerExtrasHub.current.value?.toggleStopAfter()
            true
        }

        else -> {
            false
        }
    }

/**
 * The dialog for [type] when it is one of the player extras
 */
@Composable
fun PlayerExtrasDialog(
    type: PlaybackDialogType,
    onDismissRequest: () -> Unit,
    gravity: Int,
) {
    if (type != PlaybackDialogType.SLEEP_TIMER) {
        // "Stop after" toggles from the settings menu and has no dialog
        LaunchedEffect(Unit) { onDismissRequest.invoke() }
        return
    }
    val session = PlayerExtrasHub.current.collectAsState().value
    if (session == null) {
        LaunchedEffect(Unit) { onDismissRequest.invoke() }
        return
    }
    val state by session.state.collectAsState()
    val choices =
        PlayerExtrasLogic.SLEEP_CHOICES_MINUTES.map { minutes ->
            BottomDialogItem(
                data = minutes,
                headline =
                    if (minutes == 0) {
                        stringResource(R.string.player_extras_off)
                    } else {
                        stringResource(R.string.player_sleep_minutes, minutes)
                    },
                supporting = null,
            )
        }
    val selected = if (state.sleepTimerActive) state.sleepMinutes else 0
    BottomDialog(
        choices = choices,
        currentChoice = choices.firstOrNull { it.data == selected },
        onDismissRequest = onDismissRequest,
        onSelectChoice = { _, choice -> session.setSleepTimer(choice.data) },
        gravity = gravity,
    )
}

/**
 * Small label over the video while "Stop after this item" or the sleep timer is armed
 */
@Composable
fun PlayerExtrasIndicator(modifier: Modifier = Modifier) {
    val session = PlayerExtrasHub.current.collectAsState().value ?: return
    val state by session.state.collectAsState()
    if (!state.anyActive) return
    val minutesLeft = sleepMinutesLeft(session, state)
    val text =
        listOfNotNull(
            if (state.stopAfterCurrent) stringResource(R.string.player_indicator_stop_after) else null,
            minutesLeft?.let { stringResource(R.string.player_indicator_sleep, it) },
        ).joinToString("  ·  ")
    Box(
        modifier =
            modifier
                .background(AppColors.TransparentBlack50, shape = RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
        )
    }
}
