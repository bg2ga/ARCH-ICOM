package uk.hamdigital.rig

import uk.hamdigital.core.RigModel
import uk.hamdigital.core.RigModels

/** Pure CI-V and meter conversions, kept separate so they can be tested without a radio. */
internal object Ic705Codec {
    fun dtcsPolarity(txInvert: Boolean, rxInvert: Boolean): Int =
        (if (txInvert) 0x10 else 0) or (if (rxInvert) 0x01 else 0)

    fun levelBcd(value: Int): IntArray {
        val n = value.coerceIn(0, 255)
        return intArrayOf(n / 100, ((n % 100 / 10) shl 4) or (n % 10))
    }

    fun levelValue(data: List<Int>, at: Int = 0): Int {
        if (data.size <= at) return 0
        val hundreds = data[at] and 0xFF
        val tail = if (data.size > at + 1) data[at + 1] and 0xFF else 0
        return hundreds * 100 + (tail shr 4) * 10 + (tail and 0x0F)
    }

    fun frequencyBcd(hz: Long): IntArray {
        var value = hz.coerceAtLeast(0L)
        return IntArray(5) {
            val lo = (value % 10).toInt()
            value /= 10
            val hi = (value % 10).toInt()
            value /= 10
            (hi shl 4) or lo
        }
    }

    // The IC-9700 uses all six BCD digits of the offset on the 23 cm band.
    fun offsetLimitHz(model: RigModel, targetHz: Long): Long =
        if (model.id == RigModels.IC9700.id && targetHz in RigModels.IC9700.receivedRanges[2]) 99_999_900L else 9_999_900L

    fun normalizedOffsetHz(hz: Long, model: RigModel = RigModels.IC705, targetHz: Long = 0L): Long {
        val bounded = hz.coerceIn(0L, offsetLimitHz(model, targetHz))
        return ((bounded + 50L) / 100L) * 100L
    }

    fun repeaterOffsetBcd(hz: Long, model: RigModel = RigModels.IC705, targetHz: Long = 0L): IntArray =
        frequencyBcd(normalizedOffsetHz(hz, model, targetHz)).copyOfRange(1, 4)

    fun offsetValue(data: List<Int>, at: Int = 0): Long {
        if (data.size < at + 3) return 0L
        return frequencyValue(listOf(0) + data.subList(at, at + 3))
    }

    fun duplexMode(mode: Int): Int = when (mode) {
        0x11, 0x12, 0x13 -> mode
        else -> 0x10
    }

    fun duplexState(reply: Int): Int = if (reply == 0x00) 0x10 else reply

    fun frequencyValue(data: List<Int>, at: Int = 0): Long {
        var hz = 0L
        var multiplier = 1L
        repeat(5) { i ->
            if (at + i < data.size) {
                val byte = data[at + i] and 0xFF
                hz += ((byte and 0x0F) + 10 * (byte shr 4)) * multiplier
            }
            multiplier *= 100L
        }
        return hz
    }

    fun filterLimit(mode: String): Int = when {
        mode.startsWith("AM") || mode.startsWith("WFM") -> 49
        mode.startsWith("RTTY") -> 31
        else -> 40
    }

    fun filterWidth(mode: String, index: Int): Int {
        val i = index.coerceIn(0, filterLimit(mode))
        return if (mode.startsWith("AM") || mode.startsWith("WFM")) 200 + i * 200
        else if (i <= 10) 50 + i * 50 else 600 + (i - 10) * 100
    }

    fun modeQuery(selected: Boolean): IntArray = intArrayOf(0x26, if (selected) 0x00 else 0x01)

    fun dualWatchCommand(on: Boolean): IntArray = intArrayOf(0x16, 0x59, if (on) 1 else 0)

    fun satelliteModeCommand(on: Boolean): IntArray = intArrayOf(0x16, 0x5A, if (on) 1 else 0)

    fun atuCommand(mode: Int): IntArray = intArrayOf(0x1C, 0x01, mode.coerceIn(0, 2))

    fun levelPercent(raw: Int): Int = ((raw.coerceIn(0, 255) * 100 + 127) / 255).coerceIn(0, 100)

