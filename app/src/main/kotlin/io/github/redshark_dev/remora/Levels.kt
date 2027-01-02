package io.github.redshark_dev.remora

import android.app.Activity
import android.media.AudioManager
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** `x` is the share of the width. */
fun sideAt(x: Float, left: Side, right: Side) = if (x < 0.25f) left else if (x > 0.75f) right else Side.Off

/** What a finger at a side of fullscreen changes, from 0 to 1. */
class Levels(private val activity: Activity) {
    var side by mutableStateOf(Side.Off)
        private set
    var on by mutableStateOf(false)
        private set
    var level by mutableFloatStateOf(0f)
        private set

    /** 0 leaves it to the phone. */
    private var brightness by mutableFloatStateOf(0f)
    private val audio = activity.getSystemService(AudioManager::class.java)
    private val steps = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    private var step = 0

    /** The eye sees twice the light as far less than twice as bright. */
    val light get() = if (brightness == 0f) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else brightness * brightness

    fun grab(side: Side) {
        on = side != Side.Off
        if (!on) return
        this.side = side
        if (side == Side.Volume) {
            step = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            level = step.toFloat() / steps
        } else level = if (brightness > 0) brightness else sqrt(Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 0) / 255f).coerceAtMost(1f)
    }

    /** Whether that reached an end. */
    fun drag(by: Float): Boolean {
        val before = level
        level = (level + by).coerceIn(0f, 1f)
        if (side == Side.Brightness) brightness = level else louder()
        return level != before && (level == 0f || level == 1f)
    }

    private fun louder() {
        val wanted = (level * steps).roundToInt()
        if (wanted == step) return
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, wanted, 0)
        step = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        // Android asks before it gets too loud for the ears.
        if (step < wanted) level = step.toFloat() / steps
    }

    fun release() {
        on = false
    }

    fun reset() {
        brightness = 0f
    }
}

@Composable
fun BoxScope.LevelBar(levels: Levels) = TopNote(levels.on) {
    val auto by remember { derivedStateOf { levels.side == Side.Brightness && levels.level == 0f } }
    Image(painterResource(if (levels.side == Side.Volume) R.drawable.ic_volume else R.drawable.ic_brightness), null)
    Box(
        Modifier.size(200.dp, 24.dp).drawBehind {
            if (auto) return@drawBehind
            val stroke = 4.dp.toPx()
            val from = Offset(stroke / 2, center.y)
            val length = size.width - stroke
            drawLine(Color.White.copy(alpha = 0.3f), from, from + Offset(length, 0f), stroke, StrokeCap.Round)
            if (levels.level > 0) drawLine(Color.White, from, from + Offset(length * levels.level, 0f), stroke, StrokeCap.Round)
        },
        Alignment.CenterStart,
    ) { if (auto) BasicText(stringResource(R.string.auto), style = videoNoteStyle) }
}
