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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

/** The order of a list is the button that changes it. The menu starts below it, or ends there [atEnd]. */
@Composable
fun <T> Menu(orders: List<T>, chosen: T?, label: (T) -> Int, style: TextStyle, colours: Colours, modifier: Modifier, atEnd: Boolean = false, choose: (T) -> Unit) = Box(modifier) {
    val menu = remember { MutableTransitionState(false) }
    Row(
        Modifier.clickable(onClickLabel = stringResource(R.string.order), role = Role.DropdownList) { menu.targetState = true }.height(48.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        BasicText(chosen?.let { stringResource(label(it)) }.orEmpty(), style = style.copy(colours.text), maxLines = 1)
        Icon(R.drawable.ic_more, null, colours.text)
    }
    if (!menu.currentState && !menu.targetState) return@Box
    // The window cuts off the shadow unless it is part of the content.
    val shadow = 16.dp
    val at = with(LocalDensity.current) { IntOffset(if (atEnd) shadow.roundToPx() else -shadow.roundToPx(), (48.dp - shadow).roundToPx()) }
    val corner = TransformOrigin(if (atEnd) 0.9f else 0.1f, 0f)
    Popup(if (atEnd) Alignment.TopEnd else Alignment.TopStart, at, { menu.targetState = false }, PopupProperties(focusable = true)) {
        AnimatedVisibility(
            menu,
            enter = scaleIn(spring(0.8f, 700f), 0.8f, corner) + fadeIn(spring(stiffness = 1500f)),
            exit = scaleOut(spring(stiffness = 1500f), 0.9f, corner) + fadeOut(spring(stiffness = 1500f)),
        ) {
            Column(Modifier.padding(shadow).shadow(8.dp, RoundedCornerShape(16.dp)).background(colours.fill).width(200.dp).padding(vertical = 8.dp)) {
                orders.forEach { order ->
                    Row(
                        Modifier.selectable(order == chosen, role = Role.RadioButton) {
                            menu.targetState = false
                            choose(order)
                        }.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        BasicText(stringResource(label(order)), style = bodyType.copy(colours.text))
                        if (order == chosen) Icon(R.drawable.ic_check, null, colours.text)
                    }
                }
            }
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
