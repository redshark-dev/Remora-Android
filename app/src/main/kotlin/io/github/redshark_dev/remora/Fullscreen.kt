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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.core.graphics.blue
import androidx.core.graphics.createBitmap
import androidx.core.graphics.green
import androidx.core.graphics.red
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** `bars` is the share of the picture that is black at the top and again at the bottom; it may leave the window. */
fun fit(window: Size, ratio: Float, bars: Float = 0f): Rect {
    val width = minOf(window.width, window.height * ratio / (1 - 2 * bars))
    val size = Size(width, width / ratio)
    return Rect(Offset((window.width - size.width) / 2, (window.height - size.height) / 2), size)
}

fun Activity.hideBars() = window.insetsController?.run {
    systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    hide(WindowInsets.Type.systemBars())
}

fun Activity.showBars() = window.insetsController?.show(WindowInsets.Type.systemBars())

/** Black rows at the top and again at the bottom, null when the picture is too dark to tell. `rows` holds the brightest value of each row, 0 to 255. */
fun blackBars(rows: List<Int>): Int? {
    val top = rows.indexOfFirst { it > BLACK }
    val bottom = rows.lastIndex - rows.indexOfLast { it > BLACK }
    return minOf(top, bottom).takeIf { top >= 0 && maxOf(top, bottom) <= rows.size * WIDEST_BAR }
}

/** Shows more of the picture at once, but cuts more off only when the last 3 looks agree, as a dark scene has black edges too. */
fun cut(now: Int, seen: List<Int?>): Int {
    val last = seen.lastOrNull() ?: return now
    val recent = seen.takeLast(3).filterNotNull()
    return if (last < now || recent.size == 3 && recent.max() - recent.min() <= 1) recent.min() else now
}

private const val BLACK = 24
private const val WIDEST_BAR = 0.18f

/** `pull` in shares of the way, `velocity` in dp/s, both towards the other side. */
fun flips(pull: Float, velocity: Float) = velocity > FLICK || pull > 0.5f && velocity > -FLICK

private const val FLICK = 480

/** How the phone is held: upright is 0, on its sides 1 and -1. */
class Posture {
    var side = 0
        private set
    private var sensed = 0

    fun sense(degrees: Int) {
        sensed = when (degrees) {
            in 0..30, in 330..359 -> 0
            in 60..120 -> -1
            in 240..300 -> 1
            else -> return
        }
    }

    /** The new side, once. A turn while the picture is `moving` waits for the next call. */
    fun turned(moving: Boolean) = sensed.takeIf { !moving && it != side }?.also { side = it }
}

/** Where the picture lies: `turn` runs from the player (0) to fullscreen (1), `pull` is how far a finger zoomed the player, up to 1 where it touches the upper edge, `drop` how far it moved fullscreen down, up to 1 at `room`. */
class Fullscreen(private val activity: Activity, private val scope: CoroutineScope, private val mini: Mini) {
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
    val bars = Animatable(0f)
    val levels = Levels(activity)
    val zoom = Zoom(scope)
    val glow = Glow()

    /** Whether somebody sees the glow. */
    var glows = { false }
    var window by mutableStateOf(IntSize.Zero)
    var ratio = 16f / 9
    var top = 0f
    var playing = false
    var surface: SurfaceView? = null
    private var side by mutableIntStateOf(1)
    private val posture = Posture()
    private var touch: Job? = null
    private var ignored = false

    private val sensor = object : OrientationEventListener(activity) {
        override fun onOrientationChanged(degrees: Int) {
            posture.sense(degrees)
            follow()
        }
    }

