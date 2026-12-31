package io.github.redshark_dev.remora

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import java.util.TreeSet

/** The longest untouched goes first. Unlike the one of Media3 it asks for the [most] bytes each time, so a setting can change them. */
@OptIn(UnstableApi::class)
class Evictor(private val most: () -> Long) : CacheEvictor {
    private val spans = TreeSet(compareBy(CacheSpan::lastTouchTimestamp).then(naturalOrder()))
    private var size = 0L

    override fun requiresCacheSpanTouches() = true

    override fun onCacheInitialized() = Unit

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != C.LENGTH_UNSET.toLong()) evict(cache, length)
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        spans.add(span)
        size += span.length
        evict(cache, 0)
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        spans.remove(span)
        size -= span.length
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }

    fun evict(cache: Cache, coming: Long) {
        val most = most()
        while (size + coming > most && spans.isNotEmpty()) cache.removeSpan(spans.first())
    }
}
