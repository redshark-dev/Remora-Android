package io.github.redshark_dev.remora

import android.graphics.Matrix
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter.State
import coil3.toBitmap
import io.github.redshark_dev.remora.youtube.SearchResult
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** As high as the mini player above it. */
val BAR = 56.dp

/** From the edge of the card that holds both to the mini player. */
val CARD_EDGE = 8.dp

/** From the mini player down to the bar. */
val CARD_GAP = 4.dp

/** How much of the card stands above the bar. */
val ABOVE = CARD_EDGE + BAR + CARD_GAP
val CARD_CORNER = BAR / 2

/** Whether the bar shares its card with the mini player. */
val LocalJoined = compositionLocalOf { false }

/** How far the mini player sank behind the bar, from 0 to 1. */
val LocalSunk = compositionLocalOf { { 0f } }

/** What a list keeps free below its end. */
@Composable
fun underBar() = BAR + 24.dp + if (LocalJoined.current) ABOVE else 0.dp

@Composable
fun SearchScreen(search: Search, news: () -> News, open: (String) -> Unit) {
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

    var inLibrary by rememberSaveable { mutableStateOf(false) }
    val lists = LocalMyLists.current
    fun library(open: Boolean) {
        lists.write { forgetGone() }
        inLibrary = open
    }
    if (inLibrary) {
        LibraryScreen(news(), colours, { library(false) }, open)
        return
    }
    BackHandler(typing) { focus.clearFocus() }
    val selection = remember(search) { selection { search.results.items.map { it.kept(null) } } }
    val selecting = selection.active
    BackHandler(selecting, selection::end)
    Screen(
        colours,
        if (selecting) R.drawable.ic_close else R.drawable.ic_library,
        if (selecting) R.string.close else R.string.library,
        {
            focus.clearFocus()
            if (selecting) selection.end() else library(true)
        },
        { Selecting(selection, selection.actions(), colours) { SearchField(field, colours, { typing = it }, submit = ::submit) } },
    ) { edges ->
        if (typing) {
            Suggestions(search, field, colours, edges) {
                // New text in a focused field restarts the keyboard while it hides, and the bar jumps.
                focus.clearFocus()
                field.setTextAndPlaceCursorAtEnd(it)
                submit()
            }
        } else {
            Results(search.results, list, selection, colours, edges, open)
        }
    }
}

/** A list below a floating bar: a pill, and next to it the way to another screen. The list runs behind the bar and the status bar. */
@Composable
fun Screen(
    colours: Colours,
    @DrawableRes icon: Int,
    @StringRes label: Int,
    leave: () -> Unit,
    pill: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    list: @Composable BoxScope.(edges: PaddingValues) -> Unit,
) {
    val edges = WindowInsets.safeDrawing
    // With a hardware keyboard Android always focuses something. Without a place of its own that is the field that was just left.
    Box(modifier.fillMaxSize().focusTarget().background(colours.background).windowInsetsPadding(edges.only(WindowInsetsSides.Horizontal))) {
        val free = edges.asPaddingValues()
        list(PaddingValues(top = free.calculateTopPadding(), bottom = free.calculateBottomPadding() + underBar()))
        Bar(colours, icon, label, leave, Modifier.windowInsetsPadding(edges.only(WindowInsetsSides.Bottom)), pill = pill)
    }
}

@Composable
fun BoxScope.Bar(colours: Colours, @DrawableRes icon: Int, @StringRes label: Int, leave: (() -> Unit)?, modifier: Modifier, search: (() -> Unit)? = null, delete: (() -> Unit)? = null, start: @Composable RowScope.() -> Unit = {}, pill: (@Composable () -> Unit)?) {
    val way by animateFloatAsState(if (LocalJoined.current) 1f else 0f, spring(stiffness = 700f))
    val sunk = LocalSunk.current
    val joined = { way * (1 - sunk()) }
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .drawWithCache {
                val brush = Brush.verticalGradient(listOf(colours.background.copy(alpha = 0f), colours.background))
                onDrawBehind { drawRect(brush) }
            }
            .then(modifier)
            .padding(16.dp, underBar() - BAR, 16.dp, 8.dp),
    ) {
        Spacer(
            Modifier.matchParentSize()
                .layout { measurable, constraints ->
                    val height = constraints.maxHeight + (ABOVE.toPx() * joined()).roundToInt()
                    val card = measurable.measure(Constraints.fixed(constraints.maxWidth, height))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        card.placeWithLayer(0, constraints.maxHeight - height) {
                            alpha = joined()
                            shadowElevation = 8.dp.toPx()
                            shape = RoundedCornerShape(CARD_CORNER)
                            clip = true
                        }
                    }
                }
                .ground { colours.fill },
        )
        Row(Modifier.fillMaxWidth(), Arrangement.End) {
            start()
            RoundButton(colours, R.drawable.ic_trash, R.string.delete_list, delete, joined, first = true)
            pill?.let { Box(Modifier.weight(1f).height(BAR).floats(joined).ground { colours.fill }) { it() } }
            RoundButton(colours, R.drawable.ic_search, R.string.search, search, joined)
            RoundButton(colours, icon, label, leave, joined)
        }
    }
}

