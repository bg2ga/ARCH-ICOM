package uk.hamdigital.rig

import kotlinx.coroutines.flow.MutableStateFlow
import uk.hamdigital.icom.IcomScopeAssembler

/** Only the network transport assembles scope frames. Serialize start/stop with delayed requests. */
internal class IcomScopeStream(
    private val dualReceiver: () -> Boolean,
    private val send: (IntArray) -> Unit,
) {
    val frames = MutableStateFlow<IcomScopeAssembler.Frame?>(null)
    private var assembler = IcomScopeAssembler()
    @Volatile private var lastFrameMs = 0L
    @Volatile private var connected = false
    @Volatile private var enabled = false // Wait for the persisted preference before subscribing.
    val active get() = connected && enabled

    fun fresh(): Boolean = active && lastFrameMs > 0L && System.currentTimeMillis() - lastFrameMs < 3000L

    private fun reset() {
        assembler = IcomScopeAssembler()
        lastFrameMs = 0L
        frames.value = null
    }

    @Synchronized fun session(connected: Boolean) {
        this.connected = connected
        reset()
        // The normal start is delayed until the radio has settled after login.
        if (connected && !enabled) stopOutput()
    }

    @Synchronized fun setEnabled(enabled: Boolean) {
        if (this.enabled == enabled) return
        this.enabled = enabled
        if (enabled) request() else {
            reset()
            if (connected) stopOutput()
        }
    }

    // Stop CI-V output only. Leave the radio's front-panel scope alone.
    private fun stopOutput() = send(intArrayOf(0x27, 0x11, 0x00))

    @Synchronized fun request() {
        if (!active) return
        send(intArrayOf(0x27, 0x10, 0x01))
        send(intArrayOf(0x27, 0x11, 0x01))
        send(intArrayOf(0x27, 0x14, 0x00))
        send(intArrayOf(0x27, 0x15, 0x00))
        send(intArrayOf(0x27, 0x17, 0x00))
        send(intArrayOf(0x27, 0x1A, 0x00))
        if (dualReceiver()) send(intArrayOf(0x27, 0x12))
    }

    @Synchronized fun control(body: IntArray) {
        if (active) send(body)
    }

    @Synchronized fun accept(bytes: ByteArray, from: Int, end: Int) {
        if (!active || end <= from) return
        val frame = assembler.accept(bytes.copyOfRange(from, end)) ?: return
        lastFrameMs = System.currentTimeMillis()
        frames.value = frame
    }
}
