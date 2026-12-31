package io.github.redshark_dev.remora

import com.google.zxing.qrcode.decoder.Decoder
import kotlin.test.Test
import kotlin.test.assertEquals

class QrCodeTest {
    @Test
    fun `another reader finds the text again`() {
        for (text in listOf(
            "https://youtu.be/aaaaaaaaaaa",
            "https://youtu.be/aaaaaaaaaaa?t=355",
            "https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa",
            "https://www.youtube.com/playlist?list=OLAK5uy_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "a".repeat(106),
        )) {
            val read = Decoder().decode(qrCode(text).map(List<Boolean>::toBooleanArray).toTypedArray())
            assertEquals(text, read.text)
            assertEquals(0, read.errorsCorrected)
        }
    }
}
