package uk.hamdigital.rig

internal fun RigState.canSelectWlanAf() = link == RigState.Link.CONNECTED && wlanOutput == 1 &&
    freqHz > 0 && mode.isNotBlank() && !vfoSwitching && !tx && !txRequested

/** IC-705 CI-V 15 01 and 15 05 report the receiver's gates, independently of the SQL knob. */
internal class Ic705Squelch {
    private var startedAt = -1L
    private var carrierAt = -1L
    private var carrierOpen = false
    private var toneAt = -1L
    private var toneOpen = false

    @Synchronized
    fun reset(nowMs: Long = -1L) {
        startedAt = nowMs
        carrierAt = -1L
        toneAt = -1L
    }

    @Synchronized
    fun update(sub: Int, open: Boolean, nowMs: Long) {
        if (startedAt < 0 || nowMs < startedAt) return
        when (sub) {
            0x01 -> if (nowMs >= carrierAt) {
                carrierOpen = open
                carrierAt = nowMs
            }
            0x05 -> if (nowMs >= toneAt) {
                toneOpen = open
                toneAt = nowMs
            }
        }
    }

    @Synchronized
    fun status(sub: Int, nowMs: Long): Int = when {
        sub == 0x01 && fresh(carrierAt, nowMs) -> if (carrierOpen) 1 else 0
        sub == 0x05 && fresh(toneAt, nowMs) -> if (toneOpen) 1 else 0
        else -> -1
    }

    @Synchronized
    fun muted(nowMs: Long, toneMode: Int, wlanOutput: Int = 0): Boolean {
        if (startedAt < 0) return false
        // A carrier report can precede the output selection. Never play IF samples.
        if (wlanOutput != 0) return true
        // CI-V 16 5D modes 01 and 06 encode a tone on transmit only.
        val receiveTone = toneMode == 2 || toneMode == 3 || toneMode in 7..9
        val starting = fresh(startedAt, nowMs)
        // A dropped control stream must not reopen a previously confirmed gate.
        if (carrierAt >= 0 && !fresh(carrierAt, nowMs)) return true
        if (toneAt >= 0 && (receiveTone || carrierAt < 0) && !fresh(toneAt, nowMs)) return true
        if (receiveTone && fresh(toneAt, nowMs)) return !toneOpen || (fresh(carrierAt, nowMs) && !carrierOpen)
        if (fresh(carrierAt, nowMs)) return !carrierOpen || (receiveTone && starting)
        if (fresh(toneAt, nowMs)) return !toneOpen
        // Block the initial unsquelched burst but allow audio if the radio never reports status.
        return starting
    }

    private fun fresh(at: Long, nowMs: Long) = at >= 0 && nowMs - at in 0L until 1_500L
}
