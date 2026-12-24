package io.github.redshark_dev.remora

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.YouTube
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xml.sax.SAXException

/** Loads the new videos of the subscribed channels into the storage. */
class News(private val youtube: YouTube, private val subscriptions: Subscriptions) : ViewModel() {
    var loading by mutableStateOf(false)
        private set
    /** Channels whose videos did not load. */
    var failed by mutableStateOf(emptyList<String>())
        private set
    /** Kept here because a saved one only knows its place by number, which new videos shift. */
    val list = LazyGridState()
    val videos = subscriptions.newVideos().distinctUntilChanged().map { all ->
        val now = System.currentTimeMillis()
        all.map { SearchResult(it.video, it.title, it.name, age(now - it.published), it.length, thumbnail(it.video)) }
    }.flowOn(Dispatchers.Default)

    // Its own threads: feeds that hang must not take the ones a search needs.
    private val threads = Dispatchers.IO.limitedParallelism(8)

    /** YouTube itself makes a feed only every 15 minutes. */
    fun refresh() = load(failed) { subscriptions.loadedUntil(System.currentTimeMillis() - 15 * MINUTE) }

    fun reload() = load(emptyList()) { subscriptions.loadedUntil(Long.MAX_VALUE) }

    fun retry() {
        val again = failed
        load(emptyList()) { subscriptions.loadedUntil(Long.MAX_VALUE).filter(again::contains) }
    }

    /** [stillFailed] stay so until their videos load. */
    private fun load(stillFailed: List<String>, channels: () -> List<String>) {
        if (loading) return
        loading = true
        failed = stillFailed
        viewModelScope.launch {
            val all = withContext(threads) { channels() }
            failed = failed.filter(all::contains)
            all.map { channel ->
                launch {
                    val loaded = withContext(threads) { load(channel) }
                    failed = if (loaded) failed - channel else (failed + channel).distinct()
                }
            }.joinAll()
            loading = false
        }
    }

    private fun load(channel: String): Boolean {
        val uploads = try {
            youtube.uploads(channel)
        } catch (_: IOException) {
            return false
        } catch (_: SAXException) {
            return false
        }
        val known = subscriptions.newVideos(channel).associate { it.video to it.length }
        val lengths = if (uploads.all { it.short || known[it.id]?.first()?.isDigit() == true }) known else known + lengths(channel)
        val videos = uploads.map { NewVideo(it.id, channel, it.title, it.published, it.short, lengths[it.id]) }
        subscriptions.replace(channel, videos, System.currentTimeMillis())
        return true
    }

    private fun lengths(channel: String) = try {
        youtube.lengths(channel)
    } catch (_: IOException) {
        emptyMap()
    } catch (_: IllegalArgumentException) {
        emptyMap()
    }
}

/** Unlike the sharper pictures this one exists for every video. */
private fun thumbnail(video: String) = "https://i.ytimg.com/vi_webp/$video/sddefault.webp"

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR

/** Worded and rounded as YouTube does it for the other lists. */
fun age(millis: Long): String {
    val (unit, count) = when {
        millis < HOUR -> "minute" to millis / MINUTE
        millis < DAY -> "hour" to millis / HOUR
        millis < 14 * DAY -> "day" to millis / DAY
        millis < 30 * DAY -> "week" to millis / (7 * DAY)
        millis < 365 * DAY -> "month" to millis / (30 * DAY)
        else -> "year" to millis / (365 * DAY)
    }
    val whole = count.coerceAtLeast(1)
    return if (whole == 1L) "1 $unit ago" else "$whole ${unit}s ago"
}
