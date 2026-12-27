package io.github.redshark_dev.remora

import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.sqrt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** How long a part takes to come, and the shape below it to go. */
private const val COMES = 260
private const val GOES = 200

val comes = tween<Float>(COMES, easing = EaseInOut)

/** By how much each row comes after the one above it, up to the last that waits for its turn. */
private const val STEP = 55
private const val LAST = 6

/** From the brightest line of the band to each of its edges. */
private val HALF = 270.dp
private val DIAGONAL = sqrt(2f)

/** More than any screen shows. */
private const val SHAPES = 24

/** Whether anybody sees the screen, read outside of composition. */
val LocalSeen = staticCompositionLocalOf { { true } }

/** How far something in [row] has come or gone, [millis] after the content arrived. */
fun entered(millis: Float, row: Int, length: Int = COMES) = EaseInOut.transform(((millis - STEP * row.coerceAtMost(LAST)) / length).coerceIn(0f, 1f))

/** Runs over all shapes of a place that waits, and brings in its content. Each try has its own. */
@Stable
class Light(waits: Boolean) {
    /** Nothing is left of the shapes. */
    var over by mutableStateOf(!waits)
        private set
    var slow by mutableStateOf(false)
        private set
    private var pass by mutableFloatStateOf(0f)
    private var strength by mutableFloatStateOf(1f)
    private var millis by mutableFloatStateOf(0f)
    private var arrived = false

    /** Where the band is on its way over the screen, from 0 to 1. */
    val band get() = pass.takeIf { it > 0 && it < 1 }

    /** How far the way out has come that a long wait offers. */
    val late get() = (1 - strength) / 0.6f

    fun content(row: Int) = if (over) 1f else entered(millis, row)

    fun shape(row: Int?) = strength * if (row == null) 1f else 1 - entered(millis, row, GOES)

    suspend fun shine(seen: () -> Boolean) = coroutineScope {
        val passes = launch {
            snapshotFlow(seen).collectLatest {
                pass = 0f
                delay(200)
                while (it) {
                    animate(0f, 1f, animationSpec = tween(1_200, easing = LinearEasing)) { value, _ -> pass = value }
                    delay(400)
                }
            }
        }
        delay(5_000)
        if (arrived) return@coroutineScope
        passes.cancel()
        pass = 0f
        slow = true
        animate(1f, 0.4f, animationSpec = comes) { value, _ -> strength = value }
    }

    suspend fun arrive() {
        arrived = true
        val end = STEP * LAST + COMES
        animate(0f, end.toFloat(), animationSpec = tween(end, easing = LinearEasing)) { value, _ -> millis = value }
        over = true
    }
}

/** [request] is what the place waits for, another one for each try, and `null` once it ended. */
@Composable
fun light(request: Any?): Light {
    val last = remember { arrayOfNulls<Light>(1) }
    val light = remember(request) { last[0].takeIf { request == null } ?: Light(request != null) }
    last[0] = light
    val seen = LocalSeen.current
    LaunchedEffect(light, light.over) { if (!light.over) light.shine(seen) }
    LaunchedEffect(light, request == null) { if (request == null && !light.over) light.arrive() }
    return light
}

/** The way out of a long wait. Loading goes on meanwhile. */
@Composable
fun Late(light: Light, colours: Colours, retry: () -> Unit) {
    if (light.slow) Box(Modifier.graphicsLayer { alpha = light.late }) { Retry(bodyType.copy(colours.text), retry) }
}

/** Fills what the first item of [list] leaves free, but never more than below [top]. */
fun Modifier.underHead(list: LazyGridState, top: Dp) = layout { measurable, constraints ->
    val head = list.layoutInfo.run { visibleItemsInfo.find { it.index == 0 }?.run { offset.y + size.height - viewportStartOffset } }
    val start = maxOf(head ?: 0, top.roundToPx())
    val placed = measurable.measure(Constraints.fixed(constraints.maxWidth, (constraints.maxHeight - start).coerceAtLeast(0)))
    layout(constraints.maxWidth, constraints.maxHeight) { placed.place(0, start) }
}

