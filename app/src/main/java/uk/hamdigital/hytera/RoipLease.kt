package uk.hamdigital.hytera

/** One serialized owner. Only a confirmed, originally enabled ENS_T slot may be changed. */
internal class RoipLease(
    private val read: () -> State?,
    private val set: (Int) -> Boolean,
    private val remember: (Boolean) -> Boolean,
    private val waitForAck: () -> Unit,
    pending: Boolean,
) {
    data class State(
        val mode: Int, val feature: Int, val enabled: Int,
        val mirror: Int, val auto: Int, val idle: Boolean
    ) {
        val writable get() = mode in 0..2 && feature == 1 && enabled in 0..1 && auto == 0 && idle
        fun matches(value: Int) = enabled == value && feature == 1 &&
            (if (mode == 1) mirror == value else mode == 0 || mode == 2)
    }

    enum class Result(val label: String) {
        IDLE("ROIP 由系统管理"),
        NOT_TRUNKING("当前未使用数字集群"),
        OFF("ROIP 原本已关闭"),
        WAIT("等待数字集群空闲"),
        HELD("ROIP 已暂停"),
        UNKNOWN("ROIP 状态不明，未接管"),
        BLOCKED("系统自动切换或不支持 ROIP 接管"),
        FAILED("ROIP 暂停未确认，请检查系统设置"),
        PENDING("ROIP 恢复待确认，请检查系统开关"),
        RESTORED("ROIP 开关已恢复，注册由系统完成"),
        CHANGED("ROIP 已被外部重新开启")
    }

    var owned = pending
        private set
    private var stopped: Result? = null
    private var uncertain = pending

    private fun clear(result: Result): Result {
        if (!remember(false)) return Result.PENDING
        owned = false
        uncertain = false
        return result
    }

    // An IPC return is not a DSP acknowledgement. Check both RCDB and DREAM's mode mirror.
    private fun acknowledged(value: Int): Boolean {
        var stable = 0
        repeat(20) {
            waitForAck()
            val state = read()
            stable = if (state != null && state.matches(value) && (value == 1 || state.mode == 1)) stable + 1 else 0
            if (stable >= 2) return true
        }
        return false
    }

    fun acquire(): Result {
        stopped?.let { return if (owned) release() else it }
        val state = read() ?: return if (owned) Result.PENDING else Result.UNKNOWN
        if (state.mode != 1) {
            if (owned) return release()
            return if (state.mode == 0 || state.mode == 2) Result.NOT_TRUNKING else Result.UNKNOWN
        }
        if (owned) {
            if (state.matches(0)) {
                uncertain = false
                return Result.HELD
            }
            if (!state.matches(1)) return Result.PENDING
            if (uncertain) {
                uncertain = false
                return Result.PENDING
            }
            waitForAck()
            if (read()?.matches(1) != true) return Result.PENDING
            stopped = Result.CHANGED
            return clear(Result.CHANGED)
        }
        if (state.feature == 0 || state.matches(0)) return Result.OFF
        if (state.auto == 1) return Result.BLOCKED
        if (!state.matches(1) || state.auto != 0) return Result.UNKNOWN
        if (!state.idle) return Result.WAIT
        if (!remember(true)) return Result.FAILED
        owned = true
        // A false result means the preflight stopped before submitting anything.
        // An exception crossing IPC may still be followed by a delayed DSP reply.
        if (runCatching { set(0) }.getOrNull() == false) return clear(Result.WAIT)
        if (acknowledged(0)) return Result.HELD
        uncertain = true
        stopped = Result.FAILED
        return if (release() == Result.RESTORED) Result.FAILED else Result.PENDING
    }

    fun release(): Result {
        if (!owned) return Result.IDLE
        val state = read() ?: return Result.PENDING
        if (state.matches(1)) {
            if (uncertain) {
                uncertain = false
                return Result.PENDING
            }
            waitForAck()
            return if (read()?.matches(1) == true) clear(Result.RESTORED) else Result.PENDING
        }
        if (!state.writable || state.enabled != 0) return Result.PENDING
        if (runCatching { set(1) }.getOrNull() == false) return Result.PENDING
        return if (acknowledged(1)) clear(Result.RESTORED) else Result.PENDING
    }
}
