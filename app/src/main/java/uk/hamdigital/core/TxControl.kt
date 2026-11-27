package uk.hamdigital.core

import kotlinx.coroutines.flow.MutableStateFlow
import uk.hamdigital.audio.Transmitter
import uk.hamdigital.rig.Ic705

object PttLock {
    val locked = MutableStateFlow(true)
    @Synchronized fun toggle() { if (locked.value) unlock() else lock() }
    fun unlock() { locked.value = false }
    fun lock() {
        if (!locked.value) {
            locked.value = true
            uk.hamdigital.audio.VoiceTx.stop()
            TxControl.stopAll()
        }
    }
}

object TxControl {
    @Volatile var licensed = false
    @Volatile var txLevel = 0.30f
    @Volatile private var generation = 0L

    fun beginTx(): Long = synchronized(this) { generation++; generation }
    fun cancelTx(): Long = synchronized(this) { generation++; generation }
    fun snapshot(): Long = synchronized(this) { generation }
    fun beginTxIfCurrent(expected: Long): Long? = synchronized(this) { if (expected >= 0L && expected != generation) null else { generation++; generation } }
    fun isCurrent(token: Long): Boolean = token == generation

    fun stopAll() {
        cancelTx()
        Transmitter.halt()
        Ic705.stopCw()
        Ic705.stopAtuForSafety()
    }

    fun stopOthers(keep: Mode?) {
        cancelTx()
        if (keep != Mode.FT8 && FtQso.FT8.state.value.enabled) FtQso.FT8.halt()
        if (keep != Mode.FT4 && FtQso.FT4.state.value.enabled) FtQso.FT4.halt()
        if (keep != Mode.FT2 && FtQso.FT2.state.value.enabled) FtQso.FT2.halt()
        if (keep != Mode.WSPR && WsprBeacon.state.value.enabled) WsprBeacon.enable(false)
        if (keep != Mode.JS8 && Js8Tx.queued.value > 0) Js8Tx.halt()
        if (keep == null || Transmitter.owner != keep.name) Transmitter.halt()
        if (keep != Mode.CW) Ic705.stopCw()
    }
}
