package uk.hamdigital.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveWindowTest {
    @Test
    fun normalPhoneUsesStandardScale() {
        assertEquals(1f, appSurfaceScale(360f, 640f), 0.001f)
        assertEquals(1f, appSurfaceScale(411f, 822f), 0.001f)
        assertEquals(1f, appSurfaceScale(800f, 1280f), 0.001f)
    }

    @Test
    fun lowHeightLandscapeIsReducedWithoutCollapsing() {
        assertEquals(0.78f, appSurfaceScale(640f, 360f), 0.001f)
        assertEquals(480f / 520f, appSurfaceScale(800f, 480f), 0.001f)
    }

    @Test
    fun narrowWindowScalesByBothAxes() {
        assertEquals(0.75f, appSurfaceScale(300f, 480f), 0.001f)
        assertEquals(0.68f, appSurfaceScale(240f, 400f), 0.001f)
    }
}
