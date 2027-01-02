package io.github.redshark_dev.remora

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import io.github.redshark_dev.remora.youtube.Batch
import io.github.redshark_dev.remora.youtube.ChannelInfo
import io.github.redshark_dev.remora.youtube.Kind
import io.github.redshark_dev.remora.youtube.Order
import io.github.redshark_dev.remora.youtube.Owner
import io.github.redshark_dev.remora.youtube.Playlist
import io.github.redshark_dev.remora.youtube.Post
import io.github.redshark_dev.remora.youtube.PostComments
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.Sort
import io.github.redshark_dev.remora.youtube.YouTube
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class Category { Videos, Shorts, Lists, Posts }

/** What slides over the page from the right. */
enum class Inner { Info, List }

/** The lists of one kind. */
class Section(val kind: Kind, val lists: Feed<Playlist>)

/** Shows the page of a channel. `null` on such a page itself. */
val LocalOpenChannel = compositionLocalOf<((Owner) -> Unit)?> { null }

/** The page of a channel. Starts with what the place it was opened from already knows, and with a [linked] post on its posts, that one first. */
class OpenChannel(private val youtube: YouTube, private val taps: PostTaps, private val hiding: Shorts, private val scope: CoroutineScope, val id: String, name: String, picture: String?, subscribers: String? = null, private val linked: Post? = null) {
    var name by mutableStateOf(name)
        private set
    var picture by mutableStateOf(picture)
        private set
    var banner by mutableStateOf<String?>(null)
        private set
    var subscribers by mutableStateOf(subscribers)
        private set
    var info by mutableStateOf<ChannelInfo?>(null)
        private set
    var infoFailure by mutableStateOf<Int?>(null)
        private set
    var line by mutableStateOf<String?>(null)
        private set
    private val shown = mutableSetOf<Inner>()
    private var token by mutableStateOf<String?>(null)
    val hasInfo get() = token != null
    private var loadingInfo by mutableStateOf<Job?>(null)

    /** What [info] waits for, another one for each try. */
    val askingInfo get() = if (info == null && infoFailure == null) loadingInfo ?: this else null

    /** Only those the channel has, `null` until that is known. */
    val categories by derivedStateOf { offered?.filterNot { it == Category.Shorts && hiding.on } }
    private var offered by mutableStateOf<List<Category>?>(null)

    /** Asked for the first time, or again after an error. */
    val waiting get() = categories == null && videos.rest !is Feed.Rest.Failed
    var pager by mutableStateOf(pager(0))
        private set

    /** Of the first page, whatever [order] shows. */
    var latest by mutableStateOf(emptyList<SearchResult>())
        private set
    var orders by mutableStateOf(emptyList<Order>())
        private set
    var order by mutableStateOf<Order?>(null)
        private set
    private var videos by mutableStateOf(Feed(scope, R.string.loading_failed, youtube::moreOfChannel, hiding::hides))
    private val feeds = mutableMapOf<Order?, Feed<SearchResult>>()
    private val videoList = LazyGridState()
    private val shorts = Feed(scope, R.string.loading_failed, youtube::moreOfChannel)
    private val shortList = LazyGridState()
    var sections by mutableStateOf(emptyList<Section>())
        private set
    private val sectionList = LazyGridState()

    /** A kind shows once all of those above it is there, or it would jump. One that failed holds up nothing. */
    val shownSections by derivedStateOf {
        val loading = sections.indexOfFirst { it.lists.rest != Feed.Rest.End && it.lists.rest !is Feed.Rest.Failed }
        if (loading < 0) sections else sections.take(loading + 1)
    }
    var openList by mutableStateOf<OpenList?>(null)
        private set
    val posts = Feed(scope, R.string.loading_failed, youtube::morePosts)
    private val postList = LazyGridState()

    /** By the post. There before the first posts are. */
    var tapped by mutableStateOf(emptyMap<String, PostTap>())
        private set
    var comments by mutableStateOf<OpenComments?>(null)
        private set
    var searching by mutableStateOf(false)
        private set
    val query = TextFieldState()
    private var found by mutableStateOf<Feed<SearchResult>?>(null)
    private val foundList = LazyGridState()

    /** How much of what is above it each list has folded away. */
    private val folds = mutableStateMapOf<ScrollableState, Float>()
    private val foundShorts by derivedStateOf { shorts.items.matching(query.text) { it.title } }
    val foundLists by derivedStateOf { sections.flatMap { it.lists.items }.distinctBy { it.id }.matching(query.text) { it.title } }
    val foundPosts by derivedStateOf {
        posts.items.matching(query.text) { post -> post.text.joinToString("") { it.text } }
            .map { if (it.video?.let(hiding::hides) == true) it.copy(video = null) else it }
    }

    init {
        videos.start(::load)
    }

    fun category(page: Int) = categories?.getOrNull(page) ?: if (linked == null) Category.Videos else Category.Posts

    fun searched(category: Category) = if (category == Category.Videos) found != null else query.text.isNotBlank()