/** [content] that comes over its [shape], unless it is there from the start. */
@Composable
fun Entering(light: Light, row: Int, shape: @Composable () -> Unit, content: @Composable () -> Unit) {
    val from = remember { light.takeIf { !it.over } } ?: return content()
    Box(propagateMinConstraints = true) {
        if (!from.over) Box(Modifier.matchParentSize().clipToBounds().wrapContentHeight(Alignment.Top, unbounded = true)) { shape() }
        Box(
            Modifier.graphicsLayer {
                alpha = from.content(row)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
            propagateMinConstraints = true,
        ) { content() }
    }
}

/** A single part that comes when it is [there], whatever else is still missing. */
@Composable
fun Part(there: Boolean, waits: Boolean = false, shape: @Composable () -> Unit = {}, place: Alignment = Alignment.TopStart, content: @Composable () -> Unit) {
    val came = animateFloatAsState(if (there) 1f else 0f, comes)
    val covered by remember { derivedStateOf { came.value == 1f } }
    Box(contentAlignment = place) {
        if (if (there) !covered else waits) Box(Modifier.graphicsLayer { alpha = (1 - came.value * COMES / GOES).coerceAtLeast(0f) }) { shape() }
        if (there) Box(Modifier.graphicsLayer { alpha = came.value }) { content() }
    }
}

/** The [items], or their shapes while the first of them are awaited. A shape gets its number and, once it goes, its row. */
fun <T> LazyGridScope.entries(
    light: Light,
    waits: Boolean,
    list: LazyGridState,
    items: List<T>,
    key: (T) -> Any,
    type: String,
    shape: @Composable (index: Int, row: Int) -> Unit,
    shapes: Int = SHAPES,
    item: @Composable LazyGridItemScope.(T) -> Unit,
) = if (waits) {
    items(shapes, contentType = { "shape" }) { shape(it, 0) }
} else {
    itemsIndexed(items, { _, it -> key(it) }, contentType = { _, _ -> type }) { index, it ->
        val row = remember { index / Snapshot.withoutReadObservation { list.layoutInfo.maxSpan }.coerceAtLeast(1) }
        Entering(light, row, { shape(index, row) }) { item(it) }
    }
}

/** The shape of a line of text in this [style], as wide as [modifier] says. */
@Composable
fun Bar(light: Light, style: TextStyle, colours: Colours, modifier: Modifier, row: Int? = null) =
    BasicText("", modifier then Shape(light, colours, 4.dp, row, 0.53f), style)

private val words = listOf(0.96f, 0.88f, 0.4f, 0f, 0.92f, 0.98f, 0.62f)

/** The shape of a text of 2 paragraphs. Each of its lines goes by itself. */
@Composable
fun Words(light: Light, style: TextStyle, colours: Colours, modifier: Modifier) =
    Column(modifier.fillMaxWidth()) { words.forEachIndexed { row, width -> Bar(light, style, colours, Modifier.fillMaxWidth(width), row) } }

/** Goes when the content of its [row] comes. Without one it stays below until that covers it. */
fun Modifier.shape(light: Light, colours: Colours, corner: Dp, row: Int? = null) = this then Shape(light, colours, corner, row, 1f)

private data class Shape(val light: Light, val colours: Colours, val corner: Dp, val row: Int?, val part: Float) : ModifierNodeElement<ShapeNode>() {
    override fun create() = ShapeNode(this)

    override fun update(node: ShapeNode) {
        node.shape = this
    }
}

private class ShapeNode(var shape: Shape) : Modifier.Node(), DrawModifierNode {
    private var fill = Color.Unspecified
    private var brush: Brush? = null

    override fun ContentDrawScope.draw() {
        val (light, colours, corner, row, part) = shape
        val area = Size(size.width, size.height * part)
        val top = (size.height - area.height) / 2
        val radius = CornerRadius(corner.toPx())
        val alpha = light.shape(row)
        val grey = colours.fill
        val band = light.band
        if (band == null) {
            drawRoundRect(grey, Offset(0f, top), area, radius, alpha = alpha)
            return drawContent()
        }
        val half = HALF.toPx()
        val edge = half / DIAGONAL
        val brush = brush.takeIf { grey == fill } ?: Brush.linearGradient(listOf(grey, colours.glint, grey), Offset(-edge, -edge), Offset(edge, edge))
        fill = grey
        this@ShapeNode.brush = brush
        val here = requireLayoutCoordinates()
        val window = here.findRootCoordinates().size
        val middle = (band * ((window.width + window.height) / DIAGONAL + 2 * half) - half) / DIAGONAL
        val centre = Offset(middle, middle) - here.positionInWindow()
        // The brush keeps its shader as long as only the canvas moves.
        translate(centre.x, centre.y) { drawRoundRect(brush, Offset(0f, top) - centre, area, radius, alpha) }
        drawContent()
    }
}
