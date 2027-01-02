package io.github.redshark_dev.remora.youtube

import java.net.HttpURLConnection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SponsorBlockTest {
    @Test
    fun `the service learns only 4 characters of the hash`() = assertEquals("671e", hashStart("aqz-KE-bpKQ"))

    @Test
    fun `only the parts of the video itself count`() {
        val response = """[
            {"videoID":"0e3GPea1Tyg","segments":[
                {"category":"selfpromo","actionType":"skip","segment":[791.187,798.526],"UUID":"a","videoDuration":1541.241,"locked":1,"votes":28,"description":""},
                {"category":"sponsor","actionType":"skip","segment":[861,869.757],"UUID":"b","videoDuration":0,"locked":0,"votes":0,"description":""}]},
            {"videoID":"aqz-KE-bpKQ","segments":[{"category":"intro","actionType":"skip","segment":[0,5.5],"UUID":"c","videoDuration":0,"locked":0,"votes":1,"description":""}]}]"""
        assertEquals(listOf(Part("selfpromo", 791_187, 798_526), Part("sponsor", 861_000, 869_757)), partsIn(response, "0e3GPea1Tyg"))
        assertEquals(emptyList(), partsIn(response, "dQw4w9WgXcQ"))
    }

    @Test
    fun `a highlight is a moment and a chapter has a title`() {
        val response = """[{"videoID":"aqz-KE-bpKQ","segments":[
            {"category":"poi_highlight","actionType":"poi","segment":[83.592,83.592],"UUID":"a","videoDuration":123.201,"locked":0,"votes":0,"description":""},
            {"category":"chapter","actionType":"chapter","segment":[6.607,22.948],"UUID":"b","videoDuration":2265.841,"locked":0,"votes":0,"description":"Introduction"}]}]"""
        assertEquals(listOf(Part("poi_highlight", 83_592, 83_592), Part("chapter", 6_607, 22_948, "Introduction")), partsIn(response, "aqz-KE-bpKQ"))
    }

    @Test
    fun `nothing marked is an answer and a fault is none`() {
        fun youtube(code: Int) = YouTube { url ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = code
            }
        }
        assertEquals(emptyList(), youtube(404).parts("aqz-KE-bpKQ", listOf("sponsor")))
        assertFailsWith<Refused> { youtube(503).parts("aqz-KE-bpKQ", listOf("sponsor")) }
    }
}
