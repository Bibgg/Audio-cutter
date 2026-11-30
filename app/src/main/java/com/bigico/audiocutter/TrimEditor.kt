package com.bigico.audiocutter

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max

private val Blue = Color(0xFF14A3FF)
private val Orange = Color(0xFFFF8A34)
private val WaveBackground = Color(0xFF12283A)
private val Chip = Color(0xFF24242C)
private val ChipActive = Color(0xFF14304A)
private val Dim = Color(0xFF9A9AA2)

private const val MIN_SELECTION_MS = 100L
private const val STEP_MS = 100L
private const val MIN_VISIBLE_MS = 2_000L

/** Selection, playhead and zoom window of the editor. All times are in milliseconds. */
class TrimState(val durationMs: Long) {
    var startMs by mutableStateOf(0L)
        private set
    var endMs by mutableStateOf(durationMs)
        private set
    var playheadMs by mutableStateOf(0L)
    var removeMiddle by mutableStateOf(false)
    var zoom by mutableStateOf(1f)
        private set
    var viewStartMs by mutableStateOf(0L)
        private set

    val visibleMs: Long get() = (durationMs / zoom).toLong().coerceAtLeast(1L)
    private val maxZoom: Float get() = max(1f, durationMs.toFloat() / MIN_VISIBLE_MS)

    /** Parts of the source file that will end up in the exported file. */
    val keptRanges: List<LongRange>
        get() = if (removeMiddle) {
            listOf(0L until startMs, endMs until durationMs).filter { !it.isEmpty() }
        } else {
            listOf(startMs until endMs)
        }

    val resultMs: Long get() = if (removeMiddle) durationMs - (endMs - startMs) else endMs - startMs

    fun moveStart(ms: Long) {
        startMs = ms.coerceIn(0L, (endMs - MIN_SELECTION_MS).coerceAtLeast(0L))
        playheadMs = startMs
    }

    fun moveEnd(ms: Long) {
        endMs = ms.coerceIn((startMs + MIN_SELECTION_MS).coerceAtMost(durationMs), durationMs)
        playheadMs = endMs
    }

    fun zoomBy(factor: Float) {
        val center = if (playheadMs in viewStartMs..viewStartMs + visibleMs) playheadMs
        else viewStartMs + visibleMs / 2
        zoom = (zoom * factor).coerceIn(1f, maxZoom)
        scrollTo(center - visibleMs / 2)
    }

    fun scrollTo(ms: Long) {
        viewStartMs = ms.coerceIn(0L, (durationMs - visibleMs).coerceAtLeast(0L))
    }

    /** Keeps the playhead on screen while zoomed audio is playing. */
    fun follow() {
        if (playheadMs < viewStartMs || playheadMs > viewStartMs + visibleMs) scrollTo(playheadMs)
    }
}

fun formatTime(ms: Long): String {
    val tenths = ms / 100
    return "%d:%02d.%d".format(java.util.Locale.US, tenths / 600, tenths / 10 % 60, tenths % 10)
}

@Composable
fun TrimEditor(
    state: TrimState,
    peaks: List<Float>,
    playing: Boolean,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onScrubStart: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            TimeStepper(state.startMs) { delta -> state.moveStart(state.startMs + delta); onSeek(state.playheadMs) }
            Text("Total ${formatTime(state.resultMs)}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            TimeStepper(state.endMs) { delta -> state.moveEnd(state.endMs + delta); onSeek(state.playheadMs) }
        }

        Waveform(state, peaks, onSeek, onScrubStart)

        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeChip("Trim", !state.removeMiddle) { state.removeMiddle = false }
                ModeChip("Trim Middle", state.removeMiddle) { state.removeMiddle = true }
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(Chip)) {
                ZoomButton(Icons.Default.ZoomOut, "Zoom out") { state.zoomBy(0.5f) }
                ZoomButton(Icons.Default.ZoomIn, "Zoom in") { state.zoomBy(2f) }
            }
        }

        Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            RoundButton(Icons.Default.SkipPrevious, "Go to start marker", 52, ChipActive) {
                state.playheadMs = state.startMs
                state.follow()
                onSeek(state.playheadMs)
            }
            RoundButton(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", 64, Blue, onPlayPause)
            RoundButton(Icons.Default.SkipNext, "Go near end marker", 52, ChipActive) {
                // Jump to 3 seconds before the end marker so the cut point can be heard.
                state.playheadMs = (state.endMs - 3_000L).coerceAtLeast(state.startMs)
                state.follow()
                onSeek(state.playheadMs)
            }
        }
    }
}

