package io.github.redshark_dev.remora.youtube

import kotlin.test.Test
import kotlin.test.assertEquals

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
}
