package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import io.github.redshark_dev.remora.youtube.Line
import io.github.redshark_dev.remora.youtube.Sentence
import io.github.redshark_dev.remora.youtube.Track
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter

/** What a [track] says. */
class Transcript(val track: Track) {
    var lines by mutableStateOf(emptyList<Line>())

    /** Null while they load. */
    var sentences by mutableStateOf<List<Sentence>?>(null)
    var failed by mutableStateOf<Feed.Rest.Failed?>(null)
}

private val onRaised = Colours(raised, hairline, hairline, dark.text, dark.secondary, Color(0xFF555555))

/** Floats on a card that fades out by itself. */
val onCard = Colours(Color.Transparent, hairline, hairline, dark.text, dark.secondary, dark.glint)

/** Hands over the sentences once they are there, and which of them is said now. */
@Composable
private fun Transcript(playback: Playback, track: Track, style: TextStyle, colours: Colours, modifier: Modifier, edges: PaddingValues, content: @Composable BoxScope.(List<Sentence>, MutableIntState) -> Unit) {
    LaunchedEffect(track) { playback.read(track) }
    val transcript = playback.transcript?.takeIf { it.track.id == track.id }
    val sentences = transcript?.sentences
    val failed = transcript?.failed
    val light = light(transcript?.takeIf { sentences == null && failed == null })
    Box(modifier) {
        when {
            failed != null -> Box(Modifier.fillMaxSize().padding(edges), Alignment.Center) { Failure(failed, colours) }
            sentences == null -> Words(light, style, colours, Modifier.padding(edges))
            sentences.isEmpty() -> Empty(R.drawable.ic_transcript, R.string.no_transcript, colours, Modifier.fillMaxSize().padding(edges))
            else -> {
                val player = playback.player
                fun now() = sentences.indexOfLast { it.from <= player.currentPosition }
                val current = remember(sentences) { mutableIntStateOf(now()) }
                LaunchedEffect(sentences) {
                    while (true) {
                        delay(250)
                        current.intValue = now()
                    }
                }
                content(sentences, current)
            }
        }
    }
}

/** Runs along by itself. A tap opens all of it. */
@Composable
fun SmallTranscript(playback: Playback, track: Track, modifier: Modifier, open: () -> Unit) = Transcript(
    playback, track, bodyType, onRaised,
    modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(raised).clickable(onClickLabel = stringResource(R.string.transcript), role = Role.Button, onClick = open),
    PaddingValues(16.dp),
) { sentences, current ->
    val list = remember(sentences) { LazyListState(current.intValue.coerceAtLeast(0)) }
    LaunchedEffect(list) { snapshotFlow { current.intValue.coerceAtLeast(0) }.collectLatest { list.animateScrollToItem(it) } }
    LazyColumn(
        Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp).fillMaxSize().drawWithCache {
            val height = 96.dp.toPx()
            val brush = Brush.verticalGradient(listOf(Color.Transparent, raised), size.height - height, size.height)
            onDrawWithContent {
                drawContent()
                drawRect(brush, Offset(0f, size.height - height))
            }
        },
        list,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        userScrollEnabled = false,
    ) {
        itemsIndexed(sentences) { index, it ->
            val colour by animateColorAsState(if (index == current.intValue) dark.text else dark.secondary, spring(stiffness = 700f))
            BasicText(it.text, style = bodyType, color = { colour })
        }
    }
}

/** The pill of the panel, which has no room for the small one. */
@Composable
fun ToTranscript(open: () -> Unit) = Row(Modifier.fillMaxSize().clickable(role = Role.Button, onClick = open).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Icon(R.drawable.ic_transcript, null, dark.text)
    BasicText(stringResource(R.string.transcript), style = buttonStyle, maxLines = 1)
}

