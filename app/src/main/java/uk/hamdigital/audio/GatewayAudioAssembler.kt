package uk.hamdigital.audio

import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

internal data class GatewayAudioFrame(
    val pcm: ByteArray,
    val sampleRate: Int,
    val channels: Int,
    val fragments: Int,
)

internal data class GatewayAudioFormat(val sampleRate: Int, val channels: Int)

private val GATEWAY_FRAME_BYTES = setOf(320, 480, 640, 960, 1_280, 1_920, 3_840)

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

internal class GatewayAudioAssembler(
    private val fragmentGapNs: Long = 12_000_000L,
    private val maxFrameBytes: Int = 3_840,
) {
    private val pending = ByteArrayOutputStream(3_840)
    private var lastFragmentNs = 0L
    private var fragmentCount = 0
    private val fragmentSizes = ArrayList<Int>(3)

    @Synchronized
    fun accept(fragment: ByteArray, nowNs: Long): GatewayAudioFrame? {
        if (fragment.isEmpty()) return null
        val ready = if (pending.size() > 0 && nowNs - lastFragmentNs >= fragmentGapNs) takeReadyOrDrop() else null
        if (pending.size() > 0 && !validNextFragment(fragment.size)) reset()
        if (pending.size() == 0 && fragment.size != 1_364 && gatewayAudioFormat(fragment.size) == null) return ready
        if (pending.size() + fragment.size > maxFrameBytes) reset()
        pending.write(fragment)
        fragmentSizes += fragment.size
        lastFragmentNs = nowNs
        fragmentCount++
        return ready
    }

    @Synchronized
    fun flushIfDue(nowNs: Long): GatewayAudioFrame? =
        if (pending.size() > 0 && nowNs - lastFragmentNs >= fragmentGapNs) takeReadyOrDrop() else null

    @Synchronized
    fun reset() {
        pending.reset()
        lastFragmentNs = 0L
        fragmentCount = 0
        fragmentSizes.clear()
    }

    private fun validNextFragment(size: Int): Boolean = when {
        fragmentSizes.size == 1 && fragmentSizes[0] == 1_364 -> size == 556 || size == 1_364
        fragmentSizes.size == 2 && fragmentSizes[0] == 1_364 && fragmentSizes[1] == 1_364 -> size == 1_112
        else -> false
    }

    private fun validFragmentSequence(): Boolean = when (pending.size()) {
        1_920 -> fragmentSizes.size == 1 || fragmentSizes == listOf(1_364, 556)
        3_840 -> fragmentSizes.size == 1 || fragmentSizes == listOf(1_364, 1_364, 1_112)
        in GATEWAY_FRAME_BYTES -> fragmentSizes.size == 1
        else -> false
    }

    private fun takeReadyOrDrop(): GatewayAudioFrame? {
        val frameBytes = pending.size()
        val format = gatewayAudioFormat(frameBytes)
        if (format == null || frameBytes !in GATEWAY_FRAME_BYTES || !validFragmentSequence()) {
            reset()
            return null
        }
        val pcm = pending.toByteArray()
        val frame = GatewayAudioFrame(pcm, format.sampleRate, format.channels, fragmentCount)
        reset()
        return frame
    }
}

internal class GatewayAudioReceiver(
    private val sink: (GatewayAudioFrame) -> Unit,
) : AutoCloseable {
    private val lock = Any()
    private val assembler = GatewayAudioAssembler()
    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "icom-gateway-audio").apply { isDaemon = true }
    }
    private var epoch = 0L
    private var flushTask: ScheduledFuture<*>? = null
    @Volatile private var closed = false

    fun accept(fragment: ByteArray) {
        if (closed || fragment.isEmpty()) return
        val ready: GatewayAudioFrame?
        val scheduledEpoch: Long
        synchronized(lock) {
            if (closed) return
            flushTask?.cancel(false)
            val now = System.nanoTime()
            ready = assembler.accept(fragment, now)
            epoch++
            scheduledEpoch = epoch
            flushTask = runCatching {
                executor.schedule({
                    val frame = synchronized(lock) {
                        if (!closed && epoch == scheduledEpoch) assembler.flushIfDue(System.nanoTime()) else null
                    }
                    frame?.let(::emit)
                }, 13L, TimeUnit.MILLISECONDS)
            }.getOrNull()
        }
        ready?.let { frame -> runCatching { executor.execute { emit(frame) } } }
    }

    private fun emit(frame: GatewayAudioFrame) {
        if (!closed) runCatching { sink(frame) }
    }

    override fun close() {
        closed = true
        synchronized(lock) {
            flushTask?.cancel(false)
            flushTask = null
            assembler.reset()
        }
        executor.shutdownNow()
    }
}
