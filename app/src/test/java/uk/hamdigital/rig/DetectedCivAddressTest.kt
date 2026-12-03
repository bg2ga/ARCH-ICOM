package uk.hamdigital.rig

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.hamdigital.icom.IComPacketTypes

class DetectedCivAddressTest {
    @Test
    fun defaultAssignmentIsNotReportedAsDetected() {
        assertFalse(usableDetectedCivAddress(known = false, address = 0xA4))
    }

    @Test
    fun confirmedRadioAddressesAreUsable() {
        assertTrue(usableDetectedCivAddress(known = true, address = 0xA4))
        assertTrue(usableDetectedCivAddress(known = true, address = 0x94))
        assertFalse(usableDetectedCivAddress(known = true, address = 0x00))
        assertFalse(usableDetectedCivAddress(known = true, address = 0xFF))
    }

    @Test
    fun radioCapPacketUsesTheDocumentedCivOffset() {
        val data = ByteArray(0x66)
        data[0x52] = 0x94.toByte()
        assertEquals(0x94, IComPacketTypes.RadioCapPacket.getCivAddress(data).toInt() and 0xFF)
    }
}