    fun rawFromPercent(value: Int): Int = ((value.coerceIn(0, 100) * 255 + 50) / 100).coerceIn(0, 255)

    fun nrDisplay(raw: Int): Int = if (raw <= 0) 0 else (((raw.coerceIn(1, 255) * 9 + 127) / 255).coerceIn(1, 9))

    fun nrRaw(value: Int): Int = if (value <= 0) 0 else ((value.coerceIn(1, 9) * 255 + 4) / 9).coerceIn(1, 255)

    /** IC-705 CI-V meter calibration: 0..241 maps to 0..16 V. */
    fun supplyVoltage(raw: Int): Float = raw.coerceIn(0, 241) * 16f / 241f

    /** CI-V current meter calibration; the upper range depends on the radio model. */
    fun supplyCurrent(raw: Int, maxAmps: Float = 4f): Float = raw.coerceIn(0, 241) * maxAmps / 241f

    data class VfoModeReply(
        val modeByte: Int,
        val dataOn: Boolean,
        val filter: Int,
    )

    fun vfoModeReply(data: List<Int>): VfoModeReply? {
        if (data.size < 4) return null
        return VfoModeReply(
            modeByte = data[1] and 0xFF,
            dataOn = (data[2] and 0xFF) != 0,
            filter = data[3] and 0xFF,
        )
    }

    data class VfoQueryContext(
        val epoch: Long,
        val selectedVfo: Int,
        val issuedAtMs: Long,
    )

    /**
     * CI-V replies carry no request id. Keep one FIFO per selected/unselected command so a delayed
     * reply from before a VFO switch cannot be assigned to the newly selected VFO.
     */
    class VfoQueryTracker {
        private val queues = mutableMapOf<Int, ArrayDeque<VfoQueryContext>>()

        private fun key(command: Int, subcommand: Int): Int = (command shl 8) or (subcommand and 0xFF)

        @Synchronized
        fun enqueue(command: Int, subcommand: Int, context: VfoQueryContext) {
            val queue = queues.getOrPut(key(command, subcommand)) { ArrayDeque() }
            if (queue.size >= 8) queue.removeFirst()
            queue.addLast(context)
        }

        @Synchronized
        fun consumeTarget(
            command: Int,
            subcommand: Int,
            nowMs: Long,
            currentEpoch: Long,
            maxAgeMs: Long = 3_000L,
        ): Int? {
            val queue = queues[key(command, subcommand)] ?: return null
            while (queue.isNotEmpty()) {
                val context = queue.removeFirst()
                if (nowMs - context.issuedAtMs > maxAgeMs || context.epoch != currentEpoch) continue
                return when (subcommand) {
                    0x00 -> context.selectedVfo.coerceIn(0, 1)
                    0x01 -> 1 - context.selectedVfo.coerceIn(0, 1)
                    else -> null
                }
            }
            return null
        }

        @Synchronized
        fun clear() = queues.clear()
    }

    fun withDualFrequency(state: RigState, targetVfo: Int, hz: Long): RigState = when (targetVfo) {
        0 -> state.copy(freqAHz = hz, freqHz = if (state.selectedVfo == 0) hz else state.freqHz)
        1 -> state.copy(freqBHz = hz, freqHz = if (state.selectedVfo == 1) hz else state.freqHz)
        else -> state
    }

    fun withDualMode(
        state: RigState,
        targetVfo: Int,
        label: String,
        dataOn: Boolean,
        filter: Int,
    ): RigState {
        val stableFilter = filter.takeIf { it in 1..3 } ?: state.filter
        return when (targetVfo) {
            0 -> state.copy(
                modeA = label,
                dataA = dataOn,
                mode = if (state.selectedVfo == 0) label else state.mode,
                data = if (state.selectedVfo == 0) dataOn else state.data,
                filter = if (state.selectedVfo == 0) stableFilter else state.filter,
            )
            1 -> state.copy(
                modeB = label,
                dataB = dataOn,
                mode = if (state.selectedVfo == 1) label else state.mode,
                data = if (state.selectedVfo == 1) dataOn else state.data,
                filter = if (state.selectedVfo == 1) stableFilter else state.filter,
            )
            else -> state
        }
    }
}
