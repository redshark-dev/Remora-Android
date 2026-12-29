package io.github.redshark_dev.remora

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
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

private val speedLabels = (1..6).associate { it * STEPS / 2 to speedName(it / 2f).dropLast(1) }

@Composable
fun SpeedScale(speed: Float, colours: Colours, choose: (Float) -> Unit) = Scale(
    pullTo(speed),
    (SPEEDS.start * STEPS).roundToInt()..(SPEEDS.endInclusive * STEPS).roundToInt(),
    { pullTo(it / STEPS.toFloat()) },
    { (snapped(scaleAt(it)) * STEPS).roundToInt() },
    speedLabels,
    stringResource(R.string.speed),
    speedName(speed),
    colours,
    drawn = { scaleAt(it) * STEPS },
) { choose(it / STEPS.toFloat()) }
