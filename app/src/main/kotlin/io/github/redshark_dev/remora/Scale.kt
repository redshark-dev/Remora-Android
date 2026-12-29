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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/** Moves below its mark and clicks into each of the [steps]. [at] is how far a finger has pulled it for the current value, [pull] how far it does for a step and [nearest] the way back. */
@Composable
fun Scale(
    at: Float,
    steps: IntRange,
    pull: (Int) -> Float,
    nearest: (Float) -> Int,
    labels: Map<Int, String>,
    name: String,
    value: String,
    colours: Colours,
    gap: Dp = 10.dp,
    drawn: (Float) -> Float = { it },
    choose: (Int) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val step = with(LocalDensity.current) { gap.toPx() }
    var pulled by remember { mutableFloatStateOf(at) }
    var held by remember { mutableStateOf(false) }
    val moving = remember { MutatorMutex() }
    fun move(to: Float) {
        val before = nearest(pulled)
        pulled = to.coerceIn(pull(steps.first), pull(steps.last))
        val now = nearest(pulled)
        if (now == before) return
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        choose(now)
    }
    LaunchedEffect(at) {
        if (!held) moving.mutate { animate(pulled, at, animationSpec = spring(stiffness = 400f)) { it, _ -> pulled = it } }
    }
    val texts = rememberTextMeasurer()
    val style = timeType.copy(colours.secondary)
    val measured = remember(texts, style, labels) { labels.mapValues { texts.measure(it.value, style) } }
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(68.dp)
            .semantics {
                contentDescription = name
                stateDescription = value
                progressBarRangeInfo = ProgressBarRangeInfo(nearest(at).toFloat(), steps.first.toFloat()..steps.last.toFloat(), steps.last - steps.first - 1)
                setProgress { choose(it.roundToInt().coerceIn(steps)); true }
            }
            .draggable(
                rememberDraggableState { move(pulled - it / step) },
                Orientation.Horizontal,
                onDragStarted = {
                    held = true
                    moving.mutate(MutatePriority.UserInput) {}
                },
                onDragStopped = {
                    val speed = -it / step
                    moving.mutate {
                        val end = nearest(pulled + speed * 0.2f).coerceIn(steps)
                        animate(pulled, pull(end), speed, spring(stiffness = 400f)) { to, _ -> move(to) }
                        choose(end)
                        held = false
                    }
                },
            )
            .drawBehind {
                val mark = drawn(pulled)
                val middle = 18.dp.toPx()
                for (it in steps) {
                    val away = drawn(pull(it)) - mark
                    val seen = (2.5f * (1 - 2 * abs(away * step) / size.width)).coerceIn(0f, 1f)
                    if (seen == 0f) continue
                    val x = center.x + away * step
                    val label = measured[it]
                    val half = (if (label == null) 6.dp else 12.dp).toPx()
                    drawLine(if (label == null) colours.secondary else colours.text, Offset(x, middle - half), Offset(x, middle + half), line.toPx(), StrokeCap.Round, alpha = 0.7f * seen)
                    // The number above says what stands below the mark.
                    if (label != null) drawText(label, topLeft = Offset(x - label.size.width / 2, 44.dp.toPx()), alpha = seen * (abs(away) / 2).coerceAtMost(1f))
                }
                drawLine(colours.text, Offset(center.x, middle - 16.dp.toPx()), Offset(center.x, middle + 16.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
            },
    )
}
