package io.github.redshark_dev.remora

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

val SPEEDS = 0.25f..3f

/** Steps from 0 to 1×. */
private const val STEPS = 20

/** How many steps a finger moves on while the scale stays at 1×. */
private const val HOLD = 3f

fun snapped(speed: Float) = (speed.coerceIn(SPEEDS) * STEPS).roundToInt() / STEPS.toFloat()

fun speedOf(stored: String?) = stored?.toFloatOrNull()?.takeIf { it in SPEEDS }?.let(::snapped) ?: 1f

fun speedName(speed: Float) = "%.2f".format(Locale.ROOT, speed).trimEnd('0').trimEnd('.') + "×"

fun timeLeft(position: Long, duration: Long, speed: Float) = ((duration - position).coerceAtLeast(0) / speed).toLong()

/** Which speed stands below the mark after a finger has [pulled] so many steps away from 1×. */
fun scaleAt(pulled: Float) = 1 + sign(pulled) * (abs(pulled) - HOLD / 2).coerceAtLeast(0f) / STEPS

/** The way back from [scaleAt]. */
fun pullTo(speed: Float) = if (speed == 1f) 0f else (speed - 1) * STEPS + sign(speed - 1) * HOLD / 2

/** Moves below its mark and clicks into each step. */
@Composable
fun SpeedScale(speed: Float, colours: Colours, choose: (Float) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val gap = with(LocalDensity.current) { 10.dp.toPx() }
    var pulled by remember { mutableFloatStateOf(pullTo(speed)) }
    val moving = remember { MutatorMutex() }
    fun move(to: Float) {
        val before = snapped(scaleAt(pulled))
        pulled = to.coerceIn(pullTo(SPEEDS.start), pullTo(SPEEDS.endInclusive))
        val now = snapped(scaleAt(pulled))
        if (now == before) return
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        choose(now)
    }
    LaunchedEffect(speed) {
        if (speed != snapped(scaleAt(pulled))) moving.mutate { animate(pulled, pullTo(speed), animationSpec = spring(stiffness = 400f)) { it, _ -> pulled = it } }
    }
    val texts = rememberTextMeasurer()
    val style = timeType.copy(colours.secondary)
    val labels = remember(texts, style) { (1..6).associate { it * STEPS / 2 to texts.measure(speedName(it / 2f).dropLast(1), style) } }
    val name = stringResource(R.string.speed)
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(68.dp)
            .semantics {
                contentDescription = name
                stateDescription = speedName(speed)
                progressBarRangeInfo = ProgressBarRangeInfo(speed, SPEEDS, ((SPEEDS.endInclusive - SPEEDS.start) * STEPS).roundToInt() - 1)
                setProgress { choose(snapped(it)); true }
            }
            .draggable(
                rememberDraggableState { move(pulled - it / gap) },
                Orientation.Horizontal,
                onDragStarted = { moving.mutate(MutatePriority.UserInput) {} },
                onDragStopped = {
                    val steps = -it / gap
                    moving.mutate { animate(pulled, pullTo(snapped(scaleAt(pulled + steps * 0.2f))), steps, spring(stiffness = 400f)) { to, _ -> move(to) } }
                },
            )
            .drawBehind {
                val at = scaleAt(pulled) * STEPS
                val middle = 18.dp.toPx()
                for (step in (SPEEDS.start * STEPS).roundToInt()..(SPEEDS.endInclusive * STEPS).roundToInt()) {
                    val away = (step - at) * gap
                    val seen = (2.5f * (1 - 2 * abs(away) / size.width)).coerceIn(0f, 1f)
                    if (seen == 0f) continue
                    val x = center.x + away
                    val label = labels[step]
                    val half = (if (label == null) 6.dp else 12.dp).toPx()
                    drawLine(if (label == null) colours.secondary else colours.text, Offset(x, middle - half), Offset(x, middle + half), line.toPx(), StrokeCap.Round, alpha = 0.7f * seen)
                    // The number above says what stands below the mark.
                    if (label != null) drawText(label, topLeft = Offset(x - label.size.width / 2, 44.dp.toPx()), alpha = seen * (abs(step - at) / 2).coerceAtMost(1f))
                }
                drawLine(colours.text, Offset(center.x, middle - 16.dp.toPx()), Offset(center.x, middle + 16.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
            },
    )
}
