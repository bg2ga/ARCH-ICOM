package uk.hamdigital.hytera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.hamdigital.hytera.KnobChannel.Conventional
import uk.hamdigital.hytera.KnobChannel.NotApplicable
import uk.hamdigital.hytera.Pdc690Knob.Action.*
import uk.hamdigital.hytera.Pdc690Knob.Source.*

class Pdc690KnobTest {
    private val knob = Pdc690Knob()

    @Test fun replay5504PhysicalSequenceWithMirrors() {
        val codes = listOf(22, 23, 113, 16, 16, 17, 17, 16, 16, 113, 22, 23)
        val events = mutableListOf<Pdc690Knob.Action>()
        codes.forEachIndexed { i, code ->
            val up = dspChannelUp(code, if (i == 9) 0 else 1) ?: return@forEachIndexed
            val at = i * 300L
            events += knob.rotate(KEY, up, at, true)
            assertEquals(IGNORE, knob.rotate(POC, up, at + 11, true))
            assertEquals(IGNORE, knob.rotate(SETTINGS, up, at + 17, true))
        }
        assertEquals(listOf(TUNE_UP, TUNE_UP, TUNE_DOWN, TUNE_DOWN, TUNE_UP, TUNE_UP), events)
    }

    @Test fun neverTreatsTopOrVolumeOrReleaseAsAChannelTurn() {
        for (key in listOf(22, 23, 93, 94, 113, 284)) {
            for (op in 0..3) assertEquals(null, dspChannelUp(key, op))
        }
        for (op in listOf(0, 2, 3)) assertEquals(null, dspChannelUp(16, op))
    }

    @Test fun nativeRouteAndUnknownRouteNeverTune() {
        val lease = Pdc690KnobRoute()
        for (route in listOf(0, 1, -1)) {
            lease.observe(route, null)
            assertFalse(lease.allow(route, null))
            assertFalse(lease.allow(2, null))
        }
        lease.observe(2, NotApplicable)
        assertTrue(lease.allow(2, NotApplicable))
        assertFalse(lease.allow(1, NotApplicable))
    }

    @Test fun readFailureCannotBeMistakenForAnInactiveNarrowbandRadio() {
        val lease = Pdc690KnobRoute()
        lease.observe(2, null)
        assertFalse(lease.allow(2, null))
        assertFalse(lease.allow(2, Conventional(2, 1)))
        assertTrue(lease.allow(2, Conventional(2, 1)))
        assertTrue(lease.allow(2, NotApplicable))
        assertFalse(lease.allow(2, Conventional(2, 3)))
        assertTrue(lease.allow(2, Conventional(2, 3)))
    }

    @Test fun conventionalChannelDriftBlocksUntilReassignmentEvenWhenRouteStillSaysTwo() {
        for (new in listOf(Conventional(1, 2), Conventional(2, 1))) {
            val lease = Pdc690KnobRoute()
            lease.observe(2, Conventional(1, 1))
            assertTrue(lease.allow(2, Conventional(1, 1)))
            assertFalse(lease.allow(2, null))
            assertFalse(lease.allow(2, new))
            assertTrue(lease.conflict)
            lease.observe(2, new)
            assertFalse(lease.allow(2, Conventional(1, 1)))
            lease.observe(1, null)
            lease.observe(2, new)
            assertTrue(lease.allow(2, new))
        }
    }

    @Test fun fastTurnsAreMatchedIndividuallyAcrossAllSources() {
        repeat(12) { i ->
            val at = 100L + 4L * i
            assertEquals(TUNE_UP, knob.rotate(POC, true, at, true))
            assertEquals(IGNORE, knob.rotate(POC, true, at, true))
        }
        for (source in listOf(KEY, SETTINGS, ACTIVITY)) {
            repeat(12) { i -> assertEquals(IGNORE, knob.rotate(source, true, 150L + i, true)) }
        }
        assertEquals(TUNE_UP, knob.rotate(KEY, true, 162, true))
        assertEquals(IGNORE, knob.rotate(POC, true, 163, true))
    }

    @Test fun reorderingAndDirectionReversalDoNotReplayOldTurns() {
        assertEquals(TUNE_UP, knob.rotate(KEY, true, 100, true))
        assertEquals(TUNE_DOWN, knob.rotate(KEY, false, 110, true))
        assertEquals(TUNE_UP, knob.rotate(KEY, true, 120, true))
        assertEquals(IGNORE, knob.rotate(POC, true, 122, true))
        assertEquals(IGNORE, knob.rotate(POC, false, 112, true))
        assertEquals(IGNORE, knob.rotate(POC, true, 102, true))
        assertEquals(IGNORE, knob.rotate(KEY, false, 89, true))
        assertEquals(TUNE_UP, knob.rotate(POC, true, 126, true))
        assertEquals(TUNE_UP, knob.rotate(SETTINGS, true, 240, true))
    }

    @Test fun unavailableTuningDoesNotAdjustVolumeOrReplayAfterRecovery() {
        assertEquals(IGNORE, knob.rotate(KEY, false, 20, false))
        assertEquals(IGNORE, knob.rotate(POC, false, 24, true))
        assertEquals(TUNE_DOWN, knob.rotate(KEY, false, 27, true))
    }

    @Test fun closedSessionIgnoresLateInputAndNewSessionStartsClean() {
        assertEquals(TUNE_UP, knob.rotate(POC, true, 10, true))
        knob.close()
        knob.close()
        assertEquals(IGNORE, knob.rotate(KEY, true, 260, true))
        assertEquals(TUNE_UP, Pdc690Knob().rotate(KEY, true, 20, true))
    }
}
