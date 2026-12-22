package io.github.redshark_dev.remora

import android.app.Activity
import android.content.pm.ActivityInfo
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
import androidx.core.graphics.createBitmap
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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

private const val FLICK = 480

/** Where the picture lies: `turn` runs from the player (0) to fullscreen (1), `pull` is how far a finger zoomed the player, up to 1 where it touches the upper edge, `drop` how far it moved fullscreen down, up to 1 at `room`. */
class Fullscreen(private val activity: Activity, private val scope: CoroutineScope) {
    var on by mutableStateOf(false)
        private set
    var moving by mutableStateOf(false)
        private set
    var turn by mutableFloatStateOf(0f)
        private set
    var pull by mutableFloatStateOf(0f)
        private set
    private var drop by mutableFloatStateOf(0f)
    var still by mutableStateOf<ImageBitmap?>(null)
        private set
    var window by mutableStateOf(IntSize.Zero)
    var ratio = 16f / 9
    var top = 0f
    var playing = false
    var surface: SurfaceView? = null
    private var side = 1
    private var held = 0
    private var touch: Job? = null
    private var ignored = false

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

    val turns get() = turns(ratio)
    private fun turns(ratio: Float) = ratio > 1 && !activity.isInMultiWindowMode && activity.resources.configuration.smallestScreenWidthDp < 600
    fun sideways(window: IntSize, ratio: Float) = turns(ratio) && window.width > window.height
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

    val room get() = window.height / 4f
    val shift get() = drop * turn * room

    /** A swipe from the upper edge of fullscreen belongs to the status bar. */
    fun grab(fromTop: Float) {
        ignored = moving || on && fromTop < EDGE * activity.resources.displayMetrics.density
        if (!ignored) touch?.cancel()
    }

    fun drag(by: Float) {
        if (ignored || moving) return
        if (on) drop = (drop + by).coerceIn(0f, 1f) else pull = (pull - by).coerceIn(0f, 1f)
    }

    fun release(velocity: Float, reach: Float) {
        if (ignored || moving) return
        val forward = (if (on) velocity else -velocity) / activity.resources.displayMetrics.density
        if (flips(if (on) drop else pull, forward)) return toggle()
        touch = scope.launch {
            if (on) animate(drop, 0f, velocity / reach, LET_GO) { value, _ -> drop = value }
            else animate(pull, 0f, -velocity / reach, LET_GO) { value, _ -> pull = value }
        }
    }

    fun toggle() {
        if (moving) return
        moving = true
        touch?.cancel()
        scope.launch {
            try {
                move(!on)
            } finally {
                still = null
                pull = 0f
                drop = 0f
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
            val live = scope.launch {
                while (playing) {
                    withFrameNanos {}
                    still = copy() ?: still
                }
            }
            if (still != null) spin()
            rotate(to)
            live.cancel()
        } else {
            on = to
            spin()
        }
        if (!to) bars?.show(WindowInsets.Type.systemBars())
    }

    private suspend fun copy(): ImageBitmap? {
        val view = surface?.takeIf { it.holder.surface.isValid && it.width > 0 } ?: return null
        val width = minOf(view.width, window.width, window.height)
        val bitmap = createBitmap(width, width * view.height / view.width)
        return suspendCancellableCoroutine { done ->
            PixelCopy.request(view, bitmap, { done.resume(if (it == PixelCopy.SUCCESS) bitmap.asImageBitmap() else null) }, Handler(Looper.getMainLooper()))
        }
    }

    fun picture(inline: Rect): Rect {
        val full = fit(Size(window.width.toFloat(), window.height.toFloat()), ratio)
        return when {
            !turns -> lerp(zoomed(inline), full, turn).translate(0f, shift)
            window.width > window.height -> full.translate(0f, shift)
            else -> zoomed(inline)
        }
    }

    fun zoomed(inline: Rect): Rect {
        val size = inline.size * (1 + inline.top / inline.height * pull)
        return Rect(Offset(inline.center.x - size.width / 2, inline.bottom - size.height), size)
    }

    private companion object {
        const val SPIN = 320
        const val EDGE = 48
        val LET_GO = spring(stiffness = 600f, visibilityThreshold = 0.005f)
    }
}
