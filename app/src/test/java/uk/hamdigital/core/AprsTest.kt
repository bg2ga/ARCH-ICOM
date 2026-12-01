package uk.hamdigital.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AprsTest {
    @Test fun sourceAddressIncludesConfiguredSsid() {
        assertEquals("BH7JAG-7", Aprs.withSsid("bh7jag", 7))
        assertEquals("BH7JAG-15", Aprs.withSsid("BH7JAG/P", 15))
        assertEquals("BH7JAG-1", Aprs.withSsid("BH7JAG-7", 1))
    }

    @Test fun beaconUsesPhoneCoordinatesAndSourceSsid() {
        val frame = Aprs.beacon("BH7JAG", 7, 22.5, 114.0, "/-", "test")!!
        assertTrue(frame.startsWith("BH7JAG-7>APZHDM,"))
        assertTrue(frame.contains("2230.00N"))
        assertTrue(frame.contains("11400.00E"))
    }

    @Test fun messageUsesTheSameSsid() {
        val frame = Aprs.message("BH7JAG", 9, "BG1ABC", "hello")
        assertTrue(frame.startsWith("BH7JAG-9>APZHDM,"))
    }
}