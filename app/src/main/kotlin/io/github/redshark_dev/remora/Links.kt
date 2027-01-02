package io.github.redshark_dev.remora

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.redshark_dev.remora.youtube.Link
import io.github.redshark_dev.remora.youtube.Owner
import io.github.redshark_dev.remora.youtube.Refused
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.addressIn
import io.github.redshark_dev.remora.youtube.linkIn
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Opens what is tapped in other apps or shared to this one. */
class Links(private val app: Remora) : ViewModel() {
    /** Of their own, so what is open in the app stays as it is below them. */
    val pages by lazy { app.news().also { addCloseable { it.viewModelScope.cancel() } } }
    var opened by mutableIntStateOf(0)
        private set
    private val playback = app.playback
    private var asking: Job? = null

    fun open(text: String) {
        asking?.cancel()
        val link = linkIn(text)
        if (link is Link.Video) return playback.open(linked(link.id), at = link.place)
        fun failed(reason: Int) = Message(app.getString(reason), retry = { open(text) })
        asking = viewModelScope.launch {
            playback.message.value = try {
                val show = link?.let { viewModelScope.request { pageOf(it) } }
                if (show != null) return@launch open(show)
                nowhere(text)
            } catch (e: Refused) {
                if (e.code == 400 || e.code == 404) nowhere(text) else failed(R.string.loading_failed)
            } catch (_: IOException) {
                failed(R.string.no_connection)
            } catch (_: IllegalArgumentException) {
                failed(R.string.loading_failed)
            }
        }
    }

    /** Asks YouTube before anything on the screen gives way, `null` if the link leads nowhere. */
    private fun pageOf(link: Link): (() -> Unit)? = when (link) {
        is Link.Video -> null
        is Link.Channel -> app.youtube.channelAt(link.address)?.let { { pages.open(Owner(it, "", null)) } }
        is Link.Post -> app.youtube.post(link.id)?.let { { pages.open(it.owner, it.post) } }
        is Link.Playlist -> app.youtube.playlist(link.id).let { page ->
            page.title?.let { { pages.open(KeptPlaylist(link.id, it, page.owner?.name, page.count, page.videos.items.firstOrNull()?.thumbnail, 0), page) } }
        }
    }

    private fun open(show: () -> Unit) {
        makeRoom()
        show()
        opened++
    }

    /** Only the mini player stays over the search. */
    fun makeRoom() {
        asking?.cancel()
        if (playback.short != null) playback.close()
        playback.mini = true
        if (opened == 0) return
        pages.closeChannel()
        pages.closeList()
    }

    private fun nowhere(text: String): Message {
        val reason = app.getString(R.string.opens_elsewhere)
        val address = addressIn(text) ?: return Message(reason)
        return Message(reason, browser = {
            // Without the selector the link could lead back into this app.
            val browser = Intent(Intent.ACTION_VIEW, "https://".toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
            try {
                app.startActivity(Intent(Intent.ACTION_VIEW, address.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { selector = browser })
            } catch (_: ActivityNotFoundException) {
                playback.message.value = Message(reason)
            }
        })
    }
}

/** The pages that [links] opened, over the [content]. */
@Composable
fun LinkPages(links: Links, open: (SearchResult, Reel?) -> Unit, content: @Composable () -> Unit) {
    // The storage is not opened for them before there is a link.
    val pages = if (links.opened > 0) links.pages else null
    val colours = systemColours()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val seen = LocalSeen.current
    LaunchedEffect(links.opened) { if (pages != null) focus.clearFocus() }
    val list = rememberSaveable(links.opened, pages?.openList == null, saver = Saver({ it.open }, { Sheet(scope, it && pages?.openList != null) })) {
        Sheet(scope).apply { if (pages?.openList != null) show() }
    }
    val over = pages?.openList != null
    val page = rememberSaveable(links.opened, pages?.channel == null, saver = Saver({ it.open }, { Sheet(scope, it && pages?.channel != null, whole = !over) })) {
        Sheet(scope, whole = !over).apply { if (pages?.channel != null) show() }
    }
    Box(if (over) Modifier.below(list) else Modifier.under(page)) { CompositionLocalProvider(LocalSeen provides { seen() && !list.visible && !page.visible }, content) }
    if (pages == null) return
    ListOver(pages, list, colours) {
        focus.clearFocus()
        pages.open(it)
        page.show()
    }
    if (pages.channel != null) ChannelOver(pages, pages.channels.collectAsState(null).value, page, if (over) 0.6f else 1f, colours, open)
}
