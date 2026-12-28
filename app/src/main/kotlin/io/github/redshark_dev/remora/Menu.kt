package io.github.redshark_dev.remora

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

/** The order of a list is the button that changes it. The menu starts below it, or ends there [atEnd]. */
@Composable
fun <T> Menu(orders: List<T>, chosen: T?, label: (T) -> Int, style: TextStyle, colours: Colours, modifier: Modifier, atEnd: Boolean = false, choose: (T) -> Unit) = Box(modifier) {
    val menu = remember { MutableTransitionState(false) }
    Row(
        Modifier.clickable(orders.size > 1, stringResource(R.string.order), Role.DropdownList) { menu.targetState = true }.height(48.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        BasicText(chosen?.let { stringResource(label(it)) }.orEmpty(), style = style.copy(colours.text), maxLines = 1)
        Part(orders.size > 1) { Icon(R.drawable.ic_more, null, colours.text) }
    }
    Choices(menu, orders, chosen, label, colours, atEnd, 48.dp, choose)
}

/** Opens [down] from the top of what it belongs to. */
@Composable
fun <T> Choices(menu: MutableTransitionState<Boolean>, options: List<T>, chosen: T?, label: (T) -> Int, colours: Colours, atEnd: Boolean, down: Dp, choose: (T) -> Unit) {
    if (!menu.currentState && !menu.targetState) return
    Card(menu, if (atEnd) Alignment.TopEnd else Alignment.TopStart, down, colours.fill) {
        options.forEach { option ->
            Row(
                Modifier.selectable(option == chosen, role = Role.RadioButton) {
                    menu.targetState = false
                    choose(option)
                }.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                BasicText(stringResource(label(option)), style = bodyType.copy(colours.text))
                if (option == chosen) Icon(R.drawable.ic_check, null, colours.text)
            }
        }
    }
}

/** Fills a pill: plays a list, and its arrow opens the other [ways] above it. */
@Composable
fun PlayButton(enabled: Boolean, busy: Boolean, ways: List<SwipeAction>, colours: Colours, play: () -> Unit) = Box {
    val menu = remember { MutableTransitionState(false) }
    Row(
        Modifier.fillMaxSize().padding(4.dp).graphicsLayer { alpha = if (enabled) 1f else FADED }.clip(CircleShape).ground { colours.text },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).fillMaxHeight().clickable(enabled, role = Role.Button, onClick = play),
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            Alignment.CenterVertically,
        ) {
            if (busy) Spinner(20.dp, colours.background) else Icon(R.drawable.ic_play_filled, null, colours.background)
            BasicText(stringResource(R.string.play), style = bodyType.copy(colours.background, fontWeight = titleType.fontWeight))
        }
        Spacer(Modifier.size(1.dp, 24.dp).ground { colours.chosen })
        Box(Modifier.clickable(enabled, role = Role.DropdownList) { menu.targetState = true }.size(48.dp), Alignment.Center) {
            Icon(R.drawable.ic_up, stringResource(R.string.add), colours.background)
        }
    }
    if (!menu.currentState && !menu.targetState) return@Box
    Card(menu, Alignment.BottomStart, -(BAR + 8.dp), colours.fill) {
        ways.forEach { way ->
            Row(
                Modifier.clickable(role = Role.Button) {
                    menu.targetState = false
                    way.run()
                }.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
                Arrangement.spacedBy(16.dp),
                Alignment.CenterVertically,
            ) {
                Icon(way.icon(), null, colours.text)
                BasicText(stringResource(way.label), style = bodyType.copy(colours.text))
            }
        }
    }
}

/** Opens [down] from the edge of what it belongs to, out of its corner at [side]. */
@Composable
private fun Card(menu: MutableTransitionState<Boolean>, side: Alignment, down: Dp, ground: Color, rows: @Composable ColumnScope.() -> Unit) {
    val atEnd = side == Alignment.TopEnd
    // The window cuts off the shadow unless it is part of the content.
    val shadow = 16.dp
    val at = with(LocalDensity.current) { IntOffset(if (atEnd) shadow.roundToPx() else -shadow.roundToPx(), (if (down > 0.dp) down - shadow else down + shadow).roundToPx()) }
    val corner = TransformOrigin(if (atEnd) 0.9f else 0.1f, if (down > 0.dp) 0f else 1f)
    Popup(side, at, { menu.targetState = false }, PopupProperties(focusable = true)) {
        AnimatedVisibility(
            menu,
            enter = scaleIn(spring(0.8f, 700f), 0.8f, corner) + fadeIn(spring(stiffness = 1500f)),
            exit = scaleOut(spring(stiffness = 1500f), 0.9f, corner) + fadeOut(spring(stiffness = 1500f)),
        ) {
            Column(Modifier.padding(shadow).shadow(8.dp, RoundedCornerShape(16.dp)).background(ground).verticalScroll(rememberScrollState()).width(200.dp).padding(vertical = 8.dp), content = rows)
        }
    }
}

val ListOrder.label
    @StringRes get() = when (this) {
        ListOrder.Mine -> R.string.my_order
        ListOrder.Latest -> R.string.latest_added
        ListOrder.Oldest -> R.string.oldest_added
        ListOrder.Title -> R.string.title
        ListOrder.Channel -> R.string.channel
        ListOrder.Length -> R.string.length
    }
