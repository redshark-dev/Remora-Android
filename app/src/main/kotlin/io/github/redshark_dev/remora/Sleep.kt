package io.github.redshark_dev.remora

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt

/** When playing stops by itself. */
sealed interface Sleep {
    data object EndOfVideo : Sleep

    /** [time] is one of [SystemClock.elapsedRealtime]. */
    class At(val time: Long) : Sleep {
        val left get() = time - SystemClock.elapsedRealtime()
        var minutes by mutableIntStateOf(minutes(left))
    }
}

const val MINUTE_MS = 60_000L
const val STEP_MIN = 5
private const val FADE_MS = 10_000L

/** From the end of the video over off to 2 h. */
val SLEEPS = -1..24

/** The end of the video stands apart from the times, as far as 2 labels are. */
fun pullToSleep(step: Int) = if (step < 0) -3f else step.toFloat()

fun sleepAt(pulled: Float) = if (pulled < pullToSleep(-1) / 2) -1 else pulled.roundToInt().coerceIn(0, SLEEPS.last)

fun sleepOf(step: Int) = when {
    step < 0 -> Sleep.EndOfVideo
    step == 0 -> null
    else -> Sleep.At(SystemClock.elapsedRealtime() + step * STEP_MIN * MINUTE_MS)
}

fun pullOf(sleep: Sleep?) = when (sleep) {
    null -> 0f
    Sleep.EndOfVideo -> pullToSleep(-1)
    is Sleep.At -> sleep.minutes / STEP_MIN.toFloat()
}

/** A minute that has begun counts. */
fun minutes(left: Long) = ((left.coerceAtLeast(0) + MINUTE_MS - 1) / MINUTE_MS).toInt()

/** How loud it is when only this much is [left]. */
fun loudness(left: Long) = (left / FADE_MS.toFloat()).coerceIn(0f, 1f)
