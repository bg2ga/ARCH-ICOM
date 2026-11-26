package uk.hamdigital.audio

import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayAudioAssemblerTest {
    @Test fun joinsFragmentsWithNineMillisecondJitter() {
        val frame = assemblePair(9_000_000L)
        requireNotNull(frame)
        assertEquals(1_920, frame.pcm.size)
        assertEquals(48_000, frame.sampleRate)
        assertEquals(1, frame.channels)
        assertEquals(2, frame.fragments)
    }

    @Test fun joinsFragmentsAtTenAndElevenMilliseconds() {
        requireNotNull(assemblePair(10_000_000L))
        requireNotNull(assemblePair(11_000_000L))
    }

    @Test fun flushesCompletedSinglePacket() {
        val assembler = GatewayAudioAssembler()
        val now = 2_000_000_000L
        assertNull(assembler.accept(ByteArray(1_920), now))
        val frame = assembler.flushIfDue(now + 13_000_000L)
        requireNotNull(frame)
        assertEquals(1_920, frame.pcm.size)
        assertEquals(48_000, frame.sampleRate)
    }

    @Test fun emitsFinishedFrameBeforeNextGroup() {
        val assembler = GatewayAudioAssembler()
        val now = 3_000_000_000L
        assembler.accept(ByteArray(1_364), now)
        assembler.accept(ByteArray(556), now + 2_000_000L)
        val frame = assembler.accept(ByteArray(1_364), now + 22_000_000L)
        requireNotNull(frame)
        assertEquals(1_920, frame.pcm.size)
        assertEquals(48_000, frame.sampleRate)
    }

    @Test fun dropsIncompleteOrReversedFragments() {
        val assembler = GatewayAudioAssembler()
        val now = 4_000_000_000L
        assertNull(assembler.accept(ByteArray(1_364), now))
        assertNull(assembler.flushIfDue(now + 13_000_000L))
        assertNull(assembler.accept(ByteArray(556), now + 20_000_000L))
        assertNull(assembler.accept(ByteArray(1_364), now + 21_000_000L))
        assertNull(assembler.flushIfDue(now + 40_000_000L))
    }

    @Test fun receiverCloseDuringAcceptDoesNotEscape() {
        repeat(20) {
            val errors = ConcurrentLinkedQueue<Throwable>()
            val receiver = GatewayAudioReceiver { }
            val worker = Thread {
                try {
                    repeat(100) { receiver.accept(ByteArray(1_364)) }
                } catch (error: Throwable) {
                    errors += error
                }
            }
            worker.start()
            receiver.close()
            worker.join(2_000)
            assertTrue(errors.isEmpty())
            assertTrue(!worker.isAlive)
        }
    }

    @Test fun recognisesOnlyKnownGatewayPcmSizes() {
        assertEquals(GatewayAudioFormat(16_000, 1), gatewayAudioFormat(640))
        assertEquals(GatewayAudioFormat(16_000, 2), gatewayAudioFormat(1_280))
        assertEquals(GatewayAudioFormat(24_000, 1), gatewayAudioFormat(960))
        assertEquals(GatewayAudioFormat(48_000, 1), gatewayAudioFormat(1_920))
        assertEquals(GatewayAudioFormat(48_000, 2), gatewayAudioFormat(3_840))
        assertNull(gatewayAudioFormat(1_364))
        assertNull(gatewayAudioFormat(556))
    }

    private fun assemblePair(jitterNs: Long): GatewayAudioFrame? {
        val assembler = GatewayAudioAssembler()
        val now = 1_000_000_000L
        assertNull(assembler.accept(ByteArray(1_364), now))
        assertNull(assembler.accept(ByteArray(556), now + jitterNs))
        return assembler.flushIfDue(now + jitterNs + 13_000_000L)
    }
}
