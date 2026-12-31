package io.github.redshark_dev.remora

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import java.io.File
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

class EvictorTest {
    private var most = Long.MAX_VALUE
    private val evictor = Evictor { most }
    private val removed = mutableListOf<String>()
    private val cache: Cache = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Cache::class.java)) { cache, method, arguments ->
        check(method.name == "removeSpan")
        val span = arguments[0] as CacheSpan
        removed += span.key
        evictor.onSpanRemoved(cache as Cache, span)
    } as Cache

    private fun span(key: String, touched: Long) = CacheSpan(key, 0, 100, touched, File(key))

    @Test
    fun `a lower limit removes the longest untouched`() {
        for ((at, key) in listOf("a", "b", "c", "d").withIndex()) evictor.onSpanAdded(cache, span(key, at.toLong()))
        evictor.onSpanTouched(cache, span("a", 0), span("a", 9))
        assertEquals(emptyList(), removed)

        most = 250
        evictor.evict(cache, 0)
        assertEquals(listOf("b", "c"), removed)
        evictor.onStartFile(cache, "e", 0, 100)
        assertEquals(listOf("b", "c", "d"), removed)
    }
}
