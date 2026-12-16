package uk.hamdigital.hytera

/** Called on the private service worker. Unknown values are never assumed to mean OFF. */
internal class NarrowbandLease(
    private val read: () -> Int?,
    private val set: (Int) -> Unit,
    private val remember: (Boolean) -> Boolean,
    private val waitForAck: () -> Unit,
    pending: Boolean,
) {
    enum class Result(val label: String) {
        HELD("窄带已暂停"),
        OFF("窄带原本已关闭"),
        WAIT("等待系统通话结束或 DSP 同步"),
        IDLE("由系统管理窄带"),
        RESTORED("窄带已恢复"),
        UNKNOWN("状态不可读，未接管窄带"),
        FAILED("窄带暂停失败"),
        PENDING("窄带恢复待确认，请检查系统开关")
    }

    var owned = pending
        private set

    private fun clear(result: Result): Result {
        if (!remember(false)) return Result.PENDING
        owned = false
        return result
    }

    private fun change(value: Int): Boolean {
        // The DSP may acknowledge later than the API returns, even on an IPC exception.
        runCatching { set(value) }
        var consecutive = 0
        repeat(10) {
            waitForAck()
            consecutive = if (read() == value) consecutive + 1 else 0
            if (consecutive >= 2) return true
        }
        return false
    }

    fun acquire(): Result {
        when (read()) {
            0 -> return if (owned) Result.HELD else Result.OFF
            1 -> if (!owned && !remember(true)) return Result.FAILED
            else -> return if (owned) Result.PENDING else Result.UNKNOWN
        }
        owned = true
        if (change(0)) return Result.HELD
        // Do not leave a partially completed transition on an unreadable device.
        return if (release() == Result.RESTORED) Result.FAILED else Result.PENDING
    }

    fun release(): Result {
        if (!owned) return Result.IDLE
        if (read() == 1 || change(1)) return clear(Result.RESTORED)
        return Result.PENDING
    }
}
