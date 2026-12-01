package uk.hamdigital.audio

import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayAudioAssemblerTest {
    @Test fun joinsContiguousFragments() {
        val frame = assemblePair(100, 101)
        requireNotNull(frame)
        assertEquals(1_920, frame.pcm.size)
        assertEquals(48_000, frame.sampleRate)
        assertEquals(1, frame.channels)
        assertEquals(2, frame.fragments)
    }

    @Test fun emitsFramesEvenWhenSeveral20msFramesArriveBackToBack() {
        val assembler = GatewayAudioAssembler()
        assertNull(assembler.accept(10, ByteArray(1_364)))
        val first = assembler.accept(11, ByteArray(556))
        val second = assembler.accept(12, ByteArray(1_364))
        val third = assembler.accept(13, ByteArray(556))
        requireNotNull(first)
        assertNull(second)
        requireNotNull(third)
        assertEquals(1_920, first.pcm.size)
        assertEquals(1_920, third.pcm.size)
    }

    @Test fun emitsCompletedSinglePacketImmediately() {
        val assembler = GatewayAudioAssembler()
        val frame = assembler.accept(1, ByteArray(1_920))
        requireNotNull(frame)
        assertEquals(1_920, frame.pcm.size)
        assertEquals(48_000, frame.sampleRate)
    }

    @Test fun dropsIncompleteOrSequenceGappedFragments() {
        val assembler = GatewayAudioAssembler()
        assertNull(assembler.accept(20, ByteArray(1_364)))
        assertNull(assembler.accept(22, ByteArray(556)))
        assertNull(assembler.accept(23, ByteArray(1_364)))
        requireNotNull(assembler.accept(24, ByteArray(556)))
    }

    @Test fun joinsTwoChannelThreeFragmentFrame() {
        val assembler = GatewayAudioAssembler()
        assertNull(assembler.accept(50, ByteArray(1_364)))
        assertNull(assembler.accept(51, ByteArray(1_364)))
        val frame = assembler.accept(52, ByteArray(1_112))
        requireNotNull(frame)
        assertEquals(3_840, frame.pcm.size)
        assertEquals(48_000, frame.sampleRate)
        assertEquals(2, frame.channels)
        assertEquals(3, frame.fragments)
    }

    @Test fun receiverCloseDuringAcceptDoesNotEscape() {
        repeat(20) {
            val errors = ConcurrentLinkedQueue<Throwable>()
            val receiver = GatewayAudioReceiver { }
            val worker = Thread {
                try {
                    repeat(100) { receiver.accept(it, ByteArray(1_364)) }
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

    private fun assemblePair(firstSeq: Int, secondSeq: Int): GatewayAudioFrame? {
        val assembler = GatewayAudioAssembler()
        assertNull(assembler.accept(firstSeq, ByteArray(1_364)))
        return assembler.accept(secondSeq, ByteArray(556))
    }
}
