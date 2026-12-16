package uk.hamdigital.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopeRasterTest {
    private val width = ScopeRaster.WIDTH
    private val waterfall = ScopeRaster.TRACE_ROWS * width
    private val quiet = IntArray(width)
    private val peak = IntArray(width).apply { this[12] = 255 }
    private val red = 0xFFFF1E14.toInt()
    private val dark = 0xFF00041C.toInt()

    @Test fun clipsAmplitudesAndKeepsSingleBinPeakContinuous() {
        val samples = peak.copyOf().apply { this[11] = -1 }
        val pixels = ScopeRaster().render(samples)
        assertEquals(width * ScopeRaster.HEIGHT, pixels.size)
        assertEquals(dark, pixels[waterfall + 11])
        assertEquals(red, pixels[waterfall + 12])
        assertEquals(dark, pixels[waterfall + 13])
        val tips = (0 until ScopeRaster.TRACE_ROWS).filter { pixels[it * width + 12] == red }
        assertTrue(tips.first() < ScopeRaster.TRACE_ROWS / 10)
        for (y in tips.first() until ScopeRaster.TRACE_ROWS) {
            assertTrue((11..13).any { x -> pixels[y * width + x] == red })
        }
        assertTrue(pixels.all { it ushr 24 == 255 })
    }

    @Test fun waterfallWrapsNewestFirstWithoutShiftingColumnsOrAccumulatingGridLines() {
        val raster = ScopeRaster()
        val pixels = raster.render(peak)
        repeat(ScopeRaster.WATERFALL_ROWS - 1) { assertSame(pixels, raster.render(quiet)) }
        assertEquals(red, pixels[pixels.size - width + 12])
        assertEquals(dark, pixels[waterfall + 12])
        raster.render(quiet)
        assertEquals(dark, pixels[pixels.size - width + 12])
        raster.render(peak)
        val expected = ScopeRaster().render(peak)
        assertArrayEquals(expected.copyOfRange(waterfall, expected.size), pixels.copyOfRange(waterfall, pixels.size))
    }

    @Test fun afterglowFadesForFourFramesAndClearsOnDisconnect() {
        val raster = ScopeRaster()
        val tip = raster.render(peak).indexOf(red)
        assertTrue(tip in 0 until waterfall)
        var previous = 255
        val background = ScopeRaster().render(quiet)[tip]
        repeat(4) {
            val intensity = (raster.render(quiet)[tip] ushr 16) and 255
            assertTrue(intensity < previous && intensity > ((background ushr 16) and 255))
            previous = intensity
        }
        assertEquals(background, raster.render(quiet)[tip])
        raster.render(peak)
        assertArrayEquals(ScopeRaster().render(null), raster.render(null))
        assertArrayEquals(ScopeRaster().render(quiet), raster.render(quiet))
    }
}
