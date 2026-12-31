package io.github.redshark_dev.remora

import androidx.media3.common.C
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.source.MediaPeriod
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

class FromKeyFrameTest {
    /** Unknown until the first bytes are there. */
    private var keyFrame: Long? = null
    private val seeks = mutableListOf<Long>()
    private val period = KeyFramePeriod(
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MediaPeriod::class.java)) { _, method, args ->
            when (method.name) {
                "getAdjustedSeekPositionUs" -> keyFrame ?: args[0]
                "seekToUs" -> args[0].also { seeks += it as Long }
                "selectTracks" -> args[4]
                "readDiscontinuity" -> C.TIME_UNSET
                "continueLoading" -> true
                else -> error(method.name)
            }
        } as MediaPeriod,
        PLACE,
    )

    private fun select(position: Long) = period.selectTracks(emptyArray(), booleanArrayOf(), emptyArray(), booleanArrayOf(), position)

    private fun load(position: Long) = period.continueLoading(LoadingInfo.Builder().setPlaybackPositionUs(position).build())

    @Test
    fun `the start moves once, as soon as the key frames are known`() {
        select(PLACE)
        load(PLACE)
        assertEquals(C.TIME_UNSET, period.readDiscontinuity())
        keyFrame = KEY_FRAME
        load(PLACE)
        load(PLACE)
        assertEquals(listOf(KEY_FRAME), seeks)
        assertEquals(KEY_FRAME, period.readDiscontinuity())
        assertEquals(C.TIME_UNSET, period.readDiscontinuity())
    }

    @Test
    fun `a seek by hand stays exact, before and after the key frames are known`() {
        select(PLACE)
        period.seekToUs(SOUGHT)
        keyFrame = KEY_FRAME
        load(SOUGHT)
        assertEquals(C.TIME_UNSET, period.readDiscontinuity())
        select(PLACE)
        load(PLACE)
        period.seekToUs(SOUGHT)
        assertEquals(C.TIME_UNSET, period.readDiscontinuity())
        assertEquals(listOf(SOUGHT, KEY_FRAME, SOUGHT), seeks)
    }

    @Test
    fun `a video that already runs never jumps back`() {
        select(PLACE)
        keyFrame = KEY_FRAME
        load(PLACE + 1)
        load(PLACE)
        select(SOUGHT)
        load(SOUGHT)
        assertEquals(emptyList(), seeks)
    }

    private companion object {
        const val KEY_FRAME = 90_000_000L
        const val PLACE = 94_000_000L
        const val SOUGHT = 93_000_000L
    }
}
