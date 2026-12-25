// Jukefin, 2026-12-21. GPL-2.0. See CHANGES.md.
package com.github.damontecres.wholphin.ui.playback.overlay

internal fun timelineRatio(position: Long, duration: Long): Float =
    if (duration <= 0) 0f else (position.coerceIn(0L, duration).toDouble() / duration).toFloat()

// A player can report TIME_UNSET until it has parsed the stream. Do not turn it into a seek.
internal fun timelineStep(position: Long, duration: Long, delta: Long): Long? {
    if (duration <= 0) return null
    val current = position.coerceIn(0L, duration)
    return current + delta.coerceIn(-current, duration - current)
}

// Equality must mean the same input event, not the same playback timestamp.
internal class SeekRequest(val targetMs: Long)
