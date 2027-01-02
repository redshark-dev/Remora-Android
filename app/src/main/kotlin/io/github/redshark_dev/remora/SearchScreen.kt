package io.github.redshark_dev.remora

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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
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
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.redshark_dev.remora.youtube.Owner
import io.github.redshark_dev.remora.youtube.SearchResult
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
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
fun SearchScreen(search: Search, news: () -> News, history: () -> OpenHistory, open: (SearchResult, Reel?) -> Unit) {
    val colours = systemColours()
    val field = rememberTextFieldState()
    val list = rememberLazyGridState()
    val start = rememberLazyGridState()
    val home = LocalHome.current
    val watched = LocalWatched.current
    val searches = LocalSearches.current
    val downloads = LocalDownloads.current
    val focus = LocalFocusManager.current
    var typing by remember { mutableStateOf(false) }
    fun submit() {
        val query = field.text.trim().toString()
        if (query.isEmpty()) return
        focus.clearFocus()
        list.requestScrollToItem(0)
        Steps.add(Step.Searched)
        search.search(query)
        searches.remember(query)
    }

    val startShelf = LocalSettings.current[startPage].shelf
    /** The shelf the library opens on, `null` while it is closed. */
    var shelf by rememberSaveable { mutableStateOf(startShelf) }
    val lists = LocalMyLists.current
    fun library(at: Int?) {
        lists.write { forgetGone() }
        Steps.add(if (at == null) Step.LibraryClosed else Step.LibraryOpened)
        shelf = at
    }
    LaunchedEffect(search.asked) {
        if (search.asked == null) return@LaunchedEffect
        if (shelf != null) library(null)
        home.asking = false
    }
    shelf?.let { return LibraryScreen(it, news(), history(), colours, { library(null) }, open) }
    if (home.asking) return Question(search, colours)
    val scope = rememberCoroutineScope()
    val settings = rememberSaveable(saver = Saver({ it.open }, { Sheet(scope, it) })) { Sheet(scope) }
    val page = rememberSaveable(saver = Saver({ it.open }, { Sheet(scope, it && news().channel != null, whole = true) })) { Sheet(scope, whole = true) }
    // The news are first asked for once a channel opens, so the start does not wait for them.
    LaunchedEffect(page) { snapshotFlow { page.visible }.drop(1).collect { if (!it) news().closeChannel() } }
    val openChannel = { owner: Owner ->
        focus.clearFocus()
        news().open(owner)
        page.show()
    }
    LaunchedEffect(settings.open) {
        if (settings.open) {
            Steps.add(Step.SettingsOpened)
            return@LaunchedEffect
        }
        watched.clear()
        searches.clear()
        home.forget()
        downloads.clear()
    }
    val empty = search.results.rest == null
    BackHandler(!empty) {
        field.clearText()
        search.results.clear()
    }
    BackHandler(typing) { focus.clearFocus() }
    val selection = remember(search) { selection { (if (search.results.rest == null) home.feed else search.results).items.map { it.kept(null) } } }
    val selecting = selection.active
    BackHandler(selecting, selection::end)
    val seen = LocalSeen.current
    LaunchedEffect(search.asked) {
        val text = search.asked ?: return@LaunchedEffect
        settings.close()
        page.close()
        selection.end()
        field.setTextAndPlaceCursorAtEnd(text)
        submit()
        search.asked = null
    }
    Screen(
        colours,
        if (selecting) R.drawable.ic_close else R.drawable.ic_library,
        if (selecting) R.string.close else R.string.library,
        {
            focus.clearFocus()
            if (selecting) selection.end() else library(0)
        },
        { Selecting(selection, selection.actions { it }, colours) { SearchField(field, colours, { typing = it }, submit = ::submit) } },
        Modifier.under(page).below(settings),
    ) { edges ->
        if (typing) {
            Suggestions(search, field, colours, edges) {
                // New text in a focused field restarts the keyboard while it hides, and the bar jumps.
                focus.clearFocus()
                field.setTextAndPlaceCursorAtEnd(it)
                submit()
            }
        } else CompositionLocalProvider(LocalOpenChannel provides openChannel, LocalSeen provides { seen() && !settings.visible && !page.visible }) {
            if (empty) HomePage(start, selection, colours, edges, settings::show, open)
            else Results(search.results, list, selection, colours, edges, open)
        }
    }
    InnerPage(settings, colours) { SettingsScreen(settings, colours) }
    if (page.visible) ChannelOver(news(), news().channels.collectAsState(null).value, page, 1f, colours, open)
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
    search: (() -> Unit)? = null,
    list: @Composable BoxScope.(edges: PaddingValues) -> Unit,
) {
    val edges = WindowInsets.safeDrawing
    // With a hardware keyboard Android always focuses something. Without a place of its own that is the field that was just left.
    Box(modifier.fillMaxSize().focusTarget().background(colours.background).windowInsetsPadding(edges.only(WindowInsetsSides.Horizontal))) {
        val free = edges.asPaddingValues()
        list(PaddingValues(top = free.calculateTopPadding(), bottom = free.calculateBottomPadding() + underBar()))
        Bar(colours, icon, label, leave, Modifier.windowInsetsPadding(edges.only(WindowInsetsSides.Bottom)), search, pill = pill)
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
    val searches = LocalSearches.current
    val settings = LocalSettings.current
    val list = rememberLazyListState()
    var mine by remember { mutableStateOf(emptyList<String>()) }
    var theirs by remember { mutableStateOf(emptyList<String>()) }
    /** Out of the storage at once. Until the field is left they can be brought back. */
    var gone by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(searches) { mine = searches.all() }
    LaunchedEffect(field) {
        snapshotFlow { field.text.trim().toString() }.collectLatest {
            list.requestScrollToItem(0)
            theirs = if (settings[Switch.SuggestWhileTyping]) search.suggestions(it) else emptyList()
        }
    }
    ClosesSwipe(list)
    val typed = field.text.trim().toString()
    LazyColumn(Modifier.fillMaxSize(), list, edges, reverseLayout = true) {
        items(offers(typed, mine, theirs)) { offer ->
            val text = offer.text
            if (!offer.mine) return@items Suggestion(offer, typed, colours, Modifier.clickable { pick(text) })
            val removed = text in gone
            fun mark(away: Boolean) {
                gone = if (away) gone + text else gone - text
                searches.keep(mine - gone)
            }
            key(text) {
                Swipeable(
                    listOf(
                        if (removed) SwipeAction(R.string.bring_back, { R.drawable.ic_undo }) { mark(false) }
                        else SwipeAction(R.string.remove, { R.drawable.ic_close }) { mark(true) },
                    ),
                    colours,
                    { if (removed) mark(false) else pick(text) },
                    named = false,
                ) { Suggestion(offer, typed, colours, Modifier.graphicsLayer { alpha = if (removed) FADED else 1f }) }
            }
        }
    }
}

/** Its icon and its text start where those in the field do. */
@Composable
private fun Suggestion(offer: Offer, typed: String, colours: Colours, modifier: Modifier) =
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp + 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (offer.mine) Icon(R.drawable.ic_history, null, colours.secondary) else Spacer(Modifier.size(20.dp))
        Offered(offer.text, typed, colours)
    }

