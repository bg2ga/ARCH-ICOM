package uk.hamdigital.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class TxMicTest {
    @Test fun downsampling48kProduces20msAt12k() {
        val src = ShortArray(960) { 1000 }
        val out = TxMic.downsampleTo12k(src, src.size, 48_000)
        assertEquals(240, out.size)
        assertEquals(1000, out[0].toInt())
        assertEquals(1000, out.last().toInt())
    }

    @Test fun fallback12kKeepsFrameSize() {
        val src = ShortArray(240) { -500 }
        val out = TxMic.downsampleTo12k(src, src.size, 12_000)
        assertEquals(240, out.size)
        assertEquals(-500, out[0].toInt())
    }
}
