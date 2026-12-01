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
        assertTrue(RigModels.IC705.hasAtu)
        assertTrue(RigModels.IC7300MK2.hasAtu)
        assertFalse(RigModels.IC9700.hasAtu)
        assertTrue(RigModels.IC7300.hasAtu)
        assertTrue(RigModels.IC9700.hasSatelliteMode)
        assertFalse(RigModels.IC7300MK2.hasSatelliteMode)
    }

    @Test fun allGatewayProfilesAreSelectable() {
        assertEquals(16, RigModels.selectableNetwork.size)
        assertTrue(RigModels.selectableNetwork.any { it.id == RigModels.IC7300.id })
        assertEquals("IC-7300", RigModels.IC7300.displayName)
        assertTrue(RigModels.requiresGateway(RigModels.IC7100.id))
        assertTrue(RigModels.requiresGateway(RigModels.IC7300.id))
        assertFalse(RigModels.requiresGateway(RigModels.IC7610.id))
        assertFalse(RigModels.requiresGateway(RigModels.IC9700.id))
    }

    @Test fun ic9700IsTheDualReceiverProfile() {
        assertEquals(2, RigModels.IC9700.receivers)
        assertTrue(RigModels.IC9700.modeLabels.contains("DV"))
        assertEquals(listOf("2m", "70cm", "23cm/1.2G"), RigModels.IC9700.bandLabels)
        assertTrue(RigModels.IC9700.modeLabels.contains("DD"))
        assertEquals(144_000_000L, RigModels.IC9700.minHz)
    }

    @Test fun modelBandsAreModelSpecific() {
        assertEquals(15, BandPlan.presetsFor(RigModels.IC705).size)
        assertEquals(11, BandPlan.presetsFor(RigModels.IC7300MK2).size)
        assertEquals(11, BandPlan.presetsFor(RigModels.IC7300).size)
        assertEquals(3, BandPlan.presetsFor(RigModels.IC9700).size)
        assertTrue(BandPlan.presetsFor(RigModels.IC9700).all { it.label in setOf("2m", "70cm", "23cm/1.2G") })
        assertEquals(6, BandPlan.presetsFor(RigModels.IC905).size)
    }

    @Test fun receiveAndTransmitRangesAreSeparate() {
        assertTrue(RigModels.IC705.canReceive(118_000_000L))
        assertFalse(RigModels.IC705.canTransmit(118_000_000L))
        assertTrue(RigModels.IC705.canTransmit(14_270_000L))
        assertTrue(RigModels.IC9700.canReceive(1_260_000_000L))
        assertFalse(RigModels.IC9700.canReceive(14_270_000L))
        assertFalse(RigModels.IC9700.canTransmit(1_260_000_000L, "DD"))
        assertFalse(RigModels.IC7300MK2.canTransmit(145_500_000L))
        assertEquals(75f, RigModels.IC9700.maxPowerW(438_500_000L), 0.01f)
        assertEquals(10f, RigModels.IC9700.maxPowerW(1_295_000_000L), 0.01f)
    }

    @Test fun civAddressDetectionFindsSupportedRadios() {
        assertEquals(RigModels.IC705, RigModels.byCivAddress(0xA4))
        assertEquals(RigModels.IC7300MK2, RigModels.byCivAddress(0xB6))
        assertEquals(RigModels.IC9700, RigModels.byCivAddress(0xA2))
        assertNotNull(RigModels.byCivAddress(0x94))
        assertNotNull(RigModels.byCivAddress(0x88))
        assertNotNull(RigModels.byCivAddress(0x7A))
        assertNotNull(RigModels.byCivAddress(0x98))
        assertNotNull(RigModels.byCivAddress(0xAC))
        assertNotNull(RigModels.byCivAddress(0x7C))
    }
}
