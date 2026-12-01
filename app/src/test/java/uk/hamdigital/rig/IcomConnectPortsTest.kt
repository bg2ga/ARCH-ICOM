package uk.hamdigital.rig

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.hamdigital.core.RigModels

class IcomConnectPortsTest {
    @Test fun gatewayAlwaysUsesOfficialFixedPorts() {
        val ports = effectiveIcomPorts(RigModels.IC7300.id, 51001, 51002, 51003)
        assertEquals(50001, ports.control)
        assertEquals(50002, ports.serial)
        assertEquals(50003, ports.audio)
    }

    @Test fun directRadiosKeepUserSelectedPorts() {
        val ports = effectiveIcomPorts(RigModels.IC705.id, 51001, 51002, 51003)
        assertEquals(51001, ports.control)
        assertEquals(51002, ports.serial)
        assertEquals(51003, ports.audio)
    }

    @Test fun noLanModelsUseGatewayPorts() {
        assertTrue(requiresIcomGateway(RigModels.IC7100.id))
        val ports = effectiveIcomPorts(RigModels.IC7100.id, 51001, 51002, 51003)
        assertEquals(50001, ports.control)
        assertEquals(50002, ports.serial)
        assertEquals(50003, ports.audio)
    }

    @Test fun lanModelsKeepDirectPorts() {
        assertFalse(requiresIcomGateway(RigModels.IC7610.id))
        val ports = effectiveIcomPorts(RigModels.IC7610.id, 51001, 51002, 51003)
        assertEquals(51001, ports.control)
        assertEquals(51002, ports.serial)
        assertEquals(51003, ports.audio)
    }
}