    fun feed(category: Category) = if (category == Category.Shorts) shorts else found ?: videos

    fun shown(category: Category) = if (category == Category.Shorts) foundShorts else feed(category).items

    fun list(category: Category) = if (searched(category)) foundList else ownList(category)

    /** `null` for one that was never scrolled. The results of a search take over what the list had. */
    fun folded(list: ScrollableState): Float? = folds[list] ?: if (list === foundList) folds[ownList(category(pager.currentPage))] else null

    fun fold(list: ScrollableState, by: Float) {
        folds[list] = by
    }

    private fun ownList(category: Category) = when (category) {
        Category.Videos -> videoList
        Category.Shorts -> shortList
        Category.Lists -> sectionList
        Category.Posts -> postList
    }

    fun loadShorts() {
        if (shorts.rest == null) shorts.start { youtube.channelShorts(id) }
    }

    fun loadLists() = sections.forEach { section ->
        if (section.lists.rest == null) section.lists.start { youtube.channelLists(id, section.kind) }
    }

    fun loadPosts() {
        if (posts.rest == null) posts.start {
            tapped = taps.all().associateBy { it.post }
            val page = youtube.channelPosts(id)
            // Only there is the number of its comments.
            if (linked == null) page else Batch(listOf(page.items.find { it.id == linked.id } ?: linked) + page.items, page.next)
        }
    }

    fun tap(tap: PostTap) {
        tapped += tap.post to tap
        scope.launch(storage) { taps.put(tap) }
    }

    fun open(post: PostComments) {
        comments = ofPost(youtube, post, scope)
    }

    fun closeComments() {
        comments = null
    }

    fun kept(playlist: Playlist) = KeptPlaylist(playlist.id, playlist.title, name, playlist.count, playlist.thumbnail, 0)

    fun open(playlist: KeptPlaylist) {
        if (openList?.id != playlist.id) openList = openPlaylist(youtube, hiding, scope, playlist)
    }

    fun show(order: Order) {
        feeds[this.order] = videos
        this.order = order
        videos = feeds.getOrPut(order) { feed { youtube.channelVideos(id, order) } }
        videoList.requestScrollToItem(0)
    }

    fun startSearch() {
        searching = true
    }

    /** YouTube searches the videos on Enter, everything else is filtered while typing. */
    fun typed() {
        if (query.text.isEmpty()) found = null
        if (category(pager.currentPage) != Category.Videos) foundList.requestScrollToItem(0)
    }

    fun search() {
        if (category(pager.currentPage) != Category.Videos) return
        val query = query.text.trim().toString()
        if (query.isEmpty()) return
        found = feed { youtube.searchChannel(id, query) }
        foundList.requestScrollToItem(0)
    }

    fun endSearch() {
        searching = false
        query.clearText()
        found = null
        folds -= foundList
    }

    fun shows(inner: Inner) = inner in shown

    fun show(inner: Inner, shown: Boolean) {
        if (shown) this.shown += inner else this.shown -= inner
        if (shown && inner == Inner.Info && info == null) loadInfo()
    }

    fun reset() {
        shown.clear()
        comments = null
        endSearch()
    }

    fun loadInfo() {
        val token = token ?: return
        infoFailure = null
        loadingInfo?.cancel()
        loadingInfo = scope.launch {
            try {
                info = scope.request { youtube.channelInfo(token) }
            } catch (_: IOException) {
                infoFailure = R.string.no_connection
            } catch (_: IllegalArgumentException) {
                infoFailure = R.string.loading_failed
            }
        }
    }

    private fun feed(first: () -> Batch<SearchResult>) = Feed(scope, R.string.loading_failed, youtube::moreOfChannel, hiding::hides).apply { start(first) }

    private fun load(): Batch<SearchResult> {
        val page = youtube.channelPage(id)
        name = page.name ?: name
        picture = page.picture ?: picture
        banner = page.banner
        subscribers = page.subscribers ?: subscribers
        token = page.info
        line = page.line.takeIf { token != null }
        latest = if (page.orders.firstOrNull()?.sort == Sort.Latest) page.videos.items else emptyList()
        orders = page.orders
        order = page.orders.firstOrNull()
        sections = page.lists.map { Section(it, Feed(scope, R.string.loading_failed, youtube::moreLists)) }
        // At once, or the pager would leave the page that the new categories have yet to give it.
        Snapshot.withMutableSnapshot {
            offered = buildList {
                if (page.orders.isNotEmpty()) add(Category.Videos)
                if (page.shorts) add(Category.Shorts)
                if (page.lists.isNotEmpty()) add(Category.Lists)
                if (page.posts || linked != null) add(Category.Posts)
            }
            if (linked != null) pager = pager(categories.orEmpty().indexOf(Category.Posts))
        }
        return page.videos
    }

    private fun pager(at: Int) = PagerState(at) { categories.orEmpty().size.coerceAtLeast(1) }
}
