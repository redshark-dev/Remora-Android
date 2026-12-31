package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import coil3.compose.AsyncImage
import io.github.redshark_dev.remora.youtube.Copy
import io.github.redshark_dev.remora.youtube.sizeOfCopy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Turns the pill of a bar into the field for the name of a new list. */
class NewList(private val create: (name: String) -> Unit) {
    var naming by mutableStateOf(false)
        private set
    val name = TextFieldState()

    fun start() {
        name.clearText()
        naming = true
    }

    fun cancel() {
        naming = false
    }

    fun done() {
        val name = name.text.trim().toString()
        if (name.isNotEmpty()) create(name)
        naming = false
    }
}

/** Shows [pill] unless a list is being named. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Naming(new: NewList, colours: Colours, pill: @Composable () -> Unit) {
    val keyboard = WindowInsets.isImeVisible
    var typed by remember { mutableStateOf(false) }
    // Back closes the keyboard and never arrives here.
    LaunchedEffect(new.naming, keyboard) {
        if (typed && !keyboard) new.cancel()
        typed = new.naming && keyboard
    }
    Crossfade(new.naming, animationSpec = tween(150)) { naming ->
        if (naming) SearchField(new.name, colours, {}, start = true, name = true, submit = new::done) else pill()
    }
}

/** Adds a video to lists and takes it out again. The bar makes a new one. */
@Composable
fun BoxScope.SaveTo(mine: MyLists, asked: Listed, colours: Colours, bottom: Dp, scrim: Boolean, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val sheet = remember(asked) { Sheet(scope) }
    val new = remember(asked) { NewList { mine.create(it, asked) } }
    LaunchedEffect(sheet) {
        sheet.show()
        snapshotFlow { sheet.visible }.first { !it }
        mine.forgetAsked()
    }
    BackHandler(sheet.open, sheet::close)
    BackHandler(new.naming, new::cancel)
    val downloads = LocalDownloads.current
    val own = mine.own.collectAsState().value ?: return
    val contents by mine.contents.collectAsState()
    // Adding to a list makes it the last used, but nothing moves under the finger.
    val order = remember(asked) { own.map { it.id } }
    val lists = own.filterNot { it.gone }.sortedBy { order.indexOf(it.id) }
    val edge = max(bottom, WindowInsets.ime.asPaddingValues().calculateBottomPadding())
    if (scrim) Scrim(sheet)
    SheetFrame(sheet, stringResource(R.string.save_to), modifier, colours, {
        Bar(
            colours,
            if (new.naming) R.drawable.ic_check else R.drawable.ic_down,
            if (new.naming) R.string.create else R.string.close,
            { if (new.naming) new.done() else sheet.close() },
            Modifier.padding(bottom = edge),
        ) {
            Naming(new, colours) {
                PillButton(R.drawable.ic_plus, R.string.new_list, colours, press = new::start)
            }
        }
    }) {
        BasicText(stringResource(R.string.save_to), Modifier.padding(16.dp, 12.dp), titleType.copy(colours.text))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = edge + underBar())) {
            item { Choice(asked, Shelf.Saved.name, stringResource(R.string.saved), contents?.get(Shelf.Saved.name), colours, R.drawable.ic_save) }
            item { Choice(asked, DOWNLOADS, stringResource(R.string.downloads), null, colours, R.drawable.ic_download, sizeOf(asked)) { downloads.change(asked.videos()) } }
            items(lists, { it.id }) { Choice(asked, it.id, it.name, contents?.get(it.id), colours) }
        }
    }
}

/** The whole pill as 1 button, [white] if it is what comes next. */
@Composable
fun PillButton(@DrawableRes icon: Int, @StringRes text: Int, colours: Colours, white: Boolean = false, press: () -> Unit) = Row(
    Modifier.fillMaxSize().then(if (white) Modifier.padding(4.dp).clip(CircleShape).ground { colours.text } else Modifier).clickable(role = Role.Button, onClick = press),
    Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
    Alignment.CenterVertically,
) {
    val ink = if (white) colours.background else colours.text
    Icon(icon, null, ink)
    BasicText(stringResource(text), style = bodyType.copy(ink, fontWeight = titleType.fontWeight))
}

/** What downloading them takes. It is only reckoned from the length while YouTube has not told it. */
@Composable
private fun sizeOf(asked: Listed): String {
    val rows by LocalDownloads.current.rows.collectAsState()
    val playback = LocalPlayback.current
    val usual = LocalSettings.current[downloadQuality]
    val single = asked.ids.singleOrNull()
    val known = rows[single]?.takeIf { it.size > 0 }?.let { it.size to it.quality } ?: playback.video?.takeIf { playback.id == single }?.sizeOfCopy(usual.quality)
    val seconds = remember(asked) { asked.videos().sumOf(Kept::seconds) }
    val size = known?.let { bytes(it.first) } ?: if (seconds > 0) stringResource(R.string.about_size, bytes(seconds * usual.rate)) else return stringResource(usual.label)
    val quality = known?.second ?: usual.quality
    return if (quality == Copy.SOUND_ONLY) stringResource(R.string.size_sound_only, size) else stringResource(R.string.size_in_quality, size, quality)
}

@Composable
private fun Choice(asked: Listed, id: String, name: String, content: Content?, colours: Colours, icon: Int? = null, size: String? = null, change: () -> Unit = { asked.change(asked.lists.orEmpty().let { if (id in it) it - id else it + id }) }) {
    val on = id in asked.lists.orEmpty()
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val hop = remember { Animatable(0f) }
    Row(
        Modifier.selectable(on, enabled = asked.lists != null, role = Role.Checkbox) {
            haptics.performHapticFeedback(if (on) HapticFeedbackType.ContextClick else HapticFeedbackType.Confirm)
            change()
            if (!on) scope.launch { hop.hop() }
        }.fillMaxWidth().padding(16.dp, 8.dp, 4.dp, 8.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Box(Modifier.width(100.dp).aspectRatio(16f / 9).clip(RoundedCornerShape(12.dp)).ground { colours.fill }, Alignment.Center) {
            if (icon != null) Icon(icon, null, colours.text)
            else AsyncImage(content?.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        val count = content?.count ?: 0
        Column(Modifier.weight(1f)) {
            BasicText(name, style = bodyType.copy(colours.text, fontWeight = titleType.fontWeight), overflow = TextOverflow.Ellipsis, maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BasicText(size ?: pluralStringResource(R.plurals.count, count, count), style = metaType.copy(colours.secondary), maxLines = 1)
                duration(content?.seconds)?.let { BasicText(it, style = metaType.copy(colours.secondary), maxLines = 1) }
            }
        }
        Box(Modifier.size(48.dp), Alignment.Center) { Added(on, hop, colours) }
    }
}
