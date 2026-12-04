package com.wanderwildwood.kirinuki.ui.article

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp

/**
 * Where in the episode a point on the bar stands for: [x] of [width] pixels, as a time in
 * [durationMs], rounded down to a whole second so the time shown while dragging moves in
 * seconds and not in every pixel.
 */
internal fun seekMsAt(
    x: Float,
    width: Float,
    durationMs: Long,
): Long {
    if (width <= 0f || durationMs <= 0L) return 0L
    val ms = (x.coerceIn(0f, width) / width * durationMs).toLong()
    return (ms / 1000L * 1000L).coerceIn(0L, durationMs)
}

/**
 * The episode's progress as a plain bar. A tap jumps there. A drag shows the place it would
 * jump to through [onDragAt] (the time line reads it) and jumps once the finger lifts, so the
 * sound is not chased along the whole drag.
 */
@Composable
fun EpisodeSeekBar(
    positionMs: Long,
    durationMs: Long,
    description: String,
    onDragAt: (Long?) -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragMs by remember { mutableStateOf<Long?>(null) }
    val duration by rememberUpdatedState(durationMs)
    val seek by rememberUpdatedState(onSeek)
    val dragAt by rememberUpdatedState(onDragAt)
    val color = MaterialTheme.colorScheme.onSurface
    val shown = dragMs ?: positionMs
    val fraction = if (durationMs > 0L) (shown.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    Canvas(
        modifier =
            modifier
                .fillMaxWidth()
                // A tall touch strip for a small drawn bar: a finger finds it easily.
                .height(32.dp)
                .semantics {
                    contentDescription = description
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    setProgress { target ->
                        seek((target.coerceIn(0f, 1f) * duration).toLong())
                        true
                    }
                }.pointerInput(Unit) {
                    // One gesture for both: the place follows the finger from the moment it
                    // touches, and the jump is to where it lifts. A tap is a drag that never moved.
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        var ms = seekMsAt(down.position.x, size.width.toFloat(), duration)
                        dragMs = ms
                        dragAt(ms)
                        var lifted = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                lifted = true
                                break
                            }
                            change.consume()
                            val now = seekMsAt(change.position.x, size.width.toFloat(), duration)
                            if (now != ms) {
                                ms = now
                                dragMs = ms
                                dragAt(ms)
                            }
                        }
                        if (lifted) seek(ms)
                        dragMs = null
                        dragAt(null)
                    }
                },
    ) {
        val barHeight = 10.dp.toPx()
        val top = (size.height - barHeight) / 2f
        val radius = CornerRadius(barHeight / 2f)
        val stroke = 1.5.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(stroke / 2f, top + stroke / 2f),
            size = Size(size.width - stroke, barHeight - stroke),
            cornerRadius = radius,
            style = Stroke(width = stroke),
        )
        if (fraction > 0f) {
            drawRoundRect(
                color = color,
                topLeft = Offset(0f, top),
                size = Size((size.width * fraction).coerceAtLeast(barHeight), barHeight),
                cornerRadius = radius,
            )
        }
    }
}