/** A round part of the bar. On the card it lies flat. */
fun Modifier.floats(joined: () -> Float = { 0f }) = graphicsLayer {
    shadowElevation = 8.dp.toPx() * (1 - joined())
    shape = CircleShape
    clip = true
}

@Composable
private fun RowScope.RoundButton(colours: Colours, @DrawableRes icon: Int, @StringRes label: Int, press: (() -> Unit)?, joined: () -> Float, first: Boolean = false) =
    // Melts into the pill, which takes its place.
    AnimatedVisibility(
        press != null,
        enter = expandHorizontally(spring(stiffness = 700f), clip = false) + scaleIn(spring(stiffness = 700f)) + fadeIn(spring(stiffness = 700f)),
        exit = shrinkHorizontally(spring(stiffness = 700f), clip = false) + scaleOut(spring(stiffness = 700f)) + fadeOut(spring(stiffness = 1500f)),
    ) {
        Box(
            Modifier
                .padding(start = if (first) 0.dp else 12.dp, end = if (first) 12.dp else 0.dp)
                // On the card it stands below the cross of the mini player.
                .graphicsLayer { translationX = (if (first) 4 else -4).dp.toPx() * joined() }
                .clickable(role = Role.Button) { press?.invoke() }
                .size(BAR)
                .floats(joined)
                .ground { colours.fill },
            Alignment.Center,
        ) { Icon(icon, stringResource(label), colours.text) }
    }

/** The content of a pill that switches between the pages of [pager]. A swipe on it changes them from everywhere, one on a page only where nothing takes the swipe. */
@Composable
fun Tabs(pager: PagerState, tabs: List<Pair<Int, Int>>, colours: Colours, choose: (Int) -> Unit) = Row(
    Modifier.fillMaxSize().scrollable(pager, Orientation.Horizontal, reverseDirection = true, flingBehavior = PagerDefaults.flingBehavior(pager)).padding(4.dp).selectableGroup().drawBehind {
        val chosen = Size(size.width / tabs.size, size.height)
        val at = pager.currentPage + pager.currentPageOffsetFraction
        drawRoundRect(colours.chosen, Offset(at * chosen.width, 0f), chosen, CornerRadius(chosen.height / 2))
    },
) {
    tabs.forEachIndexed { index, (icon, name) ->
        Box(
            Modifier.weight(1f).fillMaxHeight().selectable(index == pager.targetPage, role = Role.Tab) { choose(index) },
            Alignment.Center,
        ) { Icon(icon, stringResource(name), colours.text) }
    }
}

/** Choosing the page that shows takes its [list] back to the start. */
suspend fun PagerState.choose(page: Int, list: LazyGridState) =
    if (page == targetPage) list.animateScrollToItem(0) else animateScrollToPage(page, animationSpec = spring(stiffness = 500f))

