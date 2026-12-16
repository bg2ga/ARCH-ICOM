package uk.hamdigital.hytera

import org.junit.Assert.*
import org.junit.Test

class NarrowbandLeaseTest {
    private var nb: Int? = 1
    private val writes = mutableListOf<Int>()
    private var marked = false
    private var saveOk = true
    private var apply = true
    private var readError = false
    private var afterSet: (() -> Unit)? = null

    private fun lease() = NarrowbandLease(
        read = { if (readError) null else nb },
        set = { value ->
            if (value == 0) assertTrue("must journal before closing", marked)
            writes.add(value)
            if (apply) nb = value
            afterSet?.invoke()
        },
        remember = { if (saveOk) marked = it; saveOk },
        waitForAck = {},
        pending = marked
    )

    @Test fun pausesOnceAndRestoresOnce() {
        val control = lease()
        repeat(5) { assertEquals(NarrowbandLease.Result.HELD, control.acquire()) }
        assertEquals(NarrowbandLease.Result.RESTORED, control.release())
        control.release()
        assertEquals(listOf(0, 1), writes)
        assertFalse(marked)
    }

    @Test fun originallyClosedStaysClosed() {
        nb = 0
        val control = lease()
        assertEquals(NarrowbandLease.Result.OFF, control.acquire())
        control.release()
        assertTrue(writes.isEmpty())
    }

    @Test fun unknownDoesNotChangeState() {
        for (bad in listOf(null, -1, 2)) {
            nb = bad
            val control = lease()
            assertEquals(NarrowbandLease.Result.UNKNOWN, control.acquire())
            control.release()
        }
        assertTrue(writes.isEmpty())
    }

    @Test fun failureToPersistDoesNotTouchRadio() {
        saveOk = false
        assertEquals(NarrowbandLease.Result.FAILED, lease().acquire())
        assertTrue(writes.isEmpty())
    }

    @Test fun noFalseSuccessIfDspIgnoresRequest() {
        apply = false
        assertEquals(NarrowbandLease.Result.FAILED, lease().acquire())
        assertFalse(marked)
    }

    @Test fun recoverAfterProcessLossEvenIfModeHasBeenDisabled() {
        lease().acquire()
        val restored = lease().release()
        assertEquals(NarrowbandLease.Result.RESTORED, restored)
        assertEquals(listOf(0, 1), writes)
    }

    @Test fun failedRestoreRemainsJournaledAndRetryable() {
        val control = lease()
        control.acquire()
        apply = false
        assertEquals(NarrowbandLease.Result.PENDING, control.release())
        assertTrue(marked)
        apply = true
        assertEquals(NarrowbandLease.Result.RESTORED, lease().release())
        assertFalse(marked)
    }

    @Test fun preservesEvidenceOnLostReadback() {
        afterSet = { readError = true }
        assertEquals(NarrowbandLease.Result.PENDING, lease().acquire())
        assertTrue(marked)
        afterSet = null
        readError = false
        assertEquals(NarrowbandLease.Result.RESTORED, lease().release())
        assertEquals(1, nb)
    }

    @Test fun externalDspResetDuringSession() {
        val control = lease()
        control.acquire()
        nb = 1
        control.acquire()
        control.release()
        assertEquals(listOf(0, 0, 1), writes)
    }
}