    private fun follow() {
        val now = posture.turned(moving) ?: return
        val free = Settings.System.getInt(activity.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
        if (!free || !turns || !mini.large || mini.lock.on && now == 0) return
        if (on && now != 0) {
            side = now
            orient()
        } else if (on != (now != 0)) toggle()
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
        activity.showBars()
    }

    fun orient(small: Boolean = false) {
        if (activity.isInPictureInPictureMode) return
        activity.requestedOrientation = when {
            !turns || small -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            !on -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            side == 1 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        }
    }

    /** The window lies on its side already, so nothing has to turn. */
    fun enter() {
        begin()
        on = true
        turn = 1f
    }

    /** A link can make the player small without a way back through the large one. */
    fun leave() {
        mini.lock.on = false
        on = false
        turn = 0f
        if (zoom.free) zoom.reset()
        activity.showBars()
    }

    private fun begin() {
        side = if (posture.side == 0) 1 else posture.side
        levels.reset()
        activity.hideBars()
    }

    /** The brightness of a window counts for the whole phone, even beside another app. */
    suspend fun light(small: Boolean) {
        fun set(light: Float) {
            activity.window.attributes = activity.window.attributes.apply { screenBrightness = light }
        }
        try {
            snapshotFlow { if (on && !small) levels.light else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }.collect(::set)
        } finally {
            set(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        }
    }

    private suspend fun rotate(to: Boolean) {
        on = to
        orient()
        withTimeoutOrNull(1_500) { snapshotFlow { window.width > window.height }.first { it == to } }
        repeat(3) { withFrameNanos {} }
    }

    /** Trailers often carry black bars inside a 16:9 video. The glow takes its colours from the same look. */
    suspend fun watch() {
        val seen = mutableListOf<Int?>()
        var cut = (bars.value * LOOK_ROWS).roundToInt()
        val pixels = IntArray(LOOK_COLUMNS * LOOK_ROWS)
        while (true) {
            val glows = glows()
            val look = if ((ratio > 1 || glows) && !moving && mini.large) copy(LOOK_COLUMNS, LOOK_ROWS) else null
            look?.getPixels(pixels, 0, LOOK_COLUMNS, 0, 0, LOOK_COLUMNS, LOOK_ROWS)
            if (look != null && ratio > 1) {
                seen += blackBars(List(LOOK_ROWS) { row ->
                    (0 until LOOK_COLUMNS).maxOf { pixels[row * LOOK_COLUMNS + it].let { maxOf(it.red, it.green, it.blue) } }
                })
                cut = cut(cut, seen)
                val to = cut.toFloat() / LOOK_ROWS
                if (on) bars.animateTo(to) else bars.snapTo(to)
            }
            if (look != null && glows) glow.fade(fields(pixels, LOOK_COLUMNS)) else delay(1_000)
        }
    }

    val room get() = window.height / 4f
    val shift get() = drop * turn * room

    /** A swipe from the upper edge of fullscreen belongs to the status bar. */
    fun grab(fromTop: Float, side: Side) {
        ignored = moving || on && fromTop < EDGE * activity.resources.displayMetrics.density
        if (ignored) return
        levels.grab(if (on) side else Side.Off)
        if (!levels.on) touch?.cancel()
    }

    /** `atEnd` once brightness or volume cannot go further. */
    fun drag(by: Float, atEnd: () -> Unit) {
        if (ignored || moving || mini.lock.on) return
        if (levels.on) {
            if (levels.drag(-by / 3)) atEnd()
        } else if (on) drop = (drop + by).coerceIn(0f, 1f) else pull = (pull - by).coerceIn(0f, 1f)
    }

    fun release(velocity: Float, reach: Float) {
        if (levels.on) return levels.release()
        if (ignored || moving) return
        val forward = (if (on) velocity else -velocity) / activity.resources.displayMetrics.density
        if (!mini.lock.on && !zoom.held && flips(if (on) drop else pull, forward)) return toggle()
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
                if (!on && zoom.free) zoom.reset()
                moving = false
            }
            follow()
        }
    }

    private suspend fun move(to: Boolean) {
        val end = if (to) 1f else 0f
        if (to) begin()
        suspend fun spin() = animate(turn, end, animationSpec = tween(SPIN, easing = FastOutSlowInEasing)) { value, _ -> turn = value }
        if (turns) {
            still = frame()
            val live = scope.launch {
                while (playing) {
                    withFrameNanos {}
                    still = frame() ?: still
                }
            }
            if (still != null) spin()
            rotate(to)
            live.cancel()
        } else {
            on = to
            spin()
        }
        if (!to) activity.showBars()
    }

    private suspend fun frame(): ImageBitmap? {
        val view = surface?.takeIf { it.width > 0 } ?: return null
        val width = minOf(view.width, window.width, window.height)
        return copy(width, width * view.height / view.width)?.asImageBitmap()
    }

    private suspend fun copy(width: Int, height: Int): Bitmap? {
        val view = surface?.takeIf { it.holder.surface.isValid } ?: return null
        val bitmap = createBitmap(width, height)
        return suspendCancellableCoroutine { done ->
            PixelCopy.request(view, bitmap, { done.resume(if (it == PixelCopy.SUCCESS) bitmap else null) }, Handler(Looper.getMainLooper()))
        }
    }

    fun frame(room: Size) = Frame(room, ratio, bars.value)

    /** `panel` is the width taken at the right edge. */
    fun picture(inline: Rect, panel: Float): Rect {
        val full = frame(Size(window.width - panel, window.height.toFloat())).at(zoom.level, zoom.offset)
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
        const val LOOK_COLUMNS = 32
        const val LOOK_ROWS = 180
        val LET_GO = spring(stiffness = 600f, visibilityThreshold = 0.005f)
    }
}
