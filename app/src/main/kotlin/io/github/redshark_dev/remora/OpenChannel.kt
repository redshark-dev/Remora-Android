package io.github.redshark_dev.remora

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.redshark_dev.remora.youtube.ChannelInfo
import io.github.redshark_dev.remora.youtube.Order
import io.github.redshark_dev.remora.youtube.SearchPage
import io.github.redshark_dev.remora.youtube.YouTube
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class Category { Videos, Shorts }

/** The page of a channel. Starts with what the place it was opened from already knows. */
class OpenChannel(private val youtube: YouTube, private val scope: CoroutineScope, val id: String, val name: String, picture: String?, subscribers: String? = null) {
    var picture by mutableStateOf(picture)
        private set
    var subscribers by mutableStateOf(subscribers)
        private set
    var line by mutableStateOf<String?>(null)
        private set
    var info by mutableStateOf<ChannelInfo?>(null)
        private set
    var infoFailure by mutableStateOf<Int?>(null)
        private set
    var showsInfo = false
        private set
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
    private var videos by mutableStateOf(feed(::load))
    private val feeds = mutableMapOf<Order?, Feed>()
    private val videoList = LazyGridState()
    private val shorts = Feed(scope, R.string.loading_failed, youtube::moreOfChannel)
    private val shortList = LazyGridState()
    var searching by mutableStateOf(false)
        private set
    val query = TextFieldState()
    private var found by mutableStateOf<Feed?>(null)
    private val foundList = LazyGridState()
    private val titled by derivedStateOf {
        val words = query.text.split(' ')
        shorts.videos.filter { short -> words.all { short.title.contains(it, ignoreCase = true) } }
    }

    fun category(page: Int) = categories?.getOrNull(page) ?: Category.Videos

    fun searched(category: Category) = if (category == Category.Shorts) query.text.isNotBlank() else found != null

    fun feed(category: Category) = if (category == Category.Shorts) shorts else found ?: videos

    fun shown(category: Category) = if (category == Category.Shorts) titled else feed(category).videos

    fun list(category: Category) = when {
        searched(category) -> foundList
        category == Category.Shorts -> shortList
        else -> videoList
    }

    fun loadShorts() {
        if (shorts.rest == null) shorts.start { youtube.channelShorts(id) }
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

    /** YouTube searches the videos on Enter, titles are filtered while typing. */
    fun typed() {
        if (query.text.isEmpty()) found = null
        if (category(pager.currentPage) == Category.Shorts) foundList.requestScrollToItem(0)
    }

    fun search() {
        if (category(pager.currentPage) == Category.Shorts) return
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

    fun showInfo(shown: Boolean) {
        showsInfo = shown
        if (shown && info == null) loadInfo()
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

    private fun feed(first: () -> SearchPage) = Feed(scope, R.string.loading_failed, youtube::moreOfChannel).apply { start(first) }

    private fun load(): SearchPage {
        val page = youtube.channelPage(id)
        picture = page.picture ?: picture
        subscribers = page.subscribers ?: subscribers
        token = page.info
        line = page.line.takeIf { token != null }
        orders = page.orders
        order = page.orders.firstOrNull()
        categories = buildList {
            if (page.orders.isNotEmpty()) add(Category.Videos)
            if (page.shorts) add(Category.Shorts)
        }
        return page.videos
    }
}
