package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What the icons in `whats_new.json` are called. */
val changeIcons = mapOf(
    "audio" to R.drawable.ic_audio,
    "bell" to R.drawable.ic_bell,
    "brightness" to R.drawable.ic_brightness,
    "captions" to R.drawable.ic_captions,
    "channel" to R.drawable.ic_people,
    "comments" to R.drawable.ic_comments,
    "download" to R.drawable.ic_download,
    "export" to R.drawable.ic_export,
    "fullscreen" to R.drawable.ic_fullscreen,
    "history" to R.drawable.ic_history,
    "library" to R.drawable.ic_library,
    "like" to R.drawable.ic_like,
    "list" to R.drawable.ic_lists,
    "lock" to R.drawable.ic_lock,
    "play" to R.drawable.ic_play_small,
    "post" to R.drawable.ic_posts,
    "quality" to R.drawable.ic_quality,
    "save" to R.drawable.ic_save,
    "search" to R.drawable.ic_search,
    "settings" to R.drawable.ic_settings,
    "share" to R.drawable.ic_share,
    "short" to R.drawable.ic_shorts,
    "skip" to R.drawable.ic_next,
    "sleep" to R.drawable.ic_sleep,
    "speed" to R.drawable.ic_speed,
    "transcript" to R.drawable.ic_transcript,
    "update" to R.drawable.ic_update,
    "video" to R.drawable.ic_new,
)

/** Lies where the mini player does and sinks behind the bar like it. */
@Composable
fun BoxScope.Notice(of: Any, @DrawableRes icon: Int, name: String, about: String, @StringRes opens: Int, sunk: MutableFloatState, open: () -> Unit, dismiss: suspend () -> Unit, action: @Composable (Colours) -> Unit) {
    val colours = systemColours()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val depth = with(density) { ABOVE.toPx() }
    val moves = remember { MutatorMutex() }
    suspend fun sink(to: Float, speed: Float = 0f) = moves.mutate {
        animate(sunk.floatValue, to, speed, spring(stiffness = 700f, visibilityThreshold = 0.005f)) { value, _ -> sunk.floatValue = value.coerceIn(0f, 1f) }
    }
    fun leave(speed: Float = 0f) = scope.launch {
        sink(1f, speed)
        dismiss()
    }
    LaunchedEffect(of) { sink(0f) }
    Row(
        Modifier
            .align(Alignment.BottomCenter)
            .safeDrawingPadding()
            .padding(16.dp, 0.dp, 16.dp, 8.dp + BAR)
            .drawWithContent {
                if (sunk.floatValue == 0f) drawContent() else clipRect { this@drawWithContent.drawContent() }
            }
            .graphicsLayer { translationY = sunk.floatValue * size.height }
            .draggable(
                rememberDraggableState { sunk.floatValue = (sunk.floatValue + it / depth).coerceIn(0f, 1f) },
                Orientation.Vertical,
                onDragStarted = { moves.mutate {} },
                onDragStopped = { if (flips(sunk.floatValue, it / density.density)) leave(it / depth) else sink(0f, it / depth) },
            )
            .semantics { dismiss { leave(); true } }
            .fillMaxWidth()
            .height(ABOVE)
            .drawWithContent {
                drawRoundRect(colours.fill, size = Size(size.width, size.height + CARD_GAP.toPx()), cornerRadius = CornerRadius(CARD_CORNER.toPx()))
                drawContent()
            }
            .padding(CARD_EDGE, CARD_EDGE, CARD_EDGE, CARD_GAP)
            .clickable(role = Role.Button, onClickLabel = stringResource(opens), onClick = open)
            .ground(RoundedCornerShape(CARD_CORNER - CARD_EDGE)) { colours.inset }
            .padding(start = 16.dp, end = 12.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Icon(icon, null, colours.text)
        Column(Modifier.weight(1f)) {
            BasicText(name, style = textType.copy(colours.text, fontWeight = FontWeight.SemiBold), overflow = TextOverflow.Ellipsis, maxLines = 1)
            BasicText(about, style = timeType.copy(colours.secondary, fontWeight = FontWeight.Normal), overflow = TextOverflow.Ellipsis, maxLines = 1)
        }
        action(colours)
    }
}

@Composable
fun BoxScope.UpdateNotice(news: WhatsNew, updates: Updates, sunk: MutableFloatState) =
    Notice(news, R.drawable.ic_update, stringResource(R.string.version_name, news.version), news.changes.joinToString { it.name }.ifEmpty { stringResource(R.string.fixed) }, R.string.whats_new, sunk, updates::show, updates::dismiss) {
        Install(updates, it)
    }

@Composable
fun Install(updates: Updates, colours: Colours) = Action(R.string.install, updates.installing, colours, white = true, updates::install)

/** A button in a row or card. Keeps its size while it is [busy]. */
@Composable
fun Action(@StringRes text: Int, busy: Boolean, colours: Colours, white: Boolean = false, press: () -> Unit) = Box(
    Modifier.clickable(!busy, role = Role.Button, onClick = press).height(48.dp).pill { if (white) colours.text else colours.chosen }.padding(horizontal = 16.dp),
    Alignment.Center,
) {
    val ink = if (white) colours.background else colours.text
    BasicText(stringResource(text), Modifier.graphicsLayer { alpha = if (busy) 0f else 1f }, buttonType.copy(ink), maxLines = 1)
    if (busy) Spinner(20.dp, ink)
}

@Composable
fun BoxScope.NewsSheet(news: WhatsNew, updates: Updates) {
    val colours = systemColours()
    val scope = rememberCoroutineScope()
    val sheet = remember(news) { Sheet(scope) }
    LaunchedEffect(sheet) {
        sheet.show()
        snapshotFlow { sheet.visible }.first { !it }
        updates.hide()
    }
    BackHandler(sheet.open, sheet::close)
    val bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    val installs: (@Composable () -> Unit)? = if (news === updates.ready) {
        { PillButton(R.drawable.ic_update, R.string.install, colours, white = true, press = updates::install) }
    } else null
    val name = stringResource(R.string.version_name, news.version)
    Scrim(sheet)
    SheetFrame(sheet, name, Modifier.align(Alignment.BottomCenter).fillMaxHeight(0.66f).wrapContentHeight(Alignment.Bottom), colours, {
        Bar(colours, R.drawable.ic_down, R.string.close, sheet::close, Modifier.padding(bottom = bottom), pill = installs)
    }) {
        BasicText(name, Modifier.padding(16.dp, 12.dp), titleType.copy(colours.text))
        LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, bottom + underBar()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(news.changes) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).ground { colours.fill }, Alignment.Center) {
                        Icon(changeIcons[it.icon] ?: R.drawable.ic_check, null, colours.text)
                    }
                    Column(Modifier.weight(1f)) {
                        BasicText(it.name, style = smallTitleType.copy(colours.text))
                        BasicText(it.about, style = textType.copy(colours.secondary))
                    }
                }
            }
            if (news.fixed.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    BasicText(stringResource(R.string.fixed), style = buttonType.copy(colours.secondary))
                    news.fixed.forEach { BasicText(it, style = textType.copy(colours.text)) }
                }
            }
        }
    }
}
