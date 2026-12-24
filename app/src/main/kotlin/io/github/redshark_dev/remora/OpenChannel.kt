package io.github.redshark_dev.remora

import androidx.compose.foundation.lazy.grid.LazyGridState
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
    var feed by mutableStateOf(feed(::load))
        private set
    private val feeds = mutableMapOf<Order?, Feed>()
    val list = LazyGridState()

    fun show(order: Order) {
        feeds[this.order] = feed
        this.order = order
        feed = feeds.getOrPut(order) { feed { youtube.channelVideos(id, order) } }
        list.requestScrollToItem(0)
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
