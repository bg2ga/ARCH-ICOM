package uk.hamdigital.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    @Test fun voiceGainKeepsBothPolaritiesAtAllCaptureRates() {
        for (rate in listOf(48_000, 16_000, 12_000)) {
            val n = rate / 50
            val input = ShortArray(n) { if (it < n / 2) 10_000 else -12_000 }
            val original = input.copyOf()
            val frame = TxMic.VoiceGain(0).frame(input, n, rate, 0.5f)
            assertEquals(240, frame.size)
            assertEquals(5_000, frame.first().toInt())
            assertEquals(-6_000, frame.last().toInt())
            assertEquals(12_000, TxMic.peak(input))
            assertEquals(6_000, TxMic.peak(frame))
            assertArrayEquals(original, input)
        }
    }

    @Test fun partialReadExcludesStaleSamplesAndHandlesFullScale() {
        val input = shortArrayOf(0, -4, 1, Short.MIN_VALUE)
        assertEquals(0, TxMic.peak(input, 0))
        assertEquals(4, TxMic.peak(input, 3))
        assertEquals(32_768, TxMic.peak(input))
        val gain = TxMic.VoiceGain(0)
        assertArrayEquals(shortArrayOf(0, -2, 0), gain.frame(input, 3, 12_000, 0.5f))
        assertEquals(0, TxMic.peak(gain.frame(input, 4, 12_000, 0f)))
        assertArrayEquals(input, gain.frame(input, 4, 12_000, 1f))
    }

    @Test fun networkGainPreservesQuietSpeechDynamicsAndTheLevelSlider() {
        val gain = TxMic.VoiceGain(12)
        for (rate in listOf(12_000, 16_000, 48_000)) {
            val input = ShortArray(rate / 50) { 4532 }
            val before = TxMic.VoiceGain(0).frame(input, input.size, rate, 0.5f)
            val after = gain.frame(input, input.size, rate, 0.5f)
            assertEquals(240, after.size)
            assertEquals(2266, TxMic.peak(before))
            assertEquals(9021, TxMic.peak(after))
            assertEquals(4510, TxMic.peak(gain.frame(input, input.size, rate, 0.25f)))
            assertEquals(0, TxMic.peak(gain.frame(input, input.size, rate, 0f)))
            input.fill(0)
            assertEquals(0, TxMic.peak(gain.frame(input, input.size, rate, 1f)))
        }
    }

    @Test fun loudSpeechIsLimitedAsAFrameWithoutChangingPolarityOrClipping() {
        val input = shortArrayOf(Short.MIN_VALUE, Short.MAX_VALUE, 16384, -8192, 0)
        val output = TxMic.VoiceGain(18).frame(input, input.size, 12_000, 1f)
        assertTrue(TxMic.peak(output) in 23169..23170)
        assertTrue(output[0] < 0 && output[1] > 0)
        assertEquals(11585.0, output[2].toDouble(), 1.0)
        assertEquals(-5792.0, output[3].toDouble(), 1.0)
        assertEquals(0, output[4].toInt())
    }

    @Test fun peakReductionRecoversGraduallyAndDoesNotCarryOverToTheNextPress() {
        val quiet = ShortArray(240) { 1000 }
        val loud = ShortArray(240) { Short.MAX_VALUE }
        val gain = TxMic.VoiceGain(12)
        gain.frame(loud, 240, 12_000, 1f)
        val first = gain.frame(quiet, 240, 12_000, 1f)
        assertTrue(first.first() in 700..710 && first.last() > first.first())
        val fresh = TxMic.VoiceGain(12).frame(quiet, 240, 12_000, 1f)
        assertEquals(3981, fresh.first().toInt())
        repeat(75) { gain.frame(quiet, 240, 12_000, 1f) }
        val recovered = gain.frame(quiet, 240, 12_000, 1f)
        assertTrue(recovered.first() in 3970..3981)
    }
}
