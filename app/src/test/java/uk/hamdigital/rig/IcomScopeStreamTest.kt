package uk.hamdigital.rig

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.hamdigital.icom.IcomScopeAssembler

class IcomScopeStreamTest {
    private val writes = mutableListOf<List<Int>>()
    private val stream = IcomScopeStream({ true }) { writes.add(it.toList()) }
    private val stop = listOf(0x27, 0x11, 0x00)
    private val start = listOf(0x27, 0x11, 0x01)

    @Test fun noSubscriptionBeforePreferencesOrWithoutALink() {
        stream.setEnabled(true)
        stream.request()
        stream.control(intArrayOf(0x27, 0x15))
        stream.setEnabled(false)
        assertTrue(writes.isEmpty())

        stream.session(true)
        stream.request()
        stream.control(intArrayOf(0x27, 0x1A))
        assertEquals(listOf(stop), writes)
        assertFalse(stream.active)
    }

    @Test fun switchesImmediatelyAndDelayedRetriesRespectTheLastChoice() {
        stream.session(true)
        writes.clear()
        stream.setEnabled(true)
        stream.setEnabled(true)
        assertEquals(1, writes.count { it == start })
        assertTrue(listOf(0x27, 0x12) in writes)

        writes.clear()
        stream.setEnabled(false)
        stream.setEnabled(false)
        stream.request()
        stream.control(intArrayOf(0x27, 0x12, 1))
        assertEquals(listOf(stop), writes)

        stream.session(false)
        stream.session(true)
        stream.request()
        assertEquals(listOf(stop, stop), writes)
        stream.setEnabled(true)
        stream.session(false)
        stream.request()
        stream.session(true)
        stream.request()
        assertEquals(2, writes.count { it == start })
    }

    @Test fun disablingDropsPublishedFramesLatePacketsAndIncompleteSweeps() {
        stream.setEnabled(true)
        stream.session(true)
        val samples = IcomScopeAssembler.AMPLITUDE_COUNT
        val whole = byteArrayOf(1, 1) + ByteArray(12 + samples)
        val first = byteArrayOf(1, 2) + ByteArray(12 + 300)
        val last = byteArrayOf(2, 2) + ByteArray(samples - 300)
        stream.accept(whole, 0, whole.size)
        assertTrue(stream.fresh())
        stream.accept(first, 0, first.size)
        stream.setEnabled(false)
        stream.accept(whole, 0, whole.size)
        assertFalse(stream.fresh())
        assertNull(stream.frames.value)
        stream.setEnabled(true)
        stream.accept(last, 0, last.size)
        assertNull(stream.frames.value)
        stream.accept(first, 0, first.size)
        stream.session(false)
        stream.session(true)
        stream.accept(last, 0, last.size)
        assertNull(stream.frames.value)
        stream.accept(whole, 0, whole.size)
        assertEquals(samples, stream.frames.value?.amplitudes?.size)
    }

    @Test fun splitScopeFrameAndControlReplyShareOneNetworkRead() {
        val header = byteArrayOf(0xFE.toByte(), 0xFE.toByte(), 0xE0.toByte(), 0xA4.toByte())
        val ack = header + byteArrayOf(0xFB.toByte(), 0xFD.toByte())
        val scope = header + byteArrayOf(0x27, 0, 0, 1, 1) +
            ByteArray(12 + IcomScopeAssembler.AMPLITUDE_COUNT) { if (it >= 12) 37 else 0 } +
            0xFD.toByte()
        val previous = Ic705.controlSeenMs
        try {
            Ic705.setScopeEnabled(true)
            Ic705.scopeStream.session(true)
            Ic705.controlSeenMs = 0
            Ic705.netFrame(scope.copyOfRange(0, 100))
            assertNull(Ic705.scopeStream.frames.value)
            Ic705.netFrame(scope.copyOfRange(100, scope.size) + ack)
            assertEquals(37, Ic705.scopeStream.frames.value?.amplitudes?.last())
            assertTrue(Ic705.controlSeenMs > 0L)
            Ic705.scopeStream.session(false)
            Ic705.setScopeEnabled(false)
            Ic705.controlSeenMs = 0
            Ic705.netFrame(scope + ack)
            assertNull(Ic705.scopeStream.frames.value)
            assertTrue(Ic705.controlSeenMs > 0L)

            // A sweep begun while disabled must not surface after re-enabling.
            Ic705.netFrame(scope.copyOfRange(0, 100))
            Ic705.setScopeEnabled(true)
            Ic705.scopeStream.session(true)
            Ic705.netFrame(scope.copyOfRange(100, scope.size))
            assertNull(Ic705.scopeStream.frames.value)
        } finally {
            Ic705.scopeStream.session(false)
            Ic705.setScopeEnabled(false)
            Ic705.controlSeenMs = previous
        }
    }
}
