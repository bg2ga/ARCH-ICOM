package uk.hamdigital.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RigModelsTest {
    @Test fun directNetworkModelsHaveExpectedAddresses() {
        assertEquals(0xA4, RigModels.IC705.civAddress)
        assertEquals(0xB6, RigModels.IC7300MK2.civAddress)
        assertEquals(0xA2, RigModels.IC9700.civAddress)
        assertTrue(RigModels.IC705.hasLan)
        assertTrue(RigModels.IC7300MK2.hasLan)
        assertTrue(RigModels.IC9700.hasLan)
    }

    @Test fun ic7300OriginalIsNotAdvertisedAsDirectLan() {
        assertFalse(RigModels.IC7300.hasLan)
        assertTrue(RigModels.selectableNetwork.none { it.id == RigModels.IC7300.id })
    }

    @Test fun ic9700IsTheDualReceiverProfile() {
        assertEquals(2, RigModels.IC9700.receivers)
        assertTrue(RigModels.IC9700.modeLabels.contains("DV"))
        assertEquals(listOf("2m", "70cm", "23cm"), RigModels.IC9700.bandLabels)
    }

    @Test fun modelBandsAreModelSpecific() {
        assertEquals(15, BandPlan.presetsFor(RigModels.IC705).size)
        assertEquals(11, BandPlan.presetsFor(RigModels.IC7300MK2).size)
        assertEquals(3, BandPlan.presetsFor(RigModels.IC9700).size)
        assertTrue(BandPlan.presetsFor(RigModels.IC9700).all { it.label in setOf("2m", "70cm", "23cm") })
    }

    @Test fun civAddressDetectionFindsSupportedRadios() {
        assertEquals(RigModels.IC705, RigModels.byCivAddress(0xA4))
        assertEquals(RigModels.IC7300MK2, RigModels.byCivAddress(0xB6))
        assertEquals(RigModels.IC9700, RigModels.byCivAddress(0xA2))
        assertNotNull(RigModels.byCivAddress(0x94))
    }
}
