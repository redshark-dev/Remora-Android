package io.github.redshark_dev.remora

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

/** The question at the first start. */
val sentenceType = type(28, 36, FontWeight.SemiBold)

/** The name of a list on its own page. */
val nameType = type(22, 28, FontWeight.SemiBold)
val titleType = type(18, 23, FontWeight.SemiBold)
val smallTitleType = type(16, 21, FontWeight.SemiBold)
val bodyType = type(16, 22)
val textType = type(14, 20)
val metaType = type(14, 18)
val buttonType = type(14, 18, FontWeight.SemiBold)
val timeType = type(13, 18, FontWeight.SemiBold)
val labelType = type(12, 16)

/** Digits of equal width. Android measures such text without its cache, so it has no place in a list of videos. */
const val DIGITS = "tnum"

/** How thick every line is on the screen. */
val line = 1.75.dp

/** [chosen] marks the current one of several on the [fill], [glint] is the light that runs over it. */
open class Colours(open val background: Color, open val fill: Color, open val chosen: Color, val text: Color, val secondary: Color, val glint: Color) {
    /** What lies on a card. */
    val inset get() = lerp(fill, chosen, 0.5f)
}

/** On the [way] from one to the other. Read while composing, they would compose everything again for each frame. */
class Between(private val from: Colours, private val to: Colours, private val way: () -> Float) : Colours(from.background, from.fill, from.chosen, to.text, to.secondary, to.glint) {
    override val background get() = lerp(from.background, to.background, way())
    override val fill get() = lerp(from.fill, to.fill, way())
    override val chosen get() = lerp(from.chosen, to.chosen, way())
}

val dark = Colours(Color.Black, Color(0xFF1C1C1C), Color(0xFF3A3A3A), Color.White, Color(0xFFA3A3A3), Color(0xFF323232))
/** Buttons and cards on the fill or the background of the player. */
val raised = Color(0xFF2E2E2E)

/** Thin lines on [raised]. */
val hairline = Color(0xFF555555)
/** What floats above a sheet. */
val onSheet = Colours(dark.fill, raised, hairline, dark.text, dark.secondary, Color(0xFF444444))
private val light = Colours(Color.White, Color(0xFFF0F0F0), Color(0xFFC8C8C8), Color(0xFF0A0A0A), Color(0xFF666666), Color(0xFFDCDCDC))

@Composable
fun systemColours() = if (isSystemInDarkTheme()) dark else light

/** A background whose [colour] is read only while drawing. */
fun Modifier.ground(shape: Shape = RectangleShape, colour: () -> Color) = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    onDrawBehind { drawOutline(outline, colour()) }
}

/** The grey shape of a button, lower than its touch area. */
fun Modifier.pill(colour: () -> Color = { raised }) = drawBehind {
    val pill = Size(size.width, 36.dp.toPx())
    drawRoundRect(colour(), Offset(0f, (size.height - pill.height) / 2), pill, CornerRadius(pill.height / 2))
}

/** Whatever is pressed gives way under the finger. */
object Press : IndicationNodeFactory {
    val spring = spring<Float>(dampingRatio = 0.55f, stiffness = 700f)

    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource)
    override fun hashCode() = 0
    override fun equals(other: Any?) = other === this

    private class Node(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
        private val depth = Animatable(0f)
        private var focused by mutableStateOf(false)

        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.collect {
                    when (it) {
                        is PressInteraction.Press -> launch { depth.animateTo(1f, spring) }
                        is PressInteraction.Release, is PressInteraction.Cancel -> launch { depth.animateTo(0f, spring) }
                        is FocusInteraction.Focus -> focused = true
                        is FocusInteraction.Unfocus -> focused = false
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            scale(1 - depth.value * (12.dp.toPx() / size.width).coerceAtMost(0.15f)) { this@draw.drawContent() }
            if (focused) drawRect(Color.Gray, alpha = 0.3f)
        }
    }
}

@Composable
fun Retry(style: TextStyle, retry: () -> Unit) = Column(
    Modifier.clickable(role = Role.Button, onClick = retry).padding(24.dp, 16.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterHorizontally,
) {
    Image(painterResource(R.drawable.ic_retry), null, colorFilter = ColorFilter.tint(style.color))
    BasicText(stringResource(R.string.try_again), style = style.copy(fontWeight = FontWeight.SemiBold))
}

@Composable
fun Spinner(size: Dp, colour: Color, shadow: Float = 0f) {
    val label = stringResource(R.string.loading)
    val turn = rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)))
    Spacer(
        Modifier
            .size(size)
            .semantics { contentDescription = label }
            .graphicsLayer { rotationZ = turn.value }
            .drawBehind {
                val stroke = Stroke(line.toPx(), cap = StrokeCap.Round)
                inset(stroke.width) {
                    drawArc(Color.Black, -90f, 90f, useCenter = false, alpha = shadow, style = Stroke(2 * stroke.width, cap = StrokeCap.Round))
                    drawArc(colour, -90f, 90f, useCenter = false, style = stroke)
                }
            },
    )
}
