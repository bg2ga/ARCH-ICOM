package uk.hamdigital.ui

import org.junit.Assert.*
import org.junit.Test
import uk.hamdigital.core.RigModels
import uk.hamdigital.rig.Ic705Codec
import uk.hamdigital.rig.RigState

class Ic9700PowerDisplayTest {
    private val model = RigModels.IC9700
    private val uhf = RigState(freqHz = 438_710_000L, mode = "FM", power = 82)

    private fun RigState.po(raw: Int) =
        meterText(raw, 1, model, freqHz, ic9700LimitWatts(model)).replace(',', '.')

    @Test fun thirtyTwoPercentSettingDoesNotOverwriteIndependentPoReading() {
        // Separate CI-V payloads for the RF power control (14 0A) and the PO meter (15 11).
        val setting = Ic705Codec.levelValue(listOf(0x0A, 0x00, 0x82), 1)
        val sample = Ic705Codec.levelValue(listOf(0x11, 0x01, 0x09), 1)
        assertEquals(32, Ic705Codec.levelPercent(setting))
        assertEquals("功率≈24W", powerKeyTitle(setting, uhf.ic9700LimitWatts(model)))
        assertEquals("≈24.2 W", uhf.po(sample))
        assertEquals("≈37.5 W", uhf.po(143))
        assertEquals(uhf.po(143), uhf.copy(power = 255).po(143))
        assertEquals("—", uhf.po(-1))
        assertEquals("最低档", powerEstimate(0, 75f))
        assertEquals("功率", powerKeyTitle(-1, 75f))
    }

    @Test fun nonlinearPoSamplesUseTheSamePercentageOnAllThreeBands() {
        for ((raw, fraction) in listOf(0 to 0f, 95 to .25f, 143 to .5f, 183 to .75f, 213 to 1f)) {
            for (hz in listOf(145_000_000L, 438_710_000L, 1_280_000_000L)) {
                assertEquals(fraction, meterFraction(raw, 1, model, hz), .0001f)
            }
        }
        assertEquals("≈50.0 W", uhf.copy(freqHz = 145_000_000L).po(143))
        assertEquals("≈56.3 W", uhf.po(183))
        assertEquals("≈75.0 W", uhf.po(213))
        assertEquals("≈5.0 W", uhf.copy(freqHz = 1_280_000_000L).po(143))
        assertEquals(">100%", uhf.po(214))
        assertEquals(">100%", uhf.po(255))
        assertEquals("异常", uhf.po(256))
    }

    @Test fun resolverUsesModeAndUplinkOrFallsBackToPercentWhenAmbiguous() {
        assertEquals(18.75f, uhf.copy(mode = "AM").ic9700LimitWatts(model)!!, 0f)
        assertEquals("≈6 W", powerEstimate(32, 18.75f))
        val split = uhf.copy(split = 1, freqBHz = 145_000_000L, modeB = "USB")
        assertEquals("≈100.0 W", split.po(213))
        assertEquals("≈75.0 W", uhf.copy(split = 0x11, offsetHz = 5_000_000L).po(213))
        for (rig in listOf(uhf.copy(freqHz = 0), uhf.copy(mode = ""), uhf.copy(vfoSwitching = true),
            uhf.copy(split = 1), uhf.copy(satelliteMode = 1), uhf.copy(mainSub = 1))) {
            assertNull(rig.ic9700LimitWatts(model))
            assertEquals("50.0%", rig.po(143))
        }
    }

    @Test fun otherModelsKeepTheirOwnScale() {
        assertNull(uhf.ic9700LimitWatts(RigModels.IC705))
        assertEquals("50.0%", meterText(143, 1, RigModels.IC705, 145_000_000L, null).replace(',', '.'))
        assertEquals(.5f, meterFraction(143, 1, RigModels.IC705, 145_000_000L), .0001f)
        assertEquals("100.0%", meterText(213, 1, RigModels.IC705, 145_000_000L, null).replace(',', '.'))
        assertEquals("50.0 W", meterText(143, 1, RigModels.IC7300, 14_000_000L, null).replace(',', '.'))
    }
}
