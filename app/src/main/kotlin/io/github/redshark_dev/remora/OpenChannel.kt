package io.github.redshark_dev.remora

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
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
    var showsInfo by mutableStateOf(false)
        private set
    private var token: String? = null
    private var loadingInfo: Job? = null
    var orders by mutableStateOf(emptyList<Order>())
        private set
    var order by mutableStateOf<Order?>(null)
        private set
    private var videos by mutableStateOf(feed(::load))
    private val feeds = mutableMapOf<Order?, Feed>()
    private val videoList = LazyGridState()
    val query = TextFieldState()
    private var found by mutableStateOf<Feed?>(null)
    private val foundList = LazyGridState()
    val searched get() = found != null
    val searchable get() = orders.isNotEmpty() || videos.rest != Feed.Rest.End
    val feed get() = found ?: videos
    val list get() = if (searched) foundList else videoList

    fun show(order: Order) {
        feeds[this.order] = videos
        this.order = order
        videos = feeds.getOrPut(order) { feed { youtube.channelVideos(id, order) } }
        videoList.requestScrollToItem(0)
    }

    fun search() {
        val query = query.text.trim().toString()
        if (query.isEmpty()) return
        found = feed { youtube.searchChannel(id, query) }
        foundList.requestScrollToItem(0)
    }

    fun endSearch() {
        query.clearText()
        found = null
    }

    fun openInfo() {
        showsInfo = true
        if (info == null) loadInfo()
    }

    fun closeInfo() {
        showsInfo = false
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
        return page.videos
    }
}
