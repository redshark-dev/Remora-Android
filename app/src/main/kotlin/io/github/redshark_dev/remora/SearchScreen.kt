package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.redshark_dev.remora.youtube.SearchResult
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull

private const val LOAD_AHEAD = 10

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(search: Search, open: (String) -> Unit) {
    val colours = systemColours()
    val field = rememberTextFieldState()
    val list = rememberLazyGridState()
    val focus = LocalFocusManager.current
    var typing by remember { mutableStateOf(false) }
    fun submit() {
        val query = field.text.trim().toString()
        if (query.isEmpty()) return
        focus.clearFocus()
        list.requestScrollToItem(0)
        search.search(query)
    }

    val keyboard = WindowInsets.isImeVisible
    LaunchedEffect(keyboard) { if (!keyboard) focus.clearFocus() }
    BackHandler(typing) { focus.clearFocus() }
    Column(Modifier.fillMaxSize().background(colours.background).safeDrawingPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (typing) {
                Suggestions(search, field, colours) {
                    field.setTextAndPlaceCursorAtEnd(it)
                    submit()
                }
            } else {
                Results(search, list, colours, open)
            }
        }
        SearchField(field, colours, { typing = it }, ::submit)
    }
}

@Composable
private fun Suggestions(search: Search, field: TextFieldState, colours: Colours, pick: (String) -> Unit) {
    var suggestions by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(field) {
        snapshotFlow { field.text.trim().toString() }.collectLatest { suggestions = search.suggestions(it) }
    }
    LazyColumn(Modifier.fillMaxSize(), reverseLayout = true) {
        items(suggestions) {
            Row(
                Modifier.fillMaxWidth().clickable { pick(it) }.heightIn(min = 48.dp).padding(horizontal = 28.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                Icon(R.drawable.ic_search, null, colours.secondary)
                BasicText(it, style = TextStyle(colours.text, 16.sp, lineHeight = 22.sp), overflow = TextOverflow.Ellipsis, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Results(search: Search, list: LazyGridState, colours: Colours, open: (String) -> Unit) {
    LaunchedEffect(search, list) {
        snapshotFlow {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            (search.rest as? Search.Rest.More)?.takeIf { last >= search.videos.size - LOAD_AHEAD }
        }.filterNotNull().collect(search::more)
    }
    LazyVerticalGrid(GridCells.Adaptive(360.dp), Modifier.fillMaxSize(), list, verticalArrangement = Arrangement.spacedBy(24.dp)) {
        items(search.videos, { it.id }, contentType = { "video" }) { Result(it, colours, open) }
        item(span = { GridItemSpan(maxLineSpan) }, contentType = "rest") { Rest(search, colours) }
    }
}

@Composable
private fun Result(video: SearchResult, colours: Colours, open: (String) -> Unit) {
    Column(Modifier.clickable { open(video.id) }) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9).background(colours.fill)) {
            AsyncImage(video.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            video.length?.let {
                BasicText(
                    it,
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .background(Color(0xCC000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp),
                    TextStyle(Color.White, 12.sp, FontWeight.SemiBold, lineHeight = 16.sp, fontFeatureSettings = "tnum"),
                )
            }
        }
        Column(Modifier.padding(16.dp, 12.dp, 16.dp), Arrangement.spacedBy(4.dp)) {
            BasicText(
                video.title,
                style = TextStyle(colours.text, 18.sp, FontWeight.SemiBold, lineHeight = 23.sp),
                overflow = TextOverflow.Ellipsis,
                maxLines = 2,
            )
            BasicText(
                listOfNotNull(video.channel, video.age).joinToString(" · "),
                style = TextStyle(colours.secondary, 14.sp, lineHeight = 18.sp),
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun Rest(search: Search, colours: Colours) {
    val rest = search.rest
    val text = when {
        rest is Search.Rest.Failed -> stringResource(rest.reason)
        rest == Search.Rest.Loading -> stringResource(R.string.loading)
        rest == Search.Rest.End && search.videos.isEmpty() -> stringResource(R.string.no_results)
        else -> return
    }
    Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        BasicText(text, style = TextStyle(colours.secondary, 16.sp, lineHeight = 22.sp))
        if (rest is Search.Rest.Failed) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(colours.fill)
                    .clickable { search.retry(rest) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 24.dp),
                Alignment.Center,
            ) {
                BasicText(stringResource(R.string.try_again), style = TextStyle(colours.text, 16.sp, FontWeight.SemiBold, lineHeight = 22.sp))
            }
        }
    }
}

@Composable
private fun SearchField(field: TextFieldState, colours: Colours, onTyping: (Boolean) -> Unit, submit: () -> Unit) {
    val style = TextStyle(colours.text, 16.sp, lineHeight = 22.sp)
    val focus = remember { FocusRequester() }
    BasicTextField(
        field,
        Modifier.padding(16.dp, 8.dp).fillMaxWidth().focusRequester(focus).onFocusChanged { onTyping(it.isFocused) },
        textStyle = style,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = { submit() },
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(colours.text),
        decorator = { input ->
            Row(
                Modifier.background(colours.fill, RoundedCornerShape(10.dp)).heightIn(min = 48.dp).padding(start = 12.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                Icon(R.drawable.ic_search, null, colours.secondary)
                Box(Modifier.weight(1f)) {
                    if (field.text.isEmpty()) BasicText(stringResource(R.string.search), style = style.copy(colours.secondary))
                    input()
                }
                if (field.text.isNotEmpty()) {
                    Box(
                        Modifier.size(48.dp).clickable {
                            field.clearText()
                            focus.requestFocus()
                        },
                        Alignment.Center,
                    ) {
                        Icon(R.drawable.ic_close, stringResource(R.string.clear), colours.secondary)
                    }
                }
            }
        },
    )
}

@Composable
private fun Icon(@DrawableRes id: Int, label: String?, colour: Color) =
    Image(painterResource(id), label, Modifier.size(20.dp), colorFilter = ColorFilter.tint(colour))
