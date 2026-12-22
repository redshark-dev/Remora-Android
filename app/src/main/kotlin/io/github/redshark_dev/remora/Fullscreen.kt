package io.github.redshark_dev.remora

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.OrientationEventListener
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

fun fit(window: Size, ratio: Float): Rect {
    val width = minOf(window.width, window.height * ratio)
    val size = Size(width, width / ratio)
    return Rect(Offset((window.width - size.width) / 2, (window.height - size.height) / 2), size)
}

/** `pull` in shares of the way, `velocity` in dp/s, both towards the other side. */
fun flips(pull: Float, velocity: Float) = velocity > FLICK || pull > 0.5f && velocity > -FLICK

fun Rect.scaled(by: Float) = Rect(center - Offset(width, height) * (by / 2), size * by)

private const val FLICK = 480

/** Where the picture lies: `turn` runs from the player (0) to fullscreen (1), `pull` is how far a finger dragged it, up to 1 where it touches the upper edge or down to -1 out of fullscreen. */
class Fullscreen(private val activity: Activity, private val scope: CoroutineScope) {
    var on by mutableStateOf(false)
        private set
    var moving by mutableStateOf(false)
        private set
    var turn by mutableFloatStateOf(0f)
        private set
    var pull by mutableFloatStateOf(0f)
        private set
    var still by mutableStateOf<ImageBitmap?>(null)
        private set
    var window by mutableStateOf(IntSize.Zero)
    var ratio = 16f / 9
    var surface: SurfaceView? = null
    private var side = 1
    private var held = 0

    private val sensor = object : OrientationEventListener(activity) {
        override fun onOrientationChanged(degrees: Int) {
            val now = when (degrees) {
                in 0..30, in 330..359 -> 0
                in 60..120 -> -1
                in 240..300 -> 1
                else -> return
            }
            if (now == held || moving) return
            held = now
            val free = Settings.System.getInt(activity.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
            if (!free || !turns) return
            if (on && now != 0) {
                side = now
                orient()
            } else if (on != (now != 0)) toggle()
        }
    }

    private val turns get() = ratio > 1 && !activity.isInMultiWindowMode && activity.resources.configuration.smallestScreenWidthDp < 600
    val degrees get() = 90f * side

    fun start() {
        activity.window.attributes = activity.window.attributes.apply {
            rotationAnimation = WindowManager.LayoutParams.ROTATION_ANIMATION_SEAMLESS
        }
        sensor.enable()
    }

    fun stop() {
        sensor.disable()
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity.window.insetsController?.show(WindowInsets.Type.systemBars())
    }

    fun orient() {
        if (activity.isInPictureInPictureMode) return
        activity.requestedOrientation = when {
            !turns -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            !on -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            side == 1 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        }
    }

    private suspend fun rotate(to: Boolean) {
        on = to
        orient()
        withTimeoutOrNull(1_500) { snapshotFlow { window.width > window.height }.first { it == to } }
        repeat(3) { withFrameNanos {} }
    }

    fun drag(by: Float) {
        if (!moving) pull = if (on) (pull - by).coerceIn(-1f, 0f) else (pull - by).coerceIn(0f, 1f)
    }

    fun release(velocity: Float, reach: Float) {
        if (moving) return
        val forward = (if (on) velocity else -velocity) / activity.resources.displayMetrics.density
        if (flips(abs(pull), forward)) toggle()
        else scope.launch { animate(pull, 0f, -velocity / reach, spring(stiffness = 400f)) { value, _ -> if (!moving) pull = value } }
    }

    fun toggle() {
        if (moving) return
        moving = true
        scope.launch {
            try {
                move(!on)
            } finally {
                still = null
                pull = 0f
                turn = if (on) 1f else 0f
                moving = false
            }
        }
    }

    private suspend fun move(to: Boolean) {
        val end = if (to) 1f else 0f
        val bars = activity.window.insetsController
        if (to) {
            side = if (held == 0) 1 else held
            bars?.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsets.Type.systemBars())
        }
        suspend fun spin() = animate(turn, end, animationSpec = tween(SPIN, easing = FastOutSlowInEasing)) { value, _ -> turn = value }
        if (turns) {
            still = copy()
            if (!to) rotate(false)
            if (still != null) spin()
            if (to) rotate(true)
        } else {
            on = to
            spin()
        }
        if (!to) bars?.show(WindowInsets.Type.systemBars())
    }

    private suspend fun copy(): ImageBitmap? {
        val view = surface?.takeIf { it.holder.surface.isValid && it.width > 0 } ?: return null
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        return suspendCancellableCoroutine { done ->
            PixelCopy.request(view, bitmap, { done.resume(if (it == PixelCopy.SUCCESS) bitmap.asImageBitmap() else null) }, Handler(Looper.getMainLooper()))
        }
    }

    fun picture(inline: Rect): Rect {
        val full = fit(Size(window.width.toFloat(), window.height.toFloat()), ratio)
        return when {
            !turns -> lerp(zoomed(inline), shrunk(full), turn)
            window.width > window.height -> shrunk(full)
            else -> zoomed(inline)
        }
    }

    fun zoomed(inline: Rect): Rect {
        val size = inline.size * (1 + inline.top / inline.height * pull.coerceAtLeast(0f))
        return Rect(Offset(inline.center.x - size.width / 2, inline.bottom - size.height), size)
    }

    fun shrunk(full: Rect) = full.scaled(1 + 0.2f * pull.coerceAtMost(0f))

    private companion object {
        const val SPIN = 320
    }
}