@Composable
private fun Suggestions(search: Search, field: TextFieldState, colours: Colours, edges: PaddingValues, pick: (String) -> Unit) {
    var suggestions by remember { mutableStateOf(emptyList<AnnotatedString>()) }
    LaunchedEffect(field, colours) {
        snapshotFlow { field.text.trim().toString() }.collectLatest { typed ->
            suggestions = search.suggestions(typed).filterNot { it.equals(typed, true) }.map {
                buildAnnotatedString {
                    append(it)
                    val at = it.indexOf(typed, ignoreCase = true)
                    if (at >= 0) addStyle(SpanStyle(colours.text, fontWeight = FontWeight.SemiBold), at, at + typed.length)
                }
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = edges, reverseLayout = true) {
        items(suggestions) {
            // Starts where the text in the field does.
            Box(
                Modifier.fillMaxWidth().clickable { pick(it.text) }.heightIn(min = 48.dp).padding(start = 48.dp + 16.dp, end = 16.dp + 16.dp),
                Alignment.CenterStart,
            ) {
                BasicText(it, style = bodyType.copy(colours.secondary), overflow = TextOverflow.StartEllipsis, maxLines = 1)
            }
        }
    }
}

@Composable
fun LoadAhead(feed: Feed<*>, list: LazyGridState, ahead: Int = 10, shown: () -> Int = { feed.items.size }) = LaunchedEffect(feed, list) {
    snapshotFlow {
        val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        (feed.rest as? Feed.Rest.More)?.takeIf { last >= shown() - ahead }
    }.filterNotNull().collect(feed::more)
}

@Composable
private fun Results(results: Feed<SearchResult>, list: LazyGridState, selection: Selection<Kept>, colours: Colours, edges: PaddingValues, open: (String) -> Unit) {
    LoadAhead(results, list)
    if (results.items.isEmpty()) Rest(results, Missing.Results, colours, Modifier.fillMaxSize().padding(edges))
    else Videos(list, colours, edges) {
        items(results.items, { it.id }, contentType = { "video" }) { Result(it, selection, colours, open) }
        item(span = { GridItemSpan(maxLineSpan) }, contentType = "rest") { Rest(results, Missing.Results, colours, Modifier.fillMaxWidth()) }
    }
}

/** Fades out what runs up to the top edge. */
fun Modifier.shade(colours: Colours, height: Dp) = drawWithCache {
    val shade = Size(size.width, height.toPx())
    val brush = Brush.verticalGradient(0f to colours.background, 0.6f to colours.background.copy(alpha = 0.8f), 1f to colours.background.copy(alpha = 0f), endY = shade.height)
    onDrawWithContent {
        drawContent()
        drawRect(brush, size = shade)
    }
}

/** Draws from the moment a finger lands. Otherwise Android still runs the app on its slow cores when the list starts to move, and that frame is late. */
@Composable
private fun Modifier.awake(): Modifier {
    var frame by remember { mutableLongStateOf(0) }
    return pointerInput(Unit) {
        coroutineScope {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, PointerEventPass.Initial)
                this@coroutineScope.launch { repeat(20) { withFrameNanos { frame = it } } }
            }
        }
    }.drawBehind { frame }
}