@Composable
private fun TimeStepper(valueMs: Long, onStep: (Long) -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Chip),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HoldButton(Icons.Default.Remove, "Minus 0.1 second") { onStep(-STEP_MS) }
        Text(formatTime(valueMs), color = Dim, fontSize = 12.sp, maxLines = 1)
        HoldButton(Icons.Default.Add, "Plus 0.1 second") { onStep(STEP_MS) }
    }
}

/** One step on tap, repeating steps while held. */
@Composable
private fun HoldButton(icon: ImageVector, label: String, onStep: () -> Unit) {
    val step by rememberUpdatedState(onStep)
    Box(
        Modifier.size(width = 26.dp, height = 34.dp).pointerInput(Unit) {
            coroutineScope {
                detectTapGestures(onPress = {
                    var repeated = false
                    val job = launch {
                        delay(400)
                        repeated = true
                        while (true) { step(); delay(70) }
                    }
                    val released = tryAwaitRelease()
                    job.cancel()
                    if (released && !repeated) step()
                })
            }
        },
        contentAlignment = Alignment.Center
    ) { Icon(icon, label, modifier = Modifier.size(16.dp)) }
}

@Composable
private fun ModeChip(text: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (active) ChipActive else Chip)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp)
    ) { Text(text, color = if (active) Color.White else Dim, fontSize = 12.sp) }
}

@Composable
private fun ZoomButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(38.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, sizeDp: Int, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(sizeDp.dp).clip(CircleShape).background(color).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, label, tint = Color.White, modifier = Modifier.size((sizeDp / 2).dp)) }
}

private enum class DragTarget { START, END, PLAYHEAD, SCROLL }

