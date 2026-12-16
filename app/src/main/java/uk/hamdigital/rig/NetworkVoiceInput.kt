package uk.hamdigital.rig

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import uk.hamdigital.core.RigModel
import uk.hamdigital.core.RigModels

/** CI-V 1A 05 settings differ even between radios with the same network protocol. */
internal enum class VoicePort(
    val label: String, val level: Int, val normal: Int, val data: Int, val network: Int,
) {
    LAN("LAN", 0x14, 0x15, 0x16, 5),
    WLAN("WLAN", 0x17, 0x18, 0x19, 3);

    fun sourceName(value: Int): String = when (this) {
        LAN -> listOf("MIC", "ACC", "MIC + ACC", "USB", "MIC + USB", "LAN")
        WLAN -> listOf("MIC", "USB", "MIC + USB", "WLAN")
    }.getOrNull(value) ?: "—"

    companion object {
        fun direct(model: RigModel, identified: Boolean, gateway: Boolean): VoicePort? = when {
            !identified || gateway -> null
            model == RigModels.IC9700 -> LAN
            model == RigModels.IC705 -> WLAN
            else -> null
        }
    }
}

internal data class VoiceInputStatus(
    val port: VoicePort, val normal: Int = -1, val data: Int = -1, val level: Int = -1,
    val restoreKey: Int = -1, val restoreValue: Int = -1,
) {
    fun source(dataMode: Boolean) = if (dataMode) data else normal
}

/** One radio connection. Only a voice request can temporarily change its modulation input. */
internal class NetworkVoiceInput(
    val port: VoicePort,
    private val send: (IntArray) -> Unit,
) {
    private class Request(val token: Long, val dataMode: Boolean) {
        val queried = CountDownLatch(1)
        val selected = CountDownLatch(1)
        var querying = false
        var original = -1
        var level = -1
        var changed = false
        var confirmed = false
    }

    @Volatile var status = VoiceInputStatus(port)
        private set
    private var current: Request? = null
    private var restoreQueries = 0
    private var closed = false
    private fun selector(req: Request) = if (req.dataMode) port.data else port.normal
    private fun query(key: Int) = send(intArrayOf(0x1A, 0x05, 0x01, key))
    private fun select(key: Int, value: Int) = send(intArrayOf(0x1A, 0x05, 0x01, key, value))

    @Synchronized fun poll() {
        if (closed || current != null) return
        query(port.normal)
        query(port.data)
        query(port.level)
    }

    // Only addressed radio replies reach this method. Reject echoes, malformed BCD and other settings.
    @Synchronized fun accept(d: List<Int>) {
        if (closed || d.size !in 4..5 || d[0] != 5 || d[1] != 1) return
        val key = d[2]
        val req = current?.takeIf { it.querying }
        if (key == port.level) {
            if (d.size != 5 || d[3] !in 0..2 || d[4] !in 0..0x99 || d[4] and 15 > 9) return
            val value = d[3] * 100 + (d[4] shr 4) * 10 + (d[4] and 15)
            if (value > 255) return
            status = status.copy(level = value)
            req?.level = value
        } else {
            if (d.size != 4 || d[3] !in 0..port.network) return
            val value = d[3]
            status = when (key) {
                port.normal -> status.copy(normal = value)
                port.data -> status.copy(data = value)
                else -> return
            }
            if (key == status.restoreKey && value == status.restoreValue) {
                status = status.copy(restoreKey = -1, restoreValue = -1)
                restoreQueries = 0
            }
            if (req != null && key == selector(req)) {
                if (!req.changed) req.original = value
                if (req.changed && value == port.network) {
                    req.confirmed = true
                    req.selected.countDown()
                }
            }
        }
        if (req != null && req.original >= 0 && req.level >= 0) req.queried.countDown()
    }

    @Synchronized fun begin(token: Long, dataMode: Boolean): Boolean {
        if (closed || current != null || token <= 0L) return false
        current = Request(token, dataMode)
        return true
    }

    /** Runs on the capture worker. A key release cancels the pending read without waiting for a timeout. */
    fun prepare(token: Long, waitMs: Long = 300): String? {
        val req = synchronized(this) { current?.takeIf { it.token == token } } ?: return "语音请求已取消"
        repeat(2) {
            synchronized(this) {
                if (current !== req) return "语音请求已取消"
                req.querying = true
                query(selector(req))
                query(port.level)
            }
            if (req.queried.await(waitMs, TimeUnit.MILLISECONDS)) return switchInput(req, waitMs)
        }
        return "未读到电台 ${port.label} 调制输入或电平"
    }

    private fun switchInput(req: Request, waitMs: Long): String? {
        repeat(2) {
            synchronized(this) {
                if (current !== req) return "语音请求已取消"
                if (req.level == 0) return "电台 ${port.label} MOD Level 为 0%，请调高调制电平"
                if (req.original == port.network) {
                    // A rapid re-press may precede the reply to our last restoration.
                    if (selector(req) == status.restoreKey && restoreQueries > 0) {
                        req.original = status.restoreValue
                        req.changed = true
                    }
                    req.confirmed = true
                    return null
                }
                val source = status.source(req.dataMode)
                if (req.changed && source != port.network && source != req.original) return "电台调制输入已变化"
                req.changed = true
                select(selector(req), port.network)
                query(selector(req))
            }
            if (req.selected.await(waitMs, TimeUnit.MILLISECONDS)) {
                return if (ready(req.token, req.dataMode)) null else "电台调制输入已变化"
            }
        }
        return "电台未确认 ${port.label} 调制输入"
    }

    @Synchronized fun ready(token: Long, dataMode: Boolean): Boolean {
        val req = current ?: return false
        return req.token == token && req.confirmed && req.dataMode == dataMode &&
            status.source(dataMode) == port.network && status.level > 0
    }

    @Synchronized fun release(token: Long? = null) {
        val req = current ?: return
        if (token != null && token != req.token) return
        current = null
        req.queried.countDown()
        req.selected.countDown()
        // Leave an explicit external change alone. A lost acknowledgement can still mean a successful write.
        val source = status.source(req.dataMode)
        if (req.changed && (source == port.network || source == req.original)) {
            val key = selector(req)
            status = status.copy(restoreKey = key, restoreValue = req.original)
            restoreQueries = 3
            repeat(2) { runCatching { select(key, req.original) } }
            runCatching { query(key) }
        }
    }

    // Only retry reads on the idle timer. Another operator may have taken over.
    @Synchronized fun checkRestore() {
        if (closed || current != null || restoreQueries <= 0) return
        restoreQueries--
        runCatching { query(status.restoreKey) }
    }

    @Synchronized fun close() {
        closed = true
        release()
    }
}
