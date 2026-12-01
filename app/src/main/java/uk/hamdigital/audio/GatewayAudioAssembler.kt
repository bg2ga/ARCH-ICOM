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
 * Reassembles the gateway's Icom audio packets by payload size, with the transport sequence used only
 * to distinguish an ambiguous two-fragment 48 kHz frame from the start of the next frame.
 *
 * The strict sequence implementation introduced in 3.0.15 dropped an entire frame whenever one UDP
 * fragment was lost, reordered or retransmitted on a mobile network. Size-driven completion is more
 * tolerant: a complete 1364 + 556 pair, or 1364 + 1364 + 1112 group, is emitted even if the sequence
 * jumped. Back-to-back frames still work because a new first fragment starts a fresh assembly when
 * the previous tail is missing.
 */
private const val GATEWAY_FRAGMENT_GAP_NS = 40_000_000L

internal class GatewayAudioAssembler(
    private val fragmentGapNs: Long = GATEWAY_FRAGMENT_GAP_NS,
) {
    private val pending = ByteArrayOutputStream(3_840)
    private var lastSeq = -1
    private var lastFragmentNs = 0L
    private val fragmentSizes = ArrayList<Int>(3)

    @Synchronized
    fun accept(sequence: Int, fragment: ByteArray): GatewayAudioFrame? {
        if (fragment.isEmpty()) return flushIfDue(System.nanoTime())
        val now = System.nanoTime()
        val ready = flushIfDue(now)

        if (fragment.size in GATEWAY_FRAME_BYTES) {
            reset()
            return frameFor(fragment, 1)
        }
        if (fragment.size != GATEWAY_FRAGMENT_BYTES &&
            fragment.size != GATEWAY_FRAGMENT_TAIL_BYTES &&
            fragment.size != GATEWAY_FRAGMENT_2CH_TAIL_BYTES
        ) {
            reset()
            return ready
        }

        if (pending.size() == 0) {
            if (fragment.size == GATEWAY_FRAGMENT_BYTES) begin(sequence, fragment, now)
            return ready
        }

        val completed = when {
            fragmentSizes == listOf(GATEWAY_FRAGMENT_BYTES) &&
                fragment.size == GATEWAY_FRAGMENT_TAIL_BYTES -> {
                append(sequence, fragment, now)
                takeReady(1_920)
            }
            fragmentSizes == listOf(GATEWAY_FRAGMENT_BYTES, GATEWAY_FRAGMENT_BYTES) &&
                fragment.size == GATEWAY_FRAGMENT_2CH_TAIL_BYTES -> {
                append(sequence, fragment, now)
                takeReady(3_840)
            }
            fragmentSizes == listOf(GATEWAY_FRAGMENT_BYTES) &&
                fragment.size == GATEWAY_FRAGMENT_BYTES &&
                nextSequence(lastSeq) == sequence -> {
                append(sequence, fragment, now)
                null
            }
            fragment.size == GATEWAY_FRAGMENT_BYTES -> {
                reset()
                begin(sequence, fragment, now)
                null
            }
            else -> {
                reset()
                null
            }
        }
        return ready ?: completed
    }

    @Synchronized
    fun flushIfDue(nowNs: Long): GatewayAudioFrame? {
        if (pending.size() == 0 || nowNs - lastFragmentNs < fragmentGapNs) return null
        reset()
        return null
    }

    @Synchronized
    fun reset() {
        pending.reset()
        lastSeq = -1
        lastFragmentNs = 0L
        fragmentSizes.clear()
    }

    private fun begin(sequence: Int, fragment: ByteArray, nowNs: Long) {
        lastSeq = sequence
        lastFragmentNs = nowNs
        pending.write(fragment)
        fragmentSizes += fragment.size
    }

    private fun append(sequence: Int, fragment: ByteArray, nowNs: Long) {
        lastSeq = sequence
        lastFragmentNs = nowNs
        pending.write(fragment)
        fragmentSizes += fragment.size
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
