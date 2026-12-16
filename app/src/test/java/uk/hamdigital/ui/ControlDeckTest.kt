package uk.hamdigital.ui

import org.junit.Assert.*
import org.junit.Test
import uk.hamdigital.core.Settings
import uk.hamdigital.core.RigModels
import uk.hamdigital.rig.RigState

class ControlDeckTest {
    @Test fun acceleratedChannelStepsFitTheDialLabel() {
        assertEquals("31.25 kHz", stepLabel(6250 * 5))
        assertEquals("62.5 kHz", stepLabel(12500 * 5))
        assertEquals("125 kHz", stepLabel(25000 * 5))
        assertEquals("5 Hz", stepLabel(5))
        assertEquals("1000 Hz", stepLabel(1000))
    }

    @Test fun barUsesTheSameUnitsAsTheDigitalReadingAndScale() {
        fun level(raw: Int, mode: Int) = meterFraction(raw, mode, RigModels.IC9700, 438710000L)
        assertEquals(.5f, level(120, 0), .001f)
        assertEquals(.2f, level(80, 2), .001f)
        assertEquals(.5f, level(120, 3), .001f)
        assertEquals(15f / 25.5f, level(130, 4), .001f) // IC-9700 COMP uses a 25.5 dB scale.
        assertEquals(.5f, meterFraction(130, 4, RigModels.IC705, 144000000L), .001f)
        assertEquals(.6f, level(144, 5), .003f)
        for (mode in 0..6) {
            assertEquals(0f, level(-1, mode), 0f)
            assertEquals(1f, level(255, mode), .001f)
        }
    }

    @Test fun allCombinationsFitPdc690AndKeepTheHardwareSettings() {
        val previous = Settings(externalPttEnabled = true, floatingPtt = true, scopeRefreshFps = 15)
        assertTrue(previous.scopeEnabled && previous.showInlinePtt)
        for (scope in listOf(false, true)) for (touch in listOf(false, true)) {
            val next = previous.copy(scopeEnabled = scope, showInlinePtt = touch)
            assertEquals(previous, next.copy(scopeEnabled = true, showInlinePtt = true))
            val layout = consoleLayout(344f, 550f, 1f, scope, touch)
            assertFalse(layout.scroll)
            assertFalse(layout.narrow)
            assertEquals(!scope, layout.showShortcuts)
        }
    }

    @Test fun shortWindowNeverWeightsTheSpectrumInsideAScrollContainer() {
        assertTrue(consoleLayout(344f, 330f, 1f, true, true).scroll)
        assertTrue(consoleLayout(280f, 440f, 1f, true, false).narrow)
        assertFalse(consoleLayout(280f, 340f, 1.2f, false, false).showShortcuts)
        assertFalse(consoleLayout(344f, 500f, 1f, true, false).scroll)
    }

    @Test fun switchingMetersKeepsLiveSignalAndSwrButClearsStaleReadingsOnDisconnect() {
        val rig = RigState(link = RigState.Link.CONNECTED, sMeter = 103, powerMeter = 13, swrMeter = 80, vdMeter = 146)
        assertEquals(MeterReadings(146, 80, 0, 103), rig.meterReadings(5))
        assertEquals(MeterReadings(80, 80, 1, 13), rig.copy(tx = true).meterReadings(2))
        assertEquals(MeterReadings(-1, -1, 0, -1), rig.copy(link = RigState.Link.NONE).meterReadings(0))
    }

    @Test fun meterTrafficDoesNotChangeControlState() {
        val rig = RigState(link = RigState.Link.CONNECTED, freqHz = 438710000, mode = "FM")
        val updated = rig.copy(sMeter = 100, swrMeter = 50, powerMeter = 10, alcMeter = 1,
            compMeter = 2, vdMeter = 3, idMeter = 4, pttOffConfirmations = 2)
        assertEquals(rig.withoutMeterUpdates(), updated.withoutMeterUpdates())
        for (next in listOf(rig.copy(tx = true), rig.copy(txRequested = true), rig.copy(vfoSwitching = true),
            rig.copy(freqHz = 438716250), rig.copy(link = RigState.Link.NONE), rig.copy(sql = 20), rig.copy(mode = "AM"))) {
            assertNotEquals(rig.withoutMeterUpdates(), next.withoutMeterUpdates())
        }
    }
}
