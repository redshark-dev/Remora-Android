package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest

/** What ends [typed], and 3 others. Nothing that was [said] already. */
fun endings(typed: String, said: List<String>, offers: List<String>): Pair<String?, List<String>> {
    if (typed.isEmpty()) return null to emptyList()
    val new = offers.filter { offer -> (said + typed).none { it.equals(offer, true) } }
    val best = new.find { it.startsWith(typed, true) }
    return best to (new - setOfNotNull(best)).take(3)
}

/** With what was [typed], which may hold several. */
fun List<String>.and(typed: CharSequence) = (this + typed.split(',').map { it.trim() }.filter { it.isNotEmpty() }).distinctBy { it.lowercase() }

/** Asks what somebody likes, so the start page has something to go by. */
@Composable
fun Question(search: Search, colours: Colours) {
    val home = LocalHome.current
    val settings = LocalSettings.current
    val focus = LocalFocusManager.current
    val field = rememberTextFieldState()
    val inField = remember { FocusRequester() }
    var said by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var typing by remember { mutableStateOf(false) }
    var offers by remember { mutableStateOf(emptyList<String>()) }
    val scroll = rememberScrollState()
    val (importing, found) = rememberImport(focus::clearFocus)
    fun say(text: CharSequence) {
        said = said.and(text)
        field.clearText()
    }
    EndsWithKeyboard()
    BackHandler { if (importing.open) importing.close() else home.asking = false }
    LaunchedEffect(field) {
        snapshotFlow { field.text.trim().toString() }.collectLatest { offers = if (settings[Switch.SuggestWhileTyping]) search.suggestions(it) else emptyList() }
    }
    LaunchedEffect(scroll.maxValue) { if (typing) scroll.scrollTo(scroll.maxValue) }
    val typed = field.text.trimStart().toString()
    val (best, others) = endings(typed.trimEnd(), said, offers)
    val any = emptyList<String>().and(typed).isNotEmpty() || said.isNotEmpty()
    val low by animateFloatAsState(if (typing || any) 0f else 1f, spring(stiffness = 700f))
    val upper = remember { Arrangement.aligned { size, space -> ((space - size) * 0.35f * low).roundToInt() } }
    val style = sentenceType.copy(colours.text)
    val grey = sentenceType.copy(colours.secondary)
    Box(Modifier.below(importing).fillMaxSize().focusTarget().background(colours.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(
            Modifier.fillMaxSize().padding(bottom = underBar())
                .clickable(remember { MutableInteractionSource() }, null, onClick = inField::requestFocus)
                .verticalScroll(scroll).padding(16.dp, 24.dp),
            upper,
        ) {
            BasicText(stringResource(R.string.i_like), style = grey)
            said.forEachIndexed { index, word ->
                Box(Modifier.clickable(onClickLabel = stringResource(R.string.remove)) { said -= word }.heightIn(min = 48.dp), Alignment.CenterStart) {
                    BasicText(if (index < said.lastIndex) "$word," else word, style = style)
                }
            }
            Row(Modifier.heightIn(min = 48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (said.isNotEmpty()) BasicText(stringResource(R.string.and), style = grey)
                BasicTextField(
                    field,
                    Modifier.weight(1f).focusRequester(inField).onFocusChanged { typing = it.isFocused },
                    textStyle = style,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    onKeyboardAction = { if (field.text.isBlank()) focus.clearFocus() else say(field.text) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    cursorBrush = SolidColor(colours.text),
                    decorator = { input ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // The input takes all the width it gets, so the same text holds just its own for it.
                            Box(Modifier.weight(1f, fill = false)) {
                                BasicText(field.text.toString(), Modifier.padding(end = if (typing) 4.dp else 0.dp).alpha(0f).clearAndSetSemantics {}, style, softWrap = false, maxLines = 1)
                                Box(Modifier.matchParentSize()) { input() }
                            }
                            if (!typing && field.text.isEmpty()) Spacer(Modifier.size(2.dp, 32.dp).background(colours.text))
                            if (field.text.isEmpty()) BasicText("…", style = grey)
                            else if (best != null) BasicText(best.drop(typed.length), Modifier.clickable { say(best) }, grey, softWrap = false, maxLines = 1)
                        }
                    },
                )
            }
            others.forEach {
                Box(Modifier.fillMaxWidth().clickable { say(it) }.heightIn(min = 48.dp), Alignment.CenterStart) { Offered(it, typed.trimEnd(), colours) }
            }
            if (!typing && !any) Box(Modifier.padding(top = 12.dp)) { ImportAction(R.string.import_from_app, colours) }
        }
        Bar(colours, R.drawable.ic_close, R.string.skip, null, Modifier) {
            Box(
                Modifier.fillMaxSize().ground { if (any) colours.text else colours.fill }.clickable(role = Role.Button) { if (any) home.like(said.and(field.text)) else home.asking = false },
                Alignment.Center,
            ) { BasicText(stringResource(if (any) R.string.show_videos else R.string.skip), style = smallTitleType.copy(if (any) colours.background else colours.text)) }
        }
    }
    InnerPage(importing, colours) {
        Screen(colours, R.drawable.ic_back, R.string.back, importing::close, { found?.let { ImportButton(it, colours) } }) { edges -> found?.let { Importing(it, colours, edges) } }
    }
}