/** What was [typed] stands out. */
@Composable
fun Offered(offer: String, typed: String, colours: Colours) {
    val text = buildAnnotatedString {
        append(offer)
        val at = offer.indexOf(typed, ignoreCase = true)
        if (typed.isNotEmpty() && at >= 0) addStyle(SpanStyle(colours.text, fontWeight = FontWeight.SemiBold), at, at + typed.length)
    }
    BasicText(text, style = bodyType.copy(if (typed.isEmpty()) colours.text else colours.secondary), overflow = TextOverflow.StartEllipsis, maxLines = 1)
}

@Composable
fun LoadAhead(feed: Feed<*>, list: LazyGridState, ahead: Int = 10, shown: () -> Int = { feed.items.size }) = LaunchedEffect(feed, list) {
    snapshotFlow {
        val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        (feed.rest as? Feed.Rest.More)?.takeIf { last >= shown() - ahead }
    }.filterNotNull().collect(feed::more)
}

@Composable
private fun Results(results: Feed<SearchResult>, list: LazyGridState, selection: Selection<Kept>, colours: Colours, edges: PaddingValues, open: (SearchResult, Reel?) -> Unit) {
    LoadAhead(results, list)
    val request = results.request
    val light = light(request)
    val none = results.items.isEmpty()
    FeedVideos(list, colours, edges) {
        entries(light, request != null, list, results.items, { it.id }, "video", { index, row -> FeedShape(light, index, row, colours) }) { FeedVideo(it, selection, colours) { video -> open(video, Reel(video.id, results.items, results)) } }
        if (!none) wide("rest") { Rest(results, light, Missing.Results, colours, Modifier.fillMaxWidth()) }
    }
    if (none) Rest(results, light, Missing.Results, colours, Modifier.fillMaxSize().padding(edges))
}

