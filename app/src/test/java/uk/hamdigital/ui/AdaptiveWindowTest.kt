package uk.hamdigital.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveWindowTest {
    @Test fun loginAloneDoesNotConfirmCivOrAudio() {
        assertEquals("等待连接", receiveWarning(false, 0L, "", false))
        assertEquals("已登录 · 等待频率和模式", receiveWarning(true, 0L, "", false))
        assertEquals("已登录 · 等待频率和模式", receiveWarning(true, 144000000L, "", true))
        assertEquals("已读频 · 暂无接收音频", receiveWarning(true, 144000000L, "FM", false))
        assertEquals(null, receiveWarning(true, 144000000L, "FM", true))
    }

    @Test fun pdc690UsesFullScaleAtPanelAndStableWindowSizes() {
        for (h in listOf(640f, 633f, 601f)) {
            assertEquals(1f, appSurfaceScale(true, false, false, false, 360f, h), 0.001f)
        }
        assertEquals(1f, appSurfaceScale(true, false, false, false, 601f, 360f), 0.001f)
    }

    @Test fun recognizedPhonesAndHighResolutionScreensKeepFullScale() {
        assertEquals(1f, appSurfaceScale(false, false, true, false, 240f, 400f), 0.001f)
        assertEquals(1f, appSurfaceScale(false, false, false, true, 300f, 500f), 0.001f)
        assertEquals(1f, appSurfaceScale(true, false, false, false, 300f, 512f), 0.001f)
    }

    @Test fun smallNonPhoneScreensAndFloatingWindowsKeepScaling() {
        assertEquals(0.65f, appSurfaceScale(false, false, false, false, 240f, 400f), 0.001f)
        assertEquals(0.65f, appSurfaceScale(false, true, true, true, 240f, 400f), 0.001f)
        assertEquals(1f, appSurfaceScale(false, true, false, false, 180f, 700f), 0.001f)
    }

    @Test fun recognizesCommonPhoneBrands() {
        assertEquals(true, isRecognizedPhone("Pixel 8", "Google"))
        assertEquals(true, isRecognizedPhone("SM-S9210", "samsung"))
        assertEquals(false, isRecognizedPhone("PDC690", "Hytera"))
        assertEquals(false, isRecognizedPhone("Unknown", "Unknown"))
    }
}
