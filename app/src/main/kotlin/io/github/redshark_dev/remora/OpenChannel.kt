package io.github.redshark_dev.remora

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.redshark_dev.remora.youtube.Batch
import io.github.redshark_dev.remora.youtube.ChannelInfo
import io.github.redshark_dev.remora.youtube.Kind
import io.github.redshark_dev.remora.youtube.Order
import io.github.redshark_dev.remora.youtube.Playlist
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.YouTube
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class Category { Videos, Shorts, Lists, Posts }

/** What slides over the page from the right. */
enum class Inner { Info, Section, List }

/** The lists of one kind. */
class Section(val kind: Kind, val lists: Feed<Playlist>) {
    val state = LazyGridState()
}

class OpenList(val playlist: Playlist, val videos: Feed<SearchResult>) {
    val state = LazyGridState()
}

/** The page of a channel. Starts with what the place it was opened from already knows. */
class OpenChannel(private val youtube: YouTube, private val scope: CoroutineScope, val id: String, name: String, picture: String?, subscribers: String? = null) {
    var name by mutableStateOf(name)
        private set
    var picture by mutableStateOf(picture)
        private set
    var banner by mutableStateOf<String?>(null)
        private set
    var subscribers by mutableStateOf(subscribers)
        private set
    var line by mutableStateOf<String?>(null)
        private set
    var info by mutableStateOf<ChannelInfo?>(null)
        private set
    var infoFailure by mutableStateOf<Int?>(null)
        private set
    private val shown = mutableSetOf<Inner>()
    private var token: String? = null
    private var loadingInfo: Job? = null

    /** Only those the channel has, `null` until that is known. */
    var categories by mutableStateOf<List<Category>?>(null)
        private set
    val pager = PagerState { categories.orEmpty().size.coerceAtLeast(1) }
    var orders by mutableStateOf(emptyList<Order>())
        private set
    var order by mutableStateOf<Order?>(null)
        private set
    private var videos by mutableStateOf(Feed(scope, R.string.loading_failed, youtube::moreOfChannel))
    private val feeds = mutableMapOf<Order?, Feed<SearchResult>>()
    private val videoList = LazyGridState()
    private val shorts = Feed(scope, R.string.loading_failed, youtube::moreOfChannel)
    private val shortList = LazyGridState()
    var sections by mutableStateOf(emptyList<Section>())
        private set
    private val sectionList = LazyGridState()
    var section by mutableStateOf<Section?>(null)
        private set
    var openList by mutableStateOf<OpenList?>(null)
        private set
    val posts = Feed(scope, R.string.loading_failed, youtube::morePosts)
    private val postList = LazyGridState()
    var searching by mutableStateOf(false)
        private set
    val query = TextFieldState()
    private var found by mutableStateOf<Feed<SearchResult>?>(null)
    private val foundList = LazyGridState()
    private val foundShorts by derivedStateOf { shorts.items.matching { it.title } }
    val foundLists by derivedStateOf { sections.flatMap { it.lists.items }.distinctBy { it.id }.matching { it.title } }
    val foundPosts by derivedStateOf { posts.items.matching { post -> post.text.joinToString("") { it.text } } }

    init {
        videos.start(::load)
    }

    private fun <T> List<T>.matching(text: (T) -> String): List<T> {
        val words = query.text.split(' ')
        return filter { item -> text(item).let { text -> words.all { text.contains(it, ignoreCase = true) } } }
    }

    fun category(page: Int) = categories?.getOrNull(page) ?: Category.Videos

    fun searched(category: Category) = if (category == Category.Videos) found != null else query.text.isNotBlank()

    fun feed(category: Category) = if (category == Category.Shorts) shorts else found ?: videos

    fun shown(category: Category) = if (category == Category.Shorts) foundShorts else feed(category).items

    fun list(category: Category) = when {
        searched(category) -> foundList
        category == Category.Videos -> videoList
        category == Category.Shorts -> shortList
        category == Category.Lists -> sectionList
        else -> postList
    }

    fun loadShorts() {
        if (shorts.rest == null) shorts.start { youtube.channelShorts(id) }
    }

    fun loadLists() = sections.forEach { section ->
        if (section.lists.rest == null) section.lists.start { youtube.channelLists(id, section.kind) }
    }

    fun loadPosts() {
        if (posts.rest == null) posts.start { youtube.channelPosts(id) }
    }

    fun open(section: Section) {
        this.section = section
    }

    fun open(playlist: Playlist) {
        if (openList?.playlist?.id == playlist.id) return
        openList = OpenList(playlist, Feed(scope, R.string.loading_failed, youtube::moreOfPlaylist).apply { start { youtube.playlist(playlist.id) } })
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
    }

    fun shows(inner: Inner) = inner in shown

    fun show(inner: Inner, shown: Boolean) {
        if (shown) this.shown += inner else this.shown -= inner
        if (shown && inner == Inner.Info && info == null) loadInfo()
    }

    fun reset() {
        shown.clear()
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

    private fun feed(first: () -> Batch<SearchResult>) = Feed(scope, R.string.loading_failed, youtube::moreOfChannel).apply { start(first) }

    private fun load(): Batch<SearchResult> {
        val page = youtube.channelPage(id)
        name = page.name ?: name
        picture = page.picture ?: picture
        banner = page.banner
        subscribers = page.subscribers ?: subscribers
        token = page.info
        line = page.line.takeIf { token != null }
        orders = page.orders
        order = page.orders.firstOrNull()
        sections = page.lists.map { Section(it, Feed(scope, R.string.loading_failed, youtube::moreLists)) }
        categories = buildList {
            if (page.orders.isNotEmpty()) add(Category.Videos)
            if (page.shorts) add(Category.Shorts)
            if (page.lists.isNotEmpty()) add(Category.Lists)
            if (page.posts) add(Category.Posts)
        }
        return page.videos
    }
}
