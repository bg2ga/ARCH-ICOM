package uk.hamdigital.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DuplexOffsetTest {
    @Test fun imported23cmOffsetRemainsEditableWithTheExtendedLimit() {
        assertEquals(20_000_000L, parseOffsetMHz(formatOffsetMHz(20_000_000L), 99_999_900L))
        assertNull(parseOffsetMHz("20"))
        assertNull(parseOffsetMHz("100", 99_999_900L))
    }

    @Test
    fun manualMhzInputCoversCommonRepeaterOffsets() {
        assertEquals(600_000L, parseOffsetMHz("0.6"))
        assertEquals(1_600_000L, parseOffsetMHz("1.6"))
        assertEquals(5_000_000L, parseOffsetMHz("5"))
        assertEquals(7_600_000L, parseOffsetMHz("7,6"))
        assertEquals(100L, parseOffsetMHz("0.0001"))
        assertEquals(9_999_900L, parseOffsetMHz("9.9999"))
    }

    @Test
    fun manualMhzInputRejectsInvalidAndUnsafeValues() {
        assertNull(parseOffsetMHz(""))
        assertNull(parseOffsetMHz("0"))
        assertNull(parseOffsetMHz("-1"))
        assertNull(parseOffsetMHz("abc"))
        assertNull(parseOffsetMHz("10"))
        assertNull(parseOffsetMHz("100.001"))
    }

    @Test
    fun formatterKeepsManualFieldStable() {
        assertEquals("0.6", formatOffsetMHz(600_000L))
        assertEquals("1.6", formatOffsetMHz(1_600_000L))
        assertEquals("5", formatOffsetMHz(5_000_000L))
        assertEquals("7.6", formatOffsetMHz(7_600_000L))
        assertEquals("0.0001", formatOffsetMHz(100L))
        assertEquals("9.9999", formatOffsetMHz(9_999_900L))
    }
}