/** Fades out what runs up to the top edge. */
fun Modifier.shade(colours: Colours, height: Dp, runs: () -> Boolean = { true }) = drawWithCache {
    val shade = Size(size.width, height.toPx())
    val brush = Brush.verticalGradient(0f to colours.background, 0.6f to colours.background.copy(alpha = 0.8f), 1f to colours.background.copy(alpha = 0f), endY = shade.height)
    onDrawWithContent {
        drawContent()
        if (runs()) drawRect(brush, size = shade)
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
fun Videos(list: LazyGridState, colours: Colours, edges: PaddingValues, head: Dp = 8.dp, width: Dp = 328.dp, gap: Dp = 16.dp, between: Dp = LARGE_GAP, content: LazyGridScope.() -> Unit) {
    ClosesSwipe(list)
    LazyVerticalGrid(
        GridCells.Adaptive(width),
        Modifier.fillMaxSize().awake().shade(colours, edges.calculateTopPadding() + 8.dp) { list.canScrollBackward },
        list,
        PaddingValues(16.dp, edges.calculateTopPadding() + head, 16.dp, edges.calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(between),
        horizontalArrangement = Arrangement.spacedBy(gap),
        cacheWindow = LazyLayoutCacheWindow(1 / 3f, 1 / 3f),
        content = content,
    )
}

enum class Missing(@param:DrawableRes val icon: Int, @param:StringRes val text: Int) {
    Results(R.drawable.ic_search, R.string.no_results),
    Videos(R.drawable.ic_new, R.string.no_videos),
    Lists(R.drawable.ic_lists, R.string.no_lists),
    Posts(R.drawable.ic_posts, R.string.no_posts),
    Comments(R.drawable.ic_comments, R.string.no_comments),
    Chat(R.drawable.ic_chat_replay, R.string.no_messages),
    ;

    fun unless(searched: Boolean) = if (searched) Results else this
}

@Composable
fun Rest(feed: Feed<*>, light: Light, missing: Missing, colours: Colours, modifier: Modifier, none: Boolean = feed.items.isEmpty()) {
    val rest = feed.rest
    val style = bodyType.copy(colours.secondary)
    Box(modifier, Alignment.Center) {
        when {
            rest is Feed.Rest.Failed -> Failure(rest, colours)
            rest is Feed.Rest.Loading && feed.request != null -> Late(light, colours, rest.retry)
            rest is Feed.Rest.Loading -> BasicText(stringResource(R.string.loading), Modifier.padding(16.dp), style)
            rest == Feed.Rest.End && none -> Empty(missing.icon, missing.text, colours, Modifier.padding(16.dp))
        }
    }
}

@Composable
fun Failure(failed: Feed.Rest.Failed, colours: Colours) {
    val reason = stringResource(failed.reason)
    ShowAtTop(remember(failed) { Message(reason) })
    Retry(bodyType.copy(colours.text), failed.retry)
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
fun SearchField(field: TextFieldState, colours: Colours, onTyping: (Boolean) -> Unit, start: Boolean = false, name: Boolean = false, @StringRes hint: Int = if (name) R.string.name else R.string.search, submit: () -> Unit) {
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
                    if (field.text.isEmpty()) BasicText(stringResource(hint), style = style.copy(colours.secondary))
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
