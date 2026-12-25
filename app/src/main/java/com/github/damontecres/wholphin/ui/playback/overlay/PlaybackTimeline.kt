// Jukefin, 2026-12-21. GPL-2.0. See CHANGES.md.
package com.github.damontecres.wholphin.ui.playback.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import com.github.damontecres.wholphin.ui.playback.ControllerViewState
import com.github.damontecres.wholphin.ui.playback.HOLD_TO_SEEK_REPEAT_START_COUNT
import com.github.damontecres.wholphin.ui.playback.calculateSeekAccelerationMultiplier
import com.github.damontecres.wholphin.ui.playback.isEnterKey
import com.github.damontecres.wholphin.ui.playback.isSkipBack
import com.github.damontecres.wholphin.ui.playback.isSkipForward
import kotlinx.coroutines.delay
import kotlin.time.Duration

@Composable
internal fun PlaybackTimeline(
    positionMs: Long,
    durationMs: Long,
    bufferedProgress: Float,
    onSeek: (Long) -> Unit,
    controllerViewState: ControllerViewState,
    interactionSource: MutableInteractionSource,
    enabled: Boolean,
    seekBack: Duration,
    seekForward: Duration,
    modifier: Modifier = Modifier,
) {
    val focused by interactionSource.collectIsFocusedAsState()
    val active = enabled && durationMs > 0L
    var request by remember(controllerViewState, durationMs, active) { mutableStateOf<SeekRequest?>(null) }
    val currentRequest = request
    val cursor = currentRequest?.targetMs ?: positionMs
    // SeekBarState coalesces requests for 750 ms. Keep repeated presses relative to the
    // preview until the player reports the new position, without pinning a failed seek.
    LaunchedEffect(currentRequest) {
        if (currentRequest != null) {
            delay(1250)
            if (request === currentRequest) request = null
        }
    }
    fun jump(to: Long) {
        request = SeekRequest(to)
        controllerViewState.pulseControls()
        onSeek(to)
    }
    val inset = modifier.padding(horizontal = 4.dp)
    val input = if (!active) {
        inset
    } else {
        inset
            .onPreviewKeyEvent { event ->
                val backward = isSkipBack(event)
                when {
                    isEnterKey(event) -> {
                        if (event.type == KeyEventType.KeyUp) controllerViewState.hideControls()
                        true
                    }
                    backward || isSkipForward(event) -> {
                        if (event.type == KeyEventType.KeyDown) {
                            val repeat = event.nativeKeyEvent.repeatCount
                            controllerViewState.pulseControls()
                            if (repeat == 0 || repeat >= HOLD_TO_SEEK_REPEAT_START_COUNT) {
                                val multiplier = calculateSeekAccelerationMultiplier(
                                    repeat - HOLD_TO_SEEK_REPEAT_START_COUNT,
                                    durationMs,
                                )
                                val step = if (backward) -seekBack else seekForward
                                val delta = (step * multiplier).inWholeMilliseconds
                                timelineStep(request?.targetMs ?: positionMs, durationMs, delta)?.let { jump(it) }
                            }
                        }
                        true
                    }
                    else -> false
                }
            }.semantics {
                setProgress { value ->
                    if (value.isFinite()) {
                        jump((value.coerceIn(0f, 1f).toDouble() * durationMs).toLong())
                        true
                    } else {
                        false
                    }
                }
            }.focusable(interactionSource = interactionSource)
    }
    TimelineTrack(
        progress = timelineRatio(cursor, durationMs),
        bufferedProgress = bufferedProgress,
        expanded = focused,
        modifier = input,
    )
}

@Composable
internal fun TimelineTrack(
    progress: Float,
    bufferedProgress: Float,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
) {
    val palette = MaterialTheme.colorScheme
    val played = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
    val loaded = if (bufferedProgress.isFinite()) bufferedProgress.coerceIn(played, 1f) else played
    val thickness = if (expanded) 12.dp else 6.dp
    Canvas(
        modifier.height(thickness).semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(played, 0f..1f)
        },
    ) {
        val start = Offset(0f, center.y)
        val end = Offset(size.width, center.y)
        val marker = Offset(played * size.width, center.y)
        drawLine(palette.onSurface.copy(alpha = .3f), start, end, size.height, StrokeCap.Round)
        if (loaded > 0f) {
            drawLine(palette.onSurface.copy(alpha = .63f), start, Offset(loaded * size.width, center.y), size.height, StrokeCap.Round)
        }
        if (played > 0f) drawLine(palette.border, start, marker, size.height, StrokeCap.Round)
        drawCircle(Color.White, (if (expanded) 13.dp else 7.dp).toPx(), marker)
    }
}
