package uk.hamdigital.hytera

import java.util.Locale

internal const val RX_HOLD_MS = 2_200L

/** The always-visible channel and the in-call label are separate on DREAM 5504. */
internal interface DreamDisplay {
    fun channel(text: String)
    fun call(active: Boolean, type: Int)
    fun contact(text: String, type: Int)
}

/** One instance per radio link. Only the display worker calls these methods. */
internal class Pdc690Display(private val output: DreamDisplay) {
    private companion object {
        const val RX = 6
        const val TX = 8
        const val IDLE = 9
    }

    private var frequency = 0L
    private var label = ""
    private var published = ""
    private var shown = 0
    private var callType = 0 // synchronize the idle state on first bind, even after a process restart
    private var lastWrite = 0L
    private var ignoreThrough = -1L

    fun update(hz: Long, transmitting: Boolean, signalAt: Long, now: Long, listening: Boolean? = null) {
        // MEM/VFO transitions can temporarily return zero or a blank name.
        if (hz > 0L && hz != frequency) {
            frequency = hz
            label = String.format(Locale.US, "%d.%03d.%03d", hz / 1_000_000, hz / 1_000 % 1_000, hz % 1_000)
        }
        if (frequency == 0L) return
        if (transmitting) ignoreThrough = now
        val type = when {
            transmitting -> TX
            listening != null -> if (listening) RX else IDLE
            signalAt > ignoreThrough && now - signalAt in 0L until RX_HOLD_MS -> RX
            else -> IDLE
        }
        // In online mode do not publish an initial release to another active system client.
        if (listening != null && callType == 0 && type == IDLE) callType = IDLE
        if (type != callType) {
            // DREAM uses call type 6 for reception and 7 for transmission.
            output.call(type != IDLE, when (type) { RX -> RX; TX -> 7; else -> -1 })
            callType = type
        }
        // An unchanged DREAM contact also republishes WB status to the DSP. While
        // online, update a live receiver only on a real state/frequency change.
        if (type == shown && published == label && (listening == true && type == RX || now - lastWrite < 5_000L)) return
        output.channel(label)
        if (listening == null || type != IDLE || shown == RX || shown == TX) output.contact(label, type)
        published = label
        shown = type
        lastWrite = now
    }

    fun close() {
        if (callType == RX || callType == TX) {
            output.call(false, -1)
            callType = IDLE
            output.channel(label)
            output.contact(label, IDLE)
        }
    }
}