@Composable
private fun Waveform(
    state: TrimState,
    peaks: List<Float>,
    onSeek: (Long) -> Unit,
    onScrubStart: () -> Unit
) {
    val seek by rememberUpdatedState(onSeek)
    val scrubStart by rememberUpdatedState(onScrubStart)
    Canvas(
        Modifier.fillMaxWidth().height(260.dp).clipToBounds().pointerInput(state) {
            val inset = 14.dp.toPx()
            val grab = 28.dp.toPx()
            fun width() = (size.width - inset * 2).coerceAtLeast(1f)
            fun xOf(ms: Long) = inset + (ms - state.viewStartMs).toFloat() / state.visibleMs * width()
            fun msOf(x: Float) = (state.viewStartMs + ((x - inset) / width() * state.visibleMs).toLong())
                .coerceIn(0L, state.durationMs)

            awaitEachGesture {
                val down = awaitFirstDown()
                val x = down.position.x
                val toStart = abs(x - xOf(state.startMs))
                val toEnd = abs(x - xOf(state.endMs))
                val target = when {
                    down.position.y > size.height - 34.dp.toPx() &&
                        abs(x - xOf(state.playheadMs)) < grab -> DragTarget.PLAYHEAD
                    toStart < grab && toStart <= toEnd -> DragTarget.START
                    toEnd < grab -> DragTarget.END
                    else -> DragTarget.SCROLL
                }
                val originView = state.viewStartMs
                // Offset between finger and marker, so a marker does not jump when grabbed.
                val offset = when (target) {
                    DragTarget.START -> xOf(state.startMs) - x
                    DragTarget.END -> xOf(state.endMs) - x
                    DragTarget.PLAYHEAD -> xOf(state.playheadMs) - x
                    DragTarget.SCROLL -> 0f
                }
                fun move(px: Float) {
                    when (target) {
                        DragTarget.START -> state.moveStart(msOf(px + offset))
                        DragTarget.END -> state.moveEnd(msOf(px + offset))
                        DragTarget.PLAYHEAD -> state.playheadMs = msOf(px + offset)
                        DragTarget.SCROLL ->
                            state.scrollTo(originView - ((px - x) / width() * state.visibleMs).toLong())
                    }
                }

                // Vertical swipes are left to the page so it can still scroll.
                val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                if (drag != null) {
                    if (target != DragTarget.SCROLL) scrubStart()
                    move(drag.position.x)
                    horizontalDrag(drag.id) { change ->
                        move(change.position.x)
                        if (change.positionChange().x != 0f) change.consume()
                    }
                    if (target != DragTarget.SCROLL) seek(state.playheadMs)
                } else {
                    val last = currentEvent.changes.firstOrNull { it.id == down.id }
                    if (last != null && !last.pressed && !last.isConsumed) {
                        state.playheadMs = msOf(last.position.x)
                        seek(state.playheadMs)
                    }
                }
            }
        }
    ) {
        val inset = 14.dp.toPx()
        val width = (size.width - inset * 2).coerceAtLeast(1f)
        val view = state.viewStartMs
        val visible = state.visibleMs
        fun xOf(ms: Long) = inset + (ms - view).toFloat() / visible * width

        val top = 28.dp.toPx()
        val bottom = size.height - 34.dp.toPx()
        val mid = (top + bottom) / 2f
        drawRect(WaveBackground, Offset(0f, top), Size(size.width, bottom - top))

        // Time ruler: a labelled major step that suits the current zoom, with 5 minor ticks each.
        val steps = longArrayOf(500, 1_000, 2_000, 5_000, 10_000, 15_000, 30_000, 60_000, 120_000,
            300_000, 600_000, 1_200_000, 1_800_000, 3_600_000)
        val major = steps.firstOrNull { visible / it <= 4 } ?: steps.last()
        val minor = major / 5
        val paint = android.graphics.Paint().apply {
            isAntiAlias = true
            color = Dim.toArgb()
            textSize = 11.sp.toPx()
            textAlign = android.graphics.Paint.Align.CENTER
        }
        var tick = view / minor * minor
        while (tick <= view + visible) {
            val x = xOf(tick)
            val isMajor = tick % major == 0L
            drawLine(Dim.copy(alpha = 0.5f), Offset(x, top), Offset(x, top + (if (isMajor) 14 else 8).dp.toPx()), 1.dp.toPx())
            if (isMajor) {
                val label = if (major < 1_000) formatTime(tick)
                else "%02d:%02d".format(java.util.Locale.US, tick / 60_000, tick / 1_000 % 60)
                drawContext.canvas.nativeCanvas.drawText(label, x.coerceAtLeast(paint.measureText(label) / 2), 18.dp.toPx(), paint)
            }
            tick += minor
        }

        // One vertical line per screen column, using the loudest peak that falls into it.
        if (peaks.isNotEmpty()) {
            val column = 1.5.dp.toPx()
            val maxHalf = (bottom - top) * 0.40f
            var x = 0f
            while (x < size.width) {
                val from = view + ((x - inset) / width * visible).toLong()
                val to = view + ((x + column - inset) / width * visible).toLong()
                if (to > 0 && from < state.durationMs) {
                    val first = (from.coerceAtLeast(0L) * peaks.size / state.durationMs).toInt().coerceIn(0, peaks.lastIndex)
                    val last = (to * peaks.size / state.durationMs).toInt().coerceIn(first, peaks.lastIndex)
                    var peak = 0f
                    for (i in first..last) peak = max(peak, peaks[i])
                    val time = (from + to) / 2
                    val selected = time >= state.startMs && time <= state.endMs
                    val kept = selected != state.removeMiddle
                    drawLine(
                        if (kept) Blue else Color(0xFF4A5A68),
                        Offset(x, mid - peak * maxHalf), Offset(x, mid + peak * maxHalf), column * 0.7f
                    )
                }
                x += column
            }
        }

        // Start and end markers with round handles.
        val radius = 13.dp.toPx()
        listOf(state.startMs to -1f, state.endMs to 1f).forEach { (ms, direction) ->
            val x = xOf(ms)
            drawLine(Blue, Offset(x, top), Offset(x, bottom), 2.dp.toPx())
            drawCircle(Blue, radius, Offset(x, mid))
            val tip = x + direction * 4.dp.toPx()
            val back = x - direction * 2.dp.toPx()
            val half = 5.dp.toPx()
            drawLine(Color.White, Offset(back, mid - half), Offset(tip, mid), 2.dp.toPx(), StrokeCap.Round)
            drawLine(Color.White, Offset(tip, mid), Offset(back, mid + half), 2.dp.toPx(), StrokeCap.Round)
        }

        // Playhead with the orange drop below the waveform.
        val head = xOf(state.playheadMs)
        drawLine(Orange, Offset(head, top), Offset(head, bottom), 1.dp.toPx())
        val dropRadius = 9.dp.toPx()
        val dropCenter = bottom + 20.dp.toPx()
        val drop = Path().apply {
            moveTo(head, bottom)
            lineTo(head - dropRadius * 0.85f, dropCenter - dropRadius * 0.5f)
            lineTo(head + dropRadius * 0.85f, dropCenter - dropRadius * 0.5f)
            close()
        }
        drawPath(drop, Orange)
        drawCircle(Orange, dropRadius, Offset(head, dropCenter))
    }
}