@Composable
fun Videos(list: LazyGridState, colours: Colours, edges: PaddingValues, head: Dp = 8.dp, width: Dp = 328.dp, gap: Dp = 16.dp, content: LazyGridScope.() -> Unit) {
    ClosesSwipe(list)
    LazyVerticalGrid(
        GridCells.Adaptive(width),
        Modifier.fillMaxSize().awake().shade(colours, edges.calculateTopPadding() + 8.dp),
        list,
        PaddingValues(16.dp, edges.calculateTopPadding() + head, 16.dp, edges.calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
        cacheWindow = LazyLayoutCacheWindow(1 / 3f, 1 / 3f),
        content = content,
    )
}

@Composable
fun Result(video: SearchResult, selection: Selection<Kept>, colours: Colours, open: (String) -> Unit) = SwipeableVideo(
    video.id,
    selection,
    colours,
    { open(video.id) },
    video = { video.kept(null) },
) { picture ->
    Column {
        Thumbnail(video, 8.dp, colours, picture)
        BasicText(video.title, Modifier.padding(top = 8.dp, bottom = 4.dp), titleType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
            val style = metaType.copy(colours.secondary)
            BasicText(video.channel.orEmpty(), Modifier.weight(1f), style, overflow = TextOverflow.Ellipsis, maxLines = 1)
            video.age?.let { BasicText(it, style = style, maxLines = 1) }
        }
    }
}

@Composable
fun Thumbnail(video: SearchResult, edge: Dp, colours: Colours, modifier: Modifier, shape: Float = 16f / 9) =
    Box(modifier.aspectRatio(shape)) {
        AsyncImage(
            video.thumbnail,
            null,
            Modifier.fillMaxSize(),
            transform = {
                when (it) {
                    is State.Success -> it.copy(Rounded(Cropped(it.result.image.toBitmap().asImageBitmap())))
                    is State.Loading -> it.copy(Rounded(SolidColor(colours.fill)))
                    is State.Error -> it.copy(Rounded(SolidColor(colours.fill)))
                    State.Empty -> it
                }
            },
            contentScale = ContentScale.Crop,
        )
        video.length?.let { Badge(it, edge) }
    }

/** Clipping a picture instead costs the GPU more than drawing it. */
private class Rounded(private val brush: Brush) : Painter() {
    override val intrinsicSize = Size.Unspecified
    override fun DrawScope.onDraw() = drawRoundRect(brush, cornerRadius = CornerRadius(12.dp.toPx()))
}

private class Cropped(private val image: ImageBitmap) : ShaderBrush() {
    override fun createShader(size: Size) = ImageShader(image).apply {
        val scale = maxOf(size.width / image.width, size.height / image.height)
        setLocalMatrix(
            Matrix().apply {
                setScale(scale, scale)
                postTranslate((size.width - image.width * scale) / 2, (size.height - image.height * scale) / 2)
            },
        )
    }
}

@Composable
fun BoxScope.Badge(text: String, edge: Dp) = BasicText(
    text,
    Modifier.align(Alignment.BottomEnd).padding(edge).background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
    timeType.copy(Color.White),
)

enum class Missing(@param:DrawableRes val icon: Int, @param:StringRes val text: Int) {
    Results(R.drawable.ic_search, R.string.no_results),
    Videos(R.drawable.ic_new, R.string.no_videos),
    Lists(R.drawable.ic_lists, R.string.no_lists),
    Posts(R.drawable.ic_posts, R.string.no_posts),
    ;

    fun unless(searched: Boolean) = if (searched) Results else this
}

@Composable
fun Rest(feed: Feed<*>, missing: Missing, colours: Colours, modifier: Modifier, none: Boolean = feed.items.isEmpty()) {
    val rest = feed.rest
    val style = bodyType.copy(colours.secondary)
    Box(modifier, Alignment.Center) {
        when {
            rest is Feed.Rest.Failed -> {
                val reason = stringResource(rest.reason)
                ShowAtTop(remember(rest) { Message(reason) })
                Retry(style, rest.retry)
            }
            rest == Feed.Rest.Loading -> BasicText(stringResource(R.string.loading), Modifier.padding(16.dp), style)
            rest == Feed.Rest.End && none -> Empty(missing.icon, missing.text, colours, Modifier.padding(16.dp))
        }
    }
}

val nameKeyboard = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done)

/** A field is only in use while the keyboard shows. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EndsWithKeyboard() {
    val keyboard = WindowInsets.isImeVisible
    val focus = LocalFocusManager.current
    LaunchedEffect(keyboard) { if (!keyboard) focus.clearFocus() }
}

@Composable
fun SearchField(field: TextFieldState, colours: Colours, onTyping: (Boolean) -> Unit, start: Boolean = false, name: Boolean = false, submit: () -> Unit) {
    val style = bodyType.copy(colours.text)
    val focus = remember { FocusRequester() }
    EndsWithKeyboard()
    LaunchedEffect(Unit) { if (start) focus.requestFocus() }
    BasicTextField(
        field,
        Modifier.focusRequester(focus).onFocusChanged { onTyping(it.isFocused) },
        textStyle = style,
        keyboardOptions = if (name) nameKeyboard else KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = { submit() },
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(colours.text),
        decorator = { input ->
            Row(
                Modifier.fillMaxSize().padding(start = 16.dp, end = 4.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                if (!name) Icon(R.drawable.ic_search, null, colours.secondary)
                Box(Modifier.weight(1f)) {
                    if (field.text.isEmpty()) BasicText(stringResource(if (name) R.string.name else R.string.search), style = style.copy(colours.secondary))
                    input()
                }
                if (field.text.isNotEmpty() && !name) {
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
fun Icon(@DrawableRes id: Int, label: String?, colour: Color, modifier: Modifier = Modifier) =
    Image(painterResource(id), label, modifier, colorFilter = ColorFilter.tint(colour))
