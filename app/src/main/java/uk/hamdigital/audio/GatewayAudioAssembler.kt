package uk.hamdigital.audio

import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService

internal data class GatewayAudioFrame(
    val pcm: ByteArray,
    val sampleRate: Int,
    val channels: Int,
    val fragments: Int,
)

internal data class GatewayAudioFormat(val sampleRate: Int, val channels: Int)

private val GATEWAY_FRAME_BYTES = setOf(320, 480, 640, 960, 1_280, 1_920, 3_840)
private const val GATEWAY_FRAGMENT_BYTES = 1_364
private const val GATEWAY_FRAGMENT_TAIL_BYTES = 556
private const val GATEWAY_FRAGMENT_2CH_TAIL_BYTES = 1_112

internal fun gatewayAudioFormat(frameBytes: Int): GatewayAudioFormat? = when (frameBytes) {
    320 -> GatewayAudioFormat(8_000, 1)
    480 -> GatewayAudioFormat(12_000, 1)
    640 -> GatewayAudioFormat(16_000, 1)
    960 -> GatewayAudioFormat(24_000, 1)
    1_280 -> GatewayAudioFormat(16_000, 2)
    1_920 -> GatewayAudioFormat(48_000, 1)
    3_840 -> GatewayAudioFormat(48_000, 2)
    else -> null
}

/**
 * Reassembles the gateway's Icom audio packets by transport sequence and payload size.
 *
 * The previous implementation used a 12 ms inter-packet timer to decide where a frame ended.
 * That failed when several 20 ms frames arrived in a burst (common after WiFi/VPN jitter or a
 * short receiver reorder): a new 1364-byte first fragment could arrive before the previous
 * frame was flushed, causing the whole group to be discarded. Sequence-aware assembly removes
 * that timing dependency and emits each complete 20 ms frame immediately.
 */
internal class GatewayAudioAssembler {
    private val pending = ByteArrayOutputStream(3_840)
    private var lastSeq = -1
    private val fragmentSizes = ArrayList<Int>(3)

    @Synchronized
    fun accept(sequence: Int, fragment: ByteArray): GatewayAudioFrame? {
        if (fragment.isEmpty()) return null
        if (fragment.size in GATEWAY_FRAME_BYTES) {
            reset()
            return frameFor(fragment, 1)
        }
        if (fragment.size != GATEWAY_FRAGMENT_BYTES &&
            fragment.size != GATEWAY_FRAGMENT_TAIL_BYTES &&
            fragment.size != GATEWAY_FRAGMENT_2CH_TAIL_BYTES
        ) {
            reset()
            return null
        }

        if (pending.size() == 0) {
            if (fragment.size != GATEWAY_FRAGMENT_BYTES) return null
            lastSeq = sequence
            pending.write(fragment)
            fragmentSizes += fragment.size
            return null
        }

        if (nextSequence(lastSeq) != sequence) {
            reset()
            if (fragment.size != GATEWAY_FRAGMENT_BYTES) return null
            lastSeq = sequence
            pending.write(fragment)
            fragmentSizes += fragment.size
            return null
        }

        pending.write(fragment)
        fragmentSizes += fragment.size
        lastSeq = sequence
        val frame = when {
            fragmentSizes == listOf(GATEWAY_FRAGMENT_BYTES, GATEWAY_FRAGMENT_TAIL_BYTES) -> takeReady(1_920)
            fragmentSizes == listOf(
                GATEWAY_FRAGMENT_BYTES,
                GATEWAY_FRAGMENT_BYTES,
                GATEWAY_FRAGMENT_2CH_TAIL_BYTES,
            ) -> takeReady(3_840)
            fragmentSizes == listOf(GATEWAY_FRAGMENT_BYTES, GATEWAY_FRAGMENT_BYTES) -> null
            else -> null.also { reset() }
        }
        return frame
    }

    @Synchronized
    fun reset() {
        pending.reset()
        lastSeq = -1
        fragmentSizes.clear()
    }

    private fun takeReady(expectedBytes: Int): GatewayAudioFrame? {
        if (pending.size() != expectedBytes) {
            reset()
            return null
        }
        val pcm = pending.toByteArray()
        val fragments = fragmentSizes.size
        reset()
        return frameFor(pcm, fragments)
    }

    private fun frameFor(pcm: ByteArray, fragments: Int): GatewayAudioFrame? {
        val format = gatewayAudioFormat(pcm.size) ?: return null
        return GatewayAudioFrame(pcm, format.sampleRate, format.channels, fragments)
    }

    private fun nextSequence(sequence: Int): Int = (sequence + 1) and 0xFFFF
}

internal class GatewayAudioReceiver(
    private val sink: (GatewayAudioFrame) -> Unit,
) : AutoCloseable {
    private val lock = Any()
    private val assembler = GatewayAudioAssembler()
    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "icom-gateway-audio").apply { isDaemon = true }
    }
    @Volatile private var closed = false

    fun accept(sequence: Int, fragment: ByteArray) {
        if (closed || fragment.isEmpty()) return
        val frame = synchronized(lock) {
            if (closed) return
            assembler.accept(sequence, fragment)
        }
        frame?.let { ready -> runCatching { executor.execute { emit(ready) } } }
    }

    private fun emit(frame: GatewayAudioFrame) {
        if (!closed) runCatching { sink(frame) }
    }

    override fun close() {
        closed = true
        synchronized(lock) {
            assembler.reset()
        }
        executor.shutdownNow()
    }
}
