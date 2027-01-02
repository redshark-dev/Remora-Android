package io.github.redshark_dev.remora

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private const val HOLD_MS = 800L

/** Keeps fingers off fullscreen. */
class Lock {
    var on by mutableStateOf(false)

    /** Whether the way to unlock shows. */
    var shown by mutableStateOf(false)
}

/** Lies above everything, so nothing below it gets a touch. */
@Composable
fun Locked(lock: Lock) {
    var touches by remember { mutableIntStateOf(0) }
    var held by remember { mutableStateOf(false) }
    var filled by remember { mutableFloatStateOf(0f) }
    val haptics = LocalHapticFeedback.current
    BackHandler { touches++ }
    LaunchedEffect(touches, held) {
        lock.shown = true
        if (held) return@LaunchedEffect
        delay(3_000)
        lock.shown = false
    }
    LaunchedEffect(held) {
        if (!held) return@LaunchedEffect animate(filled, 0f) { value, _ -> filled = value }
        runDown(HOLD_MS, SystemClock.uptimeMillis() - (filled * HOLD_MS).toLong()) { filled = 1 - it }
        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        lock.on = false
    }
    val name = stringResource(R.string.locked)
    val unlock = stringResource(R.string.unlock)
    Box(
        Modifier
            .fillMaxSize()
            .clearAndSetSemantics {
                contentDescription = name
                onClick(unlock) {
                    lock.on = false
                    true
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    touches++
                }
            },
    ) {
        AnimatedVisibility(lock.shown, Modifier.align(Alignment.BottomCenter), fadeIn(blink), fadeOut(blink)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x4D000000))))
                    .safeDrawingPadding()
                    .padding(top = 24.dp, bottom = 24.dp + 8.dp),
                Arrangement.spacedBy(8.dp),
                Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(64.dp)
                        .pointerInput(Unit) {
                            detectTapGestures(onPress = {
                                held = true
                                tryAwaitRelease()
                                held = false
                            })
                        }
                        .drawBehind { ring(filled, dark, Color.White.copy(alpha = 0.25f)) },
                    Alignment.Center,
                ) { Image(painterResource(R.drawable.ic_lock), null) }
                BasicText(stringResource(R.string.hold_to_unlock), style = videoNoteStyle)
            }
        }
    }
}
