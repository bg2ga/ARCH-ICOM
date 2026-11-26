package uk.hamdigital.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MainModesTest {
    @Test fun modePickerIncludesStandardAndDataModes() {
        assertEquals(15, MAIN_MODES.size)
        assertTrue(MAIN_MODES.chunked(3).all { it.size == 3 })
        assertTrue(MAIN_MODES.any { it.label == "RTTY-R" })
        assertTrue(MAIN_MODES.any { it.label == "AM-D" })
        assertTrue(MAIN_MODES.any { it.label == "DD" })
    }

    @Test fun decoderOnlyModesAreNotPresent() {
        val labels = MAIN_MODES.map { it.label }.toSet()
        listOf("DMR", "YSF", "P25", "NXDN", "M17", "dPMR").forEach { mode ->
            assertTrue(mode !in labels)
        }
    }
}
