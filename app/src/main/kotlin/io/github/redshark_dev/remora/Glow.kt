package io.github.redshark_dev.remora

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.blue
import androidx.core.graphics.green
import androidx.core.graphics.red
import kotlinx.coroutines.delay

private const val ACROSS = 3
private const val DOWN = 2

/** The average colours of 3 by 2 fields of a picture, row by row. */
fun fields(pixels: IntArray, columns: Int): List<Int> {
    val rows = pixels.size / columns
    val sums = Array(ACROSS * DOWN) { IntArray(4) }
    for ((at, pixel) in pixels.withIndex()) {
        val sum = sums[at / columns * DOWN / rows * ACROSS + at % columns * ACROSS / columns]
        sum[0] += pixel.red
        sum[1] += pixel.green
        sum[2] += pixel.blue
        sum[3]++
    }
    return sums.map { (red, green, blue, count) -> Color(red / count, green / count, blue / count).toArgb() }
}

/** What the colours of the video shine around it. */
class Glow {
    // As dark as they are drawn, so a step too small to see changes nothing and draws nothing.
    private var colours by mutableStateOf(List(ACROSS * DOWN) { Color.Black.toArgb() })
    private val field by derivedStateOf {
        BitmapShader(Bitmap.createBitmap(colours.toIntArray(), ACROSS, DOWN, Bitmap.Config.ARGB_8888), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    /** Takes 1 s. */
    suspend fun fade(to: List<Int>) {
        val from = colours
        val end = to.map { ColorUtils.blendARGB(Color.Black.toArgb(), it, STRENGTH) }
        for (step in 1..STEPS) {
            delay(1_000L / STEPS)
            colours = from.zip(end) { a, b -> ColorUtils.blendARGB(a, b, step.toFloat() / STEPS) }
        }
    }

    /** Fills `room` beside and above the `picture`, and a little below it. */
    fun DrawScope.shine(picture: Rect, alpha: Float, room: Rect, corner: Float) {
        field.setLocalMatrix(Matrix().apply {
            setRectToRect(RectF(0f, 0f, ACROSS.toFloat(), DOWN.toFloat()), RectF(0f, picture.top, size.width, picture.bottom), Matrix.ScaleToFit.FILL)
        })
        val end = LinearGradient(0f, picture.bottom, 0f, picture.bottom + BELOW.toPx(), Color.Black.toArgb(), Color.Transparent.toArgb(), Shader.TileMode.CLAMP)
        paint.shader = ComposeShader(field, end, PorterDuff.Mode.DST_IN)
        paint.alpha = (255 * alpha).toInt()
        drawContext.canvas.nativeCanvas.drawRoundRect(room.left, room.top, room.right, room.bottom, corner, corner, paint)
    }

    private companion object {
        const val STRENGTH = 0.2f

        // A frame for each step of the display would cost battery for a change nobody sees.
        const val STEPS = 20
        val BELOW = 96.dp
    }
}