/** Moves along until somebody scrolls. */
@Composable
fun WholeTranscript(playback: Playback, track: Track, sheet: Sheet, bottom: Dp, modifier: Modifier, leave: () -> Unit) {
    val field = rememberTextFieldState()
    val focus = LocalFocusManager.current
    val edge = max(bottom, WindowInsets.ime.asPaddingValues().calculateBottomPadding())
    val typed = field.text.trim().toString()
    val style = if (sheet.beside) textType else bodyType
    BackHandler(sheet.open) { if (typed.isEmpty()) leave() else field.clearText() }
    SheetFrame(sheet, stringResource(R.string.transcript), modifier.fillMaxHeight(), onSheet, {
        Bar(onSheet, if (sheet.beside) R.drawable.ic_back else R.drawable.ic_down, R.string.back, leave, Modifier.padding(bottom = edge)) { SearchField(field, onSheet, {}, submit = focus::clearFocus) }
    }) {
        Transcript(playback, track, style, onSheet, Modifier.fillMaxWidth().weight(1f), PaddingValues(16.dp, 12.dp, 16.dp, edge + underBar())) { sentences, current ->
            // What was said before stays in sight where there is room for it.
            val above = with(LocalDensity.current) { if (sheet.beside) 0 else 88.dp.roundToPx() }
            val list = remember(sentences) { LazyListState(current.intValue.coerceAtLeast(0), -above) }
            val shown = remember(sentences, typed) { sentences.withIndex().filter { it.value.text.contains(typed, ignoreCase = true) } }
            var following by remember { mutableStateOf(true) }
            var pushing by remember { mutableStateOf(false) }
            LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress && !pushing }.filter { it }.collect { following = false } }
            LaunchedEffect(sentences, typed) {
                if (typed.isNotEmpty()) following = true
                snapshotFlow { if (!following) null else if (typed.isEmpty()) current.intValue.coerceAtLeast(0) else 0 }.collectLatest {
                    if (it == null) return@collectLatest
                    pushing = true
                    try {
                        list.animateScrollToItem(it, -above)
                    } finally {
                        pushing = false
                    }
                }
            }
            if (shown.isEmpty()) Empty(R.drawable.ic_search, R.string.no_results, onSheet, Modifier.fillMaxSize().padding(bottom = edge + underBar()))
            LazyColumn(Modifier.fillMaxSize().shade(onSheet, 16.dp), list, PaddingValues(bottom = edge + underBar())) {
                items(shown, { it.index }) { (index, sentence) ->
                    val colour by animateColorAsState(if (index == current.intValue) dark.text else dark.secondary, spring(stiffness = 700f))
                    Column(
                        Modifier.fillMaxWidth().selectable(index == current.intValue, role = Role.Button) {
                            playback.player.seekTo(sentence.from)
                            current.intValue = index
                            field.clearText()
                            focus.clearFocus()
                            following = true
                        }.padding(16.dp, if (sheet.beside) 8.dp else 12.dp),
                    ) {
                        BasicText(clock(playback.running(sentence.from)), style = timeStyle, color = { colour })
                        BasicText(remember(sentence, typed) { marked(sentence.text, typed) }, style = style, color = { colour })
                    }
                }
            }
            val up by remember(list) { derivedStateOf { current.intValue <= list.firstVisibleItemIndex } }
            Return(!following && typed.isEmpty(), stringResource(R.string.to_time), { following = true }, Modifier.align(Alignment.BottomCenter).padding(bottom = edge + underBar())) {
                Icon(R.drawable.ic_ahead, null, dark.background, Modifier.rotate(if (up) -90f else 90f))
                BasicText(clock(playback.running(sentences[current.intValue.coerceAtLeast(0)].from)), style = returnStyle, maxLines = 1)
            }
        }
    }
}

private fun marked(text: String, typed: String) = buildAnnotatedString {
    append(text)
    if (typed.isNotEmpty()) for (it in Regex(Regex.escape(typed), RegexOption.IGNORE_CASE).findAll(text)) addStyle(SpanStyle(onSheet.text, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
}

private val timeStyle = timeType.copy(fontFeatureSettings = DIGITS)
